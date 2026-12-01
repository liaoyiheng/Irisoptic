mod config_ops;
mod danmaku_ops;
mod douban_ops;
mod line_probe;
mod live_ops;
mod maintenance_ops;
mod playback_ops;
mod plugin_cache;
mod plugin_ops;
mod store_ops;
mod vod_ops;

pub use danmaku_ops::{
    DANMAKU_BASE_URL_SETTING_KEY, DEFAULT_DANDANPLAY_BASE_URL, clean_media_title,
    extract_episode_number, is_valid_danmaku_url,
};
pub use douban_ops::HOME_RECOMMEND_MODE_SETTING_KEY;
pub use iris_lan::LanServerHandle;
pub use iris_parse::{EpgChannel, EpgGuide, EpgProgram};
pub use iris_plugin_ipc::{PluginHostKind, PluginLaunchSpec};
pub use iris_probe::{HlsProbeResult, StreamCandidate};
pub use line_probe::{DEFAULT_PROBE_MAX_LINES, LineProbeStatus};
pub use live_ops::{
    CatchupCapability, LastLiveChannel, LiveQualityOption, LiveRoomStatus, PlatformLiveRoom,
    can_catchup_program, select_live_room_stream,
};
pub use maintenance_ops::{
    DiagnosticBundle, LOCAL_BACKUP_SCHEMA_VERSION, LocalBackupPayload, RestoreSummary,
    UpdateManifest,
};
pub use plugin_ops::{PluginHostRuntimeConfig, strip_tvbox_spider_spec};

#[cfg(test)]
mod tests;
#[cfg(test)]
mod tests_e2e;

use std::path::Path;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;

use iris_model::{HeaderEntry, IrisError, MediaKey, PlayRequest, SourceProtocol};
use iris_net::{HttpFetcher, IrisHttpClient, NetConfig};
use iris_store::IrisStore;
use tokio_util::sync::CancellationToken;

/// Platform-backed secure key-value storage callback.
pub trait SecureStore: Send + Sync {
    fn get(&self, key: &str) -> Result<Option<String>, IrisError>;
    fn set(&self, key: &str, value: &str) -> Result<(), IrisError>;
    fn delete(&self, key: &str) -> Result<(), IrisError>;
}

/// Platform capability and runtime identity callback.
pub trait PlatformInfo: Send + Sync {
    fn platform_name(&self) -> String;
    fn supports_jar_spider(&self) -> bool;
}

/// Core facade shared across Android and Desktop clients.
pub struct IrisCore {
    store: Arc<IrisStore>,
    fetcher: Arc<dyn HttpFetcher>,
    platform: Arc<dyn PlatformInfo>,
    secure_store: Arc<dyn SecureStore>,
    generation: AtomicU64,
    active_resolve_cancel: Mutex<Option<CancellationToken>>,
    active_search_cancel: Mutex<Option<CancellationToken>>,
    plugin_hosts: Arc<Mutex<plugin_ops::PluginHostState>>,
    douban_cache: Mutex<douban_ops::DoubanCache>,
}

impl IrisCore {
    pub fn new(platform: Arc<dyn PlatformInfo>, secure_store: Arc<dyn SecureStore>) -> Self {
        let store = Arc::new(
            IrisStore::open_in_memory().expect("open in-memory SQLite store for IrisCore::new"),
        );
        let fetcher = Arc::new(
            IrisHttpClient::new(NetConfig::default())
                .expect("build default IrisHttpClient for IrisCore::new"),
        );
        Self::with_dependencies(store, fetcher, platform, secure_store)
    }

    pub fn open(
        db_path: impl AsRef<Path>,
        platform: Arc<dyn PlatformInfo>,
        secure_store: Arc<dyn SecureStore>,
    ) -> Result<Self, IrisError> {
        let store = Arc::new(IrisStore::open(db_path)?);
        let fetcher = Arc::new(IrisHttpClient::new(NetConfig::default())?);
        Ok(Self::with_dependencies(store, fetcher, platform, secure_store))
    }

