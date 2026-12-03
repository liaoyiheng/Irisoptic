use std::io::{Read, Write};
use std::net::TcpListener;
use std::sync::atomic::Ordering;

use super::*;
use crate::stream_proxy_registry::{
    DEFAULT_STREAM_TTL_SECS, MAX_ACTIVE_STREAMS, MAX_STREAM_TTL_SECS, MIN_STREAM_TTL_SECS,
};

fn extract_token(proxy_url: &str) -> &str {
    proxy_url
        .rsplit('/')
        .next()
        .expect("token segment in proxy url")
}

#[tokio::test]
async fn stream_proxy_forwards_range_206_and_head() {
    let listener = TcpListener::bind("127.0.0.1:0").expect("bind");
    let addr = listener.local_addr().expect("addr");

    let server = std::thread::spawn(move || {
        let full = b"0123456789abcdefghij";
        for idx in 0..2 {
            let (mut stream, _) = listener.accept().expect("accept");
            let mut buf = [0u8; 2048];
            let n = stream.read(&mut buf).expect("read");
            let req = String::from_utf8_lossy(&buf[..n]);
            if idx == 0 {
                assert!(req.contains("range: bytes=0-9") || req.contains("Range: bytes=0-9"));
                let slice = &full[0..10];
                let header = format!(
                    "HTTP/1.1 206 Partial Content\r\nContent-Type: video/mp4\r\nContent-Range: bytes 0-9/20\r\nAccept-Ranges: bytes\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                    slice.len()
                );
                stream.write_all(header.as_bytes()).expect("write hdr");
                stream.write_all(slice).expect("write body");
            } else {
                assert!(req.starts_with("HEAD /video "));
                let header = "HTTP/1.1 200 OK\r\nContent-Type: video/mp4\r\nAccept-Ranges: bytes\r\nContent-Length: 20\r\nConnection: close\r\n\r\n";
                stream.write_all(header.as_bytes()).expect("write head");
            }
        }
    });

    let proxy = StreamProxyServer::new(None).expect("proxy");
    let url = proxy
        .register_stream(ProxyStreamSpec {
            url: format!("http://{addr}/video"),
            headers: Vec::new(),
            ttl_seconds: 120,
            preserve_headers_on_redirect: true,
        })
        .await
        .expect("register");

    let client = reqwest::Client::new();
    let range_resp = client
        .get(&url)
        .header("Range", "bytes=0-9")
        .send()
        .await
        .expect("range get");
    assert_eq!(range_resp.status(), reqwest::StatusCode::PARTIAL_CONTENT);
    assert_eq!(
        range_resp.headers().get("content-range").and_then(|v| v.to_str().ok()),
        Some("bytes 0-9/20")
    );
    assert_eq!(
        range_resp.headers().get("accept-ranges").and_then(|v| v.to_str().ok()),
        Some("bytes")
    );
    assert_eq!(range_resp.bytes().await.expect("bytes"), b"0123456789".as_ref());

    let head_resp = client.head(&url).send().await.expect("head");
    assert_eq!(head_resp.status(), reqwest::StatusCode::OK);
    assert_eq!(
        head_resp.headers().get("content-length").and_then(|v| v.to_str().ok()),
        Some("20")
    );
    server.join().expect("join");
}

