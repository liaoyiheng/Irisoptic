mod cache;
mod cast_ops;
mod config_ops;
mod danmaku_ops;
mod line_probe;
mod live_ops;
mod maintenance_ops;
mod pan_creds_ops;
mod pan_qr_ops;
mod pan_resolve_ops;
mod playback_health;
mod playback_ops;
mod plugin_cache;
mod plugin_ops;
mod site_meta_ops;
mod source_pack_adapter;
mod source_pack_ops;
mod store_ops;
mod tmdb_ops;
mod update_ops;
mod vod_ops;
mod vod_resolve;
mod vod_search;

pub use config_ops::ImportConfigOrPackResult;
pub use danmaku_ops::{
    DANMAKU_BASE_URL_SETTING_KEY, DEFAULT_DANDANPLAY_BASE_URL, clean_media_title,
    extract_episode_number, is_valid_danmaku_url,
};
pub use tmdb_ops::{
    HOME_RECOMMEND_MODE_SETTING_KEY, TMDB_API_BASE_URL_SETTING_KEY, TMDB_API_KEY_SECRET_KEY,
    TMDB_IMAGE_BASE_URL_SETTING_KEY, TMDB_LANGUAGE_SETTING_KEY, TMDB_REGION_SETTING_KEY,
};
pub use iris_lan::{DlnaDeviceInfo, LanServerHandle};
pub use iris_parse::{EpgChannel, EpgGuide, EpgProgram};
pub use iris_plugin_ipc::{
    PluginHostKind, PluginInvoker, PluginLaunchSpec, PluginOp, async_trait,
};
pub use serde_json::Value as PluginParams;
pub use tokio_util::sync::CancellationToken;
pub use iris_probe::{HlsProbeResult, ProbeRecord, ProbeStage, StreamCandidate};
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
pub use update_ops::{
    APP_UPDATE_IGNORED_VERSION_KEY, APP_UPDATE_MANIFEST_URL_KEY, APP_UPDATE_MIRROR_URLS_KEY,
    AppUpdateCheckResult, AppUpdateConfig, AppUpdateDownloadState, AppUpdateDownloadStatus,
    AppUpdatePackage,
};

#[cfg(test)]
mod pan_qr_tests;
#[cfg(test)]
mod pan_resolve_tests;
#[cfg(test)]
mod tests;
#[cfg(test)]
mod tests_e2e;
#[cfg(test)]
mod update_tests;
#[cfg(all(test, feature = "js-runtime"))]
mod source_pack_tests;
#[cfg(test)]
mod vod_ops_tests;

use std::collections::HashMap;
use std::path::Path;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use iris_model::{HeaderEntry, IrisError, MediaKey, PlayRequest, SourceProtocol};
use iris_net::{HttpFetcher, IrisHttpClient, NetConfig};
use iris_store::IrisStore;
use serde::{Deserialize, Serialize};
use tokio::sync::Semaphore;
use tokio::task::JoinSet;

const REMOTE_USER_AGENT: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

