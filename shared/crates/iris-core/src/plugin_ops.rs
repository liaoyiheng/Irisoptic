#[cfg(feature = "js-runtime")]
use std::collections::HashMap;
use std::net::SocketAddr;
#[cfg(feature = "js-runtime")]
use std::path::Path;
use std::path::PathBuf;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use iris_lan::{LanServer, LanServerHandle};
use iris_model::{IrisError, SiteDescriptor, SourceProtocol};
use iris_net::HttpFetcher;
use iris_plugin_ipc::{
    IpcSpiderAdapter, IpcSpiderConfig, PluginInvoker, PluginLaunchSpec, PluginProcessClient,
};
use iris_probe::{HlsProbeResult, StreamCandidate, probe_hls_manifest};
#[cfg(feature = "js-runtime")]
use iris_script::{JsRuntimeConfig, JsSpiderAdapter};
use iris_source::{HttpSourceAdapter, IrisNativeAdapter, SourceAdapter};
use tokio_util::sync::CancellationToken;

use crate::source_pack_adapter::{build_source_pack_adapter_with_deps, is_source_pack_site};
use crate::source_pack_ops::SourcePackState;
use crate::{IrisCore, SecureStore, plugin_cache};

const DEFAULT_SPIDER_TIMEOUT_MS: u64 = 15_000;
#[cfg(feature = "js-runtime")]
const MAX_JS_SCRIPT_CACHE_ENTRIES: usize = 64;

/// Runtime configuration for external JAR/Python plugin hosts and spider execution limits.
#[derive(Debug, Clone)]
pub struct PluginHostRuntimeConfig {
    pub jar_host_cmd: Option<PluginLaunchSpec>,
    pub py_host_cmd: Option<PluginLaunchSpec>,
    pub cache_dir: Option<PathBuf>,
    pub spider_timeout_ms: u64,
}

impl Default for PluginHostRuntimeConfig {
    fn default() -> Self {
        Self {
            jar_host_cmd: None,
            py_host_cmd: None,
            cache_dir: None,
            spider_timeout_ms: DEFAULT_SPIDER_TIMEOUT_MS,
        }
    }
}

#[derive(Default)]
pub(crate) struct PluginHostState {
    config: PluginHostRuntimeConfig,
    jar_client: Option<Arc<PluginProcessClient>>,
    py_client: Option<Arc<PluginProcessClient>>,
    custom_jar_invoker: Option<Arc<dyn PluginInvoker>>,
    #[cfg(feature = "js-runtime")]
    js_script_cache: HashMap<String, String>,
}

/// Strips TVBox spider metadata prefixes/suffixes such as `img+https://.../spider.jpg;md5;abcdef...`
/// into `(clean_url, expected_md5)`.
pub fn strip_tvbox_spider_spec(raw: &str) -> (String, Option<String>) {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return (String::new(), None);
    }

    let mut parts = trimmed.split(';');
    let first = parts.next().unwrap_or_default().trim();
    let clean_url = if first.len() >= 4 && first[..4].eq_ignore_ascii_case("img+") {
        first[4..].trim().to_string()
    } else {
        first.to_string()
    };
    let mut expected_md5 = None;

    while let Some(part) = parts.next() {
        if part.trim().eq_ignore_ascii_case("md5") {
            if let Some(hash) = parts.next() {
                let hash = hash.trim();
                if !hash.is_empty() {
                    expected_md5 = Some(hash.to_string());
                }
            }
            break;
        }
    }

    (clean_url, expected_md5)
}

impl IrisCore {
    /// Injects or replaces runtime launch specs for desktop `jar-host` / `py-host` subprocesses.
    pub fn set_plugin_host_config(&self, cfg: PluginHostRuntimeConfig) {
        let mut guard = self
            .plugin_hosts
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        guard.config = cfg;
        guard.jar_client = None;
        guard.py_client = None;
        #[cfg(feature = "js-runtime")]
        guard.js_script_cache.clear();
        drop(guard);
        self.invalidate_config_and_vod_caches();
    }

