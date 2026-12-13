use iris_model::{
    CatalogFavoriteRecord, IrisError, LocalBackupPayload, LocalBackupRestoreReport, MediaKey,
    SearchHistoryRecord, SourceFavoriteRecord, WatchHistoryRecord,
};
use rusqlite::{Connection, Row};
use serde::Deserialize;
use url::{Host, Url};

use crate::favorites::{
    catalog_favorite_from_row, decode_legacy_catalog_key, source_favorite_from_row,
    write_catalog_favorite, write_source_favorite,
};
use crate::history::{HISTORY_COLUMNS, history_from_row, write_watch_history};
use crate::settings::{search_history_from_row, write_search_history};
use crate::{IrisStore, StoreResult, storage_error};

const BACKUP_VERSION: u32 = 2;

impl IrisStore {
    pub fn export_local_backup(&self, now_ms: i64) -> StoreResult<LocalBackupPayload> {
        let mut connection = self.connection.lock();
        let tx = connection.transaction().map_err(storage_error)?;
        let mut payload = read_backup(&tx, now_ms).map_err(storage_error)?;
        tx.commit().map_err(storage_error)?;
        sanitize(&mut payload);
        Ok(payload)
    }

    pub fn export_local_backup_json(&self, now_ms: i64) -> StoreResult<String> {
        serde_json::to_string(&self.export_local_backup(now_ms)?).map_err(|_| {
            IrisError::new(
                iris_model::ErrorCode::Internal,
                "Could not serialize local backup",
            )
        })
    }

    pub fn restore_local_backup_json(
        &self,
        json: &str,
        overwrite_existing: bool,
    ) -> StoreResult<LocalBackupRestoreReport> {
        let payload: ImportBackup = serde_json::from_str(json)
            .map_err(|_| IrisError::invalid_input("Invalid local backup"))?;
        let search_history = payload
            .search_history
            .into_iter()
            .map(|record| match record {
                ImportedSearchRecord::Current(record) => record,
                ImportedSearchRecord::Legacy(keyword) => SearchHistoryRecord {
                    keyword,
                    updated_at_ms: payload.exported_at_ms,
                },
            })
            .collect();
        self.restore_local_backup(
            LocalBackupPayload {
                schema_version: payload.schema_version,
                exported_at_ms: payload.exported_at_ms,
                catalog_favorites: payload.catalog_favorites,
                source_favorites: payload.source_favorites,
                watch_history: payload.watch_history,
                search_history,
            },
            overwrite_existing,
        )
    }

