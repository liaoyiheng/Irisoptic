//! HTTP client and cancellation-aware fetcher abstraction for Irisoptic.

mod download;
mod rich_http;
mod stream_proxy;
mod stream_proxy_hls;
mod stream_proxy_hls_prefetch;
mod stream_proxy_http;
mod stream_proxy_range;
mod stream_proxy_registry;
mod stream_proxy_scheduler;

use std::future::Future;
use std::path::Path;
use std::pin::Pin;
use std::sync::Arc;
use std::time::Duration;

use iris_model::{HeaderEntry, IrisError};
use reqwest::Method;
use reqwest::header::{HeaderMap, HeaderName, HeaderValue};
use tokio_util::sync::CancellationToken;
use url::Url;

pub use download::DownloadProgress;

pub use rich_http::{
    DEFAULT_RICH_HTTP_MAX_BYTES, HttpConcurrencyLimiter, HttpErrorKind, RichHttpRequest,
    RichHttpResponse,
};
pub use stream_proxy::{ProxyStreamSpec, StreamProxyRegistrar, StreamProxyServer};

/// Boxed `Send` future returned by `HttpFetcher` so implementations remain object-safe
/// (`Arc<dyn HttpFetcher>`) without requiring a proc-macro dependency.
pub type BoxFuture<'a, T> = Pin<Box<dyn Future<Output = T> + Send + 'a>>;

/// Network configuration for `IrisHttpClient`.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct NetConfig {
    pub timeout_ms: u64,
    pub proxy_url: Option<String>,
    pub user_agent: String,
}

impl Default for NetConfig {
    fn default() -> Self {
        Self {
            timeout_ms: 15_000,
            proxy_url: None,
            user_agent: "okhttp/3.15".to_string(),
        }
    }
}

/// Generic HTTP request descriptor reused by script and core layers.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HttpRequest {
    pub method: String,
    pub url: String,
    pub headers: Vec<HeaderEntry>,
    pub body: Option<Vec<u8>>,
    pub follow_redirects: bool,
    pub timeout_ms: Option<u64>,
}

/// Generic HTTP response payload returned by [`HttpFetcher::send_request`].
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HttpResponse {
    pub status: u16,
    pub headers: Vec<HeaderEntry>,
    pub body: Vec<u8>,
}

/// Replaceable async HTTP fetcher trait used by source adapters and unit tests.
pub trait HttpFetcher: Send + Sync {
    fn get_text<'a>(
        &'a self,
        url: &'a str,
        headers: &'a [HeaderEntry],
        cancel: CancellationToken,
    ) -> BoxFuture<'a, Result<String, IrisError>>;

    fn get_bytes<'a>(
        &'a self,
        url: &'a str,
        headers: &'a [HeaderEntry],
        cancel: CancellationToken,
    ) -> BoxFuture<'a, Result<Vec<u8>, IrisError>> {
        Box::pin(async move {
            let text = self.get_text(url, headers, cancel).await?;
            Ok(text.into_bytes())
        })
    }

    fn send_request<'a>(
        &'a self,
        req: HttpRequest,
        cancel: CancellationToken,
    ) -> BoxFuture<'a, Result<HttpResponse, IrisError>> {
        Box::pin(async move {
            let body = self.get_bytes(&req.url, &req.headers, cancel).await?;
            Ok(HttpResponse {
                status: 200,
                headers: Vec::new(),
                body,
            })
        })
    }

    fn send_rich_request<'a>(
        &'a self,
        req: RichHttpRequest,
        cancel: CancellationToken,
    ) -> BoxFuture<'a, RichHttpResponse> {
        Box::pin(async move { rich_http::default_send_rich_request(self, req, cancel).await })
    }

    fn download_to_file<'a>(
        &'a self,
        url: &'a str,
        headers: &'a [HeaderEntry],
        dest_path: &'a Path,
        on_progress: Arc<dyn Fn(DownloadProgress) + Send + Sync>,
        cancel: CancellationToken,
    ) -> BoxFuture<'a, Result<u64, IrisError>> {
        Box::pin(async move {
            download::default_download_to_file(self, url, headers, dest_path, on_progress, cancel)
                .await
        })
    }
}