    /// Returns a snapshot of the currently configured plugin host runtime config.
    pub fn plugin_host_config(&self) -> PluginHostRuntimeConfig {
        self.plugin_hosts
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner())
            .config
            .clone()
    }

    /// Injects or clears a custom platform JAR spider invoker (used by mobile sandbox hosts).
    pub fn set_custom_jar_invoker(&self, invoker: Option<Arc<dyn PluginInvoker>>) {
        let mut guard = self
            .plugin_hosts
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        guard.custom_jar_invoker = invoker;
        drop(guard);
        self.invalidate_config_and_vod_caches();
    }

    /// Updates the local cache directory for downloaded remote spider plugins.
    pub fn set_plugin_cache_dir(&self, cache_dir: Option<PathBuf>) {
        let mut guard = self
            .plugin_hosts
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        guard.config.cache_dir = cache_dir;
    }

    /// Updates the spider request timeout in milliseconds.
    pub fn set_spider_timeout_ms(&self, timeout_ms: u64) {
        let mut guard = self
            .plugin_hosts
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        guard.config.spider_timeout_ms = timeout_ms;
    }

    /// Returns whether a JAR spider host (subprocess or custom bridge) is configured.
    pub(crate) fn has_jar_host_configured(&self) -> bool {
        let guard = self
            .plugin_hosts
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        guard.custom_jar_invoker.is_some() || guard.config.jar_host_cmd.is_some()
    }

    /// Returns whether a Python spider host subprocess is configured.
    pub(crate) fn has_py_host_configured(&self) -> bool {
        let guard = self
            .plugin_hosts
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        guard.config.py_host_cmd.is_some()
    }

    /// Probes an HLS stream candidate manifest and first segment reachability.
    pub async fn probe_stream_candidate(
        &self,
        candidate: &StreamCandidate,
    ) -> Result<HlsProbeResult, IrisError> {
        probe_hls_manifest(Arc::clone(&self.fetcher), candidate, CancellationToken::new()).await
    }

    /// Starts the local LAN collaboration / remote-control / DLNA server bound to `bind_addr`.
    pub async fn start_lan_server(
        &self,
        bind_addr: SocketAddr,
        device_name: String,
    ) -> Result<(SocketAddr, LanServerHandle), IrisError> {
        LanServer::bind(bind_addr, Arc::clone(&self.store), device_name).await
    }

    pub(crate) async fn build_source_adapter(
        &self,
        config_id: String,
        site: SiteDescriptor,
        spider_spec: Option<&str>,
        cancel: CancellationToken,
    ) -> Result<Arc<dyn SourceAdapter>, IrisError> {
        build_source_adapter_with_deps(
            Arc::clone(&self.fetcher),
            Arc::clone(&self.plugin_hosts),
            Arc::clone(&self.source_pack),
            Arc::clone(&self.secure_store),
            config_id,
            site,
            spider_spec.map(ToOwned::to_owned),
            cancel,
        )
        .await
    }
}

