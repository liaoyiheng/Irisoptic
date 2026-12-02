use std::time::{SystemTime, UNIX_EPOCH};

use iris_model::{FavoriteRecord, IrisError, MediaKey, WatchHistoryRecord};
use rusqlite::{OptionalExtension, Row, params};

use crate::{IrisStore, map_db_err};

const UPSERT_FAVORITE_SQL: &str = "INSERT INTO favorites (
    config_id, site_key, item_id, title, poster_url, remarks, added_at_ms
) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)
ON CONFLICT(config_id, site_key, item_id) DO UPDATE SET
    title = excluded.title,
    poster_url = excluded.poster_url,
    remarks = excluded.remarks,
    added_at_ms = excluded.added_at_ms";

const UPSERT_WATCH_HISTORY_SQL: &str = "INSERT INTO watch_history (
    config_id, site_key, item_id, title, poster_url,
    line_key, episode_key, episode_name, position_ms, duration_ms, updated_at_ms
) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11)
ON CONFLICT(config_id, site_key, item_id) DO UPDATE SET
    title = excluded.title,
    poster_url = excluded.poster_url,
    line_key = excluded.line_key,
    episode_key = excluded.episode_key,
    episode_name = excluded.episode_name,
    position_ms = excluded.position_ms,
    duration_ms = excluded.duration_ms,
    updated_at_ms = excluded.updated_at_ms";

const UPSERT_SEARCH_KEYWORD_SQL: &str = "INSERT INTO search_history (keyword, updated_at_ms)
VALUES (?1, ?2)
ON CONFLICT(keyword) DO UPDATE SET
    updated_at_ms = excluded.updated_at_ms";

impl IrisStore {
    /// Inserts or updates a favorite media item.
    pub fn upsert_favorite(&self, fav: &FavoriteRecord) -> Result<(), IrisError> {
        validate_media_key(&fav.media_key)?;

        let conn = self.lock_conn()?;
        let mut stmt = conn.prepare_cached(UPSERT_FAVORITE_SQL).map_err(map_db_err)?;
        execute_upsert_favorite(&mut stmt, fav)
    }

    /// Inserts or updates a batch of favorite media items within a single SQLite transaction.
    pub fn upsert_favorites_batch(&self, items: &[FavoriteRecord]) -> Result<(), IrisError> {
        for fav in items {
            validate_media_key(&fav.media_key)?;
        }
        if items.is_empty() {
            return Ok(());
        }

        let mut conn = self.lock_conn()?;
        let tx = conn.transaction().map_err(map_db_err)?;
        {
            let mut stmt = tx.prepare_cached(UPSERT_FAVORITE_SQL).map_err(map_db_err)?;
            for fav in items {
                execute_upsert_favorite(&mut stmt, fav)?;
            }
        }
        tx.commit().map_err(map_db_err)?;
        Ok(())
    }

    /// Removes a single favorite entry by its composite media key.
    pub fn remove_favorite(&self, key: &MediaKey) -> Result<(), IrisError> {
        let conn = self.lock_conn()?;
        let mut stmt = conn
            .prepare_cached(
                "DELETE FROM favorites WHERE config_id = ?1 AND site_key = ?2 AND item_id = ?3",
            )
            .map_err(map_db_err)?;
        stmt.execute(params![key.config_id, key.site_key, key.item_id])
            .map_err(map_db_err)?;
        Ok(())
    }

