use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use iris_model::{HeaderEntry, IrisError};
use iris_net::{BoxFuture, HttpErrorKind, HttpFetcher, RichHttpRequest, RichHttpResponse};
use iris_store::IrisStore;
use sha2::{Digest, Sha256};
use tokio_util::sync::CancellationToken;

use crate::tests::{MemorySecureStore, TestPlatform};
use crate::{IrisCore, PluginHostRuntimeConfig};

#[path = "source_pack_bench_tests.rs"]
mod bench_tests;

static TEMP_SEQ: AtomicUsize = AtomicUsize::new(1);

pub(super) struct TestTempDir(PathBuf);

impl TestTempDir {
    pub(super) fn new() -> Self {
        let seq = TEMP_SEQ.fetch_add(1, Ordering::Relaxed);
        let nanos = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_nanos())
            .unwrap_or(0);
        let path = std::env::temp_dir().join(format!(
            "irisoptic_sp_test_{}_{}_{}",
            std::process::id(),
            nanos,
            seq
        ));
        std::fs::create_dir_all(&path).expect("create test temp dir");
        Self(path)
    }

    pub(super) fn path(&self) -> &Path {
        &self.0
    }
}

impl Drop for TestTempDir {
    fn drop(&mut self) {
        let _ = std::fs::remove_dir_all(&self.0);
    }
}

#[derive(Clone)]
pub(super) struct MockRoute {
    pub status: u16,
    pub etag: Option<String>,
    pub body: Vec<u8>,
}

pub(super) struct MockSourcePackFetcher {
    routes: Mutex<HashMap<String, MockRoute>>,
    hits: Mutex<HashMap<String, usize>>,
    delay: Duration,
    last_http_headers: Mutex<Vec<HeaderEntry>>,
    cancelled_http_count: AtomicUsize,
}

impl MockSourcePackFetcher {
    pub(super) fn new(delay: Duration) -> Arc<Self> {
        Arc::new(Self {
            routes: Mutex::new(HashMap::new()),
            hits: Mutex::new(HashMap::new()),
            delay,
            last_http_headers: Mutex::new(Vec::new()),
            cancelled_http_count: AtomicUsize::new(0),
        })
    }

    pub(super) fn set_route(&self, url: &str, status: u16, etag: Option<&str>, body: Vec<u8>) {
        self.routes.lock().expect("routes").insert(
            url.to_string(),
            MockRoute {
                status,
                etag: etag.map(ToOwned::to_owned),
                body,
            },
        );
    }

    pub(super) fn hit_count(&self, url: &str) -> usize {
        *self.hits.lock().expect("hits").get(url).unwrap_or(&0)
    }

    pub(super) fn last_headers(&self) -> Vec<HeaderEntry> {
        self.last_http_headers.lock().expect("headers").clone()
    }
}

