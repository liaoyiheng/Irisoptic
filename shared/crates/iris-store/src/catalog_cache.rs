use iris_model::IrisError;
use rusqlite::{OptionalExtension, params};

use crate::{IrisStore, StoreResult, storage_error};

const MAX_ENTRIES: i64 = 512;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct CatalogCacheEntry {
    pub cache_key: String,
    pub payload_json: String,
    pub saved_at_ms: i64,
    pub soft_ttl_ms: i64,
    pub hard_ttl_ms: i64,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum CatalogCacheLookup {
    Fresh(CatalogCacheEntry),
    Stale(CatalogCacheEntry),
    Expired,
    Miss,
}

impl IrisStore {
    /// Reads without touching the eviction order or deleting expired entries.
    pub fn get_catalog_cache(
        &self,
        cache_key: &str,
        now_ms: i64,
    ) -> StoreResult<CatalogCacheLookup> {
        let connection = self.connection.lock();
        let mut query = connection
            .prepare_cached(
                "SELECT saved_at_ms, soft_ttl_ms, hard_ttl_ms, payload_json
                 FROM catalog_cache WHERE cache_key = ?1",
            )
            .map_err(storage_error)?;
        query
            .query_row([cache_key], |row| {
                let saved_at_ms = row.get(0)?;
                let soft_ttl_ms = row.get(1)?;
                let hard_ttl_ms = row.get(2)?;
                let age_ms = now_ms.saturating_sub(saved_at_ms).max(0);
                if age_ms > hard_ttl_ms {
                    return Ok(CatalogCacheLookup::Expired);
                }
                let entry = CatalogCacheEntry {
                    cache_key: cache_key.to_owned(),
                    payload_json: row.get(3)?,
                    saved_at_ms,
                    soft_ttl_ms,
                    hard_ttl_ms,
                };
                Ok(if age_ms <= soft_ttl_ms {
                    CatalogCacheLookup::Fresh(entry)
                } else {
                    CatalogCacheLookup::Stale(entry)
                })
            })
            .optional()
            .map(|hit| hit.unwrap_or(CatalogCacheLookup::Miss))
            .map_err(storage_error)
    }

    pub fn put_catalog_cache(
        &self,
        cache_key: &str,
        payload_json: &str,
        saved_at_ms: i64,
        soft_ttl_ms: i64,
        hard_ttl_ms: i64,
    ) -> StoreResult<()> {
        if soft_ttl_ms < 0 || hard_ttl_ms < soft_ttl_ms {
            return Err(IrisError::invalid_input(
                "Expected 0 <= soft TTL <= hard TTL",
            ));
        }
        self.write(|tx| {
            tx.execute(
                "INSERT OR REPLACE INTO catalog_cache
                 (cache_key, payload_json, saved_at_ms, soft_ttl_ms, hard_ttl_ms)
                 VALUES (?1, ?2, ?3, ?4, ?5)",
                params![
                    cache_key,
                    payload_json,
                    saved_at_ms,
                    soft_ttl_ms,
                    hard_ttl_ms
                ],
            )?;
            tx.execute(
                "DELETE FROM catalog_cache WHERE rowid IN (
                    SELECT rowid FROM catalog_cache ORDER BY saved_at_ms DESC, rowid DESC
                    LIMIT -1 OFFSET ?1
                 )",
                [MAX_ENTRIES],
            )?;
            Ok(())
        })
    }

    /// Matches a literal, case-sensitive prefix. An empty prefix clears all entries.
    pub fn delete_catalog_cache_prefix(&self, prefix: &str) -> StoreResult<usize> {
        self.write(|tx| {
            tx.execute(
                "DELETE FROM catalog_cache WHERE instr(cache_key, ?1) = 1",
                [prefix],
            )
        })
    }

    pub fn purge_expired_catalog_cache(&self, now_ms: i64) -> StoreResult<usize> {
        self.write(|tx| {
            tx.execute(
                "DELETE FROM catalog_cache WHERE saved_at_ms + hard_ttl_ms < ?1",
                [now_ms],
            )
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use CatalogCacheLookup::*;

    #[test]
    fn lookup_observes_inclusive_ttls_and_clock_rollback() {
        let store = IrisStore::open_in_memory().unwrap();
        let lookup = |now| store.get_catalog_cache("item", now).unwrap();
        assert_eq!(lookup(100), Miss);
        store.put_catalog_cache("item", "{}", 100, 10, 20).unwrap();
        let entry = CatalogCacheEntry {
            cache_key: "item".into(),
            payload_json: "{}".into(),
            saved_at_ms: 100,
            soft_ttl_ms: 10,
            hard_ttl_ms: 20,
        };
        assert_eq!(lookup(i64::MIN), Fresh(entry.clone()));
        assert_eq!(lookup(110), Fresh(entry.clone()));
        assert_eq!(lookup(111), Stale(entry.clone()));
        assert_eq!(lookup(120), Stale(entry));
        assert_eq!(lookup(121), Expired);
        assert_eq!(lookup(122), Expired);
        store.put_catalog_cache("item", "[]", 122, 0, 0).unwrap();
        assert!(matches!(lookup(122), Fresh(e) if e.payload_json == "[]"));
        assert_eq!(lookup(123), Expired);
    }

    #[test]
    fn invalid_ttls_do_not_replace_existing_data() {
        let store = IrisStore::open_in_memory().unwrap();
        store.put_catalog_cache("item", "{}", 0, 1, 2).unwrap();
        assert!(store.put_catalog_cache("item", "[]", 1, -1, 2).is_err());
        assert!(store.put_catalog_cache("item", "[]", 1, 3, 2).is_err());
        assert!(
            matches!(store.get_catalog_cache("item", 0).unwrap(), Fresh(e) if e.payload_json == "{}")
        );
    }

    #[test]
    fn eviction_keeps_newest_timestamps_even_with_out_of_order_writes() {
        let store = IrisStore::open_in_memory().unwrap();
        for time in (1..=MAX_ENTRIES).rev() {
            store
                .put_catalog_cache(&time.to_string(), "{}", time, 0, 1)
                .unwrap();
        }
        store.put_catalog_cache("old", "{}", 0, 0, 1).unwrap();
        assert_eq!(store.get_catalog_cache("old", 0).unwrap(), Miss);
        store
            .put_catalog_cache("new", "{}", MAX_ENTRIES + 1, 0, 1)
            .unwrap();
        assert_eq!(store.get_catalog_cache("1", 1).unwrap(), Miss);
        assert!(matches!(store.get_catalog_cache("2", 2).unwrap(), Fresh(_)));
        assert_eq!(
            store.delete_catalog_cache_prefix("").unwrap(),
            MAX_ENTRIES as usize
        );
    }

    #[test]
    fn prefix_is_literal_and_case_sensitive() {
        let store = IrisStore::open_in_memory().unwrap();
        let retained = ["aX%:1", "a_X:1", "A_%:1", "xa_%:1"];
        for key in retained.into_iter().chain(["a_%:", "a_%:1"]) {
            store.put_catalog_cache(key, "{}", 0, 0, 1).unwrap();
        }
        assert_eq!(store.delete_catalog_cache_prefix("a_%:").unwrap(), 2);
        for key in retained {
            assert!(matches!(store.get_catalog_cache(key, 0).unwrap(), Fresh(_)));
        }
    }

    #[test]
    fn purge_retains_fresh_and_stale_through_hard_deadline() {
        let store = IrisStore::open_in_memory().unwrap();
        for (key, saved) in [("expired", 9), ("stale", 10), ("fresh", 15)] {
            store.put_catalog_cache(key, "{}", saved, 5, 10).unwrap();
        }
        assert_eq!(store.purge_expired_catalog_cache(20).unwrap(), 1);
        assert_eq!(store.get_catalog_cache("expired", 20).unwrap(), Miss);
        assert!(matches!(
            store.get_catalog_cache("stale", 20).unwrap(),
            Stale(_)
        ));
        assert!(matches!(
            store.get_catalog_cache("fresh", 20).unwrap(),
            Fresh(_)
        ));
    }
}