    /// Checks whether a media item is currently favorited.
    pub fn is_favorite(&self, key: &MediaKey) -> Result<bool, IrisError> {
        let conn = self.lock_conn()?;
        let mut stmt = conn
            .prepare_cached(
                "SELECT EXISTS(
                    SELECT 1 FROM favorites
                    WHERE config_id = ?1 AND site_key = ?2 AND item_id = ?3
                )",
            )
            .map_err(map_db_err)?;
        let exists: i64 = stmt
            .query_row(params![key.config_id, key.site_key, key.item_id], |row| {
                row.get(0)
            })
            .map_err(map_db_err)?;
        Ok(exists != 0)
    }

    /// Lists favorites ordered by most recently added first, up to `limit` rows.
    pub fn list_favorites(&self, limit: u32) -> Result<Vec<FavoriteRecord>, IrisError> {
        if limit == 0 {
            return Ok(Vec::new());
        }

        let conn = self.lock_conn()?;
        let mut stmt = conn
            .prepare_cached(
                "SELECT config_id, site_key, item_id, title, poster_url, remarks, added_at_ms
                 FROM favorites
                 ORDER BY added_at_ms DESC, item_id ASC
                 LIMIT ?1",
            )
            .map_err(map_db_err)?;

        let rows = stmt
            .query_map(params![i64::from(limit)], |row| {
                Ok(FavoriteRecord {
                    media_key: MediaKey {
                        config_id: row.get(0)?,
                        site_key: row.get(1)?,
                        item_id: row.get(2)?,
                    },
                    title: row.get(3)?,
                    poster_url: row.get(4)?,
                    remarks: row.get(5)?,
                    added_at_ms: row.get(6)?,
                })
            })
            .map_err(map_db_err)?;

        let mut items = Vec::new();
        for row in rows {
            items.push(row.map_err(map_db_err)?);
        }
        Ok(items)
    }

    /// Clears all stored favorites.
    pub fn clear_favorites(&self) -> Result<(), IrisError> {
        let conn = self.lock_conn()?;
        conn.execute("DELETE FROM favorites", [])
            .map_err(map_db_err)?;
        Ok(())
    }

    /// Inserts or updates a watch history / resume record (never stores temporary play URLs).
    pub fn upsert_watch_history(&self, rec: &WatchHistoryRecord) -> Result<(), IrisError> {
        validate_media_key(&rec.media_key)?;

        let conn = self.lock_conn()?;
        let mut stmt = conn
            .prepare_cached(UPSERT_WATCH_HISTORY_SQL)
            .map_err(map_db_err)?;
        execute_upsert_watch_history(&mut stmt, rec)
    }

    /// Inserts or updates a batch of watch history records within a single SQLite transaction.
    pub fn upsert_watch_history_batch(
        &self,
        items: &[WatchHistoryRecord],
    ) -> Result<(), IrisError> {
        for rec in items {
            validate_media_key(&rec.media_key)?;
        }
        if items.is_empty() {
            return Ok(());
        }

        let mut conn = self.lock_conn()?;
        let tx = conn.transaction().map_err(map_db_err)?;
        {
            let mut stmt = tx
                .prepare_cached(UPSERT_WATCH_HISTORY_SQL)
                .map_err(map_db_err)?;
            for rec in items {
                execute_upsert_watch_history(&mut stmt, rec)?;
            }
        }
        tx.commit().map_err(map_db_err)?;
        Ok(())
    }

    /// Fetches watch history for a specific `(config_id, site_key, item_id)` media key.
    pub fn get_watch_history(
        &self,
        key: &MediaKey,
    ) -> Result<Option<WatchHistoryRecord>, IrisError> {
        let conn = self.lock_conn()?;
        let mut stmt = conn
            .prepare_cached(
                "SELECT config_id, site_key, item_id, title, poster_url,
                        line_key, episode_key, episode_name, position_ms, duration_ms, updated_at_ms
                 FROM watch_history
                 WHERE config_id = ?1 AND site_key = ?2 AND item_id = ?3",
            )
            .map_err(map_db_err)?;
        stmt.query_row(
            params![key.config_id, key.site_key, key.item_id],
            row_to_watch_history,
        )
        .optional()
        .map_err(map_db_err)
    }

    /// Lists watch history ordered by most recently updated first, up to `limit` rows.
    pub fn list_watch_history(&self, limit: u32) -> Result<Vec<WatchHistoryRecord>, IrisError> {
        if limit == 0 {
            return Ok(Vec::new());
        }

        let conn = self.lock_conn()?;
        let mut stmt = conn
            .prepare_cached(
                "SELECT config_id, site_key, item_id, title, poster_url,
                        line_key, episode_key, episode_name, position_ms, duration_ms, updated_at_ms
                 FROM watch_history
                 ORDER BY updated_at_ms DESC, item_id ASC
                 LIMIT ?1",
            )
            .map_err(map_db_err)?;

        let rows = stmt
            .query_map(params![i64::from(limit)], row_to_watch_history)
            .map_err(map_db_err)?;

        let mut items = Vec::new();
        for row in rows {
            items.push(row.map_err(map_db_err)?);
        }
        Ok(items)
    }

    /// Removes a single watch history entry by media key.
    pub fn remove_watch_history(&self, key: &MediaKey) -> Result<(), IrisError> {
        let conn = self.lock_conn()?;
        let mut stmt = conn
            .prepare_cached(
                "DELETE FROM watch_history WHERE config_id = ?1 AND site_key = ?2 AND item_id = ?3",
            )
            .map_err(map_db_err)?;
        stmt.execute(params![key.config_id, key.site_key, key.item_id])
            .map_err(map_db_err)?;
        Ok(())
    }

    /// Clears all watch history entries.
    pub fn clear_watch_history(&self) -> Result<(), IrisError> {
        let conn = self.lock_conn()?;
        conn.execute("DELETE FROM watch_history", [])
            .map_err(map_db_err)?;
        Ok(())
    }

    /// Records a search keyword, deduplicating by trimmed keyword and refreshing its timestamp.
    pub fn record_search_keyword(&self, keyword: &str, now_ms: i64) -> Result<(), IrisError> {
        let trimmed = keyword.trim();
        if trimmed.is_empty() {
            return Ok(());
        }

        let conn = self.lock_conn()?;
        let mut stmt = conn
            .prepare_cached(UPSERT_SEARCH_KEYWORD_SQL)
            .map_err(map_db_err)?;
        stmt.execute(params![trimmed, now_ms]).map_err(map_db_err)?;
        Ok(())
    }

    /// Records a batch of search keywords within a single SQLite transaction,
    /// preserving slice order (first element becomes most recent).
    pub fn record_search_keywords_batch(&self, keywords: &[String]) -> Result<(), IrisError> {
        let non_empty: Vec<&str> = keywords
            .iter()
            .map(|kw| kw.trim())
            .filter(|kw| !kw.is_empty())
            .collect();
        if non_empty.is_empty() {
            return Ok(());
        }

        let base_ms = current_epoch_ms();
        let total = non_empty.len();

        let mut conn = self.lock_conn()?;
        let tx = conn.transaction().map_err(map_db_err)?;
        {
            let mut stmt = tx
                .prepare_cached(UPSERT_SEARCH_KEYWORD_SQL)
                .map_err(map_db_err)?;
            for (idx, trimmed) in non_empty.into_iter().enumerate() {
                let offset = i64::try_from(total.saturating_sub(idx)).unwrap_or(0);
                let ts = base_ms.saturating_add(offset);
                stmt.execute(params![trimmed, ts]).map_err(map_db_err)?;
            }
        }
        tx.commit().map_err(map_db_err)?;
        Ok(())
    }

    /// Lists recent search keywords ordered by most recent first, up to `limit` items.
    pub fn list_search_history(&self, limit: u32) -> Result<Vec<String>, IrisError> {
        if limit == 0 {
            return Ok(Vec::new());
        }

        let conn = self.lock_conn()?;
        let mut stmt = conn
            .prepare_cached(
                "SELECT keyword
                 FROM search_history
                 ORDER BY updated_at_ms DESC, keyword ASC
                 LIMIT ?1",
            )
            .map_err(map_db_err)?;

        let rows = stmt
            .query_map(params![i64::from(limit)], |row| row.get::<_, String>(0))
            .map_err(map_db_err)?;

        let mut keywords = Vec::new();
        for row in rows {
            keywords.push(row.map_err(map_db_err)?);
        }
        Ok(keywords)
    }

    /// Clears all search history entries.
    pub fn clear_search_history(&self) -> Result<(), IrisError> {
        let conn = self.lock_conn()?;
        conn.execute("DELETE FROM search_history", [])
            .map_err(map_db_err)?;
        Ok(())
    }

    /// Reads a non-sensitive application preference by key.
    pub fn get_setting(&self, key: &str) -> Result<Option<String>, IrisError> {
        let conn = self.lock_conn()?;
        let mut stmt = conn
            .prepare_cached("SELECT value FROM app_settings WHERE key = ?1")
            .map_err(map_db_err)?;
        stmt.query_row(params![key], |row| row.get::<_, String>(0))
            .optional()
            .map_err(map_db_err)
    }

    /// Persists a non-sensitive application preference by key.
    pub fn set_setting(&self, key: &str, value: &str) -> Result<(), IrisError> {
        if key.trim().is_empty() {
            return Err(IrisError::InvalidInput(
                "setting key cannot be empty".into(),
            ));
        }

        let conn = self.lock_conn()?;
        let mut stmt = conn
            .prepare_cached(
                "INSERT INTO app_settings (key, value)
                 VALUES (?1, ?2)
                 ON CONFLICT(key) DO UPDATE SET
                     value = excluded.value",
            )
            .map_err(map_db_err)?;
        stmt.execute(params![key, value]).map_err(map_db_err)?;
        Ok(())
    }
}

