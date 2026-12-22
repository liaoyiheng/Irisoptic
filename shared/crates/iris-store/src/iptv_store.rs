use std::collections::HashSet;

use iris_model::{
    IptvChannelKey, IptvChannelMapping, IptvLastChannelRecord, IptvSourceConfig,
    IptvSourceSnapshot, IrisError,
};
use rusqlite::{Connection, OptionalExtension, Row, params};

use crate::{IrisStore, StoreResult, decode_json, encode_json, storage_error};

impl IrisStore {
    pub fn upsert_iptv_source(&self, source: &IptvSourceConfig) -> StoreResult<bool> {
        validate_source(source)?;
        self.write(|tx| write_source(tx, source))
    }

    pub fn import_iptv_source(
        &self,
        source: &IptvSourceConfig,
        snapshot: &IptvSourceSnapshot,
    ) -> StoreResult<bool> {
        validate_source(source)?;
        validate_snapshot(snapshot)?;
        if source.source_id != snapshot.source_id || !source.enabled {
            return Err(IrisError::invalid_input(
                "Initial IPTV snapshot does not match an enabled source",
            ));
        }
        self.write(|tx| {
            let exists = tx.query_row(
                "SELECT EXISTS(SELECT 1 FROM iptv_sources WHERE source_id = ?1)",
                [&source.source_id],
                |row| row.get::<_, bool>(0),
            )?;
            if exists {
                return Ok(false);
            }
            write_source(tx, source)?;
            write_snapshot(tx, snapshot, source.updated_at_ms)
        })
    }

    pub fn list_iptv_sources(&self) -> StoreResult<Vec<IptvSourceConfig>> {
        let connection = self.connection.lock();
        let mut statement = connection
            .prepare_cached(
                "SELECT source_id, name, playlist_url, epg_url, enabled, updated_at_ms, epg_offset_hours
            FROM iptv_sources ORDER BY name, source_id",
            )
            .map_err(storage_error)?;
        statement
            .query_map([], |row| {
                Ok(IptvSourceConfig {
                    source_id: row.get(0)?,
                    name: row.get(1)?,
                    playlist_url: row.get(2)?,
                    epg_url: row.get(3)?,
                    enabled: row.get(4)?,
                    updated_at_ms: row.get(5)?,
                    epg_offset_hours: row.get(6)?,
                })
            })
            .map_err(storage_error)?
            .collect::<rusqlite::Result<_>>()
            .map_err(storage_error)
    }

    /// Returns InvalidInput outside -12..=12 or for a missing source.
    pub fn set_iptv_epg_offset(&self, source_id: &str, offset_hours: i32) -> StoreResult<i32> {
        iris_model::validate_epg_offset(offset_hours)?;
        let count = self.write(|tx| {
            tx.execute(
                "UPDATE iptv_sources SET epg_offset_hours=?2 WHERE source_id=?1",
                params![source_id, offset_hours],
            )
        })?;
        if count == 0 {
            return Err(IrisError::invalid_input("Unknown IPTV source"));
        }
        Ok(offset_hours)
    }

    pub fn list_iptv_channel_mappings(
        &self,
        source_id: &str,
    ) -> StoreResult<Vec<IptvChannelMapping>> {
        let conn = self.connection.lock();
        let mut stmt=conn.prepare_cached(
            "SELECT channel_id, epg_channel_id FROM iptv_channel_mappings WHERE source_id=?1 ORDER BY channel_id"
        ).map_err(storage_error)?;
        stmt.query_map([source_id], |row| {
            Ok(IptvChannelMapping {
                source_id: source_id.into(),
                channel_id: row.get(0)?,
                epg_channel_id: row.get(1)?,
            })
        })
        .map_err(storage_error)?
        .collect::<rusqlite::Result<_>>()
        .map_err(storage_error)
    }

