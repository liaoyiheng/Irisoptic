use std::collections::BTreeMap;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use encoding_rs::GBK;
use iris_model::{
    HeaderEntry, IrisError, MAX_QUALITY_OPTIONS, PanErrorCode, ResolveOutcome,
};
use iris_net::{
    BoxFuture, HttpErrorKind, HttpFetcher, ProxyStreamSpec, RichHttpRequest, RichHttpResponse,
    StreamProxyRegistrar,
};
use tokio_util::sync::CancellationToken;

use super::source_pack_host_ext::redact_sensitive_text;
use super::{SourcePackHostConfig, SourcePackRuntime};

struct MockFetcher {
    delay_ms: u64,
    cancelled_hits: AtomicUsize,
}

impl MockFetcher {
    fn new(delay_ms: u64) -> Self {
        Self {
            delay_ms,
            cancelled_hits: AtomicUsize::new(0),
        }
    }
}

fn mock_resp(status: u16, url: String, headers: Vec<HeaderEntry>, set_cookies: Vec<String>, body: Vec<u8>, error_kind: Option<HttpErrorKind>, error_message: Option<String>) -> RichHttpResponse {
    RichHttpResponse { status, url, headers, set_cookies, body, truncated: false, error_kind, error_message }
}

impl HttpFetcher for MockFetcher {
    fn get_text<'a>(&'a self, url: &'a str, _headers: &'a [HeaderEntry], _cancel: CancellationToken) -> BoxFuture<'a, Result<String, IrisError>> {
        let u = url.to_string();
        Box::pin(async move { Ok(format!("ok:{u}")) })
    }

    fn send_rich_request<'a>(&'a self, req: RichHttpRequest, cancel: CancellationToken) -> BoxFuture<'a, RichHttpResponse> {
        let delay = self.delay_ms;
        Box::pin(async move {
            struct CancelGuard<'a>(&'a AtomicUsize, bool);
            impl Drop for CancelGuard<'_> {
                fn drop(&mut self) {
                    if !self.1 { self.0.fetch_add(1, Ordering::Relaxed); }
                }
            }
            let mut guard = CancelGuard(&self.cancelled_hits, false);
            if delay > 0 {
                tokio::select! {
                    _ = cancel.cancelled() => {
                        return mock_resp(0, req.url, Vec::new(), Vec::new(), Vec::new(), Some(HttpErrorKind::Cancelled), Some("mock cancelled".to_string()));
                    }
                    _ = tokio::time::sleep(Duration::from_millis(delay)) => {}
                }
            }
            guard.1 = true;
            if req.url.contains("/gbk") {
                let (encoded, _, _) = GBK.encode("中文GBK内容");
                return mock_resp(
                    200,
                    req.url,
                    vec![HeaderEntry { name: "Content-Type".to_string(), value: "text/html; charset=gbk".to_string() }],
                    vec!["sid=xyz; Path=/".to_string()],
                    encoded.into_owned(),
                    None,
                    None,
                );
            }
            let body = format!("resp:{}", req.url).into_bytes();
            mock_resp(
                200,
                req.url,
                vec![HeaderEntry { name: "X-Custom-Header".to_string(), value: "v1".to_string() }],
                vec!["a=1".to_string()],
                body,
                None,
                None,
            )
        })
    }
}

struct MockProxyRegistrar {
    last_spec: Mutex<Option<ProxyStreamSpec>>,
}

impl MockProxyRegistrar {
    fn new() -> Self {
        Self { last_spec: Mutex::new(None) }
    }
}

impl StreamProxyRegistrar for MockProxyRegistrar {
    fn register_stream(&self, spec: ProxyStreamSpec) -> BoxFuture<'_, Result<String, IrisError>> {
        if let Ok(mut guard) = self.last_spec.lock() {
            *guard = Some(spec);
        }
        Box::pin(async { Ok("http://127.0.0.1:41234/stream/mock-1".to_string()) })
    }
}

