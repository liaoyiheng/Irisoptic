use axum::{
    Router,
    http::{HeaderMap, StatusCode, header},
    routing::get,
};
use iris_model::{MediaFormatHint, ProxyStreamKind, ProxyStreamSpec};
use tokio::net::TcpListener;

use crate::StreamProxyServer;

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
    let response = reqwest::get(handle.engine_uri).await.unwrap().error_for_status().unwrap();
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
                ],
                "0123",
            )
        }),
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