/// Benchmark latency result for a single enabled site in the active configuration.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SiteBenchmarkResult {
    pub site_key: String,
    pub name: String,
    pub latency_ms: u64,
    pub ok: bool,
    pub bars: u8,
    pub status: String,
}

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
    active_config_cache: Mutex<cache::ActiveConfigCache>,
    vod_cache: Mutex<cache::VodResponseCache>,
    tmdb_cache: Mutex<tmdb_ops::TmdbCache>,
    playback_health: Mutex<playback_health::PlaybackHealth>,
    stream_proxy: Arc<iris_net::StreamProxyServer>,
    source_pack: Arc<Mutex<source_pack_ops::SourcePackState>>,
    pan_engine: Arc<iris_pan::PanEngine>,
    pan_qr: Arc<iris_account::PanQrLoginManager>,
    pan_qr_sessions: Mutex<HashMap<String, String>>,
    app_update: Arc<Mutex<update_ops::AppUpdateRuntime>>,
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
        let stream_proxy = Arc::new(
            iris_net::StreamProxyServer::new(None)
                .expect("create lazy StreamProxyServer for IrisCore"),
        );
        Self {
            store,
            fetcher,
            platform,
            secure_store,
            generation: AtomicU64::new(0),
            active_resolve_cancel: Mutex::new(None),
            active_search_cancel: Mutex::new(None),
            plugin_hosts: Arc::new(Mutex::new(plugin_ops::PluginHostState::default())),
            active_config_cache: Mutex::new(cache::ActiveConfigCache::default()),
            vod_cache: Mutex::new(cache::VodResponseCache::default()),
            tmdb_cache: Mutex::new(tmdb_ops::TmdbCache::default()),
            playback_health: Mutex::default(),
            stream_proxy,
            source_pack: Arc::new(Mutex::new(source_pack_ops::SourcePackState::default())),
            pan_engine: Arc::new(iris_pan::PanEngine::new()),
            pan_qr: Arc::new(iris_account::PanQrLoginManager::new()),
            pan_qr_sessions: Mutex::new(HashMap::new()),
            app_update: Arc::new(Mutex::new(update_ops::AppUpdateRuntime::default())),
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
            danmaku_url: None,
            format_hint_override: None,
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

    /// Fetches a remote HTTP(S) text payload with an explicit timeout using the core HTTP fetcher.
    pub async fn fetch_remote_text(&self, url: &str, timeout_ms: u64) -> Result<String, IrisError> {
        let trimmed = url.trim();
        if !is_http_or_https(trimmed) {
            return Err(IrisError::InvalidInput(
                "remote url must start with http:// or https://".to_string(),
            ));
        }
        let cancel = CancellationToken::new();
        let headers = [HeaderEntry {
            name: "User-Agent".to_string(),
            value: REMOTE_USER_AGENT.to_string(),
        }];
        let duration = Duration::from_millis(timeout_ms.max(1));
        match tokio::time::timeout(
            duration,
            self.fetcher.get_text(trimmed, &headers, cancel.clone()),
        )
        .await
        {
            Ok(result) => result,
            Err(_) => {
                cancel.cancel();
                Err(IrisError::Network(format!(
                    "request timed out after {}ms",
                    duration.as_millis()
                )))
            }
        }
    }

    /// Probes an HTTP(S) URL with a lightweight range GET and returns elapsed milliseconds.
    pub async fn probe_remote_latency(&self, url: &str, timeout_ms: u64) -> Result<u64, String> {
        let trimmed = url.trim();
        if !is_http_or_https(trimmed) {
            return Err("url must start with http:// or https://".to_string());
        }
        probe_url_with_fetcher(self.fetcher.as_ref(), trimmed, timeout_ms).await
    }

    /// Concurrently benchmarks all enabled sites in the active configuration.
    pub async fn benchmark_active_sites(
        &self,
        max_concurrency: usize,
        timeout_ms: u64,
    ) -> Result<Vec<SiteBenchmarkResult>, IrisError> {
        let snap = self.load_active_config_snapshot()?;
        let (Some(config_id), Some(candidate)) = (&snap.config_id, &snap.candidate) else {
            return Ok(Vec::new());
        };
        let spider_spec = candidate.spider.clone();
        let sites: Vec<_> = snap
            .config_sites
            .iter()
            .filter(|site| site.enabled)
            .cloned()
            .collect();
        if sites.is_empty() {
            return Ok(Vec::new());
        }

        let semaphore = Arc::new(Semaphore::new(max_concurrency.max(1)));
        let mut results: Vec<Option<SiteBenchmarkResult>> = vec![None; sites.len()];
        let mut join_set = JoinSet::new();

        for (idx, site) in sites.into_iter().enumerate() {
            let sem = Arc::clone(&semaphore);
            let fetcher = Arc::clone(&self.fetcher);
            let plugin_hosts = Arc::clone(&self.plugin_hosts);
            let source_pack = Arc::clone(&self.source_pack);
            let secure_store = Arc::clone(&self.secure_store);
            let config_id = config_id.clone();
            let spider = spider_spec.clone();
            join_set.spawn(async move {
                let Ok(_permit) = sem.acquire_owned().await else {
                    return (
                        idx,
                        classify_benchmark(&site.key, &site.name, Err(0)),
                    );
                };
                let outcome = if is_http_or_https(site.api.trim()) {
                    let started = Instant::now();
                    match probe_url_with_fetcher(fetcher.as_ref(), site.api.trim(), timeout_ms).await {
                        Ok(ms) => Ok(ms),
                        Err(_) => Err(started.elapsed().as_millis() as u64),
                    }
                } else {
                    let started = Instant::now();
                    let cancel = CancellationToken::new();
                    let duration = Duration::from_millis(timeout_ms.max(1));
                    let fut = async {
                        let adapter = plugin_ops::build_source_adapter_with_deps(
                            fetcher,
                            plugin_hosts,
                            source_pack,
                            secure_store,
                            config_id,
                            site.clone(),
                            spider,
                            cancel.clone(),
                        )
                        .await?;
                        adapter.home(cancel.clone()).await
                    };
                    match tokio::time::timeout(duration, fut).await {
                        Ok(Ok(_)) => Ok(started.elapsed().as_millis() as u64),
                        Ok(Err(_)) => Err(started.elapsed().as_millis() as u64),
                        Err(_) => {
                            cancel.cancel();
                            Err(started.elapsed().as_millis() as u64)
                        }
                    }
                };
                (idx, classify_benchmark(&site.key, &site.name, outcome))
            });
        }

        while let Some(joined) = join_set.join_next().await {
            if let Ok((idx, entry)) = joined {
                results[idx] = Some(entry);
            }
        }
        Ok(results.into_iter().flatten().collect())
    }
}

