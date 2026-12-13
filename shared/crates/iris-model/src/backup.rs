use serde::{Deserialize, Serialize};

use crate::{CatalogFavoriteRecord, SearchHistoryRecord, SourceFavoriteRecord, WatchHistoryRecord};

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct LocalBackupPayload {
    pub schema_version: u32,
    pub exported_at_ms: i64,
    #[serde(default)]
    pub catalog_favorites: Vec<CatalogFavoriteRecord>,
    #[serde(default, alias = "favorites")]
    pub source_favorites: Vec<SourceFavoriteRecord>,
    #[serde(default, alias = "history")]
    pub watch_history: Vec<WatchHistoryRecord>,
    #[serde(default)]
    pub search_history: Vec<SearchHistoryRecord>,
}

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct LocalBackupRestoreReport {
    pub catalog_favorites_written: usize,
    pub source_favorites_written: usize,
    pub watch_history_written: usize,
    pub search_history_written: usize,
}
