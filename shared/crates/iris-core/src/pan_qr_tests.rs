use std::collections::HashMap;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Arc, Mutex};

use iris_model::{HeaderEntry, IrisError, PanQrLoginState};
use iris_net::{BoxFuture, HttpFetcher, RichHttpRequest, RichHttpResponse};
use iris_store::IrisStore;
use tokio_util::sync::CancellationToken;

use crate::tests::{MemorySecureStore, TestPlatform};
use crate::{ImportConfigOrPackResult, IrisCore, SecureStore};

#[derive(Clone)]
struct MockResponse {
    status: u16,
    headers: Vec<HeaderEntry>,
    set_cookies: Vec<String>,
    body: Vec<u8>,
}

struct MockQrAndConfigFetcher {
    text_routes: Mutex<HashMap<String, Vec<u8>>>,
    rich_routes: Mutex<HashMap<String, MockResponse>>,
    poll_step: AtomicUsize,
}

impl MockQrAndConfigFetcher {
    fn new() -> Arc<Self> {
        Arc::new(Self {
            text_routes: Mutex::new(HashMap::new()),
            rich_routes: Mutex::new(HashMap::new()),
            poll_step: AtomicUsize::new(0),
        })
    }

    fn set_text_route(&self, url: &str, body: Vec<u8>) {
        self.text_routes
            .lock()
            .expect("text_routes")
            .insert(url.to_string(), body);
    }

    fn set_rich_route(&self, url: &str, resp: MockResponse) {
        self.rich_routes
            .lock()
            .expect("rich_routes")
            .insert(url.to_string(), resp);
    }
}

impl HttpFetcher for MockQrAndConfigFetcher {
    fn get_text<'a>(
        &'a self,
        url: &'a str,
        _headers: &'a [HeaderEntry],
        _cancel: CancellationToken,
    ) -> BoxFuture<'a, Result<String, IrisError>> {
        let route = self.text_routes.lock().expect("text_routes").get(url).cloned();
        let url_owned = url.to_string();
        Box::pin(async move {
            match route {
                Some(bytes) => {
                    String::from_utf8(bytes).map_err(|e| IrisError::Parse(e.to_string()))
                }
                None => Err(IrisError::Network(format!("missing text route: {url_owned}"))),
            }
        })
    }

    fn get_bytes<'a>(
        &'a self,
        url: &'a str,
        _headers: &'a [HeaderEntry],
        _cancel: CancellationToken,
    ) -> BoxFuture<'a, Result<Vec<u8>, IrisError>> {
        let route = self.text_routes.lock().expect("text_routes").get(url).cloned();
        let url_owned = url.to_string();
        Box::pin(async move {
            route.ok_or_else(|| IrisError::Network(format!("missing byte route: {url_owned}")))
        })
    }

    fn send_rich_request<'a>(
        &'a self,
        req: RichHttpRequest,
        _cancel: CancellationToken,
    ) -> BoxFuture<'a, RichHttpResponse> {
        Box::pin(async move {
            if req
                .url
                .contains("/cas/ajax/getServiceTicketByQrcodeToken")
            {
                let step = self.poll_step.fetch_add(1, Ordering::Relaxed);
                let body = if step == 0 {
                    serde_json::json!({ "status": 50004001 })
                        .to_string()
                        .into_bytes()
                } else {
                    serde_json::json!({
                        "status": 2000000,
                        "data": { "members": { "service_ticket": "st-quark-mock-1" } }
                    })
                    .to_string()
                    .into_bytes()
                };
                return RichHttpResponse {
                    status: 200,
                    url: req.url,
                    headers: Vec::new(),
                    set_cookies: Vec::new(),
                    body,
                    truncated: false,
                    error_kind: None,
                    error_message: None,
                };
            }

            if let Some(route) = self.rich_routes.lock().expect("rich_routes").get(&req.url).cloned() {
                return RichHttpResponse {
                    status: route.status,
                    url: req.url,
                    headers: route.headers,
                    set_cookies: route.set_cookies,
                    body: route.body,
                    truncated: false,
                    error_kind: None,
                    error_message: None,
                };
            }

            // Prefix match for CAS QR start (request_id query param is dynamic).
            if req.url.contains("/cas/ajax/getTokenForQrcodeLogin") {
                return RichHttpResponse {
                    status: 200,
                    url: req.url,
                    headers: Vec::new(),
                    set_cookies: Vec::new(),
                    body: serde_json::json!({
                        "status": 2000000,
                        "data": { "members": { "token": "qr-tok-quark-123" } }
                    })
                    .to_string()
                    .into_bytes(),
                    truncated: false,
                    error_kind: None,
                    error_message: None,
                };
            }

            RichHttpResponse {
                status: 404,
                url: req.url,
                headers: Vec::new(),
                set_cookies: Vec::new(),
                body: Vec::new(),
                truncated: false,
                error_kind: None,
                error_message: None,
            }
        })
    }
}