    pub fn set_iptv_channel_mapping(
        &self,
        source_id: &str,
        channel_id: &str,
        epg_channel_id: &str,
        now_ms: i64,
    ) -> StoreResult<()> {
        if [source_id, channel_id, epg_channel_id]
            .iter()
            .any(|s| s.trim().is_empty())
        {
            return Err(IrisError::invalid_input(
                "Source and channel IDs are required",
            ));
        }
        let count = self.write(|tx| {
            tx.execute(
            "INSERT INTO iptv_channel_mappings(source_id, channel_id, epg_channel_id, updated_at_ms)
             SELECT source_id, ?2, ?3, ?4 FROM iptv_sources WHERE source_id=?1
             ON CONFLICT(source_id, channel_id) DO UPDATE SET
             epg_channel_id=excluded.epg_channel_id, updated_at_ms=excluded.updated_at_ms",
            params![source_id,channel_id,epg_channel_id,now_ms])
        })?;
        if count == 0 {
            return Err(IrisError::invalid_input("Unknown IPTV source"));
        }
        Ok(())
    }

    pub fn delete_iptv_channel_mapping(
        &self,
        source_id: &str,
        channel_id: &str,
    ) -> StoreResult<bool> {
        self.write(|tx| {
            tx.execute(
                "DELETE FROM iptv_channel_mappings WHERE source_id=?1 AND channel_id=?2",
                params![source_id, channel_id],
            )
            .map(|n| n != 0)
        })
    }

    pub fn remove_iptv_source(&self, source_id: &str) -> StoreResult<bool> {
        self.write(|tx| {
            tx.execute("DELETE FROM iptv_sources WHERE source_id = ?1", [source_id])
                .map(|count| count != 0)
        })
    }

    pub fn replace_iptv_source_snapshot(
        &self,
        snapshot: &IptvSourceSnapshot,
        expected_config_updated_at_ms: i64,
    ) -> StoreResult<bool> {
        validate_snapshot(snapshot)?;
        self.write(|tx| write_snapshot(tx, snapshot, expected_config_updated_at_ms))
    }

    pub fn get_iptv_source_snapshot(
        &self,
        source_id: &str,
    ) -> StoreResult<Option<IptvSourceSnapshot>> {
        read_snapshot(&self.connection.lock(), source_id).map_err(storage_error)
    }

    pub fn load_iptv_snapshot(&self, source_id: &str) -> StoreResult<Option<IptvSourceSnapshot>> {
        self.get_iptv_source_snapshot(source_id)
    }

    pub fn commit_iptv_last_channel(&self, record: &IptvLastChannelRecord) -> StoreResult<bool> {
        self.write(|tx| {
            let Some(snapshot) = read_snapshot(tx, &record.key.source_id)? else { return Ok(false) };
            if snapshot.revision != record.snapshot_revision || !snapshot.channels.iter().any(|channel| {
                channel.key == record.key && channel.lines.iter().any(|line| line.line_id == record.line_id)
            }) {
                return Ok(false);
            }
            tx.execute("INSERT INTO iptv_last_channel(source_id, group_name, channel_id, line_id, snapshot_revision, confirmed_at_ms)
                SELECT source_id, ?2, ?3, ?4, ?5, ?6 FROM iptv_sources WHERE source_id = ?1 AND enabled = 1
                ON CONFLICT(source_id) DO UPDATE SET group_name = excluded.group_name,
                    channel_id = excluded.channel_id, line_id = excluded.line_id, snapshot_revision = excluded.snapshot_revision,
                    confirmed_at_ms = excluded.confirmed_at_ms WHERE excluded.confirmed_at_ms > iptv_last_channel.confirmed_at_ms",
                params![record.key.source_id, record.key.group_name, record.key.channel_id, record.line_id,
                    record.snapshot_revision, record.confirmed_at_ms]).map(|count| count != 0)
        })
    }