const MOCK_BUNDLE_JS: &str = r#"
(function (g) {
  var state = { sites: [] };
  g.__IRIS_SOURCES__ = {
    init: async function (sitesConfigJson) { state.sites = JSON.parse(sitesConfigJson).sites || []; },
    reloadSitesConfig: async function (sitesConfigJson) { state.sites = JSON.parse(sitesConfigJson).sites || []; },
    getSites: function () { return state.sites; },
    home: async function (siteKey, filter) {
      return {
        class: [{ type_id: "1", type_name: "Movies" }],
        filters: { "1": [{ key: "year", name: "Year", value: [{ n: "2026", v: "2026" }] }] },
        list: [{ vod_id: "v1", vod_name: siteKey + "-home", vod_pic: "https://img.test/1.jpg", vod_remarks: "HD" }]
      };
    },
    category: async function (siteKey, tid, pg, filter, ext) {
      return {
        page: pg,
        pagecount: 5,
        list: [{ vod_id: "c1", vod_name: siteKey + ":" + tid + ":" + (ext.year || "") }]
      };
    },
    search: async function (siteKey, wd, pg, quick) {
      if (siteKey === "cancel_test") {
        var r1 = await irisHost.http({ url: "https://mock.test/step1" });
        var r2 = await irisHost.http({ url: "https://mock.test/step2" });
        return { page: pg, list: [{ vod_id: "s0", vod_name: r1.body + "|" + r2.body }] };
      }
      if (siteKey === "cancel_token_test") {
        var res = await irisHost.http({ url: "https://mock.test/slow", cancelToken: "tok-1" });
        return { page: pg, list: [{ vod_id: "ct", vod_name: res.errorType || "ok" }] };
      }
      var httpRes = await irisHost.http({ url: "https://mock.test/" + siteKey + "?q=" + encodeURIComponent(wd) });
      return {
        page: pg,
        pagecount: 1,
        list: [{ vod_id: "s1", vod_name: httpRes.body }]
      };
    },
    detail: async function (siteKey, ids, creds) {
      if (siteKey === "q2_partial") {
        return {
          list: [{
            vod_id: ids[0],
            vod_name: "Partial Movie",
            vod_play_from: "LineA$$$LineB",
            vod_play_url: "EP1$tokA1#EP2$tokA2$$$EP1$tokB1"
          }],
          error_code: "PAN_AUTH_REQUIRED",
          pan: "quark",
          message: "Quark needs auth"
        };
      }
      if (siteKey === "empty_err") {
        return {
          list: [],
          error_code: "PAN_AUTH_EXPIRED",
          pan: "quark",
          message: "Session expired"
        };
      }
      return {
        list: [{
          vod_id: ids[0],
          vod_name: "Full Movie",
          vod_play_from: "Main",
          vod_play_url: "EP1$t1"
        }]
      };
    },
    play: async function (siteKey, flag, episodeToken, creds) {
      if (episodeToken === "single") {
        return {
          parse: 0,
          url: "https://cdn.test/video.m3u8",
          header: { Referer: "https://ref.test/" },
          subs: [{ url: "https://cdn.test/sub.vtt", name: "ZH", lang: "zh", format: "vtt" }],
          danmaku: "https://cdn.test/dm.xml",
          format: "hls"
        };
      }
      if (episodeToken === "multi10") {
        var arr = [];
        for (var i = 1; i <= 10; i++) {
          arr.push("Q" + i);
          arr.push("https://cdn.test/q" + i + ".mp4");
        }
        return { parse: 0, url: arr };
      }
      if (episodeToken === "proxy") {
        var proxyUrl = await irisHost.registerProxyStream({
          url: "https://origin.test/file.mkv",
          headers: { Authorization: "Bearer secret-val" },
          ttlSeconds: 900,
          preserveHeadersOnRedirect: false
        });
        return { parse: 0, url: proxyUrl };
      }
      if (episodeToken === "err_auth") {
        return { error_code: "PAN_AUTH_REQUIRED", pan: "quark", message: "Auth needed" };
      }
      if (episodeToken === "err_expired") {
        return { error_code: "PAN_AUTH_EXPIRED", pan: "quark", message: "Auth expired" };
      }
      if (episodeToken === "err_quota") {
        return { error_code: "PAN_QUOTA_FULL", pan: "quark", message: "Quota full" };
      }
      if (episodeToken === "host_probe") {
        var gbk = await irisHost.http({ url: "https://mock.test/gbk", charset: "auto" });
        var b64 = await irisHost.http({ url: "https://mock.test/bin", responseType: "base64" });
        var enc = irisHost.crypto.aesEncrypt({
          data: "hello-iris-1234567890",
          key: "1234567890abcdef",
          iv: "fedcba0987654321",
          mode: "cbc",
          padding: "pkcs7",
          output: "hex"
        });
        var dec = irisHost.crypto.aesDecrypt({
          data: enc,
          key: "1234567890abcdef",
          iv: "fedcba0987654321",
          mode: "cbc",
          padding: "pkcs7",
          input: "hex",
          output: "utf8"
        });
        var sha = irisHost.crypto.sha256("test");
        var hmac = irisHost.crypto.hmacSha256("key", "msg");
        var htmlDoc = "<div><p class='item'>Alpha</p><p class='item'>Beta target</p></div>";
        var matched = irisHost.html.select(htmlDoc, "p.item:contains(Beta)");
        var second = irisHost.html.selectOne(htmlDoc, "p.item:eq(1)");
        var batch = irisHost.html.selectBatch(htmlDoc, ["p.item:eq(0)", "p.item:contains(Beta)"]);
        var u = new URL("/watch?a=1", "https://example.com:8443/base");
        u.searchParams.set("b", "2");
        var te = new TextEncoder().encode("Iris");
        var tdUtf = new TextDecoder("utf-8").decode(te);
        var btoaRes = btoa("AB");
        var atobRes = atob(btoaRes);
        var timerVal = await new Promise(function (resolve) {
          var cancelled = setTimeout(function () { resolve("bad"); }, 50);
          clearTimeout(cancelled);
          setTimeout(function (v) { resolve(v); }, 10, "t-ok");
        });
        var ok = irisHost.apiVersion === 1
          && gbk.headers["content-type"] === "text/html; charset=gbk"
          && gbk.setCookies[0] === "sid=xyz; Path=/"
          && gbk.body === "中文GBK内容"
          && b64.body === btoa("resp:https://mock.test/bin")
          && dec === "hello-iris-1234567890"
          && sha.length === 64
          && hmac.length === 64
          && matched.length === 1 && matched[0].text === "Beta target"
          && second && second.text === "Beta target"
          && batch.length === 2 && batch[0][0].text === "Alpha"
          && u.href === "https://example.com:8443/watch?a=1&b=2"
          && tdUtf === "Iris"
          && atobRes === "AB"
          && timerVal === "t-ok";
        return { parse: 0, url: ok ? "https://probe.test/pass.m3u8" : "" };
      }
      return { url: "" };
    }
  };
})(globalThis);
"#;

