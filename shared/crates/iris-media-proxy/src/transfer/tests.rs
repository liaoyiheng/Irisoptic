use axum::{
    Router,
    http::{HeaderMap, StatusCode, header},
    routing::get,
};
use iris_model::{MediaFormatHint, ProxyStreamKind, ProxyStreamSpec};
use tokio::net::TcpListener;

use crate::StreamProxyServer;

#[tokio::test]
async fn hls_non_manifest_only_exposes_safe_numbers_and_never_probes() {
    use axum::http::Method;
    use std::sync::{
        Arc,
        atomic::{AtomicUsize, Ordering::SeqCst},
    };
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();
    let calls = Arc::new(AtomicUsize::new(0));
    let count = calls.clone();
    let upstream = Router::new().route("/entry.m3u8", get(move |method: Method, headers: HeaderMap| {
        let count = count.clone();
        async move {
            assert_eq!(method, Method::GET);
            assert!(!headers.contains_key(header::RANGE));
            let (status, json) = match count.fetch_add(1, SeqCst) {
                0 => (StatusCode::OK, r#"{"errno":-6,"errmsg":"not login","Cookie":"private","token":"secret"}"#),
                1 => (StatusCode::FORBIDDEN, r#"{"Authorization":"Bearer private","code":"secret","nested":{"code":123}}"#),
                2 => (StatusCode::OK, r#"{"message":"private,\"errno\":123","code":403}"#),
                _ => (StatusCode::OK, r#"{"error_code":-42,"token":"secret"}"#),
            };
            (status, [(header::CONTENT_TYPE, "application/json; token=secret"), (header::SET_COOKIE, "private=secret")], json)
        }
    }));
    let server = tokio::spawn(async move { axum::serve(listener, upstream).await.unwrap() });
    let proxy = StreamProxyServer::new().unwrap();
    let handle = proxy
        .register_stream(ProxyStreamSpec {
            upstream_url: format!("http://{addr}/entry.m3u8?token=secret"),
            headers: [("Cookie".into(), "private=secret".into())].into(),
            allowed_domains: Vec::new(),
            kind: ProxyStreamKind::Direct,
            format_hint: MediaFormatHint::Auto,
            ttl_ms: 0,
            request_id: 1,
        })
        .await
        .unwrap();
    let client = reqwest::Client::builder().no_proxy().build().unwrap();
    for suffix in ["200;errno=-6", "403", "200;code=403", "200;error_code=-42"] {
        let response = client
            .get(&handle.engine_uri)
            .header(header::RANGE, "bytes=1-")
            .send()
            .await
            .unwrap();
        if suffix == "403" {
            assert_eq!(response.status(), 424);
            assert_eq!(
                response.headers()["x-iris-proxy-diagnostic"],
                "upstream_forbidden"
            );
            assert!(response.bytes().await.unwrap().is_empty());
            continue;
        }
        assert_eq!(response.status(), 502);
        let expected = format!("hls_non_m3u8;status={suffix}");
        assert_eq!(response.headers()["x-iris-proxy-diagnostic"], expected);
        assert!(!response.headers().contains_key(header::SET_COOKIE));
        assert_eq!(response.text().await.unwrap(), expected);
    }
    assert_eq!(calls.load(SeqCst), 4);
    server.abort();
}

mod content_probe;

#[tokio::test]
async fn accepts_hls_manifest_with_bom_and_leading_blank_lines() {
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();
    let upstream = Router::new().route(
        "/stream.m3u8",
        get(|| async { "\u{FEFF}\r\n \n#EXTM3U\n#EXTINF:5,\nsegment.ts\n" }),
    );
    let server = tokio::spawn(async move { axum::serve(listener, upstream).await.unwrap() });
    let proxy = StreamProxyServer::new().unwrap();
    let handle = proxy
        .register_stream(ProxyStreamSpec {
            upstream_url: format!("http://{addr}/stream.m3u8"),
            headers: Default::default(),
            allowed_domains: Vec::new(),
            kind: ProxyStreamKind::Hls,
            format_hint: MediaFormatHint::Hls,
            ttl_ms: 0,
            request_id: 1,
        })
        .await
        .unwrap();
    let response = reqwest::get(handle.engine_uri)
        .await
        .unwrap()
        .error_for_status()
        .unwrap();
    let manifest = response.text().await.unwrap();
    assert!(manifest.starts_with("#EXTM3U\n#EXTINF:5,\n"));
    assert!(!manifest.contains("segment.ts"));
    server.abort();
}

#[tokio::test]
async fn accepts_partial_206_slice_shorter_than_open_ended_range() {
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();
    let upstream = Router::new().route(
        "/video.mp4",
        get(move |headers: HeaderMap| async move {
            assert_eq!(headers[header::RANGE], "bytes=0-");
            assert_eq!(headers[header::HOST].to_str().unwrap(), addr.to_string());
            (
                StatusCode::PARTIAL_CONTENT,
                [
                    (header::CONTENT_RANGE, "bytes 0-3/10"),
                    (header::CONTENT_LENGTH, "4"),
                    (header::CONTENT_TYPE, "video/mp4"),
                ],
                "0123",
            )
        })
        .head(|| async { [(header::CONTENT_LENGTH, "10")] }),
    );
    let server = tokio::spawn(async move { axum::serve(listener, upstream).await.unwrap() });
    let proxy = StreamProxyServer::new().unwrap();
    let handle = proxy
        .register_stream(ProxyStreamSpec {
            upstream_url: format!("http://{addr}/video.mp4"),
            headers: [("Host".into(), "stale.example".into())].into(),
            allowed_domains: Vec::new(),
            kind: ProxyStreamKind::Direct,
            format_hint: MediaFormatHint::Auto,
            ttl_ms: 0,
            request_id: 1,
        })
        .await
        .unwrap();
    let response = reqwest::Client::builder()
        .no_proxy()
        .build()
        .unwrap()
        .get(handle.engine_uri)
        .header(header::RANGE, "bytes=0-")
        .send()
        .await
        .unwrap();
    assert_eq!(response.status(), StatusCode::PARTIAL_CONTENT);
    assert_eq!(response.headers()[header::CONTENT_RANGE], "bytes 0-3/10");
    assert_eq!(response.headers()[header::CONTENT_LENGTH], "4");
    assert_eq!(response.bytes().await.unwrap(), "0123");
    server.abort();
}
