use iris_model::{
    CatalogFavoriteRecord, IrisError, LocalBackupPayload, LocalBackupRestoreReport, MediaKey,
    SearchHistoryRecord, SourceFavoriteRecord, WatchHistoryRecord,
};
use rusqlite::{Connection, OptionalExtension, Row, params};
use serde::Deserialize;
use url::{Host, Url};

use crate::favorites::{
    catalog_favorite_from_row, decode_legacy_catalog_key, source_favorite_from_row,
    write_catalog_favorite, write_source_favorite,
};
use crate::history::{HISTORY_COLUMNS, history_from_row, write_watch_history};
use crate::settings::{search_history_from_row, write_search_history};
use crate::{IrisStore, StoreResult, storage_error};

mod urls;
use urls::{scrub_stream_url, sensitive_history_key};

#[cfg(test)]
mod audit_tests;

const BACKUP_VERSION: u32 = 2;
const BACKUP_SETTINGS: &[(&str, &str)] = &[
    ("glassTransparency", "glassTransparency"),
    ("catalogPreferences", "catalogPreferences"),
    ("liveDanmakuBlocklist", "liveDanmakuBlocklist"),
    ("bangumiConfig", "bangumi.config"),
    ("followedAnchors", "library.followed_anchors"),
    ("favoriteChannels", "library.favorite_channels"),
    ("tmdbConfig", "tmdb.config"),
    ("darkTheme", "dark_theme"),
    ("reducedMotion", "reduced_motion"),
    ("tvSoundFxEnabled", "tv_sound_fx_enabled"),
    ("vodAutoNextEnabled", "vod_auto_next_enabled"),
    ("defaultPlayerEngine", "default_player_engine"),
    ("alwaysShowPlaybackInfo", "always_show_playback_info"),
    ("renderTierOverride", "appearance.renderTierOverride"),
];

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
        let (mut payload, settings) = {
            let mut connection = self.connection.lock();
            let tx = connection.transaction().map_err(storage_error)?;
            let payload = read_backup(&tx, now_ms).map_err(storage_error)?;
            let settings = read_settings(&tx).map_err(storage_error)?;
            tx.commit().map_err(storage_error)?;
            (payload, settings)
        };
        sanitize(&mut payload);
        let mut payload = serde_json::to_value(payload).map_err(|_| backup_json_error())?;
        history_columns(&mut payload, true);
        payload["settings"] = serde_json::Value::Object(settings);
        serde_json::to_string(&payload).map_err(|_| backup_json_error())
    }

    pub fn restore_local_backup_json(
        &self,
        json: &str,
        overwrite_existing: bool,
    ) -> StoreResult<LocalBackupRestoreReport> {
        let mut data: serde_json::Value = serde_json::from_str(json)
            .map_err(|_| IrisError::invalid_input("Invalid local backup"))?;
        history_columns(&mut data, false);
        let payload: ImportBackup = serde_json::from_value(data)
            .map_err(|_| IrisError::invalid_input("Invalid local backup"))?;
        let settings = payload.settings;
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
        self.restore_backup_records(
            LocalBackupPayload {
                schema_version: payload.schema_version,
                exported_at_ms: payload.exported_at_ms,
                catalog_favorites: payload.catalog_favorites,
                source_favorites: payload.source_favorites,
                watch_history: payload.watch_history,
                search_history,
            },
            overwrite_existing,
            settings,
        )
    }

    pub fn restore_local_backup(
        &self,
        payload: LocalBackupPayload,
        overwrite_existing: bool,
    ) -> StoreResult<LocalBackupRestoreReport> {
        self.restore_backup_records(payload, overwrite_existing, Default::default())
    }

    fn restore_backup_records(
        &self,
        mut payload: LocalBackupPayload,
        overwrite_existing: bool,
        mut settings: serde_json::Map<String, serde_json::Value>,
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
                    DELETE FROM catalog_favorites; DELETE FROM search_history;
                    DELETE FROM app_settings WHERE key IN ('library.followed_anchors', 'library.favorite_channels');")?;
            }
            for &(wire_key, setting_key) in BACKUP_SETTINGS {
                let Some(mut value) = settings.remove(wire_key) else { continue };
                sanitize_setting(wire_key, &mut value);
                if value.is_null() { continue; }
                let raw = match &value {
                    serde_json::Value::String(text) => text.clone(),
                    _ => value.to_string(),
                };
                tx.execute(
                    "INSERT INTO app_settings(key,value) VALUES(?1,?2) ON CONFLICT(key) DO UPDATE SET value=excluded.value WHERE ?3",
                    params![setting_key, raw, overwrite_existing],
                )?;
            }
            restore_records(tx, &payload)
        })
    }
}