    pub fn get_iptv_last_channel(&self) -> StoreResult<Option<IptvLastChannelRecord>> {
        self.connection.lock().query_row("SELECT source_id, group_name, channel_id, line_id, snapshot_revision, confirmed_at_ms
            FROM iptv_last_channel ORDER BY confirmed_at_ms DESC, source_id LIMIT 1", [], last_channel_from_row)
            .optional().map_err(storage_error)
    }

    pub fn get_iptv_source_last_channel(
        &self,
        source_id: &str,
    ) -> StoreResult<Option<IptvLastChannelRecord>> {
        self.connection.lock().query_row("SELECT source_id, group_name, channel_id, line_id, snapshot_revision, confirmed_at_ms
            FROM iptv_last_channel WHERE source_id = ?1", [source_id], last_channel_from_row)
            .optional().map_err(storage_error)
    }
}

fn last_channel_from_row(row: &Row<'_>) -> rusqlite::Result<IptvLastChannelRecord> {
    Ok(IptvLastChannelRecord {
        key: IptvChannelKey {
            source_id: row.get(0)?,
            group_name: row.get(1)?,
            channel_id: row.get(2)?,
        },
        line_id: row.get(3)?,
        snapshot_revision: row.get(4)?,
        confirmed_at_ms: row.get(5)?,
    })
}

fn write_source(conn: &Connection, source: &IptvSourceConfig) -> rusqlite::Result<bool> {
    conn.execute("INSERT INTO iptv_sources(source_id, name, playlist_url, epg_url, enabled, updated_at_ms, epg_offset_hours)
        VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7) ON CONFLICT(source_id) DO UPDATE SET name = excluded.name,
            playlist_url = excluded.playlist_url, epg_url = excluded.epg_url, enabled = excluded.enabled,
            epg_offset_hours = excluded.epg_offset_hours, updated_at_ms = excluded.updated_at_ms WHERE excluded.updated_at_ms > iptv_sources.updated_at_ms",
        params![source.source_id, source.name, source.playlist_url, source.epg_url, source.enabled, source.updated_at_ms, source.epg_offset_hours])
        .map(|count| count != 0)
}

fn write_snapshot(
    conn: &Connection,
    snapshot: &IptvSourceSnapshot,
    expected_config_updated_at_ms: i64,
) -> rusqlite::Result<bool> {
    conn.execute("INSERT INTO iptv_source_snapshots(source_id, revision, snapshot_json)
        SELECT source_id, ?2, ?3 FROM iptv_sources WHERE source_id = ?1 AND updated_at_ms = ?4 AND enabled = 1
        ON CONFLICT(source_id) DO UPDATE SET revision = excluded.revision, snapshot_json =
            CASE WHEN excluded.revision = iptv_source_snapshots.revision THEN
                json_set(iptv_source_snapshots.snapshot_json, '$.fetchedAtMs', json_extract(excluded.snapshot_json, '$.fetchedAtMs'))
            ELSE excluded.snapshot_json END
        WHERE excluded.revision > iptv_source_snapshots.revision
            OR (excluded.revision = iptv_source_snapshots.revision AND
                json_extract(excluded.snapshot_json, '$.fetchedAtMs') > json_extract(iptv_source_snapshots.snapshot_json, '$.fetchedAtMs'))",
        params![snapshot.source_id, snapshot.revision, encode_json(snapshot)?, expected_config_updated_at_ms])
        .map(|count| count != 0)
}

fn validate_source(source: &IptvSourceConfig) -> StoreResult<()> {
    iris_model::validate_epg_offset(source.epg_offset_hours)?;
    if source.source_id.trim().is_empty() || source.playlist_url.trim().is_empty() {
        return Err(IrisError::invalid_input(
            "IPTV source ID and playlist are required",
        ));
    }
    Ok(())
}

fn validate_snapshot(snapshot: &IptvSourceSnapshot) -> StoreResult<()> {
    let mut channel_keys = HashSet::new();
    if snapshot.channels.is_empty()
        || snapshot.channels.iter().any(|channel| {
            channel.key.source_id != snapshot.source_id
                || !channel_keys.insert(&channel.key)
                || channel.lines.is_empty()
        })
    {
        return Err(IrisError::invalid_input(
            "IPTV snapshot requires distinct playable channels from its source",
        ));
    }
    Ok(())
}

fn read_snapshot(
    conn: &Connection,
    source_id: &str,
) -> rusqlite::Result<Option<IptvSourceSnapshot>> {
    conn.query_row(
        "SELECT snapshot_json FROM iptv_source_snapshots WHERE source_id = ?1",
        [source_id],
        |row| decode_json(0, &row.get::<_, String>(0)?),
    )
    .optional()
}

#[cfg(test)]
mod tests {
    use super::*;
    use iris_model::{IptvChannel, IptvChannelLine};

