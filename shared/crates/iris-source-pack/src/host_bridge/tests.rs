use std::{collections::BTreeMap, future::pending, sync::Arc};

use iris_model::{
    HttpFetcher, HttpMethod, IrisError, ProxyRegistryPort, ProxyStreamStats, ProxyTaskHandle,
    SourcePlayResult,
};
use serde_json::json;

use super::*;
use crate::{
    fixture_pack::{BUNDLE, FixturePack},
    runtime::{HostPlatform, PanScope, SourcePackRuntime},
};

struct Http;

#[async_trait::async_trait]
impl HttpFetcher for Http {
    async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
        if request.url.starts_with("https://origin.example/concurrent/") {
            tokio::time::sleep(Duration::from_millis(100)).await;
            return Ok(HttpResponse::new(200, request.url));
        }
        if request.url == "https://115.com/media" {
            assert_eq!(request.max_body_bytes, Some(MAX_HTTP_BODY));
            assert_eq!(
                request.redirect_allowed_domains,
                ["*.115.com", "*.115cdn.net", "*.115cdn.com", "*.115vod.com"]
            );
            let mut response = HttpResponse::new(200, "");
            response.final_url = Some("https://video.115vod.com/media".into());
            response.truncated = true;
            return Ok(response);
        }
        if request.url.ends_with("/bytes") {
            assert_eq!(request.body.as_deref(), Some(&[0xc4, 0xe3][..]));
            assert!(!request.follow_redirects);
            return Ok(HttpResponse::new(200, vec![0xc4, 0xe3]));
        }
        if request.url.ends_with("/timeout") {
            return pending().await;
        }
        assert_eq!(request.url, "https://origin.example/data");
        assert_eq!(request.method, HttpMethod::Post);
        assert_eq!(
            request.headers.get("X-Test").map(String::as_str),
            Some("fixture")
        );
        assert_eq!(request.body.as_deref(), Some(b"input".as_slice()));
        assert!(request.timeout.unwrap() <= Duration::from_secs(1));
        assert!(!request.cancel.is_cancelled());
        let mut response = HttpResponse::new(201, vec![0xc4, 0xe3, 0xba, 0xc3]);
        response
            .headers
            .append("content-type", "text/plain; charset=GBK".parse().unwrap());
        response
            .headers
            .append("set-cookie", "fixture-a=1".parse().unwrap());
        response
            .headers
            .append("set-cookie", "fixture-b=2".parse().unwrap());
        response.final_url = Some("https://origin.example/final".into());
        Ok(response)
    }
}

struct Proxy(fn(ProxyStreamSpec));

#[async_trait::async_trait]
impl ProxyRegistryPort for Proxy {
    async fn register_stream(&self, spec: ProxyStreamSpec) -> Result<ProxyTaskHandle, IrisError> {
        (self.0)(spec);
        Ok(ProxyTaskHandle {
            task_id: "test".into(),
            engine_uri: "http://127.0.0.1:3210/proxy/stream/test".into(),
            expires_at_ms: 45_000,
        })
    }

    async fn release_stream(&self, _task_id: &str) -> Result<(), IrisError> {
        unreachable!()
    }

    async fn get_stream_stats(&self, _task_id: &str) -> Result<ProxyStreamStats, IrisError> {
        unreachable!()
    }

    async fn register_lan_relay(&self, _task_id: &str) -> Result<ProxyTaskHandle, IrisError> {
        unreachable!()
    }
}

fn runtime(script: &str, inject_ports: bool) -> SourcePackRuntime {
    bundle_runtime(&format!("{BUNDLE}\n__IRIS_SOURCES__.home = async () => {{ {script} }};"), inject_ports)
}