const SITES_CONFIG_JSON: &str = r#"{
  "sites": [
    {
      "key": "site_a",
      "name": "Site A",
      "searchable": true,
      "quickSearch": true,
      "filterable": true,
      "irisMeta": { "requiredPans": ["quark"], "group": "pan", "enabled": true }
    }
  ]
}"#;

#[tokio::test]
async fn source_pack_a1_to_a12_and_host_capabilities() {
    let fetcher = Arc::new(MockFetcher::new(0));
    let proxy = Arc::new(MockProxyRegistrar::new());
    let rt = SourcePackRuntime::load(
        MOCK_BUNDLE_JS,
        SITES_CONFIG_JSON,
        SourcePackHostConfig::default(),
        fetcher,
        proxy.clone(),
    )
    .await
    .expect("load runtime");

    let cancel = CancellationToken::new();
    let sites = rt.get_sites(cancel.clone()).await.unwrap();
    assert_eq!(sites.len(), 1);
    assert_eq!(sites[0].key, "site_a");

    let updated_sites = r#"{"sites":[{"key":"site_b","name":"Site B","searchable":true}]}"#;
    rt.reload_sites_config(updated_sites).await.unwrap();
    assert_eq!(rt.get_sites(cancel.clone()).await.unwrap()[0].key, "site_b");

    let home = rt.home("site_a", true, cancel.clone()).await.unwrap();
    assert_eq!(home.categories.len(), 1);
    assert_eq!(home.recommendations[0].title, "site_a-home");

    let mut ext = BTreeMap::new();
    ext.insert("year".to_string(), "2026".to_string());
    let cat = rt.category("site_a", "1", 2, true, &ext, cancel.clone()).await.unwrap();
    assert_eq!(cat.page, 2);
    assert_eq!(cat.items[0].title, "site_a:1:2026");

    let search = rt.search("site_a", "test", 1, false, cancel.clone()).await.unwrap();
    assert_eq!(search.items[0].title, "resp:https://mock.test/site_a?q=test");

    // Q2: partial lines + PAN_AUTH_REQUIRED coexist
    let empty_creds = BTreeMap::new();
    let q2 = rt
        .detail("q2_partial", &["vid1".to_string()], &empty_creds, cancel.clone())
        .await
        .unwrap();
    assert_eq!(q2.detail.lines.len(), 2);
    assert_eq!(q2.pan_notice.as_ref().unwrap().error_code, PanErrorCode::PanAuthRequired);

    // Empty list + PAN_AUTH_EXPIRED preserved
    let empty_err = rt
        .detail("empty_err", &["vid2".to_string()], &empty_creds, cancel.clone())
        .await
        .unwrap();
    assert!(empty_err.detail.lines.is_empty());
    assert_eq!(empty_err.pan_notice.as_ref().unwrap().error_code, PanErrorCode::PanAuthExpired);

    // Play: single quality + header + subs + danmaku + format
    let p_single = rt.play("site_a", "Main", "single", &empty_creds, cancel.clone()).await.unwrap();
    match p_single.outcome {
        ResolveOutcome::Direct(req) => {
            assert_eq!(req.url, "https://cdn.test/video.m3u8");
            assert_eq!(req.subtitles.len(), 1);
            assert_eq!(req.danmaku_url.as_deref(), Some("https://cdn.test/dm.xml"));
            assert_eq!(req.format_hint_override.as_deref(), Some("hls"));
        }
        other => panic!("expected Direct, got {other:?}"),
    }

    // Play: multi-quality 10 -> truncated to 8
    let p_multi = rt.play("site_a", "Main", "multi10", &empty_creds, cancel.clone()).await.unwrap();
    assert_eq!(p_multi.quality_options.len(), MAX_QUALITY_OPTIONS);
    assert_eq!(p_multi.quality_options[0].label, "Q1");
    match p_multi.outcome {
        ResolveOutcome::Direct(req) => assert_eq!(req.url, "https://cdn.test/q1.mp4"),
        other => panic!("expected Direct, got {other:?}"),
    }

    // Play: registerProxyStream
    let p_proxy = rt.play("site_a", "Main", "proxy", &empty_creds, cancel.clone()).await.unwrap();
    match p_proxy.outcome {
        ResolveOutcome::Direct(req) => {
            assert_eq!(req.url, "http://127.0.0.1:41234/stream/mock-1");
        }
        other => panic!("expected Direct, got {other:?}"),
    }
    let spec = proxy.last_spec.lock().unwrap().clone().unwrap();
    assert_eq!(spec.ttl_seconds, 900);
    assert!(!spec.preserve_headers_on_redirect);

    // Play: structured PanErrorCode errors
    for (tok, expected) in [
        ("err_auth", PanErrorCode::PanAuthRequired),
        ("err_expired", PanErrorCode::PanAuthExpired),
        ("err_quota", PanErrorCode::PanQuotaFull),
    ] {
        let out = rt.play("site_a", "Main", tok, &empty_creds, cancel.clone()).await.unwrap();
        assert!(matches!(out.outcome, ResolveOutcome::Unsupported { .. }));
        assert_eq!(out.pan_notice.as_ref().unwrap().error_code, expected);
    }

    // Host capabilities & prelude polyfills probe
    let probe = rt.play("site_a", "Main", "host_probe", &empty_creds, cancel.clone()).await.unwrap();
    match probe.outcome {
        ResolveOutcome::Direct(req) => assert_eq!(req.url, "https://probe.test/pass.m3u8"),
        other => panic!("expected probe pass, got {other:?}"),
    }

    // Memory usage sanity check (< 64 MB, > 0)
    let mem = rt.memory_usage().await;
    assert!(mem.memory_used_bytes > 0);
    assert!(mem.memory_used_bytes < 64 * 1024 * 1024);
}

