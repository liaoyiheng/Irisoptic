use std::collections::BTreeMap;
use std::sync::{Arc, Mutex};

use iris_model::{
    ConfigCandidate, ConfigDocumentKind, EpisodeItem, HeaderEntry, IrisError, MediaKey,
    PanErrorCode, ResolveOutcome, SiteDescriptor, SourceProtocol, WatchHistoryRecord,
};
use iris_net::{
    BoxFuture, HttpErrorKind, HttpFetcher, HttpRequest, HttpResponse, RichHttpRequest,
    RichHttpResponse,
};
use iris_pan::driver::decode_pan_token;
use iris_store::IrisStore;
use serde_json::{Value, json};
use tokio_util::sync::CancellationToken;

use crate::IrisCore;
use crate::pan_creds_ops::read_pan_creds_map;
use crate::tests::{MemorySecureStore, TestPlatform};

struct MockPanHttpFetcher {
    handler: Box<dyn Fn(&HttpRequest) -> HttpResponse + Send + Sync>,
    seen_urls: Mutex<Vec<String>>,
}

impl MockPanHttpFetcher {
    fn new<F>(handler: F) -> Arc<Self>
    where
        F: Fn(&HttpRequest) -> HttpResponse + Send + Sync + 'static,
    {
        Arc::new(Self { handler: Box::new(handler), seen_urls: Mutex::new(Vec::new()) })
    }

    fn urls(&self) -> Vec<String> {
        self.seen_urls.lock().expect("seen_urls").clone()
    }
}

impl HttpFetcher for MockPanHttpFetcher {
    fn get_text<'a>(&'a self, url: &'a str, _: &'a [HeaderEntry], cancel: CancellationToken) -> BoxFuture<'a, Result<String, IrisError>> {
        let req = HttpRequest { method: "GET".into(), url: url.into(), headers: Vec::new(), body: None, timeout_ms: Some(5_000), follow_redirects: true };
        let resp = (self.handler)(&req);
        self.seen_urls.lock().expect("seen_urls").push(url.to_string());
        Box::pin(async move {
            if cancel.is_cancelled() { return Err(IrisError::Cancelled); }
            if resp.status >= 400 { return Err(IrisError::Network(format!("HTTP {}", resp.status))); }
            String::from_utf8(resp.body).map_err(|e| IrisError::Parse(e.to_string()))
        })
    }

    fn send_request<'a>(&'a self, req: HttpRequest, cancel: CancellationToken) -> BoxFuture<'a, Result<HttpResponse, IrisError>> {
        self.seen_urls.lock().expect("seen_urls").push(req.url.clone());
        let resp = (self.handler)(&req);
        Box::pin(async move {
            if cancel.is_cancelled() { return Err(IrisError::Cancelled); }
            Ok(resp)
        })
    }

    fn send_rich_request<'a>(&'a self, req: RichHttpRequest, cancel: CancellationToken) -> BoxFuture<'a, RichHttpResponse> {
        self.seen_urls.lock().expect("seen_urls").push(req.url.clone());
        let http_req = HttpRequest { method: req.method, url: req.url.clone(), headers: req.headers, body: req.body, timeout_ms: req.timeout_ms, follow_redirects: req.follow_redirects };
        let resp = (self.handler)(&http_req);
        Box::pin(async move {
            if cancel.is_cancelled() {
                return RichHttpResponse { status: 0, url: req.url, headers: Vec::new(), set_cookies: Vec::new(), body: Vec::new(), truncated: false, error_kind: Some(HttpErrorKind::Cancelled), error_message: Some("cancelled".into()) };
            }
            RichHttpResponse { status: resp.status, url: req.url, headers: resp.headers, set_cookies: Vec::new(), body: resp.body, truncated: false, error_kind: None, error_message: None }
        })
    }
}

fn json_http(status: u16, body: Value) -> HttpResponse {
    HttpResponse { status, headers: Vec::new(), body: serde_json::to_vec(&body).unwrap_or_default() }
}

fn build_core(fetcher: Arc<dyn HttpFetcher>) -> (IrisCore, Arc<IrisStore>, Arc<MemorySecureStore>) {
    let store = Arc::new(IrisStore::open_in_memory().expect("in-memory store"));
    let secure_store = Arc::new(MemorySecureStore::default());
    let core = IrisCore::with_dependencies(Arc::clone(&store), fetcher, TestPlatform::desktop(), Arc::clone(&secure_store) as Arc<dyn crate::SecureStore>);
    (core, store, secure_store)
}

