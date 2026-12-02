//! Credential-free favorites and watch-history synchronization across LAN devices.

use std::collections::HashMap;

use iris_account::redact_sensitive_text;
use iris_model::{FavoriteRecord, IrisError, MediaKey, WatchHistoryRecord};
use iris_store::IrisStore;
use serde::{Deserialize, Serialize};

/// Current wire schema version for [`SyncSnapshot`].
pub const SYNC_SCHEMA_VERSION: u32 = 1;

/// Direction strategy when synchronizing records between two devices.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum SyncMode {
    #[default]
    Bidirectional,
    Upload,
    Download,
}

/// Portable snapshot of user favorites and watch history.
///
/// Intentionally contains no account credentials, cookies, tokens, or temporary stream URLs.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SyncSnapshot {
    pub schema_version: u32,
    pub exported_at_ms: i64,
    pub favorites: Vec<FavoriteRecord>,
    pub history: Vec<WatchHistoryRecord>,
}

/// Summary returned by [`merge_sync_snapshot`].
#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
pub struct SyncMergeReport {
    pub mode: SyncMode,
    pub favorites_added: usize,
    pub favorites_updated: usize,
    pub favorites_skipped: usize,
    pub history_added: usize,
    pub history_updated: usize,
    pub history_skipped: usize,
}

/// Exports all local favorites and watch history into a credential-free [`SyncSnapshot`].
///
/// Every text field is defensively passed through [`iris_account::redact_sensitive_text`],
/// and the serialized JSON is verified to contain no unredacted sensitive patterns.
pub fn export_sync_snapshot(store: &IrisStore, now_ms: i64) -> Result<SyncSnapshot, IrisError> {
    let favorites = store
        .list_favorites(u32::MAX)?
        .into_iter()
        .map(sanitize_favorite)
        .collect();
    let history = store
        .list_watch_history(u32::MAX)?
        .into_iter()
        .map(sanitize_history)
        .collect();

    let snapshot = SyncSnapshot {
        schema_version: SYNC_SCHEMA_VERSION,
        exported_at_ms: now_ms,
        favorites,
        history,
    };

    verify_snapshot_no_secrets(&snapshot)?;
    Ok(snapshot)
}

/// Merges an incoming [`SyncSnapshot`] into `store` according to `mode`.
///
/// - [`SyncMode::Upload`]: no-op on local store (caller is only uploading its own snapshot).
/// - [`SyncMode::Download`]: replaces local favorites and watch history with `incoming`.
/// - [`SyncMode::Bidirectional`]: keeps the newest record per [`MediaKey`] based on
///   `added_at_ms` (favorites) and `updated_at_ms` (watch history).
pub fn merge_sync_snapshot(
    store: &IrisStore,
    incoming: &SyncSnapshot,
    mode: SyncMode,
) -> Result<SyncMergeReport, IrisError> {
    if incoming.schema_version == 0 || incoming.schema_version > SYNC_SCHEMA_VERSION {
        return Err(IrisError::InvalidInput(format!(
            "unsupported sync schema_version: {}",
            incoming.schema_version
        )));
    }

    let mut report = SyncMergeReport {
        mode,
        ..SyncMergeReport::default()
    };

    if mode == SyncMode::Upload {
        return Ok(report);
    }

    let sanitized_favorites = deduplicate_favorites(&incoming.favorites);
    let sanitized_history = deduplicate_history(&incoming.history);

    if mode == SyncMode::Download {
        store.clear_favorites()?;
        store.clear_watch_history()?;

        store.upsert_favorites_batch(&sanitized_favorites)?;
        report.favorites_added += sanitized_favorites.len();

        store.upsert_watch_history_batch(&sanitized_history)?;
        report.history_added += sanitized_history.len();
        return Ok(report);
    }

    let existing_favorites: HashMap<MediaKey, FavoriteRecord> = store
        .list_favorites(u32::MAX)?
        .into_iter()
        .map(|fav| (fav.media_key.clone(), fav))
        .collect();

    let mut favorites_to_upsert = Vec::new();
    for fav in sanitized_favorites {
        match existing_favorites.get(&fav.media_key) {
            None => {
                favorites_to_upsert.push(fav);
                report.favorites_added += 1;
            }
            Some(local) if fav.added_at_ms > local.added_at_ms => {
                favorites_to_upsert.push(fav);
                report.favorites_updated += 1;
            }
            Some(_) => {
                report.favorites_skipped += 1;
            }
        }
    }
    store.upsert_favorites_batch(&favorites_to_upsert)?;

    let existing_history: HashMap<MediaKey, WatchHistoryRecord> = store
        .list_watch_history(u32::MAX)?
        .into_iter()
        .map(|rec| (rec.media_key.clone(), rec))
        .collect();

    let mut history_to_upsert = Vec::new();
    for rec in sanitized_history {
        match existing_history.get(&rec.media_key) {
            None => {
                history_to_upsert.push(rec);
                report.history_added += 1;
            }
            Some(local) if rec.updated_at_ms > local.updated_at_ms => {
                history_to_upsert.push(rec);
                report.history_updated += 1;
            }
            Some(_) => {
                report.history_skipped += 1;
            }
        }
    }
    store.upsert_watch_history_batch(&history_to_upsert)?;

    Ok(report)
}

