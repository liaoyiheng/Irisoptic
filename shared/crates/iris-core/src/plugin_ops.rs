use std::net::SocketAddr;
#[cfg(feature = "js-runtime")]
use std::path::Path;
use std::path::PathBuf;
use std::sync::Arc;
use std::time::Duration;

use iris_lan::{LanServer, LanServerHandle};
use iris_model::{IrisError, SiteDescriptor, SourceProtocol};
use iris_plugin_ipc::{IpcSpiderAdapter, IpcSpiderConfig, PluginLaunchSpec, PluginProcessClient};
use iris_probe::{HlsProbeResult, StreamCandidate, probe_hls_manifest};
#[cfg(feature = "js-runtime")]
use iris_script::{JsRuntimeConfig, JsSpiderAdapter};
use iris_source::{HttpSourceAdapter, IrisNativeAdapter, SourceAdapter};
use tokio_util::sync::CancellationToken;

use crate::{IrisCore, plugin_cache};

const DEFAULT_SPIDER_TIMEOUT_MS: u64 = 15_000;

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
}

/// Strips TVBox spider metadata suffixes such as `https://.../spider.jar;md5;abcdef...`
/// into `(clean_url, expected_md5)`.
pub fn strip_tvbox_spider_spec(raw: &str) -> (String, Option<String>) {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return (String::new(), None);
    }

    let mut parts = trimmed.split(';');
    let clean_url = parts.next().unwrap_or_default().trim().to_string();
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
    }

    /// Returns a snapshot of the currently configured plugin host runtime config.
    pub fn plugin_host_config(&self) -> PluginHostRuntimeConfig {
        self.plugin_hosts
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner())
            .config
            .clone()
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
        match site.protocol {
            SourceProtocol::CmsXml | SourceProtocol::CmsJson | SourceProtocol::Type4Http => {
                let adapter = HttpSourceAdapter::new(config_id, site, Arc::clone(&self.fetcher))?;
                Ok(Arc::new(adapter))
            }
            SourceProtocol::IrisNative => {
                let adapter = IrisNativeAdapter::new(config_id, site, Arc::clone(&self.fetcher))?;
                Ok(Arc::new(adapter))
            }
            SourceProtocol::SpiderJs => {
                #[cfg(feature = "js-runtime")]
                {
                    let script_source = self.load_js_spider_source(&site.api, cancel).await?;
                    let timeout_ms = self.spider_timeout_ms();
                    let mut js_cfg = JsRuntimeConfig::default();
                    if timeout_ms > 0 {
                        js_cfg.timeout_ms = timeout_ms;
                    }
                    Ok(Arc::new(JsSpiderAdapter::new(
                        config_id,
                        site,
                        script_source,
                        Arc::clone(&self.fetcher),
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
                let (client, timeout) = self.jar_host_client(&site.key)?;
                let raw_plugin = spider_spec
                    .filter(|s| !s.trim().is_empty())
                    .unwrap_or(site.api.as_str());
                let (clean_plugin, _) = strip_tvbox_spider_spec(raw_plugin);
                let cache_dir = self.plugin_cache_dir();
                let plugin_path = plugin_cache::resolve_remote_plugin_path(
                    self.fetcher.as_ref(),
                    cache_dir.as_deref(),
                    &clean_plugin,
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
                let (client, timeout) = self.py_host_client(&site.key)?;
                let raw_plugin = if site.api.trim().is_empty() {
                    spider_spec.unwrap_or_default()
                } else {
                    site.api.as_str()
                };
                let (clean_plugin, _) = strip_tvbox_spider_spec(raw_plugin);
                let cache_dir = self.plugin_cache_dir();
                let plugin_path = plugin_cache::resolve_remote_plugin_path(
                    self.fetcher.as_ref(),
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
        &self,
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
            return self.fetcher.get_text(&clean_url, &[], cancel).await;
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
    fn spider_timeout_ms(&self) -> u64 {
        self.plugin_hosts
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner())
            .config
            .spider_timeout_ms
    }

    fn plugin_cache_dir(&self) -> Option<PathBuf> {
        self.plugin_hosts
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner())
            .config
            .cache_dir
            .clone()
    }

    fn jar_host_client(
        &self,
        site_key: &str,
    ) -> Result<(Arc<PluginProcessClient>, Option<Duration>), IrisError> {
        let mut guard = self
            .plugin_hosts
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        let timeout = timeout_from_ms(guard.config.spider_timeout_ms);
        if let Some(client) = &guard.jar_client {
            return Ok((Arc::clone(client), timeout));
        }
        let Some(spec) = guard.config.jar_host_cmd.clone() else {
            return Err(IrisError::NotSupported(format!(
                "plugin host not configured for SpiderJar site '{site_key}'"
            )));
        };
        let client = Arc::new(PluginProcessClient::new(spec));
        guard.jar_client = Some(Arc::clone(&client));
        Ok((client, timeout))
    }

    fn py_host_client(
        &self,
        site_key: &str,
    ) -> Result<(Arc<PluginProcessClient>, Option<Duration>), IrisError> {
        let mut guard = self
            .plugin_hosts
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
        }
    }

    #[test]
    fn strip_tvbox_spider_spec_extracts_clean_url_and_md5() {
        assert_eq!(
            strip_tvbox_spider_spec("https://cdn.example.invalid/spider.jar;md5;abcdef0123456789"),
            ("https://cdn.example.invalid/spider.jar".to_string(), Some("abcdef0123456789".to_string()))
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