impl HttpFetcher for MockSourcePackFetcher {
    fn get_text<'a>(
        &'a self,
        url: &'a str,
        _headers: &'a [HeaderEntry],
        _cancel: CancellationToken,
    ) -> BoxFuture<'a, Result<String, IrisError>> {
        let route = self.routes.lock().expect("routes").get(url).cloned();
        let url_owned = url.to_string();
        Box::pin(async move {
            match route {
                Some(r) => String::from_utf8(r.body).map_err(|e| IrisError::Parse(e.to_string())),
                None => Err(IrisError::Network(format!("missing route: {url_owned}"))),
            }
        })
    }

    fn send_rich_request<'a>(
        &'a self,
        req: RichHttpRequest,
        cancel: CancellationToken,
    ) -> BoxFuture<'a, RichHttpResponse> {
        let delay = self.delay;
        Box::pin(async move {
            if !delay.is_zero() && req.url.contains("mock-api.test/") {
                tokio::select! {
                    _ = cancel.cancelled() => {
                        self.cancelled_http_count.fetch_add(1, Ordering::Relaxed);
                        return RichHttpResponse {
                            status: 0,
                            url: req.url,
                            headers: Vec::new(),
                            set_cookies: Vec::new(),
                            body: Vec::new(),
                            truncated: false,
                            error_kind: Some(HttpErrorKind::Cancelled),
                            error_message: Some("cancelled".to_string()),
                        };
                    }
                    _ = tokio::time::sleep(delay) => {}
                }
            }
            if req.url.contains("mock-api.test/") {
                let body = format!(r#"{{"items":[{{"vod_id":"v1","vod_name":"{}"}}]}}"#, req.url);
                return RichHttpResponse {
                    status: 200,
                    url: req.url,
                    headers: Vec::new(),
                    set_cookies: Vec::new(),
                    body: body.into_bytes(),
                    truncated: false,
                    error_kind: None,
                    error_message: None,
                };
            }

            *self.hits.lock().expect("hits").entry(req.url.clone()).or_insert(0) += 1;
            *self.last_http_headers.lock().expect("headers") = req.headers.clone();

            let route = self.routes.lock().expect("routes").get(&req.url).cloned();
            let Some(route) = route else {
                return RichHttpResponse {
                    status: 404,
                    url: req.url,
                    headers: Vec::new(),
                    set_cookies: Vec::new(),
                    body: Vec::new(),
                    truncated: false,
                    error_kind: None,
                    error_message: None,
                };
            };

            let if_none_match = req
                .headers
                .iter()
                .find(|h| h.name.eq_ignore_ascii_case("if-none-match"))
                .map(|h| h.value.as_str());
            if let (Some(expected), Some(actual)) = (route.etag.as_deref(), if_none_match) {
                if expected == actual {
                    return RichHttpResponse {
                        status: 304,
                        url: req.url,
                        headers: vec![HeaderEntry {
                            name: "ETag".to_string(),
                            value: expected.to_string(),
                        }],
                        set_cookies: Vec::new(),
                        body: Vec::new(),
                        truncated: false,
                        error_kind: None,
                        error_message: None,
                    };
                }
            }

            let mut headers = Vec::new();
            if let Some(etag) = route.etag {
                headers.push(HeaderEntry {
                    name: "ETag".to_string(),
                    value: etag,
                });
            }
            RichHttpResponse {
                status: route.status,
                url: req.url,
                headers,
                set_cookies: Vec::new(),
                body: route.body,
                truncated: false,
                error_kind: None,
                error_message: None,
            }
        })
    }
}

pub(super) fn sha256_hex(bytes: &[u8]) -> String {
    let digest = Sha256::digest(bytes);
    let mut out = String::with_capacity(digest.len() * 2);
    for b in digest {
        use std::fmt::Write;
        let _ = write!(&mut out, "{b:02x}");
    }
    out
}

pub(super) fn build_test_core(fetcher: Arc<MockSourcePackFetcher>) -> (IrisCore, TestTempDir, Arc<IrisStore>) {
    let dir = TestTempDir::new();
    let store = Arc::new(IrisStore::open_in_memory().expect("in-memory store"));
    let core = IrisCore::with_dependencies(
        Arc::clone(&store),
        fetcher,
        TestPlatform::desktop(),
        Arc::new(MemorySecureStore::default()),
    );
    core.set_plugin_host_config(PluginHostRuntimeConfig {
        cache_dir: Some(dir.path().to_path_buf()),
        ..PluginHostRuntimeConfig::default()
    });
    (core, dir, store)
}

pub(super) fn make_manifest_json(
    version: &str,
    host_api_version: u32,
    min_host_version: &str,
    bundle_url: &str,
    bundle_bytes: &[u8],
    sites_url: &str,
    sites_bytes: &[u8],
    sites_version: &str,
) -> Vec<u8> {
    serde_json::json!({
        "schemaVersion": 1,
        "packId": "official-pack",
        "name": "Official Sources",
        "version": version,
        "minHostVersion": min_host_version,
        "hostApiVersion": host_api_version,
        "bundle": {
            "url": bundle_url,
            "sha256": sha256_hex(bundle_bytes),
            "size": bundle_bytes.len()
        },
        "sitesConfig": {
            "url": sites_url,
            "sha256": sha256_hex(sites_bytes),
            "version": sites_version
        },
        "pans": ["quark", "uc", "aliyun"]
    })
    .to_string()
    .into_bytes()
}

