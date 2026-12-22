use std::collections::BTreeMap;
use std::sync::atomic::{AtomicI64, AtomicU64, Ordering};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

use async_trait::async_trait;
use bytes::Bytes;
use parking_lot::RwLock;
use serde::{Deserialize, Serialize};
pub use tokio_util::sync::CancellationToken;

use crate::{
    HistoryScope, IptvLastChannelRecord, IrisError, LiveHistoryRecord, MediaFormatHint, MediaKey,
};

pub type HttpHeaders = BTreeMap<String, String>;
pub type HttpBody = Bytes;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "UPPERCASE")]
pub enum HttpMethod {
    Get,
    Head,
    Post,
    Put,
    Patch,
    Delete,
    Options,
}

impl HttpMethod {
    pub const fn as_str(self) -> &'static str {
        match self {
            Self::Get => "GET",
            Self::Head => "HEAD",
            Self::Post => "POST",
            Self::Put => "PUT",
            Self::Patch => "PATCH",
            Self::Delete => "DELETE",
            Self::Options => "OPTIONS",
        }
    }
}

#[derive(Clone)]
pub struct HttpRequest {
    pub method: HttpMethod,
    pub url: String,
    pub query: Vec<(String, String)>,
    pub headers: HttpHeaders,
    pub body: Option<Bytes>,
    pub timeout: Option<Duration>,
    pub cancel: CancellationToken,
    pub redirect_allowed_domains: Vec<String>,
    pub follow_redirects: bool,
    pub max_body_bytes: Option<usize>,
}

impl HttpRequest {
    pub fn new(method: HttpMethod, url: impl Into<String>) -> Self {
        Self {
            method,
            url: url.into(),
            query: Vec::new(),
            headers: HttpHeaders::new(),
            body: None,
            timeout: None,
            cancel: CancellationToken::new(),
            redirect_allowed_domains: Vec::new(),
            follow_redirects: true,
            max_body_bytes: None,
        }
    }

    pub fn get(url: impl Into<String>) -> Self {
        Self::new(HttpMethod::Get, url)
    }

    pub fn resolved_url(&self) -> Result<url::Url, IrisError> {
        let mut url =
            url::Url::parse(&self.url).map_err(|_| IrisError::invalid_input("Invalid HTTP URL"))?;
        if !matches!(url.scheme(), "http" | "https")
            || url.host().is_none()
            || !url.username().is_empty()
            || url.password().is_some()
        {
            return Err(IrisError::invalid_input("Invalid HTTP URL"));
        }
        if !self.query.is_empty() {
            url.query_pairs_mut().extend_pairs(&self.query);
        }
        url.set_fragment(None);
        Ok(url)
    }
}

#[derive(Clone)]
pub struct HttpResponse {
    pub status: u16,
    pub headers: http::HeaderMap,
    pub body: Bytes,
    pub final_url: Option<String>,
    pub truncated: bool,
}

impl HttpResponse {
    pub fn new(status: u16, body: impl Into<Bytes>) -> Self {
        Self {
            status,
            headers: http::HeaderMap::new(),
            body: body.into(),
            final_url: None,
            truncated: false,
        }
    }
}

#[async_trait]
pub trait HttpFetcher: Send + Sync {
    async fn send(&self, req: HttpRequest) -> Result<HttpResponse, IrisError>;
}

pub trait SecureStore: Send + Sync {
    fn get(&self, scope: &str, key: &str) -> Result<Option<String>, IrisError>;
    fn set(&self, scope: &str, key: &str, value: &str) -> Result<(), IrisError>;
    fn delete(&self, scope: &str, key: &str) -> Result<(), IrisError>;
    fn list_keys(&self, scope: &str) -> Result<Vec<String>, IrisError>;
}

#[derive(Default)]
pub struct MemorySecureStore {
    values: RwLock<BTreeMap<String, BTreeMap<String, String>>>,
}

impl SecureStore for MemorySecureStore {
    fn get(&self, scope: &str, key: &str) -> Result<Option<String>, IrisError> {
        Ok(self
            .values
            .read()
            .get(scope)
            .and_then(|values| values.get(key))
            .cloned())
    }

    fn set(&self, scope: &str, key: &str, value: &str) -> Result<(), IrisError> {
        self.values
            .write()
            .entry(scope.into())
            .or_default()
            .insert(key.into(), value.into());
        Ok(())
    }

    fn delete(&self, scope: &str, key: &str) -> Result<(), IrisError> {
        let mut scopes = self.values.write();
        if let Some(values) = scopes.get_mut(scope) {
            values.remove(key);
            if values.is_empty() {
                scopes.remove(scope);
            }
        }
        Ok(())
    }

    fn list_keys(&self, scope: &str) -> Result<Vec<String>, IrisError> {
        Ok(self
            .values
            .read()
            .get(scope)
            .into_iter()
            .flat_map(BTreeMap::keys)
            .cloned()
            .collect())
    }
}

pub trait Clock: Send + Sync {
    fn now_ms(&self) -> i64;
    fn monotonic_ms(&self) -> u64;
}

pub struct SystemClock {
    epoch: Instant,
}

impl Default for SystemClock {
    fn default() -> Self {
        Self {
            epoch: Instant::now(),
        }
    }
}