/// Concrete `reqwest`-backed HTTP client with proxy, timeout, and cancellation support.
#[derive(Debug, Clone)]
pub struct IrisHttpClient {
    client: reqwest::Client,
    no_redirect_client: reqwest::Client,
    download_client: reqwest::Client,
    limiter: HttpConcurrencyLimiter,
    config: NetConfig,
}

fn build_reqwest_client(
    config: &NetConfig,
    follow_redirects: bool,
) -> Result<reqwest::Client, IrisError> {
    let timeout_ms = config.timeout_ms.max(1);
    let connect_timeout_ms = timeout_ms.min(5_000);
    let mut builder = reqwest::Client::builder()
        .connect_timeout(Duration::from_millis(connect_timeout_ms))
        .timeout(Duration::from_millis(timeout_ms))
        .pool_idle_timeout(Duration::from_secs(60))
        .pool_max_idle_per_host(8)
        .user_agent(&config.user_agent);

    if !follow_redirects {
        builder = builder.redirect(reqwest::redirect::Policy::none());
    }

    builder = apply_proxy(builder, config.proxy_url.as_deref())?;

    builder
        .build()
        .map_err(|e| IrisError::Network(format!("failed to build HTTP client: {e}")))
}

impl IrisHttpClient {
    /// Creates a new `IrisHttpClient` from `NetConfig`.
    pub fn new(config: NetConfig) -> Result<Self, IrisError> {
        let client = build_reqwest_client(&config, true)?;
        let no_redirect_client = build_reqwest_client(&config, false)?;
        let download_client = download::build_download_client(&config)?;
        Ok(Self {
            client,
            no_redirect_client,
            download_client,
            limiter: HttpConcurrencyLimiter::default(),
            config,
        })
    }

    /// Returns the immutable network configuration of this client.
    pub fn config(&self) -> &NetConfig {
        &self.config
    }

    async fn acquire_permit(
        &self,
        parsed_url: &Url,
        cancel: &CancellationToken,
    ) -> Result<rich_http::ConcurrencyPermit, IrisError> {
        self.limiter
            .acquire(parsed_url.host_str(), cancel)
            .await
            .map_err(|kind| match kind {
                HttpErrorKind::Cancelled => IrisError::Cancelled,
                other => IrisError::Network(format!("concurrency limiter error: {other:?}")),
            })
    }

    /// Performs an arbitrary HTTP request with method, headers, body, redirect, and timeout control.
    pub async fn send_request(
        &self,
        req: HttpRequest,
        cancel: CancellationToken,
    ) -> Result<HttpResponse, IrisError> {
        if cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }

        let method_upper = req.method.trim().to_ascii_uppercase();
        let method = Method::from_bytes(method_upper.as_bytes()).map_err(|e| {
            IrisError::InvalidInput(format!("invalid HTTP method '{}': {e}", req.method))
        })?;

        let parsed_url = Url::parse(&req.url).map_err(|e| {
            IrisError::InvalidInput(format!("invalid request url '{}': {e}", req.url))
        })?;
        let header_map = build_header_map(&req.headers)?;
        let _permit = self.acquire_permit(&parsed_url, &cancel).await?;
        let http_client = if req.follow_redirects {
            &self.client
        } else {
            &self.no_redirect_client
        };

        let mut builder = http_client.request(method, parsed_url).headers(header_map);
        if let Some(body) = req.body {
            builder = builder.body(body);
        }
        if let Some(timeout_ms) = req.timeout_ms {
            builder = builder.timeout(Duration::from_millis(timeout_ms.max(1)));
        }

        let response = tokio::select! {
            biased;
            _ = cancel.cancelled() => return Err(IrisError::Cancelled),
            res = builder.send() => res.map_err(|e| IrisError::Network(format!("request failed for {}: {e}", req.url)))?,
        };