#[tokio::test]
async fn stream_proxy_preserves_or_strips_headers_across_redirects() {
    let target_listener = TcpListener::bind("127.0.0.1:0").expect("bind target");
    let target_addr = target_listener.local_addr().expect("target addr");
    let redir_listener = TcpListener::bind("127.0.0.1:0").expect("bind redir");
    let redir_addr = redir_listener.local_addr().expect("redir addr");

    let redir_thread = std::thread::spawn(move || {
        for _ in 0..2 {
            let (mut stream, _) = redir_listener.accept().expect("accept redir");
            let mut buf = [0u8; 2048];
            let _ = stream.read(&mut buf);
            let resp = format!(
                "HTTP/1.1 302 Found\r\nLocation: http://{target_addr}/cdn\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
            );
            stream.write_all(resp.as_bytes()).expect("write redir");
        }
    });

    let target_thread = std::thread::spawn(move || {
        for idx in 0..2 {
            let (mut stream, _) = target_listener.accept().expect("accept target");
            let mut buf = [0u8; 4096];
            let n = stream.read(&mut buf).expect("read target");
            let req = String::from_utf8_lossy(&buf[..n]).to_ascii_lowercase();
            if idx == 0 {
                assert!(req.contains("cookie: token=secret"));
                assert!(req.contains("referer: https://origin.test/"));
                assert!(req.contains("range: bytes=0-3"));
            } else {
                assert!(!req.contains("cookie:"));
                assert!(!req.contains("authorization:"));
                assert!(req.contains("referer: https://origin.test/"));
            }
            let body = "abcd";
            let resp = format!(
                "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 0-3/10\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}",
                body.len()
            );
            stream.write_all(resp.as_bytes()).expect("write target");
        }
    });

    let proxy = StreamProxyServer::new(None).expect("proxy");
    let headers = vec![
        HeaderEntry {
            name: "Cookie".to_string(),
            value: "token=secret".to_string(),
        },
        HeaderEntry {
            name: "Authorization".to_string(),
            value: "Bearer xyz".to_string(),
        },
        HeaderEntry {
            name: "Referer".to_string(),
            value: "https://origin.test/".to_string(),
        },
    ];

    let preserved_url = proxy
        .register_stream(ProxyStreamSpec {
            url: format!("http://{redir_addr}/play"),
            headers: headers.clone(),
            ttl_seconds: 60,
            preserve_headers_on_redirect: true,
        })
        .await
        .expect("register preserved");
    let stripped_url = proxy
        .register_stream(ProxyStreamSpec {
            url: format!("http://{redir_addr}/play"),
            headers,
            ttl_seconds: 60,
            preserve_headers_on_redirect: false,
        })
        .await
        .expect("register stripped");

    let client = reqwest::Client::new();
    let r1 = client
        .get(&preserved_url)
        .header("Range", "bytes=0-3")
        .send()
        .await
        .expect("get preserved");
    assert_eq!(r1.status(), reqwest::StatusCode::PARTIAL_CONTENT);
    assert_eq!(r1.bytes().await.expect("bytes"), b"abcd".as_ref());

    let r2 = client
        .get(&stripped_url)
        .header("Range", "bytes=0-3")
        .send()
        .await
        .expect("get stripped");
    assert_eq!(r2.status(), reqwest::StatusCode::PARTIAL_CONTENT);

    redir_thread.join().expect("redir join");
    target_thread.join().expect("target join");
}

#[tokio::test]
async fn stream_proxy_returns_410_for_expired_and_404_for_unknown() {
    assert_eq!(clamp_ttl_seconds(0), DEFAULT_STREAM_TTL_SECS);
    assert_eq!(clamp_ttl_seconds(5), MIN_STREAM_TTL_SECS);
    assert_eq!(clamp_ttl_seconds(99_999), MAX_STREAM_TTL_SECS);

    let proxy = StreamProxyServer::new(None).expect("proxy");
    let stream_url = proxy
        .register_stream(ProxyStreamSpec {
            url: "http://127.0.0.1:9/video.mp4".to_string(),
            headers: Vec::new(),
            ttl_seconds: 30,
            preserve_headers_on_redirect: true,
        })
        .await
        .expect("register");
    let token = extract_token(&stream_url).to_string();

    {
        let mut reg = proxy.handle.inner.registry.lock().await;
        let entry = reg.active.get_mut(&token).expect("active entry");
        entry.expires_at = Instant::now() - Duration::from_secs(1);
    }

    let client = reqwest::Client::new();
    let gone_resp = client.get(&stream_url).send().await.expect("gone req");
    assert_eq!(gone_resp.status(), reqwest::StatusCode::GONE);

    let unknown_url = stream_url.replace(&token, "nonexistent-token-0000");
    let missing_resp = client.get(&unknown_url).send().await.expect("missing req");
    assert_eq!(missing_resp.status(), reqwest::StatusCode::NOT_FOUND);
}

