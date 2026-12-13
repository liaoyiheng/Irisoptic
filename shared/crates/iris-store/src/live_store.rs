use iris_model::{LiveHistoryRecord, LiveRoomKey};
use rusqlite::params;

use crate::{IrisStore, StoreResult, decode_column, storage_error};

impl IrisStore {
    pub fn commit_live_history(&self, record: &LiveHistoryRecord) -> StoreResult<bool> {
        self.write(|tx| tx.execute("INSERT INTO live_history(platform, room_id, anchor_name, title, cover_url, watched_at_ms)
            VALUES (?1, ?2, ?3, ?4, ?5, ?6) ON CONFLICT(platform, room_id) DO UPDATE SET anchor_name = excluded.anchor_name,
                title = excluded.title, cover_url = excluded.cover_url, watched_at_ms = excluded.watched_at_ms
            WHERE excluded.watched_at_ms > live_history.watched_at_ms", params![record.key.platform.as_str(), record.key.room_id,
                record.anchor_name, record.title, record.cover_url, record.watched_at_ms]).map(|count| count != 0))
    }

    pub fn list_live_history(&self, limit: u32) -> StoreResult<Vec<LiveHistoryRecord>> {
        let connection = self.connection.lock();
        let mut statement = connection
            .prepare_cached(
                "SELECT platform, room_id, anchor_name, title, cover_url, watched_at_ms
            FROM live_history ORDER BY watched_at_ms DESC, platform, room_id LIMIT ?1",
            )
            .map_err(storage_error)?;
        statement
            .query_map([limit], |row| {
                Ok(LiveHistoryRecord {
                    key: LiveRoomKey {
                        platform: decode_column(row, 0)?,
                        room_id: row.get(1)?,
                    },
                    anchor_name: row.get(2)?,
                    title: row.get(3)?,
                    cover_url: row.get(4)?,
                    watched_at_ms: row.get(5)?,
                })
            })
            .map_err(storage_error)?
            .collect::<rusqlite::Result<_>>()
            .map_err(storage_error)
    }

    pub fn remove_live_history(&self, key: &LiveRoomKey) -> StoreResult<bool> {
        self.write(|tx| {
            tx.execute(
                "DELETE FROM live_history WHERE (platform, room_id) = (?1, ?2)",
                params![key.platform.as_str(), key.room_id],
            )
            .map(|count| count != 0)
        })
    }

    pub fn clear_live_history(&self) -> StoreResult<usize> {
        self.write(|tx| tx.execute("DELETE FROM live_history", []))
    }
}