#[allow(clippy::too_many_arguments)]
pub(crate) async fn build_source_adapter_with_deps(
    fetcher: Arc<dyn HttpFetcher>,
    plugin_hosts: Arc<Mutex<PluginHostState>>,
    source_pack: Arc<Mutex<SourcePackState>>,
    secure_store: Arc<dyn SecureStore>,
    config_id: String,
    site: SiteDescriptor,
    spider_spec: Option<String>,
    cancel: CancellationToken,
) -> Result<Arc<dyn SourceAdapter>, IrisError> {
    match site.protocol {
        SourceProtocol::CmsXml | SourceProtocol::CmsJson => {
            let adapter = HttpSourceAdapter::new(config_id, site, fetcher)?;
            Ok(Arc::new(adapter))
        }
        SourceProtocol::Type4Http => {
            let mut resolved_site = site;
            if let Some(ext_raw) = resolved_site.ext.as_deref().map(str::trim) {
                if !ext_raw.is_empty() {
                    if let Some(prepared) =
                        prepare_type4_ext(fetcher.as_ref(), ext_raw, cancel.clone()).await
                    {
                        resolved_site.ext = Some(prepared);
                    }
                }
            }
            let adapter = HttpSourceAdapter::new(config_id, resolved_site, fetcher)?;
            Ok(Arc::new(adapter))
        }
        SourceProtocol::IrisNative => {
            if is_source_pack_site(&site) {
                let adapter =
                    build_source_pack_adapter_with_deps(&source_pack, secure_store, site)?;
                return Ok(adapter);
            }
            let adapter = IrisNativeAdapter::new(config_id, site, fetcher)?;
            Ok(Arc::new(adapter))
        }
        SourceProtocol::SpiderJs => {
            #[cfg(feature = "js-runtime")]
            {
                let script_source =
                    load_js_spider_source(fetcher.as_ref(), &plugin_hosts, &site.api, cancel)
                        .await?;
                let timeout_ms = site
                    .timeout_sec
                    .filter(|&s| s > 0)
                    .map(|s| u64::from(s) * 1000)
                    .unwrap_or_else(|| spider_timeout_ms(&plugin_hosts));
                let mut js_cfg = JsRuntimeConfig::default();
                if timeout_ms > 0 {
                    js_cfg.timeout_ms = timeout_ms;
                }
                Ok(Arc::new(JsSpiderAdapter::new(
                    config_id,
                    site,
                    script_source,
                    fetcher,
                    js_cfg,
                )))
            }
            #[cfg(not(feature = "js-runtime"))]
            {
                let _ = (config_id, cancel);
                Err(IrisError::NotSupported(format!(
                    "JS spider runtime is disabled in this build for site '{}'",
                    site.key
                )))
            }
        }
        SourceProtocol::SpiderJar => {
            let (client, default_timeout) = jar_host_client(&plugin_hosts, &site.key)?;
            let timeout = site
                .timeout_sec
                .filter(|&s| s > 0)
                .map(|s| Duration::from_secs(u64::from(s)))
                .or(default_timeout);
            let raw_plugin = site
                .jar
                .as_deref()
                .filter(|s| !s.trim().is_empty())
                .or_else(|| spider_spec.as_deref().filter(|s| !s.trim().is_empty()))
                .unwrap_or(site.api.as_str());
            let (clean_plugin, expected_md5) = strip_tvbox_spider_spec(raw_plugin);
            let cache_key = expected_md5
                .as_deref()
                .map(|m| format!("{clean_plugin}#md5={m}"));
            let cache_dir = plugin_cache_dir(&plugin_hosts);
            let plugin_path = plugin_cache::resolve_remote_plugin_path_with_key(
                fetcher.as_ref(),
                cache_dir.as_deref(),
                &clean_plugin,
                cache_key.as_deref(),
                true,
                "jar",
                cancel,
            )
            .await?;
            let class_name = {
                let trimmed = site.api.trim();
                if trimmed.is_empty() {
                    None
                } else {
                    Some(trimmed.to_string())
                }
            };
            Ok(Arc::new(IpcSpiderAdapter::new(
                IpcSpiderConfig {
                    config_id,
                    site,
                    plugin_path,
                    class_name,
                    request_timeout: timeout,
                },
                client,
            )))
        }
        SourceProtocol::SpiderPython => {
            let (client, timeout) = py_host_client(&plugin_hosts, &site.key)?;
            let raw_plugin = if site.api.trim().is_empty() {
                spider_spec.as_deref().unwrap_or_default()
            } else {
                site.api.as_str()
            };
            let (clean_plugin, _) = strip_tvbox_spider_spec(raw_plugin);
            let cache_dir = plugin_cache_dir(&plugin_hosts);
            let plugin_path = plugin_cache::resolve_remote_plugin_path(
                fetcher.as_ref(),
                cache_dir.as_deref(),
                &clean_plugin,
                false,
                "py",
                cancel,
            )
            .await?;
            Ok(Arc::new(IpcSpiderAdapter::new(
                IpcSpiderConfig {
                    config_id,
                    site,
                    plugin_path,
                    class_name: None,
                    request_timeout: timeout,
                },
                client,
            )))
        }
        other => Err(IrisError::NotSupported(format!(
            "unsupported VOD source protocol {other:?} for site '{}'",
            site.key
        ))),
    }
}