fn build_core(fetcher: Arc<MockQrAndConfigFetcher>) -> (IrisCore, Arc<MemorySecureStore>) {
    let store = Arc::new(IrisStore::open_in_memory().expect("in-memory store"));
    let secure_store = Arc::new(MemorySecureStore::default());
    let core = IrisCore::with_dependencies(
        store,
        fetcher,
        TestPlatform::desktop(),
        Arc::clone(&secure_store) as Arc<dyn SecureStore>,
    );
    (core, secure_store)
}

#[test]
fn detects_source_pack_manifest_json_with_bom_and_rejects_tvbox() {
    let manifest_with_bom = "\u{feff}{\"schemaVersion\":1,\"hostApiVersion\":1,\"bundle\":{\"url\":\"https://x/b.js\",\"sha256\":\"aa\",\"size\":1},\"sitesConfig\":{\"url\":\"https://x/s.json\",\"sha256\":\"bb\"}}";
    assert!(IrisCore::is_source_pack_manifest_json(manifest_with_bom));

    let tvbox = r#"{"sites":[{"key":"k1","name":"Site 1","type":1,"api":"https://a.test/api"}]}"#;
    assert!(!IrisCore::is_source_pack_manifest_json(tvbox));
    assert!(!IrisCore::is_source_pack_manifest_json("[]"));
    assert!(!IrisCore::is_source_pack_manifest_json("not-json"));
}

#[tokio::test]
async fn import_config_or_source_pack_url_imports_tvbox_config() {
    let fetcher = MockQrAndConfigFetcher::new();
    let tvbox_url = "https://mock.test/tvbox.json";
    let tvbox_json = r#"{
        "sites": [
            { "key": "cms_1", "name": "Demo CMS", "type": 1, "api": "https://cms.test/api.php/provide/vod/" }
        ]
    }"#;
    fetcher.set_text_route(tvbox_url, tvbox_json.as_bytes().to_vec());

    let (core, _) = build_core(fetcher);
    let result = core
        .import_config_or_source_pack_url(
            "cfg-1".to_string(),
            "Demo TVBox".to_string(),
            tvbox_url,
            1_700_000_000_000,
        )
        .await
        .expect("import tvbox config");

    match result {
        ImportConfigOrPackResult::TvboxConfig { record, candidate } => {
            assert_eq!(record.id, "cfg-1");
            assert!(record.active);
            assert_eq!(candidate.sites.len(), 1);
        }
        ImportConfigOrPackResult::SourcePack { .. } => panic!("expected TvboxConfig"),
    }

    let configs = core.list_configs().expect("list configs");
    assert_eq!(configs.len(), 1);
    assert_eq!(configs[0].id, "cfg-1");

    let active_sites = core.active_sites().expect("active sites");
    assert_eq!(active_sites.len(), 1);
    assert_eq!(active_sites[0].key, "cms_1");
}