fn execute_upsert_favorite(
    stmt: &mut rusqlite::CachedStatement<'_>,
    fav: &FavoriteRecord,
) -> Result<(), IrisError> {
    stmt.execute(params![
        fav.media_key.config_id,
        fav.media_key.site_key,
        fav.media_key.item_id,
        fav.title,
        fav.poster_url,
        fav.remarks,
        fav.added_at_ms,
    ])
    .map_err(map_db_err)?;
    Ok(())
}

fn execute_upsert_watch_history(
    stmt: &mut rusqlite::CachedStatement<'_>,
    rec: &WatchHistoryRecord,
) -> Result<(), IrisError> {
    let position_ms = u64_to_i64(rec.position_ms);
    let duration_ms = rec.duration_ms.map(u64_to_i64);
    stmt.execute(params![
        rec.media_key.config_id,
        rec.media_key.site_key,
        rec.media_key.item_id,
        rec.title,
        rec.poster_url,
        rec.line_key,
        rec.episode_key,
        rec.episode_name,
        position_ms,
        duration_ms,
        rec.updated_at_ms,
    ])
    .map_err(map_db_err)?;
    Ok(())
}

fn current_epoch_ms() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .ok()
        .and_then(|d| i64::try_from(d.as_millis()).ok())
        .unwrap_or(0)
}