fn backup_json_error() -> IrisError {
    IrisError::new(iris_model::ErrorCode::Internal, "Could not serialize local backup")
}

fn read_settings(connection: &Connection) -> rusqlite::Result<serde_json::Map<String, serde_json::Value>> {
    let mut statement = connection.prepare("SELECT value FROM app_settings WHERE key = ?1")?;
    let mut settings = serde_json::Map::new();
    for &(wire_key, setting_key) in BACKUP_SETTINGS {
        if let Some(raw) = statement.query_row([setting_key], |row| row.get::<_, String>(0)).optional()? {
            let mut value = serde_json::from_str(&raw).unwrap_or(serde_json::Value::String(raw));
            sanitize_setting(wire_key, &mut value);
            settings.insert(wire_key.into(), value);
        }
    }
    Ok(settings)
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

// Local backups use SQLite column names independently of the playback RPC.
fn history_columns(data: &mut serde_json::Value, exporting: bool) {
    for key in ["watch_history", "history"] {
        let Some(rows) = data.get_mut(key).and_then(|v| v.as_array_mut()) else { continue };
        for row in rows.iter_mut().filter_map(|v| v.as_object_mut()) {
            for (column, wire) in [
                ("media_key", "mediaKey"),
                ("poster_url", "posterUrl"),
                ("site_name", "siteName"),
                ("pack_name", "packName"),
                ("line_key", "lineKey"),
                ("line_name", "lineName"),
                ("episode_key", "episodeKey"),
                ("episode_name", "episodeName"),
                ("position_ms", "positionMs"),
                ("duration_ms", "durationMs"),
                ("history_scope", "historyScope"),
                ("thumb_ref", "thumbRef"),
                ("thumb_position_ms", "thumbPositionMs"),
                ("checkpoint_id", "checkpointId"),
                ("updated_at_ms", "updatedAtMs"),
                ("file_id", "fileId"),
                ("file_name", "fileName"),
                ("season_number", "seasonNumber"),
                ("episode_number", "episodeNumber"),
                ("catalog_key", "catalogKey"),
            ] {
                let (from, to) = if exporting { (wire, column) } else { (column, wire) };
                if let Some(value) = row.remove(from) {
                    row.insert(to.into(), value);
                }
            }
        }
    }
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
    #[serde(default)]
    settings: serde_json::Map<String, serde_json::Value>,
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
            && !sensitive_history_key(&row.line_key)
            && !sensitive_history_key(&row.episode_key)
    });
    for row in &mut payload.watch_history {
        redact_label(&mut row.title);
        redact_label(&mut row.line_name);
        redact_label(&mut row.episode_name);
        if row.file_id.as_deref().is_some_and(sensitive_text) {
            row.file_id = None;
        }
        for label in [&mut row.site_name, &mut row.pack_name, &mut row.file_name]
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

fn sanitize_setting(key: &str, value: &mut serde_json::Value) {
    if matches!(key, "bangumiConfig" | "tmdbConfig") {
        sanitize_provider_config(value, key == "tmdbConfig");
    } else if matches!(key, "followedAnchors" | "favoriteChannels") {
        if let Some(items) = value.as_array_mut() {
            let (allowed, required) = if key == "followedAnchors" {
                (&["platform", "roomId", "anchorName", "title", "avatar"][..], &["platform", "roomId", "anchorName"][..])
            } else {
                (&["channelId", "name", "group", "logo", "url"][..], &["channelId", "name"][..])
            };
            items.retain_mut(|item| {
                let Some(record) = item.as_object_mut() else { return false };
                if !required.iter().all(|field| record.get(*field).and_then(serde_json::Value::as_str).is_some_and(|text| !text.trim().is_empty() && !sensitive_text(text))) {
                    return false;
                }
                record.retain(|field, value| allowed.contains(&field.as_str()) && (value.is_null() || value.is_string()));
                for field in ["avatar", "logo", "url"] {
                    if let Some(value) = record.get_mut(field) {
                        let scrub = if field == "url" { scrub_stream_url } else { public_poster_url };
                        *value = value.as_str().and_then(scrub).map_or(serde_json::Value::Null, serde_json::Value::String);
                    }
                }
                for field in ["title", "group"] {
                    if let Some(text) = record.get_mut(field).and_then(|value| value.as_str().map(str::to_owned)) {
                        if sensitive_text(&text) { record.insert(field.into(), serde_json::Value::String("[REDACTED]".into())); }
                    }
                }
                true
            });
        } else {
            *value = serde_json::Value::Null;
        }
    } else if key == "liveDanmakuBlocklist" {
        if let Some(items) = value.as_array_mut() {
            items.retain(|item| item.as_str().is_some_and(|text| !sensitive_text(text)));
        } else {
            *value = serde_json::Value::Null;
        }
    } else if key == "catalogPreferences" {
        if let Some(preferences) = value.as_object_mut() {
            preferences.retain(|field, value| match field.as_str() {
                "language" | "region" | "certification" => value.as_str().is_some_and(|text| !sensitive_text(text)),
                "includeAdult" => value.is_boolean(),
                _ => false,
            });
            if preferences.len() != 4 { *value = serde_json::Value::Null; }
        } else {
            *value = serde_json::Value::Null;
        }
    } else if key == "glassTransparency" {
        let number = value.as_f64().or_else(|| value.as_str().and_then(|raw| raw.parse::<f64>().ok()));
        *value = number.filter(|number| number.is_finite()).map_or(serde_json::Value::Null, |number| serde_json::json!(number.clamp(0.0, 1.0)));
    } else if matches!(key, "defaultPlayerEngine" | "renderTierOverride") {
        if !value.as_str().is_some_and(|text| !sensitive_text(text)) {
            *value = serde_json::Value::Null;
        }
    } else if !value.is_boolean() {
        *value = serde_json::Value::Null;
    }
}

fn sanitize_provider_config(value: &mut serde_json::Value, tmdb: bool) {
    let Some(config) = value.as_object_mut() else {
        *value = serde_json::Value::Null;
        return;
    };
    config.retain(|field, value| match field.as_str() {
        "apiBase" | "imageBase" => {
            let Some(url) = value.as_str().and_then(public_poster_url) else {
                return false;
            };
            *value = serde_json::Value::String(url);
            true
        }
        "language" | "region" if tmdb => value.as_str().is_some_and(|text| !sensitive_text(text)),
        _ => false,
    });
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
    value.contains("://") || contains_credentials(value)
}

fn contains_credentials(value: &str) -> bool {
    let lower = value.to_ascii_lowercase();
    [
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

    #[test]
    fn backup_json_round_trips_approved_settings_and_library_collections_only() {
        let store = IrisStore::open_in_memory().unwrap();
        store.set_setting("glassTransparency", "0.75").unwrap();
        store.set_setting("catalogPreferences", r#"{"language":"en","region":"US","certification":"PG","includeAdult":true,"token":"secret"}"#).unwrap();
        store.set_setting("liveDanmakuBlocklist", r#"["spoiler","token=secret"]"#).unwrap();
        store.set_setting("bangumi.config", r#"{"apiBase":"https://bgm.example.invalid?token=secret","imageBase":"https://img.example.invalid/"}"#).unwrap();
        store.set_setting("library.followed_anchors", r#"[{"platform":"bilibili","roomId":"123","anchorName":"Anchor","avatar":"https://img.example.invalid/a.png?token=secret"}]"#).unwrap();
        store.set_setting("library.favorite_channels", r#"[{"channelId":"cctv1","name":"CCTV","url":"https://tv.example.invalid/live?token=secret"}]"#).unwrap();
        store.set_setting("playbackSpeed", "1.5").unwrap();
        let exported = store.export_local_backup_json(10).unwrap();
        let value: serde_json::Value = serde_json::from_str(&exported).unwrap();
        assert_eq!(value["settings"]["glassTransparency"], 0.75);
        assert!(value["settings"]["catalogPreferences"].get("token").is_none());
        assert_eq!(value["settings"]["liveDanmakuBlocklist"], serde_json::json!(["spoiler"]));
        assert_eq!(value["settings"]["favoriteChannels"][0]["url"], "https://tv.example.invalid/live");
        assert!(!exported.contains("secret"));
        assert!(!value["settings"].to_string().contains("playbackSpeed"));
        let copy = IrisStore::open_in_memory().unwrap();
        copy.restore_local_backup_json(&exported, true).unwrap();
        assert_eq!(copy.get_setting("glassTransparency").unwrap().as_deref(), Some("0.75"));
        assert!(copy.get_setting("playbackSpeed").unwrap().is_none());
        assert!(copy.get_setting("library.followed_anchors").unwrap().unwrap().contains("123"));
    }
}