#[cfg(feature = "js-runtime")]
async fn load_js_spider_source(
    fetcher: &dyn HttpFetcher,
    plugin_hosts: &Mutex<PluginHostState>,
    api: &str,
    cancel: CancellationToken,
) -> Result<String, IrisError> {
    let trimmed = api.trim();
    if trimmed.is_empty() {
        return Err(IrisError::InvalidInput(
            "JS spider api/script must not be empty".to_string(),
        ));
    }

    if is_http_url(trimmed) {
        let (clean_url, _) = strip_tvbox_spider_spec(trimmed);
        if let Some(cached) = plugin_hosts
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner())
            .js_script_cache
            .get(&clean_url)
            .cloned()
        {
            return Ok(cached);
        }
        let fetched = fetcher.get_text(&clean_url, &[], cancel).await?;
        let mut guard = plugin_hosts
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        if guard.js_script_cache.len() >= MAX_JS_SCRIPT_CACHE_ENTRIES
            && !guard.js_script_cache.contains_key(&clean_url)
        {
            guard.js_script_cache.clear();
        }
        guard.js_script_cache.insert(clean_url, fetched.clone());
        return Ok(fetched);
    }

    if let Some(file_path) = strip_file_scheme(trimmed) {
        return std::fs::read_to_string(file_path)
            .map_err(|err| IrisError::Storage(format!("read JS spider file failed: {err}")));
    }

    let (candidate_path, _) = strip_tvbox_spider_spec(trimmed);
    if !candidate_path.contains('\n') && Path::new(&candidate_path).is_file() {
        return std::fs::read_to_string(&candidate_path)
            .map_err(|err| IrisError::Storage(format!("read JS spider file failed: {err}")));
    }

    Ok(trimmed.to_string())
}

#[cfg(feature = "js-runtime")]
fn spider_timeout_ms(plugin_hosts: &Mutex<PluginHostState>) -> u64 {
    plugin_hosts
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
        .config
        .spider_timeout_ms
}

fn plugin_cache_dir(plugin_hosts: &Mutex<PluginHostState>) -> Option<PathBuf> {
    plugin_hosts
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
        .config
        .cache_dir
        .clone()
}

fn jar_host_client(
    plugin_hosts: &Mutex<PluginHostState>,
    site_key: &str,
) -> Result<(Arc<dyn PluginInvoker>, Option<Duration>), IrisError> {
    let mut guard = plugin_hosts
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner());
    let timeout = timeout_from_ms(guard.config.spider_timeout_ms);
    if let Some(invoker) = &guard.custom_jar_invoker {
        return Ok((Arc::clone(invoker), timeout));
    }
    if let Some(client) = &guard.jar_client {
        return Ok((Arc::clone(client) as Arc<dyn PluginInvoker>, timeout));
    }
    let Some(spec) = guard.config.jar_host_cmd.clone() else {
        return Err(IrisError::NotSupported(format!(
            "plugin host not configured for SpiderJar site '{site_key}'"
        )));
    };
    let client = Arc::new(PluginProcessClient::new(spec));
    guard.jar_client = Some(Arc::clone(&client));
    Ok((client as Arc<dyn PluginInvoker>, timeout))
}