#[tokio::test]
async fn source_pack_concurrent_http_is_parallel() {
    let fetcher = Arc::new(MockFetcher::new(80));
    let rt = SourcePackRuntime::load(
        MOCK_BUNDLE_JS, SITES_CONFIG_JSON, SourcePackHostConfig::default(), fetcher, Arc::new(MockProxyRegistrar::new()),
    ).await.unwrap();

    let cancel = CancellationToken::new();
    let started = Instant::now();
    let (r1, r2, r3, r4) = tokio::join!(
        rt.search("s1", "q", 1, true, cancel.clone()),
        rt.search("s2", "q", 1, true, cancel.clone()),
        rt.search("s3", "q", 1, true, cancel.clone()),
        rt.search("s4", "q", 1, true, cancel.clone()),
    );
    let elapsed_ms = started.elapsed().as_millis();
    println!("source_pack_concurrent_http_is_parallel elapsed_ms={elapsed_ms}");
    assert!(r1.is_ok() && r2.is_ok() && r3.is_ok() && r4.is_ok());
    assert!(elapsed_ms < 220, "4 concurrent 80ms requests took {elapsed_ms}ms (expected < 220ms)");
}

#[tokio::test]
async fn source_pack_dual_layer_cancellation_and_redaction() {
    let fetcher = Arc::new(MockFetcher::new(200));
    let rt = SourcePackRuntime::load(
        MOCK_BUNDLE_JS, SITES_CONFIG_JSON, SourcePackHostConfig::default(), fetcher.clone(), Arc::new(MockProxyRegistrar::new()),
    ).await.unwrap();

    // 1. cancelToken + runtime.cancel_token() resolves { status: 0, errorType: "cancelled" }
    let rt_tok = rt.clone();
    tokio::spawn(async move {
        tokio::time::sleep(Duration::from_millis(25)).await;
        rt_tok.cancel_token("tok-1");
    });
    let res = rt.search("cancel_token_test", "q", 1, true, CancellationToken::new()).await.unwrap();
    assert_eq!(res.items[0].title, "cancelled");

    // 2. RPC CancellationToken cancels in-flight HTTP and returns Err(IrisError::Cancelled)
    let rpc_cancel = CancellationToken::new();
    let rpc_cancel_bg = rpc_cancel.clone();
    tokio::spawn(async move {
        tokio::time::sleep(Duration::from_millis(25)).await;
        rpc_cancel_bg.cancel();
    });
    let err = rt.search("cancel_test", "q", 1, true, rpc_cancel).await.unwrap_err();
    assert_eq!(err, IrisError::Cancelled);
    tokio::time::sleep(Duration::from_millis(20)).await;
    assert!(fetcher.cancelled_hits.load(Ordering::Relaxed) >= 2);

    // 3. Log sensitive-word redaction
    let raw = r#"Authorization: Bearer abc.def.ghi; cookie=sess_999; "token": "tok_secret", pass=12345, secret=xyz"#;
    let masked = redact_sensitive_text(raw);
    assert!(!masked.contains("abc.def.ghi") && !masked.contains("sess_999"));
    assert!(!masked.contains("tok_secret") && !masked.contains("12345") && !masked.contains("xyz"));
    assert!(masked.contains("***"));
}