pub(super) const TEST_BUNDLE_JS: &str = r#"
(function (g) {
  var state = { sites: [] };
  g.__IRIS_SOURCES__ = {
    init: async function (cfg) { state.sites = JSON.parse(cfg).sites || []; },
    getCapabilities: function () {
      return [{
        id: "quark", name: "Quark", supportsCleanup: true,
        fields: [{ key: "cookie", label: "Cookie", type: "password", required: true, placeholder: "", helpText: "" }]
      }];
    },
    getSites: function () { return state.sites; },
    verifyPanCreds: async function (pan, creds) {
      var ok = !!(creds && creds.cookie);
      return { valid: ok, nickname: ok ? "alice" : null, isVip: ok, error_code: ok ? null : "PAN_AUTH_REQUIRED", message: ok ? "ok" : "need cookie" };
    },
    cleanupPanTemp: async function (pan, creds) {
      return { deleted_count: creds && creds.cookie ? 4 : 0, freed_bytes: 8192 };
    },
    home: async function (siteKey) {
      return { class: [{ type_id: "1", type_name: "Movies" }], list: [{ vod_id: "h1", vod_name: siteKey + "-home" }] };
    },
    category: async function (siteKey, tid, pg) {
      return { page: pg, pagecount: 2, list: [{ vod_id: "c1", vod_name: siteKey + ":" + tid }] };
    },
    search: async function (siteKey, wd, pg) {
      await irisHost.http({ url: "https://mock-api.test/" + siteKey + "?q=" + encodeURIComponent(wd) });
      return { page: pg, pagecount: 1, list: [{ vod_id: "s1", vod_name: siteKey + ":" + wd }] };
    },
    detail: async function (siteKey, ids, creds) {
      var keys = Object.keys(creds || {}).sort().join(",");
      if (siteKey === "q2_partial") {
        return {
          list: [{ vod_id: ids[0], vod_name: "Partial|" + keys, vod_play_from: "LineA", vod_play_url: "EP1$tok1" }],
          error_code: "PAN_AUTH_REQUIRED", pan: "quark", message: "need quark login"
        };
      }
      return {
        list: [{ vod_id: ids[0], vod_name: "Movie|" + keys, vod_play_from: "QuarkLine", vod_play_url: "EP1$ok_tok" }]
      };
    },
    play: async function (siteKey, flag, token, creds) {
      var keys = Object.keys(creds || {}).sort().join(",");
      if (token === "err_expired") {
        return { error_code: "PAN_AUTH_EXPIRED", pan: "quark", message: "cookie expired" };
      }
      if (token === "err_quota") {
        return { error_code: "PAN_QUOTA_FULL", pan: "quark", message: "quota exceeded" };
      }
      return {
        parse: 0,
        url: ["4K", "https://cdn.test/4k.m3u8?keys=" + keys + "@Referer=https://ref.test/", "1080P", "https://cdn.test/1080.m3u8"],
        header: { "User-Agent": "IrisTest/1.0" },
        format: "hls"
      };
    }
  };
})(globalThis);
"#;

pub(super) fn test_sites_json(tag: &str) -> Vec<u8> {
    serde_json::json!({
        "sites": [
            {
                "key": "quark_site",
                "name": format!("Quark Site {tag}"),
                "searchable": true,
                "quickSearch": true,
                "filterable": true,
                "irisMeta": { "requiredPans": ["quark"], "enabled": true }
            },
            {
                "key": "q2_partial",
                "name": "Partial Site",
                "searchable": false,
                "irisMeta": { "requiredPans": ["quark"], "enabled": true }
            }
        ]
    })
    .to_string()
    .into_bytes()
}