impl Clock for SystemClock {
    fn now_ms(&self) -> i64 {
        match SystemTime::now().duration_since(UNIX_EPOCH) {
            Ok(duration) => i64::try_from(duration.as_millis()).unwrap_or(i64::MAX),
            Err(error) => -i64::try_from(error.duration().as_millis()).unwrap_or(i64::MAX),
        }
    }

    fn monotonic_ms(&self) -> u64 {
        u64::try_from(self.epoch.elapsed().as_millis()).unwrap_or(u64::MAX)
    }
}

#[derive(Default)]
pub struct FakeClock {
    wall_ms: AtomicI64,
    monotonic_ms: AtomicU64,
}

impl FakeClock {
    pub fn new(wall_ms: i64, monotonic_ms: u64) -> Self {
        Self {
            wall_ms: AtomicI64::new(wall_ms),
            monotonic_ms: AtomicU64::new(monotonic_ms),
        }
    }

    pub fn set_now_ms(&self, now_ms: i64) {
        self.wall_ms.store(now_ms, Ordering::Relaxed);
    }

    pub fn advance_ms(&self, elapsed_ms: u64) {
        self.wall_ms
            .try_update(Ordering::Relaxed, Ordering::Relaxed, |value| {
                Some((i128::from(value) + i128::from(elapsed_ms)).min(i128::from(i64::MAX)) as i64)
            })
            .expect("always advances wall clock");
        self.monotonic_ms
            .try_update(Ordering::Relaxed, Ordering::Relaxed, |value| {
                Some(value.saturating_add(elapsed_ms))
            })
            .expect("always advances monotonic clock");
    }
}

impl Clock for FakeClock {
    fn now_ms(&self) -> i64 {
        self.wall_ms.load(Ordering::Relaxed)
    }
    fn monotonic_ms(&self) -> u64 {
        self.monotonic_ms.load(Ordering::Relaxed)
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ProxyStreamKind {
    Direct,
    Hls,
    Pan,
    Torrent,
}

#[derive(Clone)]
pub struct ProxyStreamSpec {
    pub upstream_url: String,
    pub headers: HttpHeaders,
    pub allowed_domains: Vec<String>,
    pub kind: ProxyStreamKind,
    pub format_hint: MediaFormatHint,
    pub ttl_ms: u64,
    pub request_id: u64,
}

#[derive(Clone, PartialEq, Eq)]
pub struct ProxyTaskHandle {
    pub task_id: String,
    pub engine_uri: String,
    pub expires_at_ms: i64,
}

#[derive(Debug, Clone, Default, PartialEq)]
pub struct ProxyStreamStats {
    pub upstream_media_bytes: u64,
    pub download_bytes_per_sec: Option<u64>,
    pub torrent: Option<crate::TorrentPlaybackStats>,
}

#[async_trait]
pub trait ProxyRegistryPort: Send + Sync {
    async fn register_torrent_stream(
        &self,
        _source: crate::TorrentStreamSource,
    ) -> Result<ProxyTaskHandle, IrisError> {
        Err(IrisError::new(
            crate::ErrorCode::PlaybackUnsupported,
            "Torrent stream unavailable",
        ))
    }
    async fn register_stream(&self, spec: ProxyStreamSpec) -> Result<ProxyTaskHandle, IrisError>;
    async fn release_stream(&self, task_id: &str) -> Result<(), IrisError>;
    async fn get_stream_stats(&self, task_id: &str) -> Result<ProxyStreamStats, IrisError>;
    async fn register_lan_relay(&self, task_id: &str) -> Result<ProxyTaskHandle, IrisError>;

    fn lookup_loopback_task_id(&self, _uri: &str) -> Option<String> {
        None
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct VodAttemptTarget {
    pub file_id: Option<String>,
    pub file_name: Option<String>,
    pub season_number: Option<u32>,
    pub episode_number: Option<u32>,
    pub catalog_key: Option<crate::CatalogKey>,
    pub media_key: MediaKey,
    pub title: String,
    pub poster_url: Option<String>,
    pub site_name: Option<String>,
    pub pack_name: Option<String>,
    pub line_key: String,
    pub line_name: String,
    pub episode_key: String,
    pub episode_name: String,
    pub history_scope: Option<HistoryScope>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct VodCommitStarted {
    pub checkpoint: VodCheckpoint,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct VodCheckpoint {
    pub media_key: MediaKey,
    pub load_token: String,
    pub seq: u64,
    pub position_ms: u64,
    pub duration_ms: Option<u64>,
    pub checkpoint_id: String,
    pub updated_at_ms: i64,
}

pub trait PlaybackPersistencePort: Send + Sync {
    fn begin_vod_attempt(&self, target: &VodAttemptTarget) -> Result<String, IrisError>;
    fn commit_vod_started(&self, event: &VodCommitStarted) -> Result<bool, IrisError>;
    fn save_vod_checkpoint(&self, event: &VodCheckpoint) -> Result<bool, IrisError>;
    fn cancel_vod_attempt(&self, key: &MediaKey, load_token: &str) -> Result<bool, IrisError>;
    fn commit_iptv_last_channel(&self, record: &IptvLastChannelRecord) -> Result<bool, IrisError>;
    fn commit_live_history(&self, record: &LiveHistoryRecord) -> Result<bool, IrisError>;
}
