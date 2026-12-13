use iris_model::{IrisError, SearchHistoryRecord, VodPackIdentity, subscription_fingerprint};
use rusqlite::{Connection, OptionalExtension, Row, params};
use uuid::Uuid;

use crate::{IrisStore, StoreResult, storage_error};

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SiteOverride {
    pub config_id: String,
    pub site_key: String,
    pub enabled: bool,
    pub searchable: Option<bool>,
    pub quick_search: Option<bool>,
}

impl IrisStore {
    pub fn get_setting(&self, key: &str) -> StoreResult<Option<String>> {
        self.connection
            .lock()
            .query_row(
                "SELECT value FROM app_settings WHERE key = ?1",
                [key],
                |row| row.get(0),
            )
            .optional()
            .map_err(storage_error)
    }

    pub fn set_setting(&self, key: &str, value: &str) -> StoreResult<()> {
        self.write(|tx| {
            tx.execute(
                "INSERT INTO app_settings(key, value) VALUES (?1, ?2)
            ON CONFLICT(key) DO UPDATE SET value = excluded.value",
                params![key, value],
            )
            .map(|_| ())
        })
    }

    pub fn delete_setting(&self, key: &str) -> StoreResult<bool> {
        self.write(|tx| {
            tx.execute("DELETE FROM app_settings WHERE key = ?1", [key])
                .map(|count| count != 0)
        })
    }

    pub fn record_search(&self, keyword: &str, updated_at_ms: i64) -> StoreResult<()> {
        if keyword.trim().is_empty() {
            return Err(IrisError::invalid_input("Search keyword is empty"));
        }
        self.write(|tx| {
            write_search_history(
                tx,
                &SearchHistoryRecord {
                    keyword: keyword.into(),
                    updated_at_ms,
                },
            )
            .map(|_| ())
        })
    }

    pub fn list_search_history(&self, limit: u32) -> StoreResult<Vec<SearchHistoryRecord>> {
        let connection = self.connection.lock();
        let mut statement = connection.prepare_cached("SELECT keyword, updated_at_ms FROM search_history ORDER BY updated_at_ms DESC, keyword LIMIT ?1")
            .map_err(storage_error)?;
        statement
            .query_map([limit], search_history_from_row)
            .map_err(storage_error)?
            .collect::<rusqlite::Result<_>>()
            .map_err(storage_error)
    }

    pub fn remove_search_history(&self, keyword: &str) -> StoreResult<bool> {
        self.write(|tx| {
            tx.execute("DELETE FROM search_history WHERE keyword = ?1", [keyword])
                .map(|count| count != 0)
        })
    }

    pub fn clear_search_history(&self) -> StoreResult<usize> {
        self.write(|tx| tx.execute("DELETE FROM search_history", []))
    }

    pub fn register_vod_pack(
        &self,
        pack_id: &str,
        pack_name: &str,
        subscription_url: &str,
        fingerprint_key: &[u8],
    ) -> StoreResult<VodPackIdentity> {
        let fingerprint = subscription_fingerprint(fingerprint_key, subscription_url)?;
        self.register_vod_pack_identity(pack_id, &fingerprint, pack_name)
    }

    pub fn register_vod_pack_identity(
        &self,
        pack_id: &str,
        subscription_fingerprint: &[u8; 32],
        pack_name: &str,
    ) -> StoreResult<VodPackIdentity> {
        if pack_id.trim().is_empty() {
            return Err(IrisError::invalid_input("Pack ID is empty"));
        }
        let config_id = format!("pack:{}", Uuid::new_v4());
        self.write(|tx| tx.query_row("INSERT INTO vod_pack_identity(config_id, pack_id, subscription_fingerprint, pack_name)
            VALUES (?1, ?2, ?3, ?4) ON CONFLICT(pack_id, subscription_fingerprint) DO UPDATE SET pack_name = excluded.pack_name
            RETURNING config_id, pack_id, subscription_fingerprint, pack_name",
            params![config_id, pack_id, subscription_fingerprint.as_slice(), pack_name], vod_pack_from_row))
    }