fn quark_mock_handler(req: &HttpRequest) -> HttpResponse {
    if req.url.contains("/share/sharepage/token") {
        json_http(200, json!({ "code": 0, "data": { "stoken": "stk_demo" } }))
    } else if req.url.contains("/share/sharepage/detail") {
        json_http(200, json!({ "code": 0, "data": { "list": [{ "fid": "qf_1", "file_name": "S01E01.mp4", "dir": false, "size": 4096, "share_fid_token": "qftok_1", "pdir_fid": "0" }] } }))
    } else if req.url.contains("/file/sort") && req.url.contains("pdir_fid=0") {
        json_http(200, json!({ "code": 0, "data": { "list": [{ "fid": "q_temp", "file_name": "IrisopticTemp", "dir": true }] } }))
    } else if req.url.contains("/file/sort") && req.url.contains("pdir_fid=q_temp") {
        json_http(200, json!({ "code": 0, "data": { "list": [] } }))
    } else if req.url.contains("/share/sharepage/save") {
        json_http(200, json!({ "code": 0, "data": { "task_id": "t_save" } }))
    } else if req.url.contains("/task") {
        json_http(200, json!({ "code": 0, "data": { "status": 2, "save_as": { "save_as_top_fids": ["saved_q1"] } } }))
    } else if req.url.contains("/file/download") {
        json_http(200, json!({ "code": 0, "data": [{ "download_url": "https://cdn.quark.test/raw.mp4" }] }))
    } else if req.url.contains("/file/v2/play") {
        json_http(200, json!({ "code": 0, "data": { "video_list": [{ "resolution": "super", "video_info": { "url": "https://hls.quark.test/1080.m3u8" } }, { "resolution": "high", "video_info": { "url": "https://hls.quark.test/720.m3u8" } }] } }))
    } else {
        json_http(404, json!({ "code": 404 }))
    }
}

#[tokio::test]
async fn capabilities_and_cleanup_work_without_source_pack() {
    let fetcher = MockPanHttpFetcher::new(|_| json_http(404, json!({})));
    let (core, _store, _sec) = build_core(fetcher);

    let caps = core.get_pan_capabilities().await.expect("capabilities");
    let ids: Vec<&str> = caps.iter().map(|c| c.id.as_str()).collect();
    assert_eq!(ids, vec!["quark", "uc", "aliyun", "baidu", "p115", "p189", "p123", "p139", "xunlei"]);
    assert!(caps.iter().all(|c| !c.supports_cleanup));

    let cleanup = core.cleanup_pan_temp("quark").await.expect("cleanup");
    assert_eq!(cleanup.deleted_count, 0);
    assert!(cleanup.message.as_deref().is_some_and(|m| m.contains("自动管理")));
}

#[tokio::test]
async fn verify_pan_creds_aliyun_persists_rotated_refresh_token() {
    let fetcher = MockPanHttpFetcher::new(|req| {
        if req.url == "https://auth.alipan.com/v2/account/token" {
            json_http(200, json!({ "access_token": "at_1", "refresh_token": "rt_rotated_2", "default_drive_id": "drv_1", "nick_name": "阿里测试" }))
        } else if req.url.ends_with("/adrive/v1/user/getSpaceInfo") {
            json_http(200, json!({ "personal_space_info": { "used_size": 1024, "total_size": 8192 } }))
        } else {
            json_http(404, json!({}))
        }
    });
    let (core, _store, secure_store) = build_core(Arc::clone(&fetcher) as Arc<dyn HttpFetcher>);

    let initial = BTreeMap::from([("refresh_token".into(), "rt_old_1".into()), ("note".into(), "keep_me".into())]);
    core.save_pan_creds("aliyun", &initial).expect("save aliyun");

    let res = core.verify_pan_creds("aliyun").await.expect("verify aliyun");
    assert!(res.valid);
    assert_eq!(res.nickname.as_deref(), Some("阿里测试"));
    assert_eq!(res.used_bytes, Some(1024));
    assert!(fetcher.urls().iter().any(|u| u == "https://auth.alipan.com/v2/account/token"));

    let stored = read_pan_creds_map(secure_store.as_ref(), "aliyun").expect("read creds").expect("aliyun creds exist");
    assert_eq!(stored.get("refresh_token").map(String::as_str), Some("rt_rotated_2"));
    assert_eq!(stored.get("note").map(String::as_str), Some("keep_me"));

    let missing = core.verify_pan_creds("quark").await.expect("verify missing");
    assert!(!missing.valid);
    assert_eq!(missing.error_code, Some(PanErrorCode::PanAuthRequired));
}

