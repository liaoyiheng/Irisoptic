use crate::{CancellationToken, HttpBody, IrisError};
use async_trait::async_trait;
use serde::{Deserialize, Serialize};
use std::sync::Arc;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum TorrentPlaybackState {
    #[default]
    FetchingMetadata,
    Buffering,
    Streaming,
    Stalled,
    Error,
}

#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TorrentPlaybackStats {
    pub task_id: String,
    pub request_id: Option<u64>,
    pub state: TorrentPlaybackState,
    pub download_speed_bps: u64,
    pub upload_speed_bps: u64,
    pub peers_connected: u32,
    pub peers_total: u32,
    pub buffered_bytes: u64,
    pub progress: f64,
    pub cache_bytes: u64,
    pub cache_limit_bytes: u64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TorrentMediaFile {
    pub file_id: String,
    pub file_index: usize,
    pub name: String,
    pub relative_path: String,
    pub size_bytes: u64,
}

pub type TorrentStreamSource = Arc<dyn TorrentByteStream>;

#[async_trait]
pub trait TorrentByteStream: Send + Sync {
    fn size_bytes(&self) -> u64;
    fn content_type(&self) -> &'static str;
    fn stats_snapshot(&self) -> TorrentPlaybackStats;
    async fn open_reader(
        &self,
        offset: u64,
        cancel: CancellationToken,
    ) -> Result<Box<dyn TorrentReader>, IrisError>;
}

#[async_trait]
pub trait TorrentReader: Send {
    /// Returns at most max_bytes. Empty means EOF.
    async fn read(&mut self, max_bytes: usize) -> Result<HttpBody, IrisError>;
}

#[test]
fn wire_names() {
    use serde_json::json;
    let meta: crate::SourceSiteMeta =
        serde_json::from_value(json!({"requiredPans":["115"]})).unwrap();
    assert_eq!(meta.pan_dependencies, [crate::PanId::P115]);
    assert_eq!(
        json!(TorrentPlaybackStats::default()),
        json!({
            "taskId":"", "requestId":null, "state":"fetching_metadata", "downloadSpeedBps":0,
            "uploadSpeedBps":0, "peersConnected":0, "peersTotal":0, "bufferedBytes":0,
            "progress":0.0, "cacheBytes":0, "cacheLimitBytes":0
        })
    );
}
