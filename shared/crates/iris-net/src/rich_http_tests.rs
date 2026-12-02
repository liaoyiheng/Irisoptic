use std::io::{Read, Write};
use std::net::TcpListener;
use std::sync::atomic::{AtomicUsize, Ordering};

use super::*;
use crate::{IrisHttpClient, NetConfig};

#[tokio::test]
async fn rich_request_captures_redirect_final_url_and_raw_set_cookies() {
    let listener = TcpListener::bind("127.0.0.1:0").expect("bind");
    let addr = listener.local_addr().expect("addr");

    let server = std::thread::spawn(move || {
        for idx in 0..2 {
            let (mut stream, _) = listener.accept().expect("accept");
            let mut buf = [0u8; 2048];
            let _ = stream.read(&mut buf);
            if idx == 0 {
                let resp = "HTTP/1.1 302 Found\r\nLocation: /final?a=1\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
                stream.write_all(resp.as_bytes()).expect("write 302");
            } else {
                let body = "done";
                let resp = format!(
                    "HTTP/1.1 200 OK\r\nSet-Cookie: sid=abc; Path=/\r\nSet-Cookie: theme=dark; HttpOnly\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}",
                    body.len()
                );
                stream.write_all(resp.as_bytes()).expect("write 200");
            }
        }
    });

    let client = IrisHttpClient::new(NetConfig::default()).expect("client");
    let resp = client
        .send_rich_request(
            RichHttpRequest {
                method: "GET".to_string(),
                url: format!("http://{addr}/start"),
                headers: Vec::new(),
                body: None,
                follow_redirects: true,
                timeout_ms: Some(3_000),
                max_bytes: None,
            },
            CancellationToken::new(),
        )
        .await;

    assert_eq!(resp.status, 200);
    assert_eq!(resp.url, format!("http://{addr}/final?a=1"));
    assert_eq!(
        resp.set_cookies,
        vec![
            "sid=abc; Path=/".to_string(),
            "theme=dark; HttpOnly".to_string(),
        ]
    );
    assert_eq!(resp.body, b"done");
    assert!(!resp.truncated);
    assert_eq!(resp.error_kind, None);
    server.join().expect("join");
}

#[tokio::test]
async fn rich_request_truncates_at_max_bytes_without_error() {
    let listener = TcpListener::bind("127.0.0.1:0").expect("bind");
    let addr = listener.local_addr().expect("addr");

    let server = std::thread::spawn(move || {
        let (mut stream, _) = listener.accept().expect("accept");
        let mut buf = [0u8; 1024];
        let _ = stream.read(&mut buf);
        let payload = vec![b'A'; 64];
        let header = format!(
            "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
            payload.len()
        );
        let _ = stream.write_all(header.as_bytes());
        let _ = stream.write_all(&payload);
    });

    let client = IrisHttpClient::new(NetConfig::default()).expect("client");
    let resp = client
        .send_rich_request(
            RichHttpRequest {
                method: "GET".to_string(),
                url: format!("http://{addr}/big"),
                headers: Vec::new(),
                body: None,
                follow_redirects: true,
                timeout_ms: Some(3_000),
                max_bytes: Some(16),
            },
            CancellationToken::new(),
        )
        .await;

    assert_eq!(resp.status, 200);
    assert!(resp.truncated);
    assert_eq!(resp.body, vec![b'A'; 16]);
    assert_eq!(resp.error_kind, None);
    assert!(
        resp.headers
            .iter()
            .any(|h| h.name == "x-iris-truncated" && h.value == "1")
    );
    let _ = server.join();
}

