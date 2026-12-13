use axum::{
    body::Body,
    http::{Response, header},
    routing::get,
};
use iris_model::HttpHeaders;
use tokio::io::{AsyncReadExt, AsyncWriteExt};

use super::{task::MAX_RESOURCES, *};

fn spec(url: String) -> ProxyStreamSpec {
    ProxyStreamSpec {
        upstream_url: url,
        headers: HttpHeaders::new(),
        allowed_domains: vec![],
        kind: ProxyStreamKind::Direct,
        format_hint: MediaFormatHint::Auto,
        ttl_ms: 0,
        request_id: 7,
    }
}

async fn listen() -> TcpListener {
    TcpListener::bind("127.0.0.1:0").await.unwrap()
}

#[tokio::test]
async fn range_suffix_and_ignored_range_keep_accurate_semantics() {
    let listener = listen().await;
    let origin = format!("http://{}", listener.local_addr().unwrap());
    let router = Router::new()
        .route(
            "/ranged",
            get(|headers: HeaderMap| async move {
                let mut response = Response::builder().header(header::CONTENT_TYPE, "video/mp4");
                if headers
                    .get(header::RANGE)
                    .is_some_and(|value| value == "bytes=7-9")
                {
                    response
                        .status(206)
                        .header(header::CONTENT_RANGE, "bytes 7-9/10")
                        .header(header::CONTENT_LENGTH, 3)
                        .body(Body::from("789"))
                        .unwrap()
                } else {
                    response = response.header(header::CONTENT_LENGTH, 10);
                    response.body(Body::from("0123456789")).unwrap()
                }
            }),
        )
        .route("/ignored", get(|| async { "0123456789" }));
    let upstream = tokio::spawn(async { axum::serve(listener, router).await });
    let proxy = StreamProxyServer::with_lan(Some(Ipv4Addr::LOCALHOST.into())).unwrap();
    let ranged = proxy
        .register_stream(spec(format!("{origin}/ranged")))
        .await
        .unwrap();
    let relay = proxy.register_lan_relay(&ranged.task_id).await.unwrap();
    let ignored = proxy
        .register_stream(spec(format!("{origin}/ignored")))
        .await
        .unwrap();
    let client = reqwest::Client::builder().no_proxy().build().unwrap();
    let result = client
        .get(&relay.engine_uri)
        .header(header::RANGE, "bytes=-3")
        .send()
        .await
        .unwrap();
    assert_eq!(result.status(), 206);
    assert_eq!(result.headers()[header::CONTENT_RANGE], "bytes 7-9/10");
    assert_eq!(result.bytes().await.unwrap(), "789");
    let result = client
        .get(&ignored.engine_uri)
        .header(header::RANGE, "bytes=1-4")
        .send()
        .await
        .unwrap();
    assert_eq!(result.status(), 200);
    assert_eq!(result.bytes().await.unwrap(), "0123456789");
    let result = client
        .get(&ignored.engine_uri)
        .header(header::RANGE, "bytes=100-")
        .send()
        .await
        .unwrap();
    assert_eq!(result.status(), 416);
    assert_eq!(result.headers()[header::CONTENT_RANGE], "bytes */10");
    proxy.release_stream(&relay.task_id).await.unwrap();
    proxy.release_stream(&relay.task_id).await.unwrap();
    assert_eq!(
        client.get(&relay.engine_uri).send().await.unwrap().status(),
        404
    );
    assert_eq!(
        proxy
            .get_stream_stats(&ranged.task_id)
            .await
            .unwrap()
            .upstream_media_bytes,
        3
    );
    upstream.abort();
}