#[tokio::test]
async fn stream_proxy_evicts_oldest_when_capacity_exceeded() {
    let proxy = StreamProxyServer::new(None).expect("proxy");
    let mut urls = Vec::new();
    for idx in 0..=MAX_ACTIVE_STREAMS {
        let u = proxy
            .register_stream(ProxyStreamSpec {
                url: format!("http://127.0.0.1:9/{idx}.mp4"),
                headers: Vec::new(),
                ttl_seconds: 60 + idx as u64,
                preserve_headers_on_redirect: true,
            })
            .await
            .expect("register");
        urls.push(u);
    }

    let first_token = extract_token(&urls[0]);
    let last_token = extract_token(&urls[MAX_ACTIVE_STREAMS]);
    let reg = proxy.handle.inner.registry.lock().await;
    assert_eq!(reg.active.len(), MAX_ACTIVE_STREAMS);
    assert!(!reg.active.contains_key(first_token));
    assert!(reg.active.contains_key(last_token));
}

fn spawn_mock_range_cdn(
    payload: Arc<Vec<u8>>,
    truncate_first_hit_for_offset: Option<usize>,
) -> (std::net::SocketAddr, Arc<std::sync::atomic::AtomicUsize>) {
    let hits = Arc::new(std::sync::atomic::AtomicUsize::new(0));
    let truncated_once = Arc::new(std::sync::atomic::AtomicBool::new(false));
    let hits_clone = Arc::clone(&hits);

    let std_listener = TcpListener::bind("127.0.0.1:0").expect("bind mock cdn");
    let addr = std_listener.local_addr().expect("cdn addr");
    std_listener.set_nonblocking(true).expect("nonblocking");

    tokio::spawn(async move {
        let listener = tokio::net::TcpListener::from_std(std_listener).expect("tokio listener");
        loop {
            let Ok((mut sock, _)) = listener.accept().await else {
                break;
            };
            let data = Arc::clone(&payload);
            let hits = Arc::clone(&hits_clone);
            let trunc_flag = Arc::clone(&truncated_once);
            tokio::spawn(async move {
                use tokio::io::{AsyncReadExt, AsyncWriteExt};
                let mut buf = [0u8; 4096];
                let Ok(n) = sock.read(&mut buf).await else {
                    return;
                };
                if n == 0 {
                    return;
                }
                hits.fetch_add(1, Ordering::SeqCst);
                let req = String::from_utf8_lossy(&buf[..n]);
                let range_line = req
                    .lines()
                    .find_map(|l| {
                        let (k, v) = l.split_once(':')?;
                        k.trim().eq_ignore_ascii_case("range").then(|| v.trim())
                    })
                    .unwrap_or("bytes=0-");

                let total = data.len();
                let (start, end) =
                    match crate::stream_proxy_range::parse_single_range_header(range_line) {
                        Some(crate::stream_proxy_range::ParsedRange::Bounded { start, end }) => {
                            (start as usize, (end as usize).min(total - 1))
                        }
                        Some(crate::stream_proxy_range::ParsedRange::From { start }) => {
                            (start as usize, total - 1)
                        }
                        _ => (0, total - 1),
                    };

                let slice = &data[start..=end];
                let full_len = slice.len();
                let header = format!(
                    "HTTP/1.1 206 Partial Content\r\nContent-Type: video/mp4\r\nAccept-Ranges: bytes\r\nContent-Range: bytes {start}-{end}/{total}\r\nContent-Length: {full_len}\r\nConnection: close\r\n\r\n"
                );
                let _ = sock.write_all(header.as_bytes()).await;

                if truncate_first_hit_for_offset == Some(start)
                    && !trunc_flag.swap(true, Ordering::SeqCst)
                {
                    // Simulate abrupt CDN drop mid-chunk while advertising full Content-Length.
                    let _ = sock.write_all(&slice[..64 * 1024]).await;
                    let _ = sock.shutdown().await;
                    return;
                }
                let _ = sock.write_all(slice).await;
                let _ = sock.shutdown().await;
            });
        }
    });

    (addr, hits)
}

