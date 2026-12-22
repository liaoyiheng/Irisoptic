use std::sync::{
    Arc,
    atomic::{AtomicUsize, Ordering},
};

use axum::{
    body::Body,
    http::{Response, header},
    routing::any,
};
use bytes::Bytes;

use super::*;
use crate::{ProxyRefreshCallback, ProxyRefreshTarget, ProxyStreamOptions};

async fn serve(router: Router) -> (String, tokio::task::JoinHandle<()>) {
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let origin = format!("http://{}", listener.local_addr().unwrap());
    let task = tokio::spawn(async move { axum::serve(listener, router).await.unwrap() });
    (origin, task)
}

fn spec(url: String) -> ProxyStreamSpec {
    ProxyStreamSpec {
        upstream_url: url,
        headers: Default::default(),
        allowed_domains: Vec::new(),
        kind: ProxyStreamKind::Direct,
        format_hint: MediaFormatHint::Auto,
        ttl_ms: 0,
        request_id: 83,
    }
}

#[tokio::test]
async fn proxy_rejects_non_media_and_maps_upstream_status() {
    let router = Router::new().route(
        "/{case}",
        any(
            |axum::extract::Path(case): axum::extract::Path<String>| async move {
                match case.as_str() {
                    "html" => (
                        StatusCode::OK,
                        [(header::CONTENT_TYPE, "text/html; charset=utf-8")],
                        "login",
                    ),
                    "html-body" => (
                        StatusCode::OK,
                        [(header::CONTENT_TYPE, "video/mp4")],
                        "\r\n\u{FEFF}<!DOCTYPE html>",
                    ),
                    "json" => (
                        StatusCode::OK,
                        [(header::CONTENT_TYPE, "application/json")],
                        r#"{"error":"expired"}"#,
                    ),
                    "json-body" => (
                        StatusCode::OK,
                        [(header::CONTENT_TYPE, "application/octet-stream")],
                        r#" {"error":true}"#,
                    ),
                    _ => (
                        StatusCode::from_u16(case.parse().unwrap()).unwrap(),
                        [(header::CONTENT_TYPE, "text/plain")],
                        "private",
                    ),
                }
            },
        ),
    );
    let (base, server) = serve(router).await;
    let proxy = StreamProxyServer::new().unwrap();
    let client = reqwest::Client::builder().no_proxy().build().unwrap();
    for (path, status, diagnostic) in [
        ("html", 502, "upstream_non_media"),
        ("html-body", 502, "upstream_non_media"),
        ("json", 502, "upstream_non_media"),
        ("json-body", 502, "upstream_non_media"),
        ("401", 424, "upstream_unauthorized"),
        ("403", 424, "upstream_forbidden"),
        ("404", 424, "upstream_not_found"),
        ("410", 424, "upstream_not_found"),
    ] {
        let local = proxy
            .register_stream(spec(format!("{base}/{path}")))
            .await
            .unwrap();
        let response = client.get(local.engine_uri).send().await.unwrap();
        assert_eq!(response.status(), status, "{path}");
        assert_eq!(response.headers()["x-iris-proxy-diagnostic"], diagnostic);
        assert!(response.bytes().await.unwrap().is_empty());
    }
    server.abort();
}

#[tokio::test]
async fn extensionless_hls_is_detected_rewritten_and_serves_its_segment() {
    let router = Router::new()
        .route(
            "/{kind}",
            any(
                |axum::extract::Path(kind): axum::extract::Path<String>| async move {
                    let mime = match kind.as_str() {
                        "text" => "text/plain; charset=utf-8",
                        "bytes" => "application/octet-stream",
                        _ => panic!("unexpected playlist path"),
                    };
                    let chunks = ["\u{FEFF} \n#EX", "TM3U\n#EXTINF:1,\n", "segment.ts\n"];
                    let stream = futures_util::stream::iter(chunks.map(Ok::<_, std::io::Error>));
                    ([(header::CONTENT_TYPE, mime)], Body::from_stream(stream))
                },
            ),
        )
        .route(
            "/segment.ts",
            get(|| async { ([(header::CONTENT_TYPE, "video/mp2t")], "Gsegment") }),
        );
    let (base, server) = serve(router).await;
    let proxy = StreamProxyServer::new().unwrap();
    let client = reqwest::Client::builder().no_proxy().build().unwrap();
    for path in ["text", "bytes"] {
        let local = proxy
            .register_stream(spec(format!("{base}/{path}")))
            .await
            .unwrap();
        let response = client.get(&local.engine_uri).send().await.unwrap();
        assert_eq!(response.status(), 200);
        assert_eq!(response.headers()["x-iris-detected-format"], "hls");
        assert_eq!(
            response.headers()[header::CONTENT_TYPE],
            "application/vnd.apple.mpegurl"
        );
        let manifest = response.text().await.unwrap();
        assert!(manifest.starts_with("#EXTM3U\n#EXTINF:1,\n"));
        let segment = manifest.lines().nth(2).unwrap();
        assert!(segment.starts_with(&local.engine_uri));
        assert_eq!(
            client
                .get(segment)
                .send()
                .await
                .unwrap()
                .text()
                .await
                .unwrap(),
            "Gsegment"
        );
    }
    server.abort();
}