#[tokio::test]
async fn truncated_response_resumes_at_first_missing_byte_with_validator() {
    let listener = listen().await;
    let origin = format!("http://{}/media", listener.local_addr().unwrap());
    let upstream = tokio::spawn(async move {
        let (mut first, _) = listener.accept().await.unwrap();
        accept_headers(&mut first).await;
        first.write_all(b"HTTP/1.1 200 OK\r\nContent-Length: 10\r\nAccept-Ranges: bytes\r\nETag: \"version1\"\r\nConnection: close\r\n\r\n01234").await.unwrap();
        first.shutdown().await.unwrap();
        let (mut second, _) = listener.accept().await.unwrap();
        let request = accept_headers(&mut second).await;
        assert!(request.contains("range: bytes=5-9\r\n"));
        assert!(request.contains("if-range: \"version1\"\r\n"));
        second.write_all(b"HTTP/1.1 206 Partial Content\r\nContent-Length: 5\r\nContent-Range: bytes 5-9/10\r\nETag: \"version1\"\r\nConnection: close\r\n\r\n56789").await.unwrap();
        second.shutdown().await.unwrap();
    });
    let proxy = StreamProxyServer::new().unwrap();
    let handle = proxy.register_stream(spec(origin)).await.unwrap();
    let result = reqwest::Client::builder()
        .no_proxy()
        .timeout(Duration::from_secs(5))
        .build()
        .unwrap()
        .get(&handle.engine_uri)
        .send()
        .await
        .unwrap()
        .bytes()
        .await
        .unwrap();
    assert_eq!(result, "0123456789");
    assert_eq!(
        proxy
            .get_stream_stats(&handle.task_id)
            .await
            .unwrap()
            .upstream_media_bytes,
        10
    );
    upstream.await.unwrap();
}

#[tokio::test]
async fn redirected_manifest_uses_final_base_and_drops_cross_origin_credentials() {
    let entry = listen().await;
    let target = listen().await;
    let start = format!("http://{}/entry", entry.local_addr().unwrap());
    let manifest = format!("http://{}/final/master.m3u8", target.local_addr().unwrap());
    let upstream_entry = tokio::spawn(async move {
        let router = Router::new().route(
            "/entry",
            get(move |headers: HeaderMap| async move {
                assert_eq!(headers[header::AUTHORIZATION], "Bearer sample");
                (StatusCode::FOUND, [(header::LOCATION, manifest)])
            }),
        );
        axum::serve(entry, router).await
    });
    let upstream_target = tokio::spawn(async move {
        let router = Router::new()
            .route(
                "/final/master.m3u8",
                get(|headers: HeaderMap| async move {
                    assert!(!headers.contains_key(header::AUTHORIZATION));
                    assert!(!headers.contains_key(header::COOKIE));
                    "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"key\"\nsegment.ts\n"
                }),
            )
            .route("/final/segment.ts", get(|| async { "media bytes" }));
        axum::serve(target, router).await
    });
    let proxy = StreamProxyServer::new().unwrap();
    let mut spec = spec(start);
    spec.kind = ProxyStreamKind::Hls;
    spec.headers
        .insert("Authorization".into(), "Bearer sample".into());
    spec.headers.insert("Cookie".into(), "test=value".into());
    let handle = proxy.register_stream(spec).await.unwrap();
    let client = reqwest::Client::builder().no_proxy().build().unwrap();
    let manifest = client
        .get(&handle.engine_uri)
        .send()
        .await
        .unwrap()
        .text()
        .await
        .unwrap();
    assert!(manifest.contains(&format!("URI=\"{}/", handle.engine_uri)));
    let segment = manifest
        .lines()
        .find(|line| !line.starts_with('#'))
        .unwrap();
    assert!(segment.starts_with(&handle.engine_uri));
    let result = client
        .get(segment)
        .send()
        .await
        .unwrap()
        .text()
        .await
        .unwrap();
    assert_eq!(result, "media bytes");
    assert_eq!(
        proxy
            .get_stream_stats(&handle.task_id)
            .await
            .unwrap()
            .upstream_media_bytes,
        11
    );
    upstream_entry.abort();
    upstream_target.abort();
}