fn py_host_client(
    plugin_hosts: &Mutex<PluginHostState>,
    site_key: &str,
) -> Result<(Arc<PluginProcessClient>, Option<Duration>), IrisError> {
    let mut guard = plugin_hosts
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner());
    let timeout = timeout_from_ms(guard.config.spider_timeout_ms);
    if let Some(client) = &guard.py_client {
        return Ok((Arc::clone(client), timeout));
    }
    let Some(spec) = guard.config.py_host_cmd.clone() else {
        return Err(IrisError::NotSupported(format!(
            "plugin host not configured for SpiderPython site '{site_key}'"
        )));
    };
    let client = Arc::new(PluginProcessClient::new(spec));
    guard.py_client = Some(Arc::clone(&client));
    Ok((client, timeout))
}

async fn prepare_type4_ext(
    fetcher: &dyn HttpFetcher,
    ext_raw: &str,
    cancel: CancellationToken,
) -> Option<String> {
    if is_http_url_any(ext_raw) {
        let fetched = tokio::time::timeout(
            Duration::from_secs(5),
            fetcher.get_text(ext_raw, &[], cancel),
        )
        .await;
        if let Ok(Ok(body)) = fetched {
            let trimmed = body.trim();
            if !trimmed.is_empty() {
                if let Ok(val) = serde_json::from_str::<serde_json::Value>(trimmed) {
                    if let Ok(compact) = serde_json::to_string(&val) {
                        return Some(compact);
                    }
                }
                return Some(trimmed.to_string());
            }
        }
        return None;
    }
    if (ext_raw.starts_with('{') || ext_raw.starts_with('['))
        && let Ok(val) = serde_json::from_str::<serde_json::Value>(ext_raw)
        && let Ok(compact) = serde_json::to_string(&val)
    {
        return Some(compact);
    }
    None
}

fn is_http_url_any(raw: &str) -> bool {
    (raw.len() >= 7 && raw[..7].eq_ignore_ascii_case("http://"))
        || (raw.len() >= 8 && raw[..8].eq_ignore_ascii_case("https://"))
}

fn timeout_from_ms(ms: u64) -> Option<Duration> {
    (ms > 0).then(|| Duration::from_millis(ms))
}

#[cfg(feature = "js-runtime")]
fn is_http_url(raw: &str) -> bool {
    (raw.len() >= 7 && raw[..7].eq_ignore_ascii_case("http://"))
        || (raw.len() >= 8 && raw[..8].eq_ignore_ascii_case("https://"))
}

#[cfg(feature = "js-runtime")]
fn strip_file_scheme(raw: &str) -> Option<&str> {
    if raw.len() >= 7 && raw[..7].eq_ignore_ascii_case("file://") {
        Some(&raw[7..])
    } else {
        None
    }
}

#[cfg(test)]
mod tests {
    use std::net::{IpAddr, Ipv4Addr, SocketAddr};

    use iris_model::{ConfigCandidate, ConfigDocumentKind, SiteDescriptor, SourceProtocol};

    use super::*;
    use crate::tests::{MockRouterFetcher, TestPlatform, make_core, make_core_with_fetcher};

    fn make_site(key: &str, protocol: SourceProtocol, api: &str) -> SiteDescriptor {
        SiteDescriptor {
            key: key.to_string(),
            name: key.to_string(),
            raw_type: 3,
            protocol,
            api: api.to_string(),
            play_url: None,
            ext: Some("ext-demo".to_string()),
            searchable: true,
            quick_search: true,
            filterable: true,
            changeable: true,
            enabled: true,
            support_reason: None,
            jar: None,
            player_type: None,
            timeout_sec: None,
            click: None,
        }
    }

    fn make_candidate_with_site(site: SiteDescriptor) -> ConfigCandidate {
        ConfigCandidate {
            source_url: "https://cfg.example.invalid/test.json".to_string(),
            kind: ConfigDocumentKind::TvboxConfig,
            repos: Vec::new(),
            sites: vec![site],
            parses: Vec::new(),
            lives: Vec::new(),
            spider: None,
            wallpaper: None,
            warnings: Vec::new(),
            flags: Vec::new(),
        }
    }