#[tokio::test]
async fn tvbox_site_expands_raw_share_and_resolves_proxied_streams_even_without_js_runtime() {
    let fetcher = MockPanHttpFetcher::new(|req| {
        if req.url.starts_with("https://tvbox.mock/cms") {
            json_http(200, json!({ "list": [{ "vod_id": "v9", "vod_name": "测试影片", "vod_play_from": "夸克网盘$$$直连线", "vod_play_url": "点击观看$https://pan.quark.cn/s/share_tv1#$$$正片$https://cdn.direct.test/v.m3u8" }] }))
        } else {
            quark_mock_handler(req)
        }
    });
    let (core, store, _sec) = build_core(fetcher);

    let site = SiteDescriptor {
        key: "cms_pan".into(), name: "CMS Pan".into(), raw_type: 1, protocol: SourceProtocol::CmsJson,
        api: "https://tvbox.mock/cms".into(), play_url: None, ext: None, searchable: true, quick_search: false,
        filterable: false, changeable: true, enabled: true, support_reason: None, jar: None, player_type: None, timeout_sec: None, click: None,
    };
    core.activate_config("cfg-tvbox".into(), "TVBox".into(), ConfigCandidate {
        source_url: "https://tvbox.mock/cfg.json".into(), kind: ConfigDocumentKind::TvboxConfig,
        repos: Vec::new(), sites: vec![site], parses: Vec::new(), lives: Vec::new(), spider: None, wallpaper: None, warnings: Vec::new(), flags: Vec::new(),
    }, 1).expect("activate tvbox config");

    let unauthed = core.site_detail_rich("cms_pan", "v9").await.expect("unauthed detail");
    assert_eq!(unauthed.pan_notice.as_ref().map(|n| &n.error_code), Some(&PanErrorCode::PanAuthRequired));
    assert_eq!(unauthed.detail.lines.len(), 2);

    let raw_ep = EpisodeItem { key: "raw1".into(), name: "EP1".into(), token: "https://pan.quark.cn/s/share_tv1".into() };
    let err_play = core.resolve_episode_rich("cms_pan", "v9", "pan_quark_0", &raw_ep).await.expect("unauthed resolve");
    assert!(matches!(err_play.outcome, ResolveOutcome::Unsupported { .. }));
    assert_eq!(err_play.pan_notice.as_ref().map(|n| &n.error_code), Some(&PanErrorCode::PanAuthRequired));

    core.save_pan_creds("quark", &BTreeMap::from([("cookie".into(), "__puus=secret_cookie".into())])).expect("save quark");

    let authed = core.site_detail_rich("cms_pan", "v9").await.expect("authed detail");
    assert!(authed.pan_notice.is_none());
    assert_eq!(authed.detail.lines.len(), 2);
    let pan_ep = &authed.detail.lines[0].episodes[0];
    assert_eq!(pan_ep.name, "S01E01");
    assert!(pan_ep.token.starts_with("iris-pan:"));
    assert!(decode_pan_token(&pan_ep.token).and_then(|t| t.fid).is_some());

    store.upsert_watch_history(&WatchHistoryRecord {
        media_key: MediaKey { config_id: "cfg-tvbox".into(), site_key: "cms_pan".into(), item_id: "v9".into() },
        title: "测试影片".into(), poster_url: None, line_key: authed.detail.lines[0].key.clone(),
        episode_key: pan_ep.key.clone(), episode_name: pan_ep.name.clone(), position_ms: 88_000, duration_ms: Some(200_000), updated_at_ms: 100,
    }).expect("upsert watch history");

    let play = core.resolve_episode_rich("cms_pan", "v9", &authed.detail.lines[0].key, pan_ep).await.expect("authed pan resolve");
    assert_eq!(play.pan.as_deref(), Some("quark"));
    assert!(play.pan_notice.is_none());
    assert_eq!(play.quality_options.len(), 3);
    assert!(play.quality_options[0].url.starts_with("http://127.0.0.1:"));
    match play.outcome {
        ResolveOutcome::Direct(req) => {
            assert!(req.url.starts_with("http://127.0.0.1:"));
            assert_eq!(req.start_position_ms, 88_000);
        }
        other => panic!("expected Direct, got {other:?}"),
    }
}