fn bundle_runtime(bundle: &str, inject_ports: bool) -> SourcePackRuntime {
    let fixture = FixturePack::default();
    let host = RuntimeHost {
        version: "0.1.0".into(),
        platform: HostPlatform::Windows,
        pan: None,
        http: inject_ports.then(|| Arc::new(Http) as Arc<dyn HttpFetcher>),
        proxy: inject_ports.then(|| Arc::new(Proxy(|spec| {
            assert_eq!(spec.upstream_url, "https://origin.example/live.m3u8");
            assert_eq!(spec.headers["Referer"], "https://origin.example/");
            assert_eq!(spec.allowed_domains, ["origin.example", "*.origin.example"]);
            assert_eq!(spec.kind, ProxyStreamKind::Hls);
            assert_eq!(spec.ttl_ms, 45_000);
        })) as Arc<dyn ProxyRegistryPort>),
    };
    SourcePackRuntime::new(bundle.as_bytes(), &fixture.sites, host).unwrap()
}

#[tokio::test]
async fn script_can_request_http_and_register_proxy_without_credential_access() {
    let runtime = runtime(
        r#"
        const host = irisHost;
        await new Promise(resolve => setTimeout(resolve, 1));
        host.log('info', 'synthetic secret');
        const response = await host.http({url:'https://origin.example/data', method:'post',
            headers:{'X-Test':'fixture'}, body:'input', timeoutMs:1000, charset:'auto', cancelToken:'fixture'});
        const timeout = await host.http({url:'https://origin.example/timeout', timeoutMs:5});
        const proxy = await host.registerProxyStream({url:'https://origin.example/live.m3u8',
            headers:{Referer:'https://origin.example/'}, ttlSeconds:45, preserveHeadersOnRedirect:true});
        return {response, timeout:timeout.errorType, proxy,
            hidden:host.getPanCreds('quark') === null && globalThis.getPanCreds === undefined,
            version:host.hostVersion, platform:host.platform};
    "#,
        true,
    );
    let result = runtime
        .home("sample", false, CancellationToken::new())
        .await
        .unwrap();
    assert_eq!(
        result,
        json!({
            "response":{"status":201,"headers":{"content-type":"text/plain; charset=GBK"},
                "body":"你好","setCookies":["fixture-a=1","fixture-b=2"],
                "url":"https://origin.example/final","finalUrl":"https://origin.example/final","truncated":false},
            "timeout":"timeout","proxy":"http://127.0.0.1:3210/proxy/stream/test",
            "hidden":true,"version":"0.1.0","platform":"windows"
        })
    );
}

#[tokio::test]
async fn script_http_limits_pan_probe_body_and_reports_truncation() {
    let runtime = runtime(
        "return await irisHost.http({url:'https://115.com/media'});",
        true,
    );
    let result = runtime
        .home("sample", false, CancellationToken::new())
        .await
        .unwrap();
    assert_eq!(result["status"], 200);
    assert_eq!(result["body"], "");
    assert_eq!(result["finalUrl"], "https://video.115vod.com/media");
    assert_eq!(result["truncated"], true);
}

struct FixturePan(Mutex<HttpHeaders>);

#[async_trait::async_trait]
impl PanHost for FixturePan {
    async fn resolve_share(&self, _: PanResolveRequest, _: CancellationToken) -> ShareResolveOutcome {
        unreachable!()
    }

    fn get_pan_creds(&self, pan: PanId) -> Option<HttpHeaders> {
        (pan == PanId::P115).then(|| self.0.lock().clone())
    }

    fn save_pan_creds(&self, pan: PanId, fields: HttpHeaders) {
        assert_eq!(pan, PanId::P115);
        self.0.lock().extend(fields);
    }

    fn all_pan_creds(&self) -> BTreeMap<String, HttpHeaders> {
        BTreeMap::from([("p115".into(), self.0.lock().clone())])
    }
}