#[tokio::test]
async fn container_probe_replays_every_byte_of_a_streaming_range() {
    let router = Router::new().route(
        "/{format}",
        get(
            |axum::extract::Path(format): axum::extract::Path<String>,
             method: axum::http::Method,
             headers: HeaderMap| async move {
                if method == axum::http::Method::HEAD {
                    return Response::builder()
                        .header(header::CONTENT_LENGTH, 1200)
                        .body(Body::empty())
                        .unwrap();
                }
                assert_eq!(headers[header::RANGE], "bytes=0-1023");
                let bytes = container(&format);
                let chunks = [
                    bytes.slice(..1),
                    bytes.slice(1..5),
                    bytes.slice(5..600),
                    bytes.slice(600..),
                ];
                let stream = futures_util::stream::iter(chunks.map(Ok::<_, std::io::Error>));
                Response::builder()
                    .status(206)
                    .header(header::CONTENT_RANGE, "bytes 0-1023/1200")
                    .header(header::CONTENT_LENGTH, 1024)
                    .header(header::CONTENT_TYPE, "application/octet-stream")
                    .body(Body::from_stream(stream))
                    .unwrap()
            },
        ),
    );
    let (base, server) = serve(router).await;
    let proxy = StreamProxyServer::new().unwrap();
    let client = reqwest::Client::builder().no_proxy().build().unwrap();
    for format in ["mp4", "mkv", "flv", "ts"] {
        let local = proxy
            .register_stream(spec(format!("{base}/{format}")))
            .await
            .unwrap();
        let response = client
            .get(local.engine_uri)
            .header(header::RANGE, "bytes=0-1023")
            .send()
            .await
            .unwrap();
        assert_eq!(response.status(), 206);
        assert_eq!(response.headers()["x-iris-detected-format"], format);
        assert_eq!(
            response.headers()[header::CONTENT_RANGE],
            "bytes 0-1023/1200"
        );
        assert_eq!(response.bytes().await.unwrap(), container(format));
    }
    server.abort();
}

fn container(format: &str) -> Bytes {
    let marker: &[u8] = match format {
        "mp4" => b"\0\0\0\x18ftyp",
        "mkv" => b"\x1a\x45\xdf\xa3",
        "flv" => b"FLV",
        "ts" => b"\x47",
        _ => unreachable!(),
    };
    let mut bytes = marker.to_vec();
    bytes.extend((marker.len()..1024).map(|i| i as u8));
    bytes.into()
}

#[tokio::test]
async fn expired_root_refreshes_once_and_preserves_range_and_new_headers() {
    use axum::{extract::Path, http::Method};
    let router = Router::new()
        .route(
            "/old/{status}",
            any(
                |Path(status): Path<u16>, method: Method, headers: HeaderMap| async move {
                    assert_eq!(headers[header::AUTHORIZATION], "old-fixture");
                    if method == Method::GET {
                        assert_eq!(headers[header::RANGE], "bytes=20-23");
                    }
                    StatusCode::from_u16(status).unwrap()
                },
            ),
        )
        .route(
            "/new/{mode}",
            any(
                |Path(mode): Path<String>, method: Method, headers: HeaderMap| async move {
                    assert_eq!(headers[header::AUTHORIZATION], "new-fixture");
                    if method == Method::HEAD {
                        return Response::builder()
                            .header(header::CONTENT_LENGTH, 100)
                            .body(Body::empty())
                            .unwrap();
                    }
                    assert_eq!(headers[header::RANGE], "bytes=20-23");
                    if mode == "deny" {
                        return Response::builder().status(403).body(Body::empty()).unwrap();
                    }
                    Response::builder()
                        .status(206)
                        .header(header::CONTENT_RANGE, "bytes 20-23/100")
                        .body(Body::from("data"))
                        .unwrap()
                },
            ),
        );
    let (base, server) = serve(router).await;
    let proxy = StreamProxyServer::new().unwrap();
    let client = reqwest::Client::builder().no_proxy().build().unwrap();
    for (status, mode) in [(403, "ok"), (410, "ok"), (403, "deny"), (410, "fail")] {
        let count = Arc::new(AtomicUsize::new(0));
        let calls = count.clone();
        let new_url = format!("{base}/new/{mode}");
        let callback: ProxyRefreshCallback = Arc::new(move || {
            calls.fetch_add(1, Ordering::SeqCst);
            let upstream_url = new_url.clone();
            Box::pin(async move {
                tokio::task::yield_now().await;
                if mode == "fail" {
                    return Err(iris_model::IrisError::invalid_input(
                        "fixture refresh failed",
                    ));
                }
                Ok(ProxyRefreshTarget {
                    upstream_url,
                    headers: [("Authorization".into(), "new-fixture".into())].into(),
                })
            })
        });
        let mut spec = spec(format!("{base}/old/{status}"));
        spec.headers
            .insert("Authorization".into(), "old-fixture".into());
        let local = proxy
            .register_stream_with_options(
                spec,
                ProxyStreamOptions {
                    request_id: Some("play-83".into()),
                    refresh_callback: Some(callback),
                },
            )
            .await
            .unwrap();
        let request = || {
            client
                .get(&local.engine_uri)
                .header(header::RANGE, "bytes=20-23")
                .send()
        };
        let (first, concurrent) = tokio::join!(request(), request());
        for response in [first, concurrent, request().await] {
            let response = response.unwrap();
            if mode == "ok" {
                assert_eq!(response.status(), 206);
                assert_eq!(response.headers()[header::CONTENT_RANGE], "bytes 20-23/100");
                assert_eq!(response.bytes().await.unwrap(), "data");
            } else {
                assert_eq!(response.status(), 424);
                assert_eq!(
                    response.headers()["x-iris-proxy-diagnostic"],
                    if mode == "fail" {
                        "upstream_not_found"
                    } else {
                        "upstream_forbidden"
                    }
                );
            }
        }
        assert_eq!(count.load(Ordering::SeqCst), 1);
    }
    server.abort();
}
