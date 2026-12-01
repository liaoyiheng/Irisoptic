//! HTTP client and cancellation-aware fetcher abstraction for Irisoptic.

use std::future::Future;
use std::pin::Pin;
use std::time::Duration;

use iris_model::{HeaderEntry, IrisError};
use reqwest::header::{HeaderMap, HeaderName, HeaderValue};
use tokio_util::sync::CancellationToken;
use url::Url;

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
            user_agent: "Irisoptic/0.1.0".to_string(),
        }
    }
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
}

/// Concrete `reqwest`-backed HTTP client with proxy, timeout, and cancellation support.
#[derive(Debug, Clone)]
pub struct IrisHttpClient {
    client: reqwest::Client,
    config: NetConfig,
}

impl IrisHttpClient {
    /// Creates a new `IrisHttpClient` from `NetConfig`.
    pub fn new(config: NetConfig) -> Result<Self, IrisError> {
        let timeout_ms = config.timeout_ms.max(1);
        let connect_timeout_ms = timeout_ms.min(5_000);
        let mut builder = reqwest::Client::builder()
            .connect_timeout(Duration::from_millis(connect_timeout_ms))
            .timeout(Duration::from_millis(timeout_ms))
            .pool_idle_timeout(Duration::from_secs(60))
            .pool_max_idle_per_host(8)
            .user_agent(&config.user_agent);

        if let Some(proxy_raw) = config.proxy_url.as_deref().map(str::trim).filter(|s| !s.is_empty()) {
            let proxy = reqwest::Proxy::all(proxy_raw)
                .map_err(|e| IrisError::InvalidInput(format!("invalid proxy url: {e}")))?;
            builder = builder.proxy(proxy);
        }

        let client = builder
            .build()
            .map_err(|e| IrisError::Network(format!("failed to build HTTP client: {e}")))?;

        Ok(Self { client, config })
    }

    /// Returns the immutable network configuration of this client.
    pub fn config(&self) -> &NetConfig {
        &self.config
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
}

fn build_header_map(headers: &[HeaderEntry]) -> Result<HeaderMap, IrisError> {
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
}