#[tokio::test]
async fn manifest_validation_etag_304_and_bundle_reuse() {
    let fetcher = MockSourcePackFetcher::new(Duration::ZERO);
    let (core, _dir, _store) = build_test_core(Arc::clone(&fetcher));
    let manifest_url = "https://pack.test/v1/manifest.json";
    let bundle_bytes = TEST_BUNDLE_JS.as_bytes();
    let sites_v1 = test_sites_json("v1");

    // Reject hostApiVersion: 2
    let bad_api_manifest = make_manifest_json(
        "1.0.0", 2, "0.1.0", "../bundle.js", bundle_bytes, "sites.json", &sites_v1, "s1",
    );
    fetcher.set_route(manifest_url, 200, Some("\"e0\""), bad_api_manifest);
    let err = core.install_or_update_source_pack(manifest_url).await.unwrap_err();
    assert!(matches!(err, IrisError::InvalidInput(_)));

    // Reject tampered SHA-256
    let mut bad_sha_manifest: serde_json::Value = serde_json::from_slice(&make_manifest_json(
        "1.0.0", 1, "0.1.0", "../bundle.js", bundle_bytes, "sites.json", &sites_v1, "s1",
    )).unwrap();
    bad_sha_manifest["bundle"]["sha256"] = serde_json::json!("0000deadbeef");
    fetcher.set_route(manifest_url, 200, Some("\"e0\""), bad_sha_manifest.to_string().into_bytes());
    fetcher.set_route("https://pack.test/bundle.js", 200, None, bundle_bytes.to_vec());
    fetcher.set_route("https://pack.test/v1/sites.json", 200, None, sites_v1.clone());
    assert!(core.install_or_update_source_pack(manifest_url).await.is_err());

    // Valid install with minHostVersion 9.9.9 -> warning emitted, still loads
    let valid_manifest = make_manifest_json(
        "1.0.0", 1, "9.9.9", "../bundle.js", bundle_bytes, "sites.json", &sites_v1, "s1",
    );
    fetcher.set_route(manifest_url, 200, Some("\"etag-1\""), valid_manifest);
    let status = core.install_or_update_source_pack(manifest_url).await.expect("install v1");
    assert!(status.installed);
    assert_eq!(status.version, "1.0.0");
    assert_eq!(status.enabled_site_count, 2);
    assert!(status.host_version_warning.is_some());
    let bundle_hits_after_v1 = fetcher.hit_count("https://pack.test/bundle.js");
    assert_eq!(bundle_hits_after_v1, 2);

    // ETag 304 hit: no re-fetch of bundle or sites
    let status_304 = core.check_source_pack_update().await.expect("check 304");
    assert_eq!(status_304.version, "1.0.0");
    assert!(fetcher.last_headers().iter().any(|h| h.name == "If-None-Match" && h.value == "\"etag-1\""));
    assert_eq!(fetcher.hit_count("https://pack.test/bundle.js"), bundle_hits_after_v1);
    assert_eq!(fetcher.hit_count("https://pack.test/v1/sites.json"), 1);

    // Sites-only hot update: same bundle sha256 reuses local bundle.js
    let sites_v2 = test_sites_json("v2");
    let hot_manifest = make_manifest_json(
        "1.0.1", 1, "0.1.0", "../bundle.js", bundle_bytes, "sites_v2.json", &sites_v2, "s2",
    );
    fetcher.set_route(manifest_url, 200, Some("\"etag-2\""), hot_manifest);
    fetcher.set_route("https://pack.test/v1/sites_v2.json", 200, None, sites_v2);
    let status_v2 = core.install_or_update_source_pack(manifest_url).await.expect("hot update");
    assert_eq!(status_v2.version, "1.0.1");
    assert_eq!(status_v2.sites_version, "s2");
    assert_eq!(fetcher.hit_count("https://pack.test/bundle.js"), bundle_hits_after_v1);
    assert_eq!(fetcher.hit_count("https://pack.test/v1/sites_v2.json"), 1);
}

#[tokio::test]
async fn failed_update_rolls_back_and_preserves_previous_version() {
    let fetcher = MockSourcePackFetcher::new(Duration::ZERO);
    let (core, dir, store) = build_test_core(Arc::clone(&fetcher));
    let manifest_url = "https://pack.test/manifest.json";
    let sites = test_sites_json("v1");
    let m1 = make_manifest_json("1.0.0", 1, "0.1.0", "b1.js", TEST_BUNDLE_JS.as_bytes(), "s.json", &sites, "s1");
    fetcher.set_route(manifest_url, 200, Some("\"v1\""), m1);
    fetcher.set_route("https://pack.test/b1.js", 200, None, TEST_BUNDLE_JS.as_bytes().to_vec());
    fetcher.set_route("https://pack.test/s.json", 200, None, sites.clone());
    core.install_or_update_source_pack(manifest_url).await.expect("v1 install");

    let bad_bundle = b"globalThis.__IRIS_SOURCES__ = { init: function() { throw new Error('boom'); } };";
    let m2 = make_manifest_json("1.1.0", 1, "0.1.0", "b2.js", bad_bundle, "s.json", &sites, "s1");
    fetcher.set_route(manifest_url, 200, Some("\"v2\""), m2);
    fetcher.set_route("https://pack.test/b2.js", 200, None, bad_bundle.to_vec());

    let err = core.install_or_update_source_pack(manifest_url).await.unwrap_err();
    assert!(err.to_string().contains("boom"));
    let st = core.source_pack_status();
    assert!(st.installed);
    assert_eq!(st.version, "1.0.0");
    assert!(st.last_error.is_some());
    assert!(!dir.path().join("source_packs/official-pack/1.1.0").exists());
    assert!(dir.path().join("source_packs/official-pack/1.0.0/bundle.js").exists());

    // Restore from persisted disk cache on a fresh IrisCore sharing store
    let core2 = IrisCore::with_dependencies(
        Arc::clone(&store),
        fetcher,
        TestPlatform::desktop(),
        Arc::new(MemorySecureStore::default()),
    );
    let restored = core2.restore_cached_source_pack().await.expect("restore v1");
    assert!(restored.installed);
    assert_eq!(restored.version, "1.0.0");
}