/// Verifies that the JSON serialization of `snapshot` is invariant under
/// [`iris_account::redact_sensitive_text`].
pub fn verify_snapshot_no_secrets(snapshot: &SyncSnapshot) -> Result<(), IrisError> {
    let serialized = serde_json::to_string(snapshot)
        .map_err(|err| IrisError::Internal(format!("serialize sync snapshot failed: {err}")))?;
    let redacted = redact_sensitive_text(&serialized);
    if redacted != serialized {
        return Err(IrisError::InvalidInput(
            "sync snapshot contains sensitive credential data".to_string(),
        ));
    }
    Ok(())
}

fn sanitize_favorite(fav: FavoriteRecord) -> FavoriteRecord {
    FavoriteRecord {
        media_key: sanitize_media_key(fav.media_key),
        title: redact_sensitive_text(&fav.title),
        poster_url: fav.poster_url.map(|v| redact_sensitive_text(&v)),
        remarks: fav.remarks.map(|v| redact_sensitive_text(&v)),
        added_at_ms: fav.added_at_ms,
    }
}

fn sanitize_history(rec: WatchHistoryRecord) -> WatchHistoryRecord {
    WatchHistoryRecord {
        media_key: sanitize_media_key(rec.media_key),
        title: redact_sensitive_text(&rec.title),
        poster_url: rec.poster_url.map(|v| redact_sensitive_text(&v)),
        line_key: redact_sensitive_text(&rec.line_key),
        episode_key: redact_sensitive_text(&rec.episode_key),
        episode_name: redact_sensitive_text(&rec.episode_name),
        position_ms: rec.position_ms,
        duration_ms: rec.duration_ms,
        updated_at_ms: rec.updated_at_ms,
    }
}

fn sanitize_media_key(key: MediaKey) -> MediaKey {
    MediaKey {
        config_id: redact_sensitive_text(&key.config_id),
        site_key: redact_sensitive_text(&key.site_key),
        item_id: redact_sensitive_text(&key.item_id),
    }
}

fn deduplicate_favorites(items: &[FavoriteRecord]) -> Vec<FavoriteRecord> {
    let mut by_key: HashMap<MediaKey, FavoriteRecord> = HashMap::with_capacity(items.len());
    for item in items {
        let clean = sanitize_favorite(item.clone());
        match by_key.get(&clean.media_key) {
            Some(prev) if prev.added_at_ms >= clean.added_at_ms => {}
            _ => {
                by_key.insert(clean.media_key.clone(), clean);
            }
        }
    }
    by_key.into_values().collect()
}

fn deduplicate_history(items: &[WatchHistoryRecord]) -> Vec<WatchHistoryRecord> {
    let mut by_key: HashMap<MediaKey, WatchHistoryRecord> = HashMap::with_capacity(items.len());
    for item in items {
        let clean = sanitize_history(item.clone());
        match by_key.get(&clean.media_key) {
            Some(prev) if prev.updated_at_ms >= clean.updated_at_ms => {}
            _ => {
                by_key.insert(clean.media_key.clone(), clean);
            }
        }
    }
    by_key.into_values().collect()
}