        let status = response.status().as_u16();
        let headers = response
            .headers()
            .iter()
            .map(|(name, value)| HeaderEntry {
                name: name.as_str().to_string(),
                value: header_value_to_string(value),
            })
            .collect();

        let bytes = tokio::select! {
            biased;
            _ = cancel.cancelled() => return Err(IrisError::Cancelled),
            res = response.bytes() => res.map_err(|e| IrisError::Network(format!("failed reading bytes for {}: {e}", req.url)))?,
        };

        Ok(HttpResponse {
            status,
            headers,
            body: bytes.to_vec(),
        })
    }

    /// Performs an HTTP GET request and returns the response body as text.
    /// Listens to `cancel` via `tokio::select!` and returns `IrisError::Cancelled` if cancelled.
    pub async fn get_text(
        &self,
        url: &str,
        headers: &[HeaderEntry],
        cancel: CancellationToken,
    ) -> Result<String, IrisError> {
        if cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }

        let parsed_url = Url::parse(url)
            .map_err(|e| IrisError::InvalidInput(format!("invalid request url '{url}': {e}")))?;

        let header_map = build_header_map(headers)?;
        let _permit = self.acquire_permit(&parsed_url, &cancel).await?;
        let request = self.client.get(parsed_url).headers(header_map);

        let response = tokio::select! {
            biased;
            _ = cancel.cancelled() => return Err(IrisError::Cancelled),
            res = request.send() => res.map_err(|e| IrisError::Network(format!("request failed for {url}: {e}")))?,
        };

        let status = response.status();
        if !status.is_success() {
            return Err(IrisError::Network(format!(
                "HTTP {} for {url}",
                status.as_u16()
            )));
        }

        let text = tokio::select! {
            biased;
            _ = cancel.cancelled() => return Err(IrisError::Cancelled),
            res = response.text() => res.map_err(|e| IrisError::Network(format!("failed reading body for {url}: {e}")))?,
        };

        Ok(text)
    }

    /// Performs an HTTP GET request and returns the raw response body bytes.
    /// Listens to `cancel` via `tokio::select!` and returns `IrisError::Cancelled` if cancelled.
    pub async fn get_bytes(
        &self,
        url: &str,
        headers: &[HeaderEntry],
        cancel: CancellationToken,
    ) -> Result<Vec<u8>, IrisError> {
        if cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }

        let parsed_url = Url::parse(url)
            .map_err(|e| IrisError::InvalidInput(format!("invalid request url '{url}': {e}")))?;

        let header_map = build_header_map(headers)?;
        let _permit = self.acquire_permit(&parsed_url, &cancel).await?;
        let request = self.client.get(parsed_url).headers(header_map);

        let response = tokio::select! {
            biased;
            _ = cancel.cancelled() => return Err(IrisError::Cancelled),
            res = request.send() => res.map_err(|e| IrisError::Network(format!("request failed for {url}: {e}")))?,
        };

        let status = response.status();
        if !status.is_success() {
            return Err(IrisError::Network(format!(
                "HTTP {} for {url}",
                status.as_u16()
            )));
        }

        let bytes = tokio::select! {
            biased;
            _ = cancel.cancelled() => return Err(IrisError::Cancelled),
            res = response.bytes() => res.map_err(|e| IrisError::Network(format!("failed reading bytes for {url}: {e}")))?,
        };

        Ok(bytes.to_vec())
    }

    /// Performs an enhanced non-throwing HTTP request with concurrency limiting,
    /// final redirect URL tracking, raw `Set-Cookie` headers, and 4 MiB body truncation.
    pub async fn send_rich_request(
        &self,
        req: RichHttpRequest,
        cancel: CancellationToken,
    ) -> RichHttpResponse {
        rich_http::execute_rich_request(
            &self.client,
            &self.no_redirect_client,
            &self.limiter,
            req,
            cancel,
        )
        .await
    }

    /// Streams an HTTP GET response directly to `dest_path` with progress callbacks
    /// and cancellation support, deleting partial files on error or cancellation.
    pub async fn download_to_file(
        &self,
        url: &str,
        headers: &[HeaderEntry],
        dest_path: &Path,
        on_progress: Arc<dyn Fn(DownloadProgress) + Send + Sync>,
        cancel: CancellationToken,
    ) -> Result<u64, IrisError> {
        download::stream_download_to_file(
            &self.download_client,
            url,
            headers,
            dest_path,
            on_progress,
            cancel,
        )
        .await
    }
}