    pub fn with_dependencies(
        store: Arc<IrisStore>,
        fetcher: Arc<dyn HttpFetcher>,
        platform: Arc<dyn PlatformInfo>,
        secure_store: Arc<dyn SecureStore>,
    ) -> Self {
        Self {
            store,
            fetcher,
            platform,
            secure_store,
            generation: AtomicU64::new(0),
            active_resolve_cancel: Mutex::new(None),
            active_search_cancel: Mutex::new(None),
            plugin_hosts: Arc::new(Mutex::new(plugin_ops::PluginHostState::default())),
            douban_cache: Mutex::new(douban_ops::DoubanCache::default()),
        }
    }

    pub fn core_version(&self) -> String {
        env!("CARGO_PKG_VERSION").to_string()
    }

    pub fn platform(&self) -> &dyn PlatformInfo {
        self.platform.as_ref()
    }

    pub fn secure_store(&self) -> &dyn SecureStore {
        self.secure_store.as_ref()
    }

    pub fn next_generation(&self) -> u64 {
        self.generation.fetch_add(1, Ordering::Relaxed) + 1
    }

    /// Minimal async playback resolver used to validate FFI suspend calls and cancellation propagation.
    pub async fn demo_resolve_play(
        &self,
        media_key: MediaKey,
        episode_key: String,
        line_key: String,
        test_url: String,
    ) -> Result<PlayRequest, IrisError> {
        let trimmed_url = test_url.trim();
        if trimmed_url.is_empty() {
            return Err(IrisError::InvalidInput(
                "test_url must not be empty".to_string(),
            ));
        }

        tokio::time::sleep(Duration::from_millis(10)).await;

        let request_generation = self.next_generation();
        tracing::debug!(
            request_generation,
            site_key = %media_key.site_key,
            episode_key = %episode_key,
            "demo_resolve_play resolved"
        );
        let user_agent = format!(
            "Irisoptic/{} ({})",
            self.core_version(),
            self.platform.platform_name()
        );
        let referer = derive_referer(trimmed_url);
        let format_hint = infer_format_hint(trimmed_url);

        Ok(PlayRequest {
            media_key,
            episode_key,
            line_key,
            url: trimmed_url.to_string(),
            headers: vec![
                HeaderEntry {
                    name: "User-Agent".to_string(),
                    value: user_agent,
                },
                HeaderEntry {
                    name: "Referer".to_string(),
                    value: referer,
                },
            ],
            subtitles: Vec::new(),
            start_position_ms: 0,
            format_hint,
            request_generation,
        })
    }

    /// Classifies a TVBox-style site entry into a known source protocol.
    pub fn classify_source_hint(raw_type: i32, api: &str) -> SourceProtocol {
        let normalized = api.trim().to_ascii_lowercase();
        match raw_type {
            0 => SourceProtocol::CmsXml,
            1 => SourceProtocol::CmsJson,
            4 => SourceProtocol::Type4Http,
            3 if normalized.starts_with("csp_") => SourceProtocol::SpiderJar,
            _ if normalized.contains(".js") => SourceProtocol::SpiderJs,
            _ if normalized.contains(".py") => SourceProtocol::SpiderPython,
            _ => SourceProtocol::Unsupported,
        }
    }
}

fn derive_referer(url: &str) -> String {
    if let Some((scheme, rest)) = url.split_once("://") {
        let host = rest.split('/').next().unwrap_or_default();
        if !host.is_empty() {
            return format!("{scheme}://{host}/");
        }
    }
    "https://irisoptic.local/".to_string()
}

fn infer_format_hint(url: &str) -> Option<String> {
    let lower = url.to_ascii_lowercase();
    let path = lower.split('?').next().unwrap_or(&lower);
    if path.ends_with(".m3u8") {
        Some("hls".to_string())
    } else if path.ends_with(".mpd") {
        Some("dash".to_string())
    } else if path.ends_with(".mp4") {
        Some("mp4".to_string())
    } else if path.ends_with(".flv") {
        Some("flv".to_string())
    } else {
        None
    }
}