#[cfg(feature = "js-runtime")]
#[tokio::test]
async fn import_config_or_source_pack_url_auto_installs_manifest_without_fake_config() {
    use crate::PluginHostRuntimeConfig;
    use crate::source_pack_tests::{
        MockSourcePackFetcher, TEST_BUNDLE_JS, TestTempDir, make_manifest_json,
    };

    let dir = TestTempDir::new();
    let fetcher = MockSourcePackFetcher::new(std::time::Duration::ZERO);
    let store = Arc::new(IrisStore::open_in_memory().expect("in-memory store"));
    let core = IrisCore::with_dependencies(
        store,
        Arc::clone(&fetcher) as Arc<dyn HttpFetcher>,
        TestPlatform::desktop(),
        Arc::new(MemorySecureStore::default()),
    );
    core.set_plugin_host_config(PluginHostRuntimeConfig {
        cache_dir: Some(dir.path().to_path_buf()),
        ..PluginHostRuntimeConfig::default()
    });

    let bundle_bytes = TEST_BUNDLE_JS.as_bytes().to_vec();
    let sites_bytes = serde_json::json!({
        "sites": [
            {
                "key": "pack_q1",
                "name": "Quark Site",
                "searchable": true,
                "quickSearch": true,
                "irisMeta": { "enabled": true, "requiredPans": ["quark"] }
            },
            {
                "key": "pack_q2",
                "name": "UC Site",
                "searchable": true,
                "quickSearch": false,
                "irisMeta": { "enabled": true, "requiredPans": ["uc"] }
            }
        ]
    })
    .to_string()
    .into_bytes();

    let bundle_url = "https://cdn.test/pack/bundle.js";
    let sites_url = "https://cdn.test/pack/sites.json";
    let manifest_url = "https://cdn.test/pack/manifest.json";
    let manifest_bytes = make_manifest_json(
        "1.2.3",
        1,
        "0.1.0",
        bundle_url,
        &bundle_bytes,
        sites_url,
        &sites_bytes,
        "2026.12",
    );

    fetcher.set_route(manifest_url, 200, Some("\"m1\""), manifest_bytes);
    fetcher.set_route(bundle_url, 200, Some("\"b1\""), bundle_bytes);
    fetcher.set_route(sites_url, 200, Some("\"s1\""), sites_bytes);

    let result = core
        .import_config_or_source_pack_url(
            "ignored-id".to_string(),
            "Official".to_string(),
            manifest_url,
            1_700_000_000_000,
        )
        .await
        .expect("import source pack manifest");

    match result {
        ImportConfigOrPackResult::SourcePack { status } => {
            assert!(status.installed);
            assert_eq!(status.pack_id, "official-pack");
            assert_eq!(status.enabled_site_count, 2);
        }
        ImportConfigOrPackResult::TvboxConfig { .. } => panic!("expected SourcePack"),
    }

    assert!(
        core.list_configs().expect("list configs").is_empty(),
        "manifest import must not insert a 0-site TVBox config record"
    );

    let active_sites = core.active_sites().expect("active sites");
    assert_eq!(active_sites.len(), 2);
    assert!(active_sites.iter().any(|s| s.key == "pack_q1"));
    assert!(active_sites.iter().any(|s| s.key == "pack_q2"));
}

