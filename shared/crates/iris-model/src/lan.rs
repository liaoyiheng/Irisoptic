use serde::{Deserialize, Serialize};

use crate::{MediaKey, SearchMode};

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SearchInputSessionInfo {
    pub route_id: u64,
    pub mode: SearchMode,
    pub url: String,
    pub expires_at_ms: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SearchInputAccepted {
    pub route_id: u64,
    pub mode: SearchMode,
    pub submission_id: String,
    pub text: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(
    tag = "type",
    rename_all = "camelCase",
    rename_all_fields = "camelCase"
)]
pub enum LanEvent {
    SearchInputAccepted(SearchInputAccepted),
    SearchInputClosed { route_id: u64 },
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SyncSnapshot {
    pub schema_version: u32,
    pub exported_at_ms: i64,
    pub favorites: Vec<SyncFavorite>,
    pub history: Vec<SyncHistoryItem>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SyncFavorite {
    pub media_key: MediaKey,
    pub title: String,
    pub poster_url: Option<String>,
    pub remarks: Option<String>,
    pub added_at_ms: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SyncHistoryItem {
    pub media_key: MediaKey,
    pub title: String,
    pub poster_url: Option<String>,
    pub line_key: String,
    pub episode_key: String,
    pub episode_name: String,
    pub position_ms: u64,
    pub duration_ms: Option<u64>,
    pub updated_at_ms: i64,
}

#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum SyncMode {
    #[default]
    Bidirectional,
    Upload,
    Download,
}

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct SyncMergeReport {
    pub mode: SyncMode,
    pub favorites_added: usize,
    pub favorites_updated: usize,
    pub favorites_skipped: usize,
    pub history_added: usize,
    pub history_updated: usize,
    pub history_skipped: usize,
}
