use iris_lan::sync::SyncStore;
use iris_model::{
    IrisError, LocalBackupPayload, SourceFavoriteRecord, SyncFavorite, SyncHistoryItem,
    SyncMergeReport, SyncMode, SyncSnapshot, WatchHistoryRecord,
};
use iris_store::IrisStore;
use serde_json::json;
use std::sync::Arc;
use tokio::sync::broadcast;

pub(crate) struct StoreSync(
    pub(crate) Arc<IrisStore>,
    pub(crate) broadcast::Sender<String>,
);

impl SyncStore for StoreSync {
    fn export(&self, now: i64) -> Result<SyncSnapshot, IrisError> {
        let data = self.0.export_local_backup(now)?;
        Ok(SyncSnapshot {
            schema_version: 1,
            exported_at_ms: now,
            favorites: data
                .source_favorites
                .into_iter()
                .map(|item| SyncFavorite {
                    media_key: item.media_key,
                    title: item.title,
                    poster_url: item.poster_url,
                    remarks: item.remarks,
                    added_at_ms: item.added_at_ms,
                })
                .collect(),
            history: data
                .watch_history
                .into_iter()
                .map(|item| SyncHistoryItem {
                    media_key: item.media_key,
                    title: item.title,
                    poster_url: item.poster_url,
                    line_key: item.line_key,
                    episode_key: item.episode_key,
                    episode_name: item.episode_name,
                    position_ms: item.position_ms,
                    duration_ms: item.duration_ms,
                    updated_at_ms: item.updated_at_ms,
                })
                .collect(),
        })
    }

    fn merge(&self, snapshot: SyncSnapshot) -> Result<SyncMergeReport, IrisError> {
        if snapshot.schema_version != 1 {
            return Err(IrisError::invalid_input("Unsupported sync schema"));
        }
        let backup = LocalBackupPayload {
            schema_version: 2,
            exported_at_ms: snapshot.exported_at_ms,
            catalog_favorites: Vec::new(),
            search_history: Vec::new(),
            source_favorites: snapshot
                .favorites
                .into_iter()
                .map(|item| SourceFavoriteRecord {
                    media_key: item.media_key,
                    title: item.title,
                    poster_url: item.poster_url,
                    remarks: item.remarks,
                    site_name: None,
                    pack_name: None,
                    added_at_ms: item.added_at_ms,
                })
                .collect(),
            watch_history: snapshot
                .history
                .into_iter()
                .map(|item| WatchHistoryRecord {
                    file_id: None,
                    file_name: None,
                    season_number: None,
                    episode_number: None,
                    catalog_key: None,
                    media_key: item.media_key,
                    title: item.title,
                    poster_url: item.poster_url,
                    site_name: None,
                    pack_name: None,
                    line_key: item.line_key,
                    line_name: String::new(),
                    episode_key: item.episode_key,
                    episode_name: item.episode_name,
                    position_ms: item.position_ms,
                    duration_ms: item.duration_ms,
                    history_scope: Default::default(),
                    thumb_ref: None,
                    thumb_position_ms: None,
                    checkpoint_id: None,
                    updated_at_ms: item.updated_at_ms,
                })
                .collect(),
        };
        let favorites = backup.source_favorites.len();
        let history = backup.watch_history.len();
        let report = self.0.restore_local_backup(backup, false)?;
        for (count, collection) in [
            (report.source_favorites_written, "source_favorites"),
            (report.watch_history_written, "watch_history"),
        ] {
            if count > 0 {
                let _ = self
                    .1
                    .send(json!({"kind":"library_changed","collection":collection}).to_string());
            }
        }
        Ok(SyncMergeReport {
            mode: SyncMode::Upload,
            favorites_added: report.source_favorites_written,
            favorites_skipped: favorites.saturating_sub(report.source_favorites_written),
            history_added: report.watch_history_written,
            history_skipped: history.saturating_sub(report.watch_history_written),
            ..Default::default()
        })
    }
}