fn is_http_or_https(url: &str) -> bool {
    let lower = url.to_ascii_lowercase();
    lower.starts_with("http://") || lower.starts_with("https://")
}

async fn probe_url_with_fetcher(
    fetcher: &dyn HttpFetcher,
    url: &str,
    timeout_ms: u64,
) -> Result<u64, String> {
    let cancel = CancellationToken::new();
    let headers = [
        HeaderEntry {
            name: "User-Agent".to_string(),
            value: REMOTE_USER_AGENT.to_string(),
        },
        HeaderEntry {
            name: "Range".to_string(),
            value: "bytes=0-511".to_string(),
        },
    ];
    let duration = Duration::from_millis(timeout_ms.max(1));
    let started = Instant::now();
    match tokio::time::timeout(duration, fetcher.get_bytes(url, &headers, cancel.clone())).await {
        Ok(Ok(_)) => Ok(started.elapsed().as_millis() as u64),
        Ok(Err(err)) => Err(err.to_string()),
        Err(_) => {
            cancel.cancel();
            Err(format!("timeout ({}ms)", duration.as_millis()))
        }
    }
}

fn classify_benchmark(
    site_key: &str,
    name: &str,
    outcome: Result<u64, u64>,
) -> SiteBenchmarkResult {
    match outcome {
        Ok(latency_ms) => {
            let bars = if latency_ms < 40 {
                4
            } else if latency_ms < 85 {
                3
            } else {
                2
            };
            let status = if latency_ms < 95 { "ok" } else { "warn" };
            SiteBenchmarkResult {
                site_key: site_key.to_string(),
                name: name.to_string(),
                latency_ms,
                ok: true,
                bars,
                status: status.to_string(),
            }
        }
        Err(latency_ms) => SiteBenchmarkResult {
            site_key: site_key.to_string(),
            name: name.to_string(),
            latency_ms,
            ok: false,
            bars: 0,
            status: "err".to_string(),
        },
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