#[tokio::test]
async fn stream_proxy_concurrent_multi_range_and_lru_cache_on_large_file() {
    let total_size = 2_621_440usize; // 2.5 MB -> 5 blocks of 512 KB
    let payload: Vec<u8> = (0..total_size).map(|i| (i % 251) as u8).collect();
    let payload = Arc::new(payload);
    let (addr, hits) = spawn_mock_range_cdn(Arc::clone(&payload), None);

    let proxy = StreamProxyServer::new(None).expect("proxy");
    let url = proxy
        .register_stream(ProxyStreamSpec {
            url: format!("http://{addr}/movie.mp4"),
            headers: Vec::new(),
            ttl_seconds: 120,
            preserve_headers_on_redirect: true,
        })
        .await
        .expect("register");

    let client = reqwest::Client::new();
    let resp = client
        .get(&url)
        .header("Range", "bytes=0-")
        .send()
        .await
        .expect("open-ended range");
    assert_eq!(resp.status(), reqwest::StatusCode::PARTIAL_CONTENT);
    assert_eq!(
        resp.headers().get("content-range").and_then(|v| v.to_str().ok()),
        Some("bytes 0-2621439/2621440")
    );
    let body = resp.bytes().await.expect("full body");
    assert_eq!(body.len(), total_size);
    assert_eq!(body.as_ref(), payload.as_slice());

    let hits_after_first = hits.load(Ordering::SeqCst);
    assert!(hits_after_first >= 5, "expected multi-block fetches, got {hits_after_first}");

    // Second seek into tail should hit LRU block cache with zero new upstream calls.
    let seek_resp = client
        .get(&url)
        .header("Range", "bytes=2000000-2621439")
        .send()
        .await
        .expect("cached seek");
    assert_eq!(seek_resp.status(), reqwest::StatusCode::PARTIAL_CONTENT);
    let seek_bytes = seek_resp.bytes().await.expect("seek bytes");
    assert_eq!(seek_bytes.as_ref(), &payload[2_000_000..total_size]);
    assert_eq!(
        hits.load(Ordering::SeqCst),
        hits_after_first,
        "expected LRU cache hit with zero extra upstream requests"
    );
}

#[tokio::test]
async fn stream_proxy_retries_truncated_chunk_without_premature_eof() {
    let total_size = 1_572_864usize; // 1.5 MB -> 3 blocks of 512 KB
    let payload: Vec<u8> = (0..total_size).map(|i| ((i * 7 + 13) % 251) as u8).collect();
    let payload = Arc::new(payload);
    // Force block 1 (offset 524288) to prematurely EOF on its first attempt.
    let (addr, hits) = spawn_mock_range_cdn(Arc::clone(&payload), Some(524_288));

    let proxy = StreamProxyServer::new(None).expect("proxy");
    let url = proxy
        .register_stream(ProxyStreamSpec {
            url: format!("http://{addr}/movie.mp4"),
            headers: Vec::new(),
            ttl_seconds: 120,
            preserve_headers_on_redirect: true,
        })
        .await
        .expect("register");

    let client = reqwest::Client::new();
    let resp = client
        .get(&url)
        .header("Range", "bytes=0-")
        .send()
        .await
        .expect("get with retry");
    assert_eq!(resp.status(), reqwest::StatusCode::PARTIAL_CONTENT);
    let body = resp.bytes().await.expect("recovered body");
    assert_eq!(body.len(), total_size);
    assert_eq!(body.as_ref(), payload.as_slice());
    assert!(
        hits.load(Ordering::SeqCst) >= 4,
        "expected retry hit on truncated block"
    );
}

