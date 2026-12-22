use iris_model::{
    HistoryScope, IptvLastChannelRecord, IrisError, LiveHistoryRecord, MediaKey,
    PlaybackPersistencePort, VodAttemptTarget, VodCheckpoint, VodCommitStarted, WatchHistoryCursor,
    WatchHistoryRecord,
};
use rusqlite::{Connection, OptionalExtension, Row, params};
use uuid::Uuid;

use crate::{IrisStore, StoreResult, decode_column, decode_json, encode_json, storage_error};

pub(crate) const HISTORY_COLUMNS: &str = "config_id, site_key, item_id, title, poster_url, site_name, pack_name, line_key,
    line_name, episode_key, episode_name, position_ms, duration_ms, history_scope, thumb_ref, thumb_position_ms, checkpoint_id, updated_at_ms,
    file_id, file_name, season_number, episode_number, catalog_provider, catalog_kind, catalog_id";

impl IrisStore {
    pub fn begin_vod_attempt(&self, target: &VodAttemptTarget) -> StoreResult<String> {
        let key = &target.media_key;
        let load_token = Uuid::new_v4().to_string();
        self.write(|tx| tx.execute("INSERT INTO vod_history_writer(config_id, site_key, item_id, load_token, target_json)
            VALUES (?1, ?2, ?3, ?4, ?5) ON CONFLICT(config_id, site_key, item_id) DO UPDATE SET
                load_token = excluded.load_token, target_json = excluded.target_json, last_seq = -1, started = 0",
            params![key.config_id, key.site_key, key.item_id, load_token, encode_json(target)?]))?;
        Ok(load_token)
    }

    pub fn commit_vod_started(&self, event: &VodCommitStarted) -> StoreResult<bool> {
        self.commit_vod_event(&event.checkpoint, true)
    }

    pub fn save_vod_checkpoint(&self, event: &VodCheckpoint) -> StoreResult<bool> {
        self.commit_vod_event(event, false)
    }

    fn commit_vod_event(&self, event: &VodCheckpoint, first: bool) -> StoreResult<bool> {
        if event.checkpoint_id.is_empty() || event.seq > i64::MAX as u64 {
            return Err(IrisError::invalid_input("Invalid VOD checkpoint identity"));
        }
        let key = &event.media_key;
        self.write(|tx| {
            let target_json = tx
                .query_row(
                    "UPDATE vod_history_writer SET started = 1, last_seq = ?5
                WHERE (config_id, site_key, item_id) = (?1, ?2, ?3) AND load_token = ?4
                  AND last_seq < ?5 AND started = ?6 RETURNING target_json",
                    params![
                        key.config_id,
                        key.site_key,
                        key.item_id,
                        event.load_token,
                        event.seq,
                        !first
                    ],
                    |row| row.get::<_, String>(0),
                )
                .optional()?;
            let Some(target_json) = target_json else {
                return Ok(false);
            };
            let target: VodAttemptTarget = decode_json(0, &target_json)?;
            let record = history_record(tx, target, event)?;
            write_watch_history(tx, &record, false)?;
            Ok(true)
        })
    }

    pub fn cancel_vod_attempt(&self, key: &MediaKey, load_token: &str) -> StoreResult<bool> {
        self.write(|tx| tx.execute("DELETE FROM vod_history_writer WHERE (config_id, site_key, item_id) = (?1, ?2, ?3) AND load_token = ?4",
            params![key.config_id, key.site_key, key.item_id, load_token]).map(|count| count != 0))
    }

    pub fn bind_history_thumb_cas(
        &self,
        checkpoint: &VodCheckpoint,
        line_key: &str,
        episode_key: &str,
        thumb_ref: &str,
        thumb_position_ms: u64,
    ) -> StoreResult<bool> {
        if thumb_ref.is_empty()
            || matches!(thumb_ref, "." | "..")
            || !thumb_ref
                .bytes()
                .all(|byte| byte.is_ascii_alphanumeric() || b"._-".contains(&byte))
        {
            return Err(IrisError::invalid_input(
                "History thumbnail reference must be a local cache filename",
            ));
        }
        let key = &checkpoint.media_key;
        self.write(|tx| tx.execute("UPDATE watch_history SET thumb_ref = ?7, thumb_position_ms = ?8
            WHERE (config_id, site_key, item_id) = (?1, ?2, ?3)
              AND checkpoint_id = ?4 AND line_key = ?5 AND episode_key = ?6
              AND EXISTS (SELECT 1 FROM vod_history_writer WHERE (config_id, site_key, item_id) = (?1, ?2, ?3)
                AND load_token = ?9 AND started = 1 AND last_seq = ?10)",
            params![key.config_id, key.site_key, key.item_id, checkpoint.checkpoint_id, line_key, episode_key,
                thumb_ref, thumb_position_ms, checkpoint.load_token, checkpoint.seq]).map(|count| count != 0))
    }