    #[test]
    fn strip_tvbox_spider_spec_extracts_clean_url_and_md5() {
        assert_eq!(
            strip_tvbox_spider_spec("https://cdn.example.invalid/spider.jar;md5;abcdef0123456789"),
            ("https://cdn.example.invalid/spider.jar".to_string(), Some("abcdef0123456789".to_string()))
        );
        assert_eq!(
            strip_tvbox_spider_spec("img+https://cdn.example.invalid/cover.png;md5;11223344"),
            ("https://cdn.example.invalid/cover.png".to_string(), Some("11223344".to_string()))
        );
        assert_eq!(
            strip_tvbox_spider_spec("  https://cdn.example.invalid/s.jar;MD5;DEADbeef;extra=1  "),
            ("https://cdn.example.invalid/s.jar".to_string(), Some("DEADbeef".to_string()))
        );
        assert_eq!(
            strip_tvbox_spider_spec("https://cdn.example.invalid/spider.jar"),
            ("https://cdn.example.invalid/spider.jar".to_string(), None)
        );
        assert_eq!(
            strip_tvbox_spider_spec("https://cdn.example.invalid/spider.jar;md5;   "),
            ("https://cdn.example.invalid/spider.jar".to_string(), None)
        );
    }

    #[tokio::test]
    async fn spider_js_site_home_executes_via_js_spider_adapter() {
        let js_source = r#"
            function home(ext) {
                return JSON.stringify({
                    class: [{ type_id: "1", type_name: "科幻" }],
                    list: [{ vod_id: "js-1", vod_name: "星际漫游", vod_remarks: "4K" }]
                });
            }
        "#;
        let fetcher = MockRouterFetcher::new(move |url| {
            if url == "https://cdn.example.invalid/spiders/demo.js" {
                Ok(js_source.to_string())
            } else {
                Err(IrisError::Network(format!("unexpected url: {url}")))
            }
        });
        let core = make_core_with_fetcher(TestPlatform::desktop(), fetcher);

        let site = make_site(
            "demo_js",
            SourceProtocol::SpiderJs,
            "https://cdn.example.invalid/spiders/demo.js",
        );
        core.activate_config(
            "cfg-js".to_string(),
            "JS Config".to_string(),
            make_candidate_with_site(site),
            1_000,
        )
        .expect("activate js config");

        let home = core.site_home("demo_js").await.expect("js site_home");
        assert_eq!(home.categories.len(), 1);
        assert_eq!(home.categories[0].name, "科幻");
        assert_eq!(home.recommendations.len(), 1);
        assert_eq!(home.recommendations[0].title, "星际漫游");
        assert_eq!(home.recommendations[0].media_key.item_id, "js-1");
    }

    #[tokio::test]
    async fn spider_js_script_is_cached_and_cleared_on_config_update() {
        use std::sync::atomic::{AtomicUsize, Ordering};

        let fetch_count = Arc::new(AtomicUsize::new(0));
        let fetch_count_ref = Arc::clone(&fetch_count);
        let js_source = r#"
            function home(ext) {
                return JSON.stringify({
                    class: [{ type_id: "1", type_name: "缓存测试" }],
                    list: []
                });
            }
        "#;
        let fetcher = MockRouterFetcher::new(move |url| {
            if url == "https://cdn.example.invalid/spiders/cached.js" {
                fetch_count_ref.fetch_add(1, Ordering::SeqCst);
                Ok(js_source.to_string())
            } else {
                Err(IrisError::Network(format!("unexpected url: {url}")))
            }
        });
        let core = make_core_with_fetcher(TestPlatform::desktop(), fetcher);

        let site = make_site(
            "cached_js",
            SourceProtocol::SpiderJs,
            "https://cdn.example.invalid/spiders/cached.js",
        );
        core.activate_config(
            "cfg-js-cache".to_string(),
            "JS Cache Config".to_string(),
            make_candidate_with_site(site),
            1_000,
        )
        .expect("activate js cache config");

        let _ = core.site_home("cached_js").await.expect("first js site_home");
        let _ = core.site_home("cached_js").await.expect("second js site_home");
        assert_eq!(
            fetch_count.load(Ordering::SeqCst),
            1,
            "second call should reuse cached JS spider source"
        );

        core.set_plugin_host_config(PluginHostRuntimeConfig::default());
        let _ = core.site_home("cached_js").await.expect("third js site_home");
        assert_eq!(
            fetch_count.load(Ordering::SeqCst),
            2,
            "updating plugin host config should invalidate cached JS spider source"
        );
    }