#[tokio::test]
async fn script_refreshes_pan_credentials_and_registers_authenticated_media() {
    let bundle = format!(r#"{BUNDLE}
        __IRIS_SOURCES__.detail = (site, ids, creds) => {{
            const initial = irisHost.getPanCreds('Pan115');
            irisHost.savePanCreds('115', {{cookie:'fixture=new'}});
            return {{matched: initial.cookie === creds.p115.cookie,
                updated: irisHost.getPanCreds('P115').cookie === 'fixture=new',
                missing: irisHost.getPanCreds('unknown') === null}};
        }};
        __IRIS_SOURCES__.play = async (site, flag, token, creds) => ({{parse:0,
            url: await irisHost.registerProxyStream({{
                url:'https://115.com/media?type=M3U8', headers:{{Cookie:creds.p115.cookie}},
                preserveHeadersOnRedirect:true, ttlSeconds:45}})}});
    "#);
    let host = RuntimeHost {
        version: "0.1.0".into(),
        platform: HostPlatform::Windows,
        pan: Some(Arc::new(FixturePan(Mutex::new([("cookie".into(), "fixture=old".into())].into())))),
        http: None,
        proxy: Some(Arc::new(Proxy(|spec| {
            assert_eq!(spec.upstream_url, "https://115.com/media?type=M3U8");
            assert_eq!(spec.headers["Cookie"], "fixture=new");
            assert_eq!(
                spec.allowed_domains,
                ["*.115.com", "*.115cdn.net", "*.115cdn.com", "*.115vod.com"]
            );
            assert_eq!(spec.kind, ProxyStreamKind::Hls);
            assert_eq!(spec.format_hint, MediaFormatHint::Hls);
            assert_eq!(spec.ttl_ms, 45_000);
        }))),
    };
    let fixture = FixturePack::default();
    let runtime = SourcePackRuntime::new(bundle.as_bytes(), &fixture.sites, host).unwrap();
    let detail = runtime.detail("sample", &["one".into()], None, CancellationToken::new()).await.unwrap();
    assert_eq!(detail, json!({"matched":true,"updated":true,"missing":true}));
    let play = runtime.play("sample", "vod", "episode", None, CancellationToken::new()).await.unwrap();
    assert_eq!(play, json!({"parse":0,"url":"http://127.0.0.1:3210/proxy/stream/test"}));
}

#[tokio::test]
async fn script_crypto_and_html_match_official_package_contract() {
    let runtime = runtime(
        r#"
        const {http, crypto, html} = irisHost;
        const source = '<a HREF="/play" DaTa-ID="1">你好 <em>world</em></a>';
        const [selected] = html.select(source, 'a');
        const ciphertexts = ['YLZSOdc7xn+3XGIUY1645A==', 'I5omvg+qgCzyl4K1y/fxmA==', '0gffPSYnVknjvWeviCp3iA=='];
        return {
            missingHttp: (await http({url:'https://origin.example/data'})).status,
            md5: crypto.md5('abc'), sha256: crypto.sha256('abc'),
            sha1: crypto.sha1('abc'), hmacSha1: crypto.hmacSha1('key', 'data'),
            hex: [crypto.hexEncode('你好'), crypto.hexDecode('e4bda0e5a5bd')],
            gbk: [crypto.gbkEncode('你好'), crypto.gbkDecode('%C4%E3%BA%C3')],
            urlEncoded: crypto.urlEncode('a b/你'),
            aesCbc: crypto.aesEncrypt({data:'iris 测试', key:'a'.repeat(16), iv:'b'.repeat(16)}),
            aesEcb: crypto.aesEncrypt({data:'00112233445566778899aabbccddeeff',
                key:'000102030405060708090a0b0c0d0e0f', keyEncoding:'hex',
                mode:'ecb', padding:'none', inputEncoding:'hex', outputEncoding:'hex'}),
            aesEcbClear: crypto.aesDecrypt({data:'69c4e0d86a7b0430d8cdb78070b4c55a',
                key:'000102030405060708090a0b0c0d0e0f', keyEncoding:'hex',
                mode:'ecb', padding:'none', input:'hex', output:'hex'}),
            hmac: crypto.hmacSha256('key','data'),
            encoded: crypto.base64Encode('你好'), decoded: crypto.base64Decode('5L2g5aW9'),
            decrypted: ciphertexts.map((data, i) => crypto.aesDecrypt({data, key:'61'.repeat(16+i*8),
                iv:'62'.repeat(16),mode:'cbc',padding:'pkcs7',input:'base64',output:'utf8',
                keyEncoding:'hex',ivEncoding:'hex'})),
            hexDecrypted: crypto.aesDecrypt({data:'0eff2b5ba5ab5c08954cef71120df7a5',
                key:'0123456789abcdef',input:'hex'}),
            selected: {text:selected.text, attrs:selected.attrs},
            selectedMarkup: html.selectOne(selected.html, 'a[data-id="1"] em').text,
            one:html.selectOne(source, 'em'),
            missing:html.selectOne(source, 'p'),
            batch:html.selectBatch(source, ['[data-id="1"]', 'em', 'p']).map(list => list.length)
        };
    "#,
        false,
    );
    let result = runtime
        .home("sample", false, CancellationToken::new())
        .await
        .unwrap();
    assert_eq!(
        result,
        json!({
            "missingHttp":0,"md5":"900150983cd24fb0d6963f7d28e17f72",
            "sha256":"ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            "hmac":"5031fe3d989c6d1537a013fa6e739da23463fdaec3b70137d828e36ace221bd0",
            "sha1":"a9993e364706816aba3e25717850c26c9cd0d89d",
            "hmacSha1":"104152c5bfdca07bc633eebd46199f0255c9f49d",
            "hex":["e4bda0e5a5bd","你好"],"gbk":["%C4%E3%BA%C3","你好"],
            "urlEncoded":"a%20b%2F%E4%BD%A0",
            "aesCbc":"YLZSOdc7xn+3XGIUY1645A==",
            "aesEcb":"69c4e0d86a7b0430d8cdb78070b4c55a",
            "aesEcbClear":"00112233445566778899aabbccddeeff",
            "encoded":"5L2g5aW9","decoded":"你好","decrypted":["iris 测试","iris 测试","iris 测试"],
            "hexDecrypted":"iris 测试",
            "selected":{"text":"你好 world","attrs":{"href":"/play","data-id":"1"}},
            "selectedMarkup":"world",
            "one":{"text":"world","html":"<em>world</em>","attrs":{}},"missing":null,"batch":[1,1,0]
        })
    );
}

#[tokio::test]
async fn script_prelude_and_http_binary_inputs() {
    let runtime = runtime(r#"
        const url = new URL('../data?name=%E4%BD%A0', 'https://origin.example/a/b');
        const params = new URLSearchParams(url.search);
        url.searchParams.set('q', 'a b');
        const bytes = new Uint8Array([0, 0xc4, 0xe3]).subarray(1);
        const http = body => irisHost.http({url:'https://origin.example/bytes',
            method:'POST', body, followRedirect:false});
        const [view, buffer] = await Promise.all([http(bytes), http(bytes.slice().buffer)]);
        return {url:url.href, query:params.get('name'), view:view.body, buffer:buffer.body,
            utf8:new TextDecoder().decode(new TextEncoder().encode('你好')),
            base64:btoa('iris'), ascii:atob('aXJpcw=='), api:irisHost.apiVersion,
            frozen:Object.isFrozen(irisHost) && Object.isFrozen(irisHost.pan)};
    "#, true);
    let result = runtime.home("sample", false, CancellationToken::new()).await.unwrap();
    assert_eq!(result, json!({"url":"https://origin.example/data?name=%E4%BD%A0&q=a+b",
        "query":"你", "view":"你", "buffer":"你", "utf8":"你好", "base64":"aXJpcw==",
        "ascii":"iris", "api":1, "frozen":true}));
}

#[tokio::test]
async fn sixteen_searches_share_initialization_and_run_http_concurrently() {
    let bundle = format!(r#"{BUNDLE}
        let inits = 0;
        const initial = __IRIS_SOURCES__.init;
        __IRIS_SOURCES__.init = async function(raw) {{
            await new Promise(resolve => setTimeout(resolve, 1));
            inits++;
            return initial.call(this, raw);
        }};
        __IRIS_SOURCES__.search = async site => {{
            await Promise.resolve();
            const response = await irisHost.http({{url:'https://origin.example/concurrent/' + site}});
            await new Promise(resolve => setTimeout(resolve, 1));
            return {{inits, body:response.body}};
        }};
    "#);
    let runtime = bundle_runtime(&bundle, true);
    let start = Instant::now();
    let mut searches = tokio::task::JoinSet::new();
    for site in 0..16 {
        let runtime = runtime.clone();
        searches.spawn(async move {
            let result = runtime.search(&site.to_string(), "sample", 1, false, CancellationToken::new()).await.unwrap();
            assert_eq!(result, json!({"inits":1,"body":format!("https://origin.example/concurrent/{site}")}));
        });
    }
    while let Some(result) = searches.join_next().await { result.unwrap(); }
    assert!(start.elapsed() < Duration::from_millis(600), "{:?}", start.elapsed());
    runtime.init(CancellationToken::new()).await.unwrap();
    let result = runtime.search("again", "sample", 1, false, CancellationToken::new()).await.unwrap();
    assert_eq!(result["inits"], 1);
}

#[tokio::test]
async fn a_named_token_cancels_all_matching_requests() {
    let runtime = runtime(r#"
        const call = () => irisHost.http({url:'https://origin.example/timeout',cancelToken:'pending'});
        const requests = [call(), call()];
        await new Promise(resolve => setTimeout(resolve, 1));
        irisHost.cancel('pending');
        return (await Promise.all(requests)).map(response => response.errorType);
    "#, true);
    let result = runtime.home("sample", false, CancellationToken::new()).await.unwrap();
    assert_eq!(result, json!(["cancelled", "cancelled"]));
}

#[tokio::test]
async fn resolve_share_keeps_successful_media_lease_and_cancels_errors() {
    let request = PanResolveRequest {
        pan: PanId::P115,
        share_url: "https://115.com/s/sample".into(),
        file_id: Some("episode".into()),
        cursor: None,
    };
    let media = ShareResolveOutcome::Media {
        play: SourcePlayResult {
            parse: 0,
            url: "http://127.0.0.1:3210/proxy/stream/test".into(),
            format: MediaFormatHint::Auto,
            header: HttpHeaders::new(),
            streams: Vec::new(),
        },
    };
    let error = ShareResolveOutcome::Error {
        error_code: ErrorCode::PanAuthRequired,
        pan: request.pan,
        message: "fixture error".into(),
    };
    for (outcome, kind, cancelled) in [(media, "media", false), (error, "error", true)] {
        let media_cancel = CancellationToken::new();
        let rpc_cancel = media_cancel.child_token();
        let rpc = Arc::new(RpcContext {
            cancel: rpc_cancel.clone(),
            media_cancel: media_cancel.clone(),
            deadline: Instant::now() + Duration::from_secs(1),
            scope: Some(PanScope {
                pan: request.pan,
                share_url: request.share_url.clone(),
                file_id: request.file_id.clone(),
            }),
        });
        let observed = Arc::new(Mutex::new(None));
        let recorded = observed.clone();
        let pan: Arc<dyn PanHost> = Arc::new(move |_, token: CancellationToken| {
            *recorded.lock() = Some(token);
            std::future::ready(outcome.clone())
        });
        let result = resolve_share(Some(pan), request.clone(), rpc).await;
        rpc_cancel.cancel();
        assert_eq!(result["kind"], kind);
        let token = observed.lock().take().unwrap();
        assert_eq!(token.is_cancelled(), cancelled);
        if !cancelled {
            media_cancel.cancel();
            assert!(token.is_cancelled());
        }
    }
}

#[test]
fn parse_play_normalizes_mime_formats_string_headers_and_url_arrays() {
    let dash = crate::runtime::parse_play(json!({
        "parse": "0",
        "url": ["原画", "https://cdn.example/a.mpd", "高清", "https://cdn.example/b.mpd"],
        "format": "application/dash+xml",
        "header": "{\"Referer\":\"https://example.com\"}"
    }))
    .unwrap();
    assert_eq!(dash.parse, 0);
    assert_eq!(dash.url, "https://cdn.example/a.mpd");
    assert_eq!(dash.format, iris_model::MediaFormatHint::Dash);
    assert_eq!(dash.header.get("Referer").map(String::as_str), Some("https://example.com"));
    assert_eq!(dash.streams.len(), 2);

    let hls = crate::runtime::parse_play(json!({
        "url": "https://cdn.example/live.m3u8",
        "format": "m3u8",
        "header": null,
        "streams": null
    }))
    .unwrap();
    assert_eq!(hls.parse, 0);
    assert_eq!(hls.format, iris_model::MediaFormatHint::Hls);
}