    pub fn get_watch_history(&self, key: &MediaKey) -> StoreResult<Option<WatchHistoryRecord>> {
        let connection = self.connection.lock();
        let sql = format!(
            "SELECT {HISTORY_COLUMNS} FROM watch_history WHERE config_id = ?1 AND site_key = ?2 AND item_id = ?3"
        );
        let mut statement = connection.prepare_cached(&sql).map_err(storage_error)?;
        statement
            .query_row(
                params![key.config_id, key.site_key, key.item_id],
                history_from_row,
            )
            .optional()
            .map_err(storage_error)
    }

    pub fn list_watch_history_keyset(
        &self,
        cursor: Option<&WatchHistoryCursor>,
        limit: u32,
    ) -> StoreResult<Vec<WatchHistoryRecord>> {
        let connection = self.connection.lock();
        let sql = format!("SELECT {HISTORY_COLUMNS} FROM watch_history WHERE
            (?1 IS NULL OR updated_at_ms < ?1 OR (updated_at_ms = ?1 AND (config_id, site_key, item_id) > (?2, ?3, ?4)))
            ORDER BY updated_at_ms DESC, config_id, site_key, item_id LIMIT ?5");
        let mut statement = connection.prepare_cached(&sql).map_err(storage_error)?;
        statement
            .query_map(
                params![
                    cursor.map(|c| c.updated_at_ms),
                    cursor.map(|c| c.media_key.config_id.as_str()),
                    cursor.map(|c| c.media_key.site_key.as_str()),
                    cursor.map(|c| c.media_key.item_id.as_str()),
                    limit
                ],
                history_from_row,
            )
            .map_err(storage_error)?
            .collect::<rusqlite::Result<_>>()
            .map_err(storage_error)
    }

    pub fn list_continue_watching(
        &self,
        scope: HistoryScope,
        limit: u32,
    ) -> StoreResult<Vec<WatchHistoryRecord>> {
        let connection = self.connection.lock();
        let sql = format!(
            "SELECT {HISTORY_COLUMNS} FROM watch_history WHERE history_scope = ?1
            ORDER BY updated_at_ms DESC, config_id, site_key, item_id LIMIT ?2"
        );
        let mut statement = connection.prepare_cached(&sql).map_err(storage_error)?;
        statement
            .query_map(params![scope.as_str(), limit], history_from_row)
            .map_err(storage_error)?
            .collect::<rusqlite::Result<_>>()
            .map_err(storage_error)
    }

    pub fn remove_watch_history(&self, key: &MediaKey) -> StoreResult<bool> {
        self.write(|tx| {
            let key_params = params![key.config_id, key.site_key, key.item_id];
            tx.execute("DELETE FROM vod_history_writer WHERE (config_id, site_key, item_id) = (?1, ?2, ?3)", key_params)?;
            tx.execute("DELETE FROM watch_history WHERE (config_id, site_key, item_id) = (?1, ?2, ?3)", key_params).map(|count| count != 0)
        })
    }

    pub fn clear_watch_history(&self) -> StoreResult<usize> {
        self.write(|tx| {
            tx.execute("DELETE FROM vod_history_writer", [])?;
            tx.execute("DELETE FROM watch_history", [])
        })
    }
}

impl PlaybackPersistencePort for IrisStore {
    fn begin_vod_attempt(&self, target: &VodAttemptTarget) -> StoreResult<String> {
        Self::begin_vod_attempt(self, target)
    }
    fn commit_vod_started(&self, event: &VodCommitStarted) -> StoreResult<bool> {
        Self::commit_vod_started(self, event)
    }
    fn save_vod_checkpoint(&self, event: &VodCheckpoint) -> StoreResult<bool> {
        Self::save_vod_checkpoint(self, event)
    }
    fn cancel_vod_attempt(&self, key: &MediaKey, token: &str) -> StoreResult<bool> {
        Self::cancel_vod_attempt(self, key, token)
    }
    fn commit_iptv_last_channel(&self, record: &IptvLastChannelRecord) -> StoreResult<bool> {
        Self::commit_iptv_last_channel(self, record)
    }
    fn commit_live_history(&self, record: &LiveHistoryRecord) -> StoreResult<bool> {
        Self::commit_live_history(self, record)
    }
}

fn history_record(
    conn: &Connection,
    target: VodAttemptTarget,
    event: &VodCheckpoint,
) -> rusqlite::Result<WatchHistoryRecord> {
    let key = &target.media_key;
    let history_scope = match target.history_scope {
        Some(scope) => scope,
        None => conn.query_row(
            "SELECT history_scope FROM watch_history WHERE (config_id, site_key, item_id) = (?1, ?2, ?3)",
            params![key.config_id, key.site_key, key.item_id],
            |row| decode_column::<HistoryScope>(row, 0),
        ).optional()?.unwrap_or_default(),
    };
    let duration_ms = event.duration_ms;
    Ok(WatchHistoryRecord {
        media_key: target.media_key,
        file_id: target.file_id,
        file_name: target.file_name,
        season_number: target.season_number,
        episode_number: target.episode_number,
        catalog_key: target.catalog_key,
        title: target.title,
        poster_url: target.poster_url,
        site_name: target.site_name,
        pack_name: target.pack_name,
        line_key: target.line_key,
        line_name: target.line_name,
        episode_key: target.episode_key,
        episode_name: target.episode_name,
        position_ms: event.position_ms.min(duration_ms.unwrap_or(u64::MAX)),
        duration_ms,
        history_scope,
        thumb_ref: None,
        thumb_position_ms: None,
        checkpoint_id: Some(event.checkpoint_id.clone()),
        updated_at_ms: event.updated_at_ms,
    })
}

pub(crate) fn history_from_row(row: &Row<'_>) -> rusqlite::Result<WatchHistoryRecord> {
    Ok(WatchHistoryRecord {
        media_key: MediaKey {
            config_id: row.get(0)?,
            site_key: row.get(1)?,
            item_id: row.get(2)?,
        },
        title: row.get(3)?,
        poster_url: row.get(4)?,
        site_name: row.get(5)?,
        pack_name: row.get(6)?,
        line_key: row.get(7)?,
        line_name: row.get(8)?,
        episode_key: row.get(9)?,
        episode_name: row.get(10)?,
        position_ms: row.get(11)?,
        duration_ms: row.get(12)?,
        history_scope: decode_column(row, 13)?,
        thumb_ref: row.get(14)?,
        thumb_position_ms: row.get(15)?,
        checkpoint_id: row.get(16)?,
        updated_at_ms: row.get(17)?,
        file_id: row.get(18)?,
        file_name: row.get(19)?,
        season_number: row.get(20)?,
        episode_number: row.get(21)?,
        catalog_key: match (row.get::<_, Option<String>>(22)?, row.get::<_, Option<String>>(23)?, row.get(24)?) {
            (Some(_), Some(_), Some(id)) => Some(iris_model::CatalogKey {
                provider: decode_column(row, 22)?,
                kind: decode_column(row, 23)?,
                id,
            }),
            _ => None,
        },
    })
}

pub(crate) fn write_watch_history(
    conn: &Connection,
    row: &WatchHistoryRecord,
    newest_only: bool,
) -> rusqlite::Result<usize> {
    let sql = format!("INSERT INTO watch_history({HISTORY_COLUMNS}) VALUES
        (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?15, ?16, ?17, ?18, ?19, ?20, ?21, ?22, ?23, ?24, ?25)
        ON CONFLICT(config_id, site_key, item_id) DO UPDATE SET title = excluded.title, poster_url = excluded.poster_url,
        site_name = excluded.site_name, pack_name = excluded.pack_name, line_key = excluded.line_key, line_name = excluded.line_name,
        episode_key = excluded.episode_key, episode_name = excluded.episode_name, position_ms = excluded.position_ms,
        duration_ms = excluded.duration_ms, history_scope = excluded.history_scope,
        file_id = excluded.file_id,
        file_name = excluded.file_name,
        season_number = excluded.season_number,
        episode_number = excluded.episode_number,
        catalog_provider = excluded.catalog_provider,
        catalog_kind = excluded.catalog_kind,
        catalog_id = excluded.catalog_id,
        thumb_ref = CASE
            WHEN excluded.thumb_ref IS NOT NULL THEN excluded.thumb_ref
            WHEN watch_history.line_key = excluded.line_key AND watch_history.episode_key = excluded.episode_key
                AND watch_history.file_id IS excluded.file_id
                THEN watch_history.thumb_ref
            ELSE NULL
        END,
        thumb_position_ms = CASE
            WHEN excluded.thumb_ref IS NOT NULL THEN excluded.thumb_position_ms
            WHEN watch_history.line_key = excluded.line_key AND watch_history.episode_key = excluded.episode_key
                AND watch_history.file_id IS excluded.file_id
                THEN watch_history.thumb_position_ms
            ELSE NULL
        END,
        checkpoint_id = excluded.checkpoint_id, updated_at_ms = excluded.updated_at_ms
        WHERE NOT ?26 OR excluded.updated_at_ms > watch_history.updated_at_ms");
    let key = &row.media_key;
    conn.execute(
        &sql,
        params![
            key.config_id,
            key.site_key,
            key.item_id,
            row.title,
            row.poster_url,
            row.site_name,
            row.pack_name,
            row.line_key,
            row.line_name,
            row.episode_key,
            row.episode_name,
            row.position_ms,
            row.duration_ms,
            row.history_scope.as_str(),
            row.thumb_ref,
            row.thumb_position_ms,
            row.checkpoint_id,
            row.updated_at_ms,
            row.file_id,
            row.file_name,
            row.season_number,
            row.episode_number,
            row.catalog_key.as_ref().map(|key| key.provider.as_str()),
            row.catalog_key.as_ref().map(|key| key.kind.as_str()),
            row.catalog_key.as_ref().map(|key| &key.id),
            newest_only
        ],
    )
}

#[cfg(test)]
#[path = "history_tests.rs"]
mod tests;