#[tokio::test]
async fn activity_renews_default_idle_lease_but_keeps_explicit_deadline() {
    let proxy = StreamProxyServer::new().unwrap();
    let mut stream = spec("https://example.com/media".into());
    let sliding = proxy.register_stream(stream.clone()).await.unwrap();
    stream.ttl_ms = 45_000;
    let fixed = proxy.register_stream(stream).await.unwrap();
    let registry = proxy.registry.lock();
    let sliding = &registry.0[&sliding.task_id].task;
    let fixed = &registry.0[&fixed.task_id].task;
    let deadline = sliding.deadline();
    let activity = deadline - Duration::from_secs(60);
    sliding.touch(activity);
    assert_eq!(sliding.deadline(), activity + Duration::from_secs(1800));
    assert!(!sliding.is_expired(deadline));
    let deadline = fixed.deadline();
    fixed.touch(deadline - Duration::from_secs(1));
    assert_eq!(fixed.deadline(), deadline);
    assert!(fixed.is_expired(deadline));
}

#[tokio::test]
async fn lookup_only_returns_live_loopback_tasks_on_this_listener() {
    let proxy = StreamProxyServer::with_lan(Some(Ipv4Addr::LOCALHOST.into())).unwrap();
    let stream = spec("https://example.com/media".into());
    let handle = proxy.register_stream(stream.clone()).await.unwrap();
    let relay = proxy.register_lan_relay(&handle.task_id).await.unwrap();
    let lookup = |uri: &str| ProxyRegistryPort::lookup_loopback_task_id(&proxy, uri);
    assert_eq!(lookup(&handle.engine_uri), Some(handle.task_id.clone()));
    let uri = Url::parse(&handle.engine_uri).unwrap();
    let port = uri.port().unwrap();
    assert_eq!(
        lookup(&format!("http://localhost:{port}{}", uri.path())),
        Some(handle.task_id.clone())
    );
    let wrong_port = if port == 1 { 2 } else { 1 };
    for invalid in [
        format!("http://localhost:{wrong_port}{}", uri.path()),
        format!("http://localhost:{port}/proxy/stream/unknown"),
        format!("http://localhost:{port}/proxy/stream/{}", relay.task_id),
        format!("{}/child", handle.engine_uri),
    ] {
        assert_eq!(lookup(&invalid), None);
    }
    proxy.release_stream(&handle.task_id).await.unwrap();
    assert_eq!(lookup(&handle.engine_uri), None);
    let expired = proxy.register_stream(stream).await.unwrap();
    *proxy.registry.lock().0[&expired.task_id].task.expires.lock() = Instant::now();
    assert_eq!(lookup(&expired.engine_uri), None);
}

#[tokio::test]
async fn child_reuses_source_token_and_eviction_clears_its_index() {
    let proxy = StreamProxyServer::new().unwrap();
    let handle = proxy
        .register_stream(spec("https://example.com/live.m3u8".into()))
        .await
        .unwrap();
    let task = proxy.registry.lock().0[&handle.task_id].task.clone();
    let source = |index: usize| Source {
        url: task.source.url.join(&format!("{index}.ts")).unwrap(),
        headers: HttpHeaders::new(),
        hls: false,
        depth: 1,
    };
    let old_token = task.child(source(0)).unwrap();
    assert_eq!(task.child(source(0)).unwrap(), old_token);
    let before_fill = Instant::now() - Duration::from_secs(1);
    for index in 1..MAX_RESOURCES {
        task.child(source(index)).unwrap();
    }
    task.resources.lock().resolve(&old_token, before_fill).unwrap();
    task.child(source(MAX_RESOURCES)).unwrap();
    assert!(task.resources.lock().resolve(&old_token, Instant::now()).is_none());
    let new_token = task.child(source(0)).unwrap();
    assert_ne!(new_token, old_token);
    assert_eq!(task.child(source(0)).unwrap(), new_token);
}

async fn accept_headers(socket: &mut tokio::net::TcpStream) -> String {
    let mut headers = Vec::new();
    while !headers.ends_with(b"\r\n\r\n") {
        headers.push(socket.read_u8().await.unwrap());
    }
    String::from_utf8(headers).unwrap().to_ascii_lowercase()
}