#[tokio::test]
async fn stream_proxy_rewrites_hls_relative_segments_and_forwards_auth_headers() {
    use axum::{Router, response::IntoResponse, routing::get};
    let app = Router::new()
        .route(
            "/hls/master/media.m3u8",
            get(|| async {
                let body = concat!(
                    "#EXTM3U\n",
                    "#EXT-X-VERSION:3\n",
                    "#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"\n",
                    "#EXTINF:4.0,\n",
                    "seg-001.ts?auth_key=abc&x-oss-process=if_status_eq_404{hls/ts,abc}\n",
                    "#EXT-X-ENDLIST\n"
                );
                (
                    [(header::CONTENT_TYPE, "application/vnd.apple.mpegurl")],
                    body,
                )
            }),
        )
        .route(
            "/hls/master/seg-001.ts",
            get(|headers: HeaderMap| async move {
                let cookie = headers
                    .get("cookie")
                    .and_then(|v| v.to_str().ok())
                    .unwrap_or("")
                    .to_string();
                if cookie != "quark_sess=ok" {
                    return (StatusCode::FORBIDDEN, "missing cookie").into_response();
                }
                (StatusCode::OK, "TS-SEGMENT-PAYLOAD").into_response()
            }),
        )
        .route(
            "/hls/master/key.bin",
            get(|headers: HeaderMap| async move {
                let cookie = headers
                    .get("cookie")
                    .and_then(|v| v.to_str().ok())
                    .unwrap_or("")
                    .to_string();
                if cookie != "quark_sess=ok" {
                    return (StatusCode::FORBIDDEN, "missing cookie").into_response();
                }
                (StatusCode::OK, "0123456789abcdef").into_response()
            }),
        );

    let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.expect("bind");
    let addr = listener.local_addr().expect("addr");
    tokio::spawn(async move {
        let _ = axum::serve(listener, app).await;
    });

    let proxy = StreamProxyServer::new(None).expect("proxy");
    let playlist_url = proxy
        .register_stream(ProxyStreamSpec {
            url: format!("http://{addr}/hls/master/media.m3u8"),
            headers: vec![HeaderEntry {
                name: "Cookie".to_string(),
                value: "quark_sess=ok".to_string(),
            }],
            ttl_seconds: 120,
            preserve_headers_on_redirect: true,
        })
        .await
        .expect("register");

    let client = reqwest::Client::new();
    let resp = client.get(&playlist_url).send().await.expect("get m3u8");
    assert_eq!(resp.status(), reqwest::StatusCode::OK);
    let m3u8 = resp.text().await.expect("m3u8 text");
    assert!(m3u8.contains("/proxy/stream/"));
    assert!(m3u8.contains("/sub?u="));

    let seg_path = m3u8
        .lines()
        .find(|line| line.starts_with("/proxy/stream/"))
        .expect("rewritten segment line");
    let base = Url::parse(&playlist_url).expect("base");
    let seg_url = base.join(seg_path).expect("join seg");
    let seg_resp = client.get(seg_url).send().await.expect("get ts");
    assert_eq!(seg_resp.status(), reqwest::StatusCode::OK);
    assert_eq!(seg_resp.text().await.expect("ts body"), "TS-SEGMENT-PAYLOAD");

    let key_line = m3u8
        .lines()
        .find(|line| line.starts_with("#EXT-X-KEY:"))
        .expect("key line");
    let key_start = key_line.find("URI=\"").expect("uri") + 5;
    let key_end = key_line[key_start..].find('"').expect("end quote") + key_start;
    let key_url = base.join(&key_line[key_start..key_end]).expect("join key");
    let key_resp = client.get(key_url).send().await.expect("get key");
    assert_eq!(key_resp.status(), reqwest::StatusCode::OK);
    assert_eq!(key_resp.text().await.expect("key body"), "0123456789abcdef");
}