impl HttpFetcher for IrisHttpClient {
    fn get_text<'a>(
        &'a self,
        url: &'a str,
        headers: &'a [HeaderEntry],
        cancel: CancellationToken,
    ) -> BoxFuture<'a, Result<String, IrisError>> {
        Box::pin(async move { IrisHttpClient::get_text(self, url, headers, cancel).await })
    }

    fn get_bytes<'a>(
        &'a self,
        url: &'a str,
        headers: &'a [HeaderEntry],
        cancel: CancellationToken,
    ) -> BoxFuture<'a, Result<Vec<u8>, IrisError>> {
        Box::pin(async move { IrisHttpClient::get_bytes(self, url, headers, cancel).await })
    }

    fn send_request<'a>(
        &'a self,
        req: HttpRequest,
        cancel: CancellationToken,
    ) -> BoxFuture<'a, Result<HttpResponse, IrisError>> {
        Box::pin(async move { IrisHttpClient::send_request(self, req, cancel).await })
    }

    fn send_rich_request<'a>(
        &'a self,
        req: RichHttpRequest,
        cancel: CancellationToken,
    ) -> BoxFuture<'a, RichHttpResponse> {
        Box::pin(async move { IrisHttpClient::send_rich_request(self, req, cancel).await })
    }

    fn download_to_file<'a>(
        &'a self,
        url: &'a str,
        headers: &'a [HeaderEntry],
        dest_path: &'a Path,
        on_progress: Arc<dyn Fn(DownloadProgress) + Send + Sync>,
        cancel: CancellationToken,
    ) -> BoxFuture<'a, Result<u64, IrisError>> {
        Box::pin(async move {
            IrisHttpClient::download_to_file(self, url, headers, dest_path, on_progress, cancel)
                .await
        })
    }
}

pub(crate) fn apply_proxy(
    mut builder: reqwest::ClientBuilder,
    proxy_url: Option<&str>,
) -> Result<reqwest::ClientBuilder, IrisError> {
    if let Some(proxy_raw) = proxy_url.map(str::trim).filter(|s| !s.is_empty()) {
        let proxy = reqwest::Proxy::all(proxy_raw)
            .map_err(|e| IrisError::InvalidInput(format!("invalid proxy url: {e}")))?;
        builder = builder.proxy(proxy);
    }
    Ok(builder)
}

pub(crate) fn header_value_to_string(value: &HeaderValue) -> String {
    value
        .to_str()
        .map(ToOwned::to_owned)
        .unwrap_or_else(|_| String::from_utf8_lossy(value.as_bytes()).into_owned())
}

pub(crate) fn build_header_map(headers: &[HeaderEntry]) -> Result<HeaderMap, IrisError> {
    let mut map = HeaderMap::with_capacity(headers.len());
    for entry in headers {
        let name = HeaderName::from_bytes(entry.name.trim().as_bytes()).map_err(|e| {
            IrisError::InvalidInput(format!("invalid header name '{}': {e}", entry.name))
        })?;
        let value = HeaderValue::from_str(entry.value.trim()).map_err(|e| {
            IrisError::InvalidInput(format!("invalid header value for '{}': {e}", entry.name))
        })?;
        map.append(name, value);
    }
    Ok(map)
}

#[cfg(test)]
mod tests {
    use std::io::{Read, Write};
    use std::net::TcpListener;
    use std::time::Duration;