fn validate_media_key(key: &MediaKey) -> Result<(), IrisError> {
    if key.config_id.trim().is_empty()
        || key.site_key.trim().is_empty()
        || key.item_id.trim().is_empty()
    {
        return Err(IrisError::InvalidInput(
            "media_key fields (config_id, site_key, item_id) cannot be empty".into(),
        ));
    }
    Ok(())
}

fn row_to_watch_history(row: &Row<'_>) -> rusqlite::Result<WatchHistoryRecord> {
    let position_ms: i64 = row.get(8)?;
    let duration_ms: Option<i64> = row.get(9)?;
    Ok(WatchHistoryRecord {
        media_key: MediaKey {
            config_id: row.get(0)?,
            site_key: row.get(1)?,
            item_id: row.get(2)?,
        },
        title: row.get(3)?,
        poster_url: row.get(4)?,
        line_key: row.get(5)?,
        episode_key: row.get(6)?,
        episode_name: row.get(7)?,
        position_ms: i64_to_u64(position_ms),
        duration_ms: duration_ms.map(i64_to_u64),
        updated_at_ms: row.get(10)?,
    })
}

fn u64_to_i64(value: u64) -> i64 {
    i64::try_from(value).unwrap_or(i64::MAX)
}

fn i64_to_u64(value: i64) -> u64 {
    u64::try_from(value).unwrap_or(0)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn mk(id: &str) -> MediaKey {
        MediaKey {
            config_id: "cfg".into(),
            site_key: "site".into(),
            item_id: id.into(),
        }
    }

    #[test]
    fn batch_upserts_are_atomic_and_wal_pragmas_are_applied() {
        let dir = std::env::temp_dir().join(format!("iris_store_batch_{}", std::process::id()));
        let db_path = dir.join("test.db");
        let store = IrisStore::open(&db_path).expect("open file store");
        {
            let conn = store.lock_conn().expect("lock");
            let sync_mode: i64 = conn.pragma_query_value(None, "synchronous", |r| r.get(0)).unwrap();
            let cache_sz: i64 = conn.pragma_query_value(None, "cache_size", |r| r.get(0)).unwrap();
            let temp_st: i64 = conn.pragma_query_value(None, "temp_store", |r| r.get(0)).unwrap();
            assert_eq!(sync_mode, 1);
            assert_eq!(cache_sz, -16384);
            assert_eq!(temp_st, 2);
        }
        let favs = vec![
            FavoriteRecord { media_key: mk("1"), title: "A".into(), poster_url: None, remarks: None, added_at_ms: 10 },
            FavoriteRecord { media_key: mk("2"), title: "B".into(), poster_url: None, remarks: None, added_at_ms: 20 },
        ];
        store.upsert_favorites_batch(&favs).expect("batch favs");
        assert_eq!(store.list_favorites(10).unwrap().len(), 2);

        let bad_favs = vec![
            FavoriteRecord { media_key: mk("3"), title: "C".into(), poster_url: None, remarks: None, added_at_ms: 30 },
            FavoriteRecord { media_key: mk(" "), title: "Bad".into(), poster_url: None, remarks: None, added_at_ms: 40 },
        ];
        assert!(store.upsert_favorites_batch(&bad_favs).is_err());
        assert_eq!(store.list_favorites(10).unwrap().len(), 2);

        let hist = vec![WatchHistoryRecord {
            media_key: mk("1"), title: "A".into(), poster_url: None, line_key: "l".into(),
            episode_key: "e".into(), episode_name: "1".into(), position_ms: 5, duration_ms: Some(10), updated_at_ms: 50,
        }];
        store.upsert_watch_history_batch(&hist).expect("batch hist");
        assert_eq!(store.list_watch_history(10).unwrap().len(), 1);

        store.record_search_keywords_batch(&["first".into(), " ".into(), "second".into()]).expect("batch kw");
        assert_eq!(store.list_search_history(10).unwrap(), vec!["first".to_string(), "second".to_string()]);
        drop(store);
        let _ = std::fs::remove_dir_all(&dir);
    }
}