    #[tokio::test]
    async fn iris_native_site_home_executes_via_iris_native_adapter() {
        let fetcher = MockRouterFetcher::new(|url| {
            if url == "https://native.example.invalid/api/v1/home" {
                Ok(r#"{
                    "categories": [{"id": "movie", "name": "电影"}],
                    "filters": {},
                    "recommendations": [{"id": "n-1", "title": "深空回响", "remarks": "HDR"}]
                }"#
                .to_string())
            } else {
                Err(IrisError::Network(format!("unexpected url: {url}")))
            }
        });
        let core = make_core_with_fetcher(TestPlatform::desktop(), fetcher);

        let site = make_site(
            "demo_native",
            SourceProtocol::IrisNative,
            "https://native.example.invalid/api",
        );
        core.activate_config(
            "cfg-native".to_string(),
            "Native Config".to_string(),
            make_candidate_with_site(site),
            1_000,
        )
        .expect("activate native config");

        let home = core
            .site_home("demo_native")
            .await
            .expect("native site_home");
        assert_eq!(home.categories.len(), 1);
        assert_eq!(home.categories[0].id, "movie");
        assert_eq!(home.recommendations.len(), 1);
        assert_eq!(home.recommendations[0].title, "深空回响");
    }

    #[tokio::test]
    async fn unconfigured_plugin_hosts_return_clear_not_supported_error() {
        let core = make_core();
        let jar_site = make_site("jar_site", SourceProtocol::SpiderJar, "csp_Demo");
        core.activate_config(
            "cfg-jar".to_string(),
            "Jar Config".to_string(),
            make_candidate_with_site(jar_site),
            1_000,
        )
        .expect("activate jar config");

        let err = core
            .site_home("jar_site")
            .await
            .expect_err("unconfigured jar host must fail");
        assert!(
            matches!(err, IrisError::NotSupported(ref msg) if msg.contains("plugin host not configured for")),
            "unexpected error: {err:?}"
        );
    }

    #[tokio::test]
    async fn start_lan_server_binds_and_shuts_down_cleanly() {
        let core = make_core();
        let bind_addr = SocketAddr::new(IpAddr::V4(Ipv4Addr::LOCALHOST), 0);
        let (addr, handle) = core
            .start_lan_server(bind_addr, "Irisoptic Test".to_string())
            .await
            .expect("start lan server");
        assert_ne!(addr.port(), 0);
        handle.shutdown_and_wait().await;
    }

    #[tokio::test]
    async fn probe_stream_candidate_forwards_to_iris_probe() {
        let fetcher = MockRouterFetcher::new(|url| {
            if url.ends_with("/index.m3u8") {
                Ok("#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6.0,\nseg0.ts\n#EXT-X-ENDLIST\n"
                    .to_string())
            } else if url.ends_with("/seg0.ts") {
                Ok("ts-bytes".to_string())
            } else {
                Err(IrisError::Network(format!("unexpected url: {url}")))
            }
        });
        let core = make_core_with_fetcher(TestPlatform::desktop(), fetcher);
        let candidate = StreamCandidate {
            id: "c1".to_string(),
            url: "https://cdn.example.invalid/live/index.m3u8".to_string(),
            headers: Vec::new(),
            is_hdr: false,
            codec_hint: None,
            bitrate_kbps: None,
        };
        let probe = core
            .probe_stream_candidate(&candidate)
            .await
            .expect("probe stream candidate");
        assert!(probe.record.manifest_ok);
        assert!(probe.record.first_segment_ok);
        assert_eq!(probe.segment_count, 1);
    }
}