    pub fn get_vod_pack_identity(&self, config_id: &str) -> StoreResult<Option<VodPackIdentity>> {
        self.connection.lock().query_row("SELECT config_id, pack_id, subscription_fingerprint, pack_name FROM vod_pack_identity WHERE config_id = ?1",
            [config_id], vod_pack_from_row).optional().map_err(storage_error)
    }

    pub fn set_site_override(&self, value: &SiteOverride) -> StoreResult<()> {
        self.write(|tx| tx.execute("INSERT INTO site_overrides(config_id, site_key, enabled, searchable, quick_search)
            VALUES (?1, ?2, ?3, ?4, ?5) ON CONFLICT(config_id, site_key) DO UPDATE SET enabled = excluded.enabled,
                searchable = excluded.searchable, quick_search = excluded.quick_search",
            params![value.config_id, value.site_key, value.enabled, value.searchable, value.quick_search]).map(|_| ()))
    }

    pub fn list_site_overrides(&self, config_id: &str) -> StoreResult<Vec<SiteOverride>> {
        let connection = self.connection.lock();
        let mut statement = connection
            .prepare_cached(
                "SELECT config_id, site_key, enabled, searchable, quick_search FROM site_overrides
            WHERE config_id = ?1 ORDER BY site_key",
            )
            .map_err(storage_error)?;
        statement
            .query_map([config_id], |row| {
                Ok(SiteOverride {
                    config_id: row.get(0)?,
                    site_key: row.get(1)?,
                    enabled: row.get(2)?,
                    searchable: row.get(3)?,
                    quick_search: row.get(4)?,
                })
            })
            .map_err(storage_error)?
            .collect::<rusqlite::Result<_>>()
            .map_err(storage_error)
    }

    pub fn delete_site_override(&self, config_id: &str, site_key: &str) -> StoreResult<bool> {
        self.write(|tx| {
            tx.execute(
                "DELETE FROM site_overrides WHERE (config_id, site_key) = (?1, ?2)",
                params![config_id, site_key],
            )
            .map(|count| count != 0)
        })
    }
}

fn vod_pack_from_row(row: &Row<'_>) -> rusqlite::Result<VodPackIdentity> {
    Ok(VodPackIdentity {
        config_id: row.get(0)?,
        pack_id: row.get(1)?,
        subscription_fingerprint: row.get(2)?,
        pack_name: row.get(3)?,
    })
}

pub(crate) fn search_history_from_row(row: &Row<'_>) -> rusqlite::Result<SearchHistoryRecord> {
    Ok(SearchHistoryRecord {
        keyword: row.get(0)?,
        updated_at_ms: row.get(1)?,
    })
}

pub(crate) fn write_search_history(
    conn: &Connection,
    record: &SearchHistoryRecord,
) -> rusqlite::Result<usize> {
    conn.execute(
        "INSERT INTO search_history(keyword, updated_at_ms) VALUES (?1, ?2)
        ON CONFLICT(keyword) DO UPDATE SET updated_at_ms = excluded.updated_at_ms
        WHERE excluded.updated_at_ms > search_history.updated_at_ms",
        params![record.keyword, record.updated_at_ms],
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn pack_identity_reuses_only_the_same_pack_and_subscription() {
        let store = IrisStore::open_in_memory().unwrap();
        let pack = store
            .register_vod_pack(
                "org.pack",
                "First",
                "HTTPS://Example.invalid:443/a?q=1#old",
                b"fixture",
            )
            .unwrap();
        let updated = store
            .register_vod_pack(
                "org.pack",
                "Updated",
                "https://example.invalid/a?q=1#new",
                b"fixture",
            )
            .unwrap();
        assert_eq!(pack.config_id, updated.config_id);
        assert_eq!(
            store.get_vod_pack_identity(&pack.config_id).unwrap(),
            Some(updated)
        );
        for (pack_id, url) in [
            ("org.pack", "https://example.invalid/a?q=2"),
            ("org.other", "https://example.invalid/a?q=1"),
        ] {
            assert_ne!(
                pack.config_id,
                store
                    .register_vod_pack(pack_id, "Another", url, b"fixture")
                    .unwrap()
                    .config_id
            );
        }
        assert!(
            store
                .get_vod_pack_identity("source-pack")
                .unwrap()
                .is_none()
        );
    }
}