#[tokio::test]
async fn pan_qr_login_waiting_then_confirmed_persists_creds_without_leaking_secret() {
    let fetcher = MockQrAndConfigFetcher::new();
    fetcher.set_rich_route(
        "https://pan.quark.cn/account/info?st=st-quark-mock-1&lw=scan",
        MockResponse {
            status: 200,
            headers: Vec::new(),
            set_cookies: vec!["__pus=secret_pus_token_999; Path=/; HttpOnly".to_string()],
            body: serde_json::json!({
                "data": { "nickname": "QuarkUser" }
            })
            .to_string()
            .into_bytes(),
        },
    );
    fetcher.set_rich_route(
        "https://drive-pc.quark.cn/1/clouddrive/config?pr=ucpro&fr=pc&uc_param_str=",
        MockResponse {
            status: 200,
            headers: Vec::new(),
            set_cookies: vec!["__puus=secret_puus_cookie_777; Path=/; HttpOnly".to_string()],
            body: serde_json::json!({ "status": 200 }).to_string().into_bytes(),
        },
    );

    let (core, secure_store) = build_core(fetcher);
    let supported = core.supported_pan_qr_ids();
    assert!(supported.contains(&"quark".to_string()));
    assert!(supported.contains(&"uc".to_string()));
    assert!(supported.contains(&"aliyun".to_string()));
    assert!(supported.contains(&"p115".to_string()));

    let session = core
        .start_pan_qr_login("  Quark ")
        .await
        .expect("start quark QR login");
    assert_eq!(session.pan_id, "quark");
    assert!(session.qr_size > 0);
    assert_eq!(
        session.qr_bits.len(),
        (session.qr_size * session.qr_size) as usize
    );

    let first_poll = core
        .poll_pan_qr_login(&session.session_id)
        .await
        .expect("first poll");
    assert_eq!(first_poll.state, PanQrLoginState::Waiting);
    assert_eq!(first_poll.pan_id, "quark");
    assert_eq!(first_poll.account_summary, None);

    let second_poll = core
        .poll_pan_qr_login(&session.session_id)
        .await
        .expect("second poll");
    assert_eq!(second_poll.state, PanQrLoginState::Confirmed);
    assert_eq!(second_poll.pan_id, "quark");
    assert_eq!(second_poll.nickname.as_deref(), Some("QuarkUser"));
    assert!(
        second_poll
            .message
            .as_deref()
            .is_none_or(|m| !m.contains("secret_pus_token_999") && !m.contains("secret_puus_cookie_777"))
    );

    let summary = second_poll
        .account_summary
        .expect("confirmed poll should include account_summary");
    assert_eq!(summary.pan_id, "quark");
    assert!(summary.configured);
    assert_eq!(summary.field_keys, vec!["cookie".to_string()]);
    assert!(!summary.masked_hint.contains("secret_pus_token_999"));
    assert!(!summary.masked_hint.contains("secret_puus_cookie_777"));

    let raw_stored = secure_store
        .get("pan_creds:quark")
        .expect("secure store get")
        .expect("quark creds stored");
    assert!(raw_stored.contains("secret_pus_token_999"));
    assert!(raw_stored.contains("secret_puus_cookie_777"));

    let summaries = core
        .list_pan_account_summaries()
        .expect("list_pan_account_summaries");
    assert_eq!(summaries.len(), 1);
    assert_eq!(summaries[0], summary);

    let quark_creds = crate::pan_creds_ops::read_pan_creds_map(secure_store.as_ref(), "quark")
        .expect("read quark creds")
        .expect("quark creds map present");
    let cookie = quark_creds.get("cookie").expect("cookie field");
    assert!(cookie.contains("__pus=secret_pus_token_999"));
    assert!(cookie.contains("__puus=secret_puus_cookie_777"));

    // Session was cleaned up on terminal state.
    let err = core
        .poll_pan_qr_login(&session.session_id)
        .await
        .expect_err("closed session should fail");
    assert!(matches!(err, IrisError::InvalidInput(_)));
}

#[tokio::test]
async fn cancel_pan_qr_login_removes_session() {
    let fetcher = MockQrAndConfigFetcher::new();
    let (core, _) = build_core(fetcher);

    let session = core
        .start_pan_qr_login("quark")
        .await
        .expect("start quark QR login");
    assert!(core.cancel_pan_qr_login(&session.session_id));
    assert!(!core.cancel_pan_qr_login(&session.session_id));

    let err = core
        .poll_pan_qr_login(&session.session_id)
        .await
        .expect_err("cancelled session should not exist");
    assert!(matches!(err, IrisError::InvalidInput(_)));
}