#[cfg(feature = "js-runtime")]
fn b64url_no_pad(bytes: &[u8]) -> String {
    const TABLE: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
    let mut out = String::with_capacity((bytes.len() * 4).div_ceil(3));
    for chunk in bytes.chunks(3) {
        let triple = ((chunk[0] as u32) << 16)
            | ((chunk.get(1).copied().unwrap_or(0) as u32) << 8)
            | (chunk.get(2).copied().unwrap_or(0) as u32);
        out.push(TABLE[((triple >> 18) & 0x3f) as usize] as char);
        out.push(TABLE[((triple >> 12) & 0x3f) as usize] as char);
        if chunk.len() > 1 { out.push(TABLE[((triple >> 6) & 0x3f) as usize] as char); }
        if chunk.len() > 2 { out.push(TABLE[(triple & 0x3f) as usize] as char); }
    }
    out
}

#[cfg(feature = "js-runtime")]
#[tokio::test]
async fn source_pack_zero_creds_sandbox_clears_stale_notice_and_short_circuits_play() {
    use crate::PluginHostRuntimeConfig;
    use crate::source_pack_tests::{TestTempDir, make_manifest_json};

    let legacy_batch12 = b64url_no_pad(br#"{"pan":"quark","shareId":"legacy_s2","pwd":"9999"}"#);
    let bundle_js = format!(
        r#"(function (g) {{
  var state = {{ sites: [] }};
  g.__IRIS_SOURCES__ = {{
    init: async function (cfg) {{ state.sites = JSON.parse(cfg).sites || []; }},
    getCapabilities: function () {{ return []; }},
    getSites: function () {{ return state.sites; }},
    verifyPanCreds: async function () {{ throw new Error("JS verifyPanCreds must not be called"); }},
    cleanupPanTemp: async function () {{ throw new Error("JS cleanupPanTemp must not be called"); }},
    home: async function () {{ return {{ class: [], list: [] }}; }},
    category: async function () {{ return {{ page: 1, pagecount: 1, list: [] }}; }},
    search: async function () {{ return {{ page: 1, pagecount: 1, list: [] }}; }},
    detail: async function (siteKey, ids, creds) {{
      return {{
        list: [{{ vod_id: ids[0], vod_name: "ZeroCreds|" + Object.keys(creds || {{}}).length, vod_play_from: "RawQuark$$$LegacyBatch12", vod_play_url: "正片$https://pan.quark.cn/s/raw_s1$$$占位${legacy_batch12}" }}],
        error_code: "PAN_AUTH_REQUIRED", pan: "quark", message: "stale JS notice because JS got empty creds"
      }};
    }},
    play: async function () {{ throw new Error("JS play() must be short-circuited for pan tokens"); }}
  }};
}})(globalThis);"#
    );

    let sites_json = json!({ "sites": [{ "key": "pan_pack_site", "name": "Pan Pack Site", "searchable": true, "irisMeta": { "requiredPans": [], "enabled": true } }] }).to_string().into_bytes();
    let manifest = make_manifest_json("1.0.0", 1, "0.1.0", "bundle.js", bundle_js.as_bytes(), "sites.json", &sites_json, "v1");
    let bundle_bytes = bundle_js.into_bytes();
    let fetcher = MockPanHttpFetcher::new(move |req| {
        if req.url == "https://pack.test/manifest.json" {
            HttpResponse { status: 200, headers: Vec::new(), body: manifest.clone() }
        } else if req.url == "https://pack.test/bundle.js" {
            HttpResponse { status: 200, headers: Vec::new(), body: bundle_bytes.clone() }
        } else if req.url == "https://pack.test/sites.json" {
            HttpResponse { status: 200, headers: Vec::new(), body: sites_json.clone() }
        } else if req.url.contains("/share/sharepage/detail") && req.url.contains("pwd_id=legacy_s2") {
            json_http(200, json!({ "code": 0, "data": { "list": [{ "fid": "f_leg", "file_name": "Movie.E02.mp4", "dir": false, "size": 2048, "share_fid_token": "ft_leg", "pdir_fid": "0" }] } }))
        } else {
            quark_mock_handler(req)
        }
    });

    let dir = TestTempDir::new();
    let (core, _store, _sec) = build_core(fetcher);
    core.set_plugin_host_config(PluginHostRuntimeConfig { cache_dir: Some(dir.path().to_path_buf()), ..PluginHostRuntimeConfig::default() });
    core.install_or_update_source_pack("https://pack.test/manifest.json").await.expect("install source pack");
    core.save_pan_creds("quark", &BTreeMap::from([("cookie".into(), "__puus=secret_quark".into())])).expect("save quark");

    let detail = core.site_detail_rich("pan_pack_site", "m99").await.expect("detail_rich");
    assert_eq!(detail.detail.title, "ZeroCreds|0");
    assert!(detail.pan_notice.is_none());
    assert_eq!(detail.detail.lines.len(), 2);
    assert_eq!(detail.detail.lines[0].episodes[0].name, "S01E01");
    assert_eq!(detail.detail.lines[1].episodes[0].name, "Movie.E02");

    let legacy_ep = EpisodeItem { key: "leg".into(), name: "Legacy".into(), token: legacy_batch12 };
    let play = core.resolve_episode_rich("pan_pack_site", "m99", "LegacyBatch12", &legacy_ep).await.expect("resolve legacy batch12");
    assert_eq!(play.pan.as_deref(), Some("quark"));
    assert_eq!(play.quality_options.len(), 3);
    assert!(matches!(play.outcome, ResolveOutcome::Direct(ref r) if r.url.starts_with("http://127.0.0.1:")));
}