#[tokio::test]
async fn rich_request_returns_structured_timeout_cancelled_and_invalid_url() {
    let listener = TcpListener::bind("127.0.0.1:0").expect("bind");
    let addr = listener.local_addr().expect("addr");

    let _server = std::thread::spawn(move || {
        while let Ok((mut stream, _)) = listener.accept() {
            let mut buf = [0u8; 512];
            let _ = stream.read(&mut buf);
            std::thread::sleep(Duration::from_secs(2));
        }
    });

    let client = IrisHttpClient::new(NetConfig::default()).expect("client");

    let timeout_resp = client
        .send_rich_request(
            RichHttpRequest {
                method: "GET".to_string(),
                url: format!("http://{addr}/slow"),
                headers: Vec::new(),
                body: None,
                follow_redirects: true,
                timeout_ms: Some(50),
                max_bytes: None,
            },
            CancellationToken::new(),
        )
        .await;
    assert_eq!(timeout_resp.status, 0);
    assert_eq!(timeout_resp.error_kind, Some(HttpErrorKind::Timeout));
    assert_eq!(timeout_resp.error_kind.map(|k| k.as_str()), Some("timeout"));
    assert!(timeout_resp.error_message.is_some());

    let cancel = CancellationToken::new();
    let cancel_trigger = cancel.clone();
    tokio::spawn(async move {
        tokio::time::sleep(Duration::from_millis(40)).await;
        cancel_trigger.cancel();
    });
    let cancel_resp = client
        .send_rich_request(
            RichHttpRequest {
                method: "GET".to_string(),
                url: format!("http://{addr}/slow-cancel"),
                headers: Vec::new(),
                body: None,
                follow_redirects: true,
                timeout_ms: Some(5_000),
                max_bytes: None,
            },
            cancel,
        )
        .await;
    assert_eq!(cancel_resp.status, 0);
    assert_eq!(cancel_resp.error_kind, Some(HttpErrorKind::Cancelled));

    let invalid_resp = client
        .send_rich_request(
            RichHttpRequest {
                method: "GET".to_string(),
                url: "not a valid url".to_string(),
                headers: Vec::new(),
                body: None,
                follow_redirects: true,
                timeout_ms: None,
                max_bytes: None,
            },
            CancellationToken::new(),
        )
        .await;
    assert_eq!(invalid_resp.status, 0);
    assert_eq!(invalid_resp.error_kind, Some(HttpErrorKind::InvalidUrl));
}

#[tokio::test]
async fn concurrency_limiter_enforces_per_host_cap_and_cancels_waiters() {
    let limiter = Arc::new(HttpConcurrencyLimiter::new(16, 2));
    let active = Arc::new(AtomicUsize::new(0));
    let peak = Arc::new(AtomicUsize::new(0));

    let mut handles = Vec::new();
    for _ in 0..4 {
        let lim = limiter.clone();
        let active_c = active.clone();
        let peak_c = peak.clone();
        handles.push(tokio::spawn(async move {
            let _permit = lim
                .acquire(Some("example.com"), &CancellationToken::new())
                .await
                .expect("permit");
            let cur = active_c.fetch_add(1, Ordering::SeqCst) + 1;
            peak_c.fetch_max(cur, Ordering::SeqCst);
            tokio::time::sleep(Duration::from_millis(40)).await;
            active_c.fetch_sub(1, Ordering::SeqCst);
        }));
    }
    for h in handles {
        h.await.expect("join");
    }
    assert!(peak.load(Ordering::SeqCst) <= 2);

    let _p1 = limiter
        .acquire(Some("blocked.local"), &CancellationToken::new())
        .await
        .expect("p1");
    let _p2 = limiter
        .acquire(Some("blocked.local"), &CancellationToken::new())
        .await
        .expect("p2");
    let cancel = CancellationToken::new();
    let cancel_trigger = cancel.clone();
    tokio::spawn(async move {
        tokio::time::sleep(Duration::from_millis(30)).await;
        cancel_trigger.cancel();
    });
    let err = limiter
        .acquire(Some("blocked.local"), &cancel)
        .await
        .err()
        .expect("should cancel while waiting");
    assert_eq!(err, HttpErrorKind::Cancelled);
}

struct MockLegacyFetcher;

impl HttpFetcher for MockLegacyFetcher {
    fn get_text<'a>(
        &'a self,
        _url: &'a str,
        _headers: &'a [HeaderEntry],
        _cancel: CancellationToken,
    ) -> crate::BoxFuture<'a, Result<String, IrisError>> {
        Box::pin(async { Ok("0123456789".to_string()) })
    }

    fn send_request<'a>(
        &'a self,
        _req: HttpRequest,
        _cancel: CancellationToken,
    ) -> crate::BoxFuture<'a, Result<crate::HttpResponse, IrisError>> {
        Box::pin(async {
            Ok(crate::HttpResponse {
                status: 200,
                headers: vec![HeaderEntry {
                    name: "Set-Cookie".to_string(),
                    value: "a=1".to_string(),
                }],
                body: b"abcdefghij".to_vec(),
            })
        })
    }
}

#[tokio::test]
async fn default_send_rich_request_truncates_and_extracts_cookies() {
    let fetcher = MockLegacyFetcher;
    let resp = fetcher
        .send_rich_request(
            RichHttpRequest {
                method: "GET".to_string(),
                url: "https://example.invalid/".to_string(),
                headers: Vec::new(),
                body: None,
                follow_redirects: true,
                timeout_ms: None,
                max_bytes: Some(4),
            },
            CancellationToken::new(),
        )
        .await;
    assert_eq!(resp.status, 200);
    assert_eq!(resp.body, b"abcd");
    assert!(resp.truncated);
    assert_eq!(resp.set_cookies, vec!["a=1".to_string()]);
    assert!(
        resp.headers
            .iter()
            .any(|h| h.name == "x-iris-truncated" && h.value == "1")
    );
}