    pub fn restore_local_backup(
        &self,
        mut payload: LocalBackupPayload,
        overwrite_existing: bool,
    ) -> StoreResult<LocalBackupRestoreReport> {
        if !matches!(payload.schema_version, 1 | BACKUP_VERSION) {
            return Err(IrisError::invalid_input("Unsupported local backup version"));
        }
        if payload.schema_version == 1 {
            upgrade_legacy(&mut payload);
        }
        for favorite in &payload.catalog_favorites {
            favorite.key.validate_favorite()?;
        }
        sanitize(&mut payload);
        retain_newest(&mut payload.catalog_favorites, |row| {
            (&row.key, row.added_at_ms)
        });
        retain_newest(&mut payload.source_favorites, |row| {
            (&row.media_key, row.added_at_ms)
        });
        retain_newest(&mut payload.watch_history, |row| {
            (&row.media_key, row.updated_at_ms)
        });
        retain_newest(&mut payload.search_history, |row| {
            (&row.keyword, row.updated_at_ms)
        });
        self.write(|tx| {
            if overwrite_existing {
                tx.execute_batch("DELETE FROM vod_history_writer; DELETE FROM watch_history; DELETE FROM favorites;
                    DELETE FROM catalog_favorites; DELETE FROM search_history;")?;
            }
            restore_records(tx, &payload)
        })
    }
}

fn retain_newest<T, K: Ord>(items: &mut Vec<T>, key_and_time: impl Fn(&T) -> (&K, i64)) {
    items.sort_by(|left, right| {
        let (left_key, left_time) = key_and_time(left);
        let (right_key, right_time) = key_and_time(right);
        left_key
            .cmp(right_key)
            .then_with(|| right_time.cmp(&left_time))
    });
    items.dedup_by(|left, right| key_and_time(left).0 == key_and_time(right).0);
}

#[derive(Deserialize)]
struct ImportBackup {
    schema_version: u32,
    exported_at_ms: i64,
    #[serde(default)]
    catalog_favorites: Vec<CatalogFavoriteRecord>,
    #[serde(default, alias = "favorites")]
    source_favorites: Vec<SourceFavoriteRecord>,
    #[serde(default, alias = "history")]
    watch_history: Vec<WatchHistoryRecord>,
    #[serde(default)]
    search_history: Vec<ImportedSearchRecord>,
}

#[derive(Deserialize)]
#[serde(untagged)]
enum ImportedSearchRecord {
    Current(SearchHistoryRecord),
    Legacy(String),
}

fn read_backup(connection: &Connection, now_ms: i64) -> rusqlite::Result<LocalBackupPayload> {
    Ok(LocalBackupPayload {
        schema_version: BACKUP_VERSION, exported_at_ms: now_ms,
        catalog_favorites: read_rows(connection, "SELECT provider, kind, provider_id, title, poster_url, added_at_ms
            FROM catalog_favorites ORDER BY provider, kind, provider_id", catalog_favorite_from_row)?,
        source_favorites: read_rows(connection, "SELECT config_id, site_key, item_id, title, poster_url, remarks, site_name, pack_name, added_at_ms
            FROM favorites ORDER BY config_id, site_key, item_id", source_favorite_from_row)?,
        watch_history: read_rows(connection, &format!("SELECT {HISTORY_COLUMNS} FROM watch_history ORDER BY config_id, site_key, item_id"), history_from_row)?,
        search_history: read_rows(connection, "SELECT keyword, updated_at_ms FROM search_history ORDER BY keyword", search_history_from_row)?,
    })
}

fn read_rows<T>(
    connection: &Connection,
    sql: &str,
    decode: fn(&Row<'_>) -> rusqlite::Result<T>,
) -> rusqlite::Result<Vec<T>> {
    connection.prepare(sql)?.query_map([], decode)?.collect()
}

fn upgrade_legacy(payload: &mut LocalBackupPayload) {
    payload.source_favorites.retain(|favorite| {
        let Some(key) = decode_legacy_catalog_key(&favorite.media_key) else {
            return true;
        };
        payload.catalog_favorites.push(CatalogFavoriteRecord {
            key,
            title: favorite.title.clone(),
            poster_url: favorite.poster_url.clone(),
            added_at_ms: favorite.added_at_ms,
        });
        false
    });
    for record in &mut payload.watch_history {
        if record.line_name.is_empty() {
            record.line_name.clone_from(&record.line_key);
        }
    }
}

fn restore_records(
    connection: &Connection,
    payload: &LocalBackupPayload,
) -> rusqlite::Result<LocalBackupRestoreReport> {
    let mut report = LocalBackupRestoreReport::default();
    for favorite in &payload.catalog_favorites {
        report.catalog_favorites_written += write_catalog_favorite(connection, favorite, true)?;
    }
    for favorite in &payload.source_favorites {
        report.source_favorites_written += write_source_favorite(connection, favorite, true)?;
    }
    for record in &payload.watch_history {
        if write_watch_history(connection, record, true)? != 0 {
            let key = &record.media_key;
            connection.execute("DELETE FROM vod_history_writer WHERE (config_id, site_key, item_id) = (?1, ?2, ?3)",
                rusqlite::params![key.config_id, key.site_key, key.item_id])?;
            report.watch_history_written += 1;
        }
    }
    for record in &payload.search_history {
        report.search_history_written += write_search_history(connection, record)?;
    }
    Ok(report)
}

fn sanitize(payload: &mut LocalBackupPayload) {
    for row in &mut payload.catalog_favorites {
        redact_label(&mut row.title);
        row.poster_url = row.poster_url.as_deref().and_then(public_poster_url);
    }
    payload
        .source_favorites
        .retain(|row| safe_media_key(&row.media_key));
    for row in &mut payload.source_favorites {
        redact_label(&mut row.title);
        row.poster_url = row.poster_url.as_deref().and_then(public_poster_url);
        for label in [&mut row.remarks, &mut row.site_name, &mut row.pack_name]
            .into_iter()
            .flatten()
        {
            redact_label(label);
        }
    }
    payload.watch_history.retain(|row| {
        safe_media_key(&row.media_key)
            && !sensitive_text(&row.line_key)
            && !sensitive_text(&row.episode_key)
    });
    for row in &mut payload.watch_history {
        redact_label(&mut row.title);
        redact_label(&mut row.line_name);
        redact_label(&mut row.episode_name);
        for label in [&mut row.site_name, &mut row.pack_name]
            .into_iter()
            .flatten()
        {
            redact_label(label);
        }
        row.poster_url = row.poster_url.as_deref().and_then(public_poster_url);
        row.thumb_ref = None;
        row.thumb_position_ms = None;
        row.checkpoint_id = None;
    }
    payload
        .search_history
        .retain(|row| !row.keyword.trim().is_empty() && !sensitive_text(&row.keyword));
}

fn redact_label(value: &mut String) {
    if sensitive_text(value) {
        *value = "[REDACTED]".into();
    }
}

fn safe_media_key(key: &MediaKey) -> bool {
    [&key.config_id, &key.site_key, &key.item_id]
        .iter()
        .all(|field| !sensitive_text(field))
}

fn sensitive_text(value: &str) -> bool {
    let lower = value.to_ascii_lowercase();
    lower.contains("://")
        || [
            "authorization:",
            "cookie:",
            "set-cookie:",
            "bearer ",
            "api_key=",
            "api-key=",
            "password=",
            "token=",
            "token:",
            "signature=",
            "secret=",
            "sessdata=",
            "auth_key=",
        ]
        .iter()
        .any(|marker| lower.contains(marker))
}

fn public_poster_url(value: &str) -> Option<String> {
    let mut url = Url::parse(value).ok()?;
    if !matches!(url.scheme(), "http" | "https")
        || !url.username().is_empty()
        || url.password().is_some()
    {
        return None;
    }
    let public_dns = matches!(url.host()?, Host::Domain(host) if host.trim_end_matches('.').contains('.')
        && ![".localhost", ".local", ".internal", ".lan"].iter().any(|suffix| host.trim_end_matches('.').ends_with(suffix)));
    if !public_dns || sensitive_text(url.path()) {
        return None;
    }
    url.set_query(None);
    url.set_fragment(None);
    Some(url.into())
}

#[cfg(test)]
mod tests {
    use super::*;
    use iris_model::CatalogProvider;

    #[test]
    fn legacy_backup_migrates_catalog_and_scrubs_private_data() {
        let store = IrisStore::open_in_memory().unwrap();
        store
            .set_setting("fixture_secret", "must-not-export")
            .unwrap();
        let json = r#"{
          "schema_version":1,"exported_at_ms":12,"favorites":[{
            "media_key":{"config_id":"builtin-tmdb","site_key":"tmdb","item_id":"movie:42"},
            "title":"Example","poster_url":"https://example.invalid/poster?api_key=fixture-secret","added_at_ms":5
          }],"search_history":["星空旅行","password=fixture-secret"],"watch_history":[{
            "media_key":{"config_id":"source-pack","site_key":"legacy","item_id":"42"},
            "title":"Example","line_key":"main","episode_key":"1","episode_name":"One",
            "position_ms":200,"updated_at_ms":3,"thumb_ref":"local-cache.jpeg","checkpoint_id":"local-checkpoint"
          }]
        }"#;
        let result = store.restore_local_backup_json(json, false).unwrap();
        assert_eq!(result.catalog_favorites_written, 1);
        assert_eq!(result.source_favorites_written, 0);
        assert_eq!(result.search_history_written, 1);
        assert_eq!(
            store
                .list_catalog_favorites(CatalogProvider::Tmdb, None, 10)
                .unwrap()[0]
                .poster_url
                .as_deref(),
            Some("https://example.invalid/poster")
        );
        assert_eq!(
            store.list_watch_history_keyset(None, 10).unwrap()[0].line_name,
            "main"
        );
        let exported = store.export_local_backup_json(15).unwrap();
        for marker in [
            "fixture-secret",
            "must-not-export",
            "local-cache.jpeg",
            "local-checkpoint",
        ] {
            assert!(!exported.contains(marker));
        }
        let copy = IrisStore::open_in_memory().unwrap();
        assert_eq!(
            copy.restore_local_backup_json(&exported, true)
                .unwrap()
                .watch_history_written,
            1
        );
    }
}