    fn check_guide_settings(store: &IrisStore) {
        assert_eq!(store.list_iptv_sources().unwrap()[0].epg_offset_hours, -3);
        for hour in [-12, 12, 2] {
            assert_eq!(store.set_iptv_epg_offset("a", hour).unwrap(), hour);
        }
        for hour in [-13, 13] {
            assert_eq!(
                store.set_iptv_epg_offset("a", hour).unwrap_err().code,
                iris_model::ErrorCode::InvalidInput
            );
        }
        assert_eq!(store.list_iptv_sources().unwrap()[0].epg_offset_hours, 2);
        store.set_iptv_channel_mapping("a", "1", "old", 1).unwrap();
        assert!(store.delete_iptv_channel_mapping("a", "1").unwrap());
        assert!(!store.delete_iptv_channel_mapping("a", "1").unwrap());
        store.set_iptv_channel_mapping("a", "1", "new", 2).unwrap();
        store
            .set_iptv_channel_mapping("a", "1", "guide", 3)
            .unwrap();
    }

    fn fixture() -> (IptvSourceConfig, IptvChannelKey, IptvSourceSnapshot) {
        let source = IptvSourceConfig {
            source_id: "a".into(),
            name: "Fixture".into(),
            playlist_url: "https://example.invalid/list".into(),
            epg_url: None,
            epg_offset_hours: -3,
            enabled: true,
            updated_at_ms: 10,
        };
        let key = IptvChannelKey {
            source_id: "a".into(),
            group_name: "TV".into(),
            channel_id: "1".into(),
        };
        let channel = IptvChannel {
            key: key.clone(),
            name: "Fixture".into(),
            logo_url: None,
            epg_channel_id: None,
            number: Some(7),
            lines: vec![IptvChannelLine {
                line_id: "main".into(),
                url: "https://example.invalid/live".into(),
                headers: Default::default(),
            }],
        };
        let snapshot = IptvSourceSnapshot {
            source_id: "a".into(),
            revision: 2,
            fetched_at_ms: 11,
            etag: None,
            channels: vec![channel],
            epg_urls: vec![],
        };
        (source, key, snapshot)
    }

    #[test]
    fn iptv_snapshot_and_last_channel_are_source_scoped_and_reject_stale_refreshes() {
        let store = IrisStore::open_in_memory().unwrap();
        let (mut source, key, mut snapshot) = fixture();
        assert!(store.import_iptv_source(&source, &snapshot).unwrap());
        assert!(!store.import_iptv_source(&source, &snapshot).unwrap());
        check_guide_settings(&store);
        let mut not_modified = snapshot.clone();
        not_modified.fetched_at_ms = 20;
        not_modified.channels[0].name = "Same revision must keep the catalog".into();
        assert!(
            store
                .replace_iptv_source_snapshot(&not_modified, 10)
                .unwrap()
        );
        assert!(!store.replace_iptv_source_snapshot(&snapshot, 10).unwrap());
        assert_eq!(
            store.list_iptv_channel_mappings("a").unwrap()[0].epg_channel_id,
            "guide"
        );
        let persisted = store.get_iptv_source_snapshot("a").unwrap().unwrap();
        assert_eq!(persisted.fetched_at_ms, 20);
        assert_eq!(persisted.channels[0].name, "Fixture");
        assert_eq!(persisted.channels[0].number, Some(7));
        snapshot.revision = 1;
        assert!(!store.replace_iptv_source_snapshot(&snapshot, 10).unwrap());
        source.updated_at_ms = 12;
        store.upsert_iptv_source(&source).unwrap();
        snapshot.revision = 3;
        assert!(!store.replace_iptv_source_snapshot(&snapshot, 10).unwrap());
        assert_eq!(
            store
                .get_iptv_source_snapshot("a")
                .unwrap()
                .unwrap()
                .revision,
            2
        );
        let mut last = IptvLastChannelRecord {
            key,
            line_id: "main".into(),
            snapshot_revision: 2,
            confirmed_at_ms: 15,
        };
        assert!(store.commit_iptv_last_channel(&last).unwrap());
        last.snapshot_revision = 1;
        last.confirmed_at_ms += 1;
        assert!(!store.commit_iptv_last_channel(&last).unwrap());
        assert_eq!(
            store
                .get_iptv_last_channel()
                .unwrap()
                .unwrap()
                .snapshot_revision,
            2
        );
        store.remove_iptv_source("a").unwrap();
        assert!(store.list_iptv_channel_mappings("a").unwrap().is_empty());
        assert!(store.get_iptv_source_snapshot("a").unwrap().is_none());
        assert!(store.get_iptv_last_channel().unwrap().is_none());
    }
}