    use super::*;

    #[tokio::test]
    async fn pre_cancelled_token_returns_cancelled_immediately() {
        let client = IrisHttpClient::new(NetConfig::default()).expect("create client");
        let cancel = CancellationToken::new();
        cancel.cancel();

        let err = client
            .get_text("https://example.invalid/test", &[], cancel)
            .await
            .expect_err("expected cancelled error");
        assert_eq!(err, IrisError::Cancelled);
    }

    #[tokio::test]
    async fn active_cancellation_aborts_inflight_request() {
        let listener = TcpListener::bind("127.0.0.1:0").expect("bind local listener");
        let addr = listener.local_addr().expect("local addr");

        let server_thread = std::thread::spawn(move || {
            if let Ok((mut stream, _)) = listener.accept() {
                let mut buf = [0u8; 512];
                let _ = stream.read(&mut buf);
                std::thread::sleep(Duration::from_secs(5));
            }
        });

        let client = IrisHttpClient::new(NetConfig {
            timeout_ms: 10_000,
            proxy_url: None,
            user_agent: "IrisopticTest/0.1".to_string(),
        })
        .expect("create client");

        let cancel = CancellationToken::new();
        let cancel_trigger = cancel.clone();
        tokio::spawn(async move {
            tokio::time::sleep(Duration::from_millis(60)).await;
            cancel_trigger.cancel();
        });

        let url = format!("http://{addr}/slow");
        let err = client
            .get_text(&url, &[], cancel)
            .await
            .expect_err("expected cancellation");
        assert_eq!(err, IrisError::Cancelled);
        drop(server_thread);
    }

    #[tokio::test]
    async fn fetches_local_http_response_with_custom_headers() {
        let listener = TcpListener::bind("127.0.0.1:0").expect("bind local listener");
        let addr = listener.local_addr().expect("local addr");

        let server_thread = std::thread::spawn(move || {
            let (mut stream, _) = listener.accept().expect("accept");
            let mut buf = [0u8; 2048];
            let n = stream.read(&mut buf).expect("read request");
            let req = String::from_utf8_lossy(&buf[..n]);
            assert!(req.contains("x-test-token: abc123") || req.contains("X-Test-Token: abc123"));
            let body = "hello-iris";
            let resp = format!(
                "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}",
                body.len()
            );
            stream.write_all(resp.as_bytes()).expect("write response");
        });

        let client = IrisHttpClient::new(NetConfig::default()).expect("create client");
        let url = format!("http://{addr}/ok");
        let headers = vec![HeaderEntry {
            name: "X-Test-Token".to_string(),
            value: "abc123".to_string(),
        }];

        let text = client
            .get_text(&url, &headers, CancellationToken::new())
            .await
            .expect("get_text ok");
        assert_eq!(text, "hello-iris");
        server_thread.join().expect("server thread joined");
    }

    #[test]
    fn rejects_invalid_proxy_url() {
        let err = IrisHttpClient::new(NetConfig {
            timeout_ms: 5_000,
            proxy_url: Some("://bad-proxy".to_string()),
            user_agent: "Irisoptic/0.1".to_string(),
        })
        .expect_err("invalid proxy should fail");
        assert!(matches!(err, IrisError::InvalidInput(_)));
    }

    #[test]
    fn default_user_agent_matches_tvbox_okhttp() {
        assert_eq!(NetConfig::default().user_agent, "okhttp/3.15");
    }