#[cfg(feature = "js-runtime")]
#[tokio::test]
#[ignore = "live Batch 13/14 6-item verification against local Irisoptic-Sources dist server"]
async fn live_source_pack_batch13_14_verify() {
    use crate::PluginHostRuntimeConfig;
    use crate::source_pack_tests::TestTempDir;
    use iris_model::SourcePackSiteMeta;
    use iris_net::{IrisHttpClient, NetConfig};

    let manifest_url = std::env::var("IRIS_TEST_MANIFEST_URL")
        .unwrap_or_else(|_| "http://192.168.3.4:8099/manifest.json".to_string());
    let fetcher = Arc::new(IrisHttpClient::new(NetConfig::default()).expect("real http client"));
    let dir = TestTempDir::new();
    let (core, _store, _sec) = build_core(fetcher.clone());
    core.set_plugin_host_config(PluginHostRuntimeConfig {
        cache_dir: Some(dir.path().to_path_buf()),
        ..PluginHostRuntimeConfig::default()
    });

    let status = core
        .install_or_update_source_pack(&manifest_url)
        .await
        .expect("install live Batch 13/14 pack");
    println!(
        "[PACK] id={} ver={} sites_ver={} enabled={}",
        status.pack_id, status.version, status.sites_version, status.enabled_site_count
    );

    // 1. Verify getSites() has irisMeta.coverHint & panPassthrough: true
    let sites = core.active_sites().expect("active_sites");
    let mut with_passthrough = 0usize;
    let mut with_cover_hint = 0usize;
    for s in &sites {
        if let Some(ext) = s.ext.as_deref()
            && let Ok(meta) = serde_json::from_str::<SourcePackSiteMeta>(ext)
        {
            if meta.pan_passthrough {
                with_passthrough += 1;
            }
            if meta.cover_hint.is_some() {
                with_cover_hint += 1;
            }
        }
    }
    println!(
        "[CHECK 1] total_sites={} panPassthrough={} coverHint={}",
        sites.len(),
        with_passthrough,
        with_cover_hint
    );
    assert!(with_passthrough > 0, "expected panPassthrough=true on source pack sites");
    assert!(with_cover_hint > 0, "expected coverHint on source pack sites");

    // 2 & 3. wogg search + raw detail + native iris-pan token detection
    let wogg_search = core.search_site("wogg", "漫长的季节", 1).await.expect("wogg search");
    println!(
        "[CHECK 2/4] wogg search items={} first_title={:?} first_poster={:?} first_backdrop={:?}",
        wogg_search.items.len(),
        wogg_search.items.first().map(|i| &i.title),
        wogg_search.items.first().and_then(|i| i.poster_url.as_deref()),
        wogg_search.items.first().and_then(|i| i.backdrop_url.as_deref()),
    );
    if let Some(first) = wogg_search.items.first() {
        let detail = core
            .site_detail_rich("wogg", &first.media_key.item_id)
            .await
            .expect("wogg detail");
        println!(
            "[CHECK 2/3] wogg detail title={} lines={} notice={:?}",
            detail.detail.title,
            detail.detail.lines.len(),
            detail.pan_notice
        );
        for line in &detail.detail.lines {
            let sample = line.episodes.first().map(|e| (&e.name, &e.token));
            let decoded = line
                .episodes
                .first()
                .and_then(|e| iris_pan::driver::decode_pan_token(&e.token));
            println!(
                "  line={} eps={} sample={:?} decoded_pan={:?} share_id={:?}",
                line.name,
                line.episodes.len(),
                sample,
                decoded.as_ref().map(|t| t.pan.as_str()),
                decoded.as_ref().map(|t| t.share_id.as_str()),
            );
            assert!(decoded.is_some(), "expected wogg line token to decode via iris-pan");
        }
        if let Some(poster) = first.poster_url.as_deref() {
            let bytes = fetcher
                .get_bytes(poster, &[], tokio_util::sync::CancellationToken::new())
                .await
                .expect("fetch wogg poster directly");
            println!("[CHECK 4] poster direct fetch OK bytes={} url={}", bytes.len(), poster);
            assert!(bytes.len() > 1000);
        }
    }

    // 4 & 5. Check real cover direct fetch + landscape site (cj-api-maoyanapi-top or first enabled site with posters)
    let mut verified_hd_poster = false;
    let mut verified_landscape = false;
    for key in ["cj-api-maoyanapi-top", "pianku", "wogg"] {
        if !sites.iter().any(|s| s.key == key) {
            continue;
        }
        let page = match core.site_home(key).await {
            Ok(h) if !h.recommendations.is_empty() => h.recommendations,
            Ok(h) if !h.categories.is_empty() => core
                .site_list(key, &h.categories[0].id, &BTreeMap::new(), 1)
                .await
                .map(|p| p.items)
                .unwrap_or_default(),
            _ => core.search_site(key, "漫长的季节", 1).await.map(|p| p.items).unwrap_or_default(),
        };
        if let Some(card) = page.iter().find(|c| c.poster_url.is_some()) {
            let p_url = card.poster_url.as_deref().unwrap();
            let b_url = card.backdrop_url.as_deref();
            match fetcher.get_bytes(p_url, &[], tokio_util::sync::CancellationToken::new()).await {
                Ok(bytes) => {
                    println!(
                        "[CHECK 4] site={key} poster_ok bytes={} poster={p_url} landscape={b_url:?}",
                        bytes.len()
                    );
                    if bytes.len() > 1000 {
                        verified_hd_poster = true;
                    }
                }
                Err(err) => {
                    println!("[CHECK 4] site={key} poster_err={err} poster={p_url} landscape={b_url:?}");
                }
            }
            if b_url.is_some() {
                verified_landscape = true;
            }
        }
    }
    println!("[CHECK 4/5 SUMMARY] verified_hd_poster={verified_hd_poster} verified_landscape={verified_landscape}");

    // 6. Direct-link site (pianku: search or category -> detail -> play)
    if sites.iter().any(|s| s.key == "pianku") {
        let pk_home = core.site_home("pianku").await;
        let mut cards = pk_home.as_ref().map(|h| h.recommendations.clone()).unwrap_or_default();
        if cards.is_empty()
            && let Ok(ref h) = pk_home
            && let Some(cat) = h.categories.first()
        {
            cards = core
                .site_list("pianku", &cat.id, &BTreeMap::new(), 1)
                .await
                .map(|p| p.items)
                .unwrap_or_default();
        }
        if cards.is_empty() {
            cards = core.search_site("pianku", "流浪地球", 1).await.map(|p| p.items).unwrap_or_default();
        }
        println!("[CHECK 6] pianku cards={}", cards.len());
        if let Some(card) = cards.first() {
            let pk_detail = core.site_detail_rich("pianku", &card.media_key.item_id).await;
            println!(
                "[CHECK 6] pianku detail ok={} title={:?} lines={}",
                pk_detail.is_ok(),
                pk_detail.as_ref().map(|d| &d.detail.title),
                pk_detail.as_ref().map(|d| d.detail.lines.len()).unwrap_or(0)
            );
            if let Ok(det) = pk_detail
                && let Some(line) = det.detail.lines.first()
                && let Some(ep) = line.episodes.first()
            {
                let pk_play = core
                    .resolve_episode_rich("pianku", &card.media_key.item_id, &line.key, ep)
                    .await;
                println!("[CHECK 6] pianku play outcome={:?}", pk_play.as_ref().map(|p| &p.outcome));
            }
        }
    }
}
