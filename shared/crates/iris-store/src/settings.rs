use iris_model::{IrisError, SearchHistoryRecord, VodPackIdentity, subscription_fingerprint};
use rusqlite::{Connection, OptionalExtension, Row, params};
use uuid::Uuid;

use crate::{IrisStore, StoreResult, storage_error};

const EARLIEST_VOD_PACK_ID: &str =
    "SELECT config_id FROM vod_pack_identity WHERE pack_id = ?1 ORDER BY rowid ASC LIMIT 1";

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

    pub fn update_setting_records(
        &self,
        key: &str,
        update: impl FnOnce(&mut Vec<serde_json::Value>) -> bool,
    ) -> StoreResult<bool> {
        self.write(|tx| {
            let stored: Option<String> = tx.query_row(
                "SELECT value FROM app_settings WHERE key = ?1", [key], |row| row.get(0),
            ).optional()?;
            let mut records = match stored {
                Some(raw) => crate::decode_json(0, &raw)?,
                None => Vec::new(),
            };
            let changed = update(&mut records);
            if changed {
                tx.execute(
                    "INSERT INTO app_settings(key, value) VALUES (?1, ?2)
                     ON CONFLICT(key) DO UPDATE SET value = excluded.value",
                    params![key, crate::encode_json(&records)?],
                )?;
            }
            Ok(changed)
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
                    keyword: keyword.trim().into(),
                    updated_at_ms,
                },
            )?;
            tx.execute("DELETE FROM search_history WHERE keyword NOT IN (SELECT keyword FROM search_history ORDER BY updated_at_ms DESC, keyword LIMIT 30)", [])?;
            Ok(())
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
        self.write_vod_pack_identity(pack_id, subscription_fingerprint, pack_name, None, true)
    }

    pub fn find_vod_pack_config_id(&self, pack_id: &str) -> StoreResult<Option<String>> {
        self.connection.lock().query_row(EARLIEST_VOD_PACK_ID, [pack_id], |row| row.get(0))
            .optional().map_err(storage_error)
    }

    pub fn adopt_or_register_vod_pack(
        &self,
        pack_id: &str,
        pack_name: &str,
        subscription_url: &str,
        fingerprint_key: &[u8],
        preferred_config_id: Option<&str>,
    ) -> StoreResult<VodPackIdentity> {
        let fingerprint = subscription_fingerprint(fingerprint_key, subscription_url)?;
        self.adopt_or_register_vod_pack_identity(pack_id, &fingerprint, pack_name, preferred_config_id)
    }

    pub fn adopt_or_register_vod_pack_identity(
        &self,
        pack_id: &str,
        fingerprint: &[u8; 32],
        pack_name: &str,
        preferred_config_id: Option<&str>,
    ) -> StoreResult<VodPackIdentity> {
        self.write_vod_pack_identity(pack_id, fingerprint, pack_name, preferred_config_id, false)
    }

    fn write_vod_pack_identity(
        &self,
        pack_id: &str,
        subscription_fingerprint: &[u8; 32],
        pack_name: &str,
        preferred_config_id: Option<&str>,
        prefer_exact_match: bool,
    ) -> StoreResult<VodPackIdentity> {
        if pack_id.trim().is_empty() {
            return Err(IrisError::invalid_input("Pack ID is empty"));
        }
        self.write(|tx| {
            let exact_config_id: Option<String> = tx
                .query_row(
                    "SELECT config_id FROM vod_pack_identity
                     WHERE pack_id = ?1 AND subscription_fingerprint = ?2",
                    params![pack_id, subscription_fingerprint.as_slice()],
                    |row| row.get(0),
                )
                .optional()?;
            let config_id = if prefer_exact_match && exact_config_id.is_some() {
                exact_config_id.clone()
            } else {
                tx.query_row(EARLIEST_VOD_PACK_ID, [pack_id], |row| row.get(0)).optional()?
            };
            if let Some(config_id) = config_id {
                // A legacy duplicate may already own this fingerprint. Keep both history keys.
                return tx.query_row(
                    "UPDATE vod_pack_identity
                     SET subscription_fingerprint = COALESCE(?2, subscription_fingerprint), pack_name = ?3
                     WHERE config_id = ?1
                     RETURNING config_id, pack_id, subscription_fingerprint, pack_name",
                    params![
                        config_id,
                        exact_config_id.as_ref().is_none_or(|id| id == &config_id)
                            .then_some(subscription_fingerprint.as_slice()),
                        pack_name,
                    ],
                    vod_pack_from_row,
                );
            }
            tx.query_row(
                "INSERT INTO vod_pack_identity(config_id, pack_id, subscription_fingerprint, pack_name)
                 VALUES (?1, ?2, ?3, ?4)
                 RETURNING config_id, pack_id, subscription_fingerprint, pack_name",
                params![
                    preferred_config_id.filter(|id| !id.trim().is_empty()).map_or_else(
                        || format!("pack:{}", Uuid::new_v4()),
                        str::to_owned,
                    ),
                    pack_id,
                    subscription_fingerprint.as_slice(),
                    pack_name,
                ],
                vod_pack_from_row,
            )
        })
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
    fn pack_identity_reuses_normalized_subscription() {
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
        assert!(
            store
                .get_vod_pack_identity("source-pack")
                .unwrap()
                .is_none()
        );
    }

    #[test]
    fn pack_identity_reuses_same_pack_across_subscription_and_local_import() {
        let store = IrisStore::open_in_memory().unwrap();
        let original_url = "https://example.invalid/a?q=1";
        let updated_url = "https://example.invalid/a?q=2";
        let pack = store
            .register_vod_pack("org.pack", "First", original_url, b"fixture")
            .unwrap();
        let updated = store
            .register_vod_pack("org.pack", "Updated", updated_url, b"fixture")
            .unwrap();
        assert_eq!(updated.config_id, pack.config_id);
        assert_ne!(
            updated.subscription_fingerprint,
            pack.subscription_fingerprint,
        );

        let local_fingerprint = [3; 32];
        let imported = store
            .register_vod_pack_identity("org.pack", &local_fingerprint, "Imported")
            .unwrap();
        assert_eq!(imported.config_id, pack.config_id);
        assert_eq!(imported.subscription_fingerprint, local_fingerprint);
        assert_eq!(imported.pack_name, "Imported");
        assert_eq!(
            store.get_vod_pack_identity(&pack.config_id).unwrap(),
            Some(imported)
        );

        let restored = store
            .register_vod_pack("org.pack", "Restored", original_url, b"fixture")
            .unwrap();
        assert_eq!(restored.config_id, pack.config_id);
        let other = store
            .register_vod_pack("org.other", "Other", original_url, b"fixture")
            .unwrap();
        assert_ne!(other.config_id, pack.config_id);
    }

    #[test]
    fn pack_identity_prefers_exact_legacy_match_then_earliest_registration() {
        let store = IrisStore::open_in_memory().unwrap();
        let later_fingerprint = [2u8; 32];
        store
            .write(|tx| {
                tx.execute(
                    "INSERT INTO vod_pack_identity(config_id, pack_id, subscription_fingerprint, pack_name)
                     VALUES ('pack:z', 'org.pack', ?1, 'First'),
                            ('pack:a', 'org.pack', ?2, 'Later')",
                    params![[1u8; 32].as_slice(), later_fingerprint.as_slice()],
                )
            })
            .unwrap();

        let exact = store
            .register_vod_pack_identity("org.pack", &later_fingerprint, "Exact")
            .unwrap();
        assert_eq!(exact.config_id, "pack:a");
        assert_eq!(
            store.find_vod_pack_config_id("org.pack").unwrap().as_deref(),
            Some("pack:z")
        );
        let adopted = store
            .adopt_or_register_vod_pack_identity("org.pack", &later_fingerprint, "Adopted", Some("pack:new"))
            .unwrap();
        assert_eq!(adopted.config_id, "pack:z");
        let fallback = store
            .register_vod_pack_identity("org.pack", &[3; 32], "Fallback")
            .unwrap();
        assert_eq!(fallback.config_id, "pack:z");
        assert_eq!(store.get_vod_pack_identity("pack:a").unwrap(), Some(exact));
    }

    #[test]
    fn search_history_deduplicates_caps_and_keeps_latest_first() {
        let store = IrisStore::open_in_memory().unwrap();
        store.record_search("same", 4).unwrap();
        store.record_search("same", 4).unwrap();
        assert_eq!(store.list_search_history(10).unwrap()[0].updated_at_ms, 4);
        for index in 0..35 {
            store.record_search(&format!("q{index}"), 10 + index).unwrap();
        }
        let history = store.list_search_history(100).unwrap();
        assert_eq!(history.len(), 30);
        assert_eq!(history[0].keyword, "q34");
        assert!(!history.iter().any(|item| item.keyword == "same"));
        assert!(store.remove_search_history("q34").unwrap());
        assert_eq!(store.list_search_history(30).unwrap().len(), 29);
    }
}