    #[tokio::test]
    async fn send_request_supports_post_body_headers_and_redirect_control() {
        let listener = TcpListener::bind("127.0.0.1:0").expect("bind local listener");
        let addr = listener.local_addr().expect("local addr");

        let server_thread = std::thread::spawn(move || {
            for idx in 0..2 {
                let (mut stream, _) = listener.accept().expect("accept");
                let mut buf = [0u8; 4096];
                let n = stream.read(&mut buf).expect("read request");
                let req = String::from_utf8_lossy(&buf[..n]);
                if idx == 0 {
                    assert!(req.starts_with("POST /submit "));
                    assert!(req.contains("ping=pong"));
                    let body = "created";
                    let resp = format!(
                        "HTTP/1.1 201 Created\r\nX-Custom: ok\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}",
                        body.len()
                    );
                    stream.write_all(resp.as_bytes()).expect("write post response");
                } else {
                    assert!(req.starts_with("GET /redir "));
                    let resp = "HTTP/1.1 302 Found\r\nLocation: /target\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
                    stream.write_all(resp.as_bytes()).expect("write redirect response");
                }
            }
        });

        let client = IrisHttpClient::new(NetConfig::default()).expect("create client");
        let post_resp = client
            .send_request(
                HttpRequest {
                    method: "POST".to_string(),
                    url: format!("http://{addr}/submit"),
                    headers: vec![HeaderEntry {
                        name: "Content-Type".to_string(),
                        value: "application/x-www-form-urlencoded".to_string(),
                    }],
                    body: Some(b"ping=pong".to_vec()),
                    follow_redirects: true,
                    timeout_ms: Some(3_000),
                },
                CancellationToken::new(),
            )
            .await
            .expect("post ok");
        assert_eq!(post_resp.status, 201);
        assert_eq!(post_resp.body, b"created");
        assert!(
            post_resp
                .headers
                .iter()
                .any(|h| h.name.eq_ignore_ascii_case("x-custom") && h.value == "ok")
        );

        let redir_resp = client
            .send_request(
                HttpRequest {
                    method: "GET".to_string(),
                    url: format!("http://{addr}/redir"),
                    headers: Vec::new(),
                    body: None,
                    follow_redirects: false,
                    timeout_ms: None,
                },
                CancellationToken::new(),
            )
            .await
            .expect("no-redirect ok");
        assert_eq!(redir_resp.status, 302);
        assert!(
            redir_resp
                .headers
                .iter()
                .any(|h| h.name.eq_ignore_ascii_case("location") && h.value == "/target")
        );

        server_thread.join().expect("server thread joined");
    }

    struct LegacyTextOnlyFetcher;

    impl HttpFetcher for LegacyTextOnlyFetcher {
        fn get_text<'a>(
            &'a self,
            _url: &'a str,
            _headers: &'a [HeaderEntry],
            _cancel: CancellationToken,
        ) -> BoxFuture<'a, Result<String, IrisError>> {
            Box::pin(async { Ok("legacy-ok".to_string()) })
        }
    }

    #[tokio::test]
    async fn default_send_request_falls_back_to_get_bytes() {
        let fetcher = LegacyTextOnlyFetcher;
        let resp = fetcher
            .send_request(
                HttpRequest {
                    method: "GET".to_string(),
                    url: "https://example.invalid/".to_string(),
                    headers: Vec::new(),
                    body: None,
                    follow_redirects: true,
                    timeout_ms: None,
                },
                CancellationToken::new(),
            )
            .await
            .expect("fallback ok");
        assert_eq!(resp.status, 200);
        assert!(resp.headers.is_empty());
        assert_eq!(resp.body, b"legacy-ok");
    }

    #[tokio::test]
    async fn basic_requests_respect_limiter_and_cancel_while_waiting() {
        let mut client = IrisHttpClient::new(NetConfig::default()).expect("client");
        client.limiter = HttpConcurrencyLimiter::new(1, 1);

        let _held = client
            .limiter
            .acquire(Some("blocked.invalid"), &CancellationToken::new())
            .await
            .expect("acquire sole slot");

        let cancel = CancellationToken::new();
        let c = cancel.clone();
        tokio::spawn(async move {
            tokio::time::sleep(Duration::from_millis(20)).await;
            c.cancel();
        });

        let err = client
            .get_text("https://blocked.invalid/test", &[], cancel)
            .await
            .expect_err("must cancel while waiting on limiter");
        assert!(matches!(err, IrisError::Cancelled));
    }
}
