//! Enhanced HTTP request/response types, concurrency limiting, and streaming body support.

use std::collections::HashMap;
use std::error::Error as StdError;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use iris_model::{HeaderEntry, IrisError};
use reqwest::Method;
use reqwest::header::SET_COOKIE;
use tokio::sync::{OwnedSemaphorePermit, Semaphore};
use tokio_util::sync::CancellationToken;
use url::Url;

use crate::{HttpFetcher, HttpRequest, build_header_map, header_value_to_string};

/// Default maximum response body size (4 MiB) before `RichHttpResponse` truncates.
pub const DEFAULT_RICH_HTTP_MAX_BYTES: usize = 4 * 1024 * 1024;
/// Default global concurrent rich-HTTP request limit.
pub const DEFAULT_GLOBAL_CONCURRENCY: usize = 16;
/// Default per-host concurrent rich-HTTP request limit.
pub const DEFAULT_PER_HOST_CONCURRENCY: usize = 6;

/// Structured classification for transport and request failures in `RichHttpResponse`.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum HttpErrorKind {
    Timeout,
    Dns,
    Tls,
    Connection,
    Cancelled,
    InvalidUrl,
    Unknown,
}

impl HttpErrorKind {
    /// Returns the stable lowercase string identifier for this error kind.
    pub fn as_str(&self) -> &'static str {
        match self {
            Self::Timeout => "timeout",
            Self::Dns => "dns",
            Self::Tls => "tls",
            Self::Connection => "connection",
            Self::Cancelled => "cancelled",
            Self::InvalidUrl => "invalid_url",
            Self::Unknown => "unknown",
        }
    }
}

/// Request descriptor for [`HttpFetcher::send_rich_request`].
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct RichHttpRequest {
    pub method: String,
    pub url: String,
    pub headers: Vec<HeaderEntry>,
    pub body: Option<Vec<u8>>,
    pub follow_redirects: bool,
    pub timeout_ms: Option<u64>,
    pub max_bytes: Option<usize>,
}

/// Non-throwing response payload returned by [`HttpFetcher::send_rich_request`].
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct RichHttpResponse {
    pub status: u16,
    pub url: String,
    pub headers: Vec<HeaderEntry>,
    pub set_cookies: Vec<String>,
    pub body: Vec<u8>,
    pub truncated: bool,
    pub error_kind: Option<HttpErrorKind>,
    pub error_message: Option<String>,
}

impl RichHttpResponse {
    pub(crate) fn error(url: String, kind: HttpErrorKind, message: String) -> Self {
        Self {
            status: 0,
            url,
            headers: Vec::new(),
            set_cookies: Vec::new(),
            body: Vec::new(),
            truncated: false,
            error_kind: Some(kind),
            error_message: Some(message),
        }
    }

    fn from_reqwest_error(url: String, err: &reqwest::Error) -> Self {
        let kind = classify_reqwest_error(err);
        Self::error(url, kind, err.to_string())
    }
}

/// Global and per-host semaphore limiter for outbound HTTP requests.
#[derive(Debug, Clone)]
pub struct HttpConcurrencyLimiter {
    global: Arc<Semaphore>,
    per_host_limit: usize,
    hosts: Arc<Mutex<HashMap<String, Arc<Semaphore>>>>,
}

pub(crate) struct ConcurrencyPermit {
    _global: OwnedSemaphorePermit,
    _host: Option<OwnedSemaphorePermit>,
}

impl Default for HttpConcurrencyLimiter {
    fn default() -> Self {
        Self::new(DEFAULT_GLOBAL_CONCURRENCY, DEFAULT_PER_HOST_CONCURRENCY)
    }
}

impl HttpConcurrencyLimiter {
    /// Creates a limiter with the given global and per-host concurrency bounds.
    pub fn new(global_limit: usize, per_host_limit: usize) -> Self {
        Self {
            global: Arc::new(Semaphore::new(global_limit.max(1))),
            per_host_limit: per_host_limit.max(1),
            hosts: Arc::new(Mutex::new(HashMap::new())),
        }
    }

    fn host_semaphore(&self, host: &str) -> Arc<Semaphore> {
        let key = host.to_ascii_lowercase();
        let mut guard = self
            .hosts
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        if guard.len() > 256 {
            let limit = self.per_host_limit;
            guard.retain(|_, sem| Arc::strong_count(sem) > 1 || sem.available_permits() < limit);
        }
        guard
            .entry(key)
            .or_insert_with(|| Arc::new(Semaphore::new(self.per_host_limit)))
            .clone()
    }

    pub(crate) async fn acquire(
        &self,
        host: Option<&str>,
        cancel: &CancellationToken,
    ) -> Result<ConcurrencyPermit, HttpErrorKind> {
        if cancel.is_cancelled() {
            return Err(HttpErrorKind::Cancelled);
        }

        // Acquire per-host permit before global so one slow host cannot exhaust all global slots.
        let host_permit = match host.filter(|h| !h.is_empty()) {
            Some(host_str) => Some(acquire_one(self.host_semaphore(host_str), cancel).await?),
            None => None,
        };
        let global_permit = acquire_one(self.global.clone(), cancel).await?;

        Ok(ConcurrencyPermit {
            _global: global_permit,
            _host: host_permit,
        })
    }
}

async fn acquire_one(
    sem: Arc<Semaphore>,
    cancel: &CancellationToken,
) -> Result<OwnedSemaphorePermit, HttpErrorKind> {
    tokio::select! {
        biased;
        _ = cancel.cancelled() => Err(HttpErrorKind::Cancelled),
        res = sem.acquire_owned() => res.map_err(|_| HttpErrorKind::Unknown),
    }
}

pub(crate) async fn default_send_rich_request<F: HttpFetcher + ?Sized>(
    fetcher: &F,
    req: RichHttpRequest,
    cancel: CancellationToken,
) -> RichHttpResponse {
    let max_bytes = req.max_bytes.unwrap_or(DEFAULT_RICH_HTTP_MAX_BYTES);
    let fallback_url = req.url.clone();
    let http_req = HttpRequest {
        method: req.method,
        url: req.url,
        headers: req.headers,
        body: req.body,
        follow_redirects: req.follow_redirects,
        timeout_ms: req.timeout_ms,
    };

    match fetcher.send_request(http_req, cancel).await {
        Ok(resp) => {
            let set_cookies = resp
                .headers
                .iter()
                .filter(|h| h.name.eq_ignore_ascii_case("set-cookie"))
                .map(|h| h.value.clone())
                .collect();
            let mut headers = resp.headers;
            let mut body = resp.body;
            let truncated = body.len() > max_bytes;
            if truncated {
                body.truncate(max_bytes);
                headers.push(HeaderEntry {
                    name: "x-iris-truncated".to_string(),
                    value: "1".to_string(),
                });
            }
            RichHttpResponse {
                status: resp.status,
                url: fallback_url,
                headers,
                set_cookies,
                body,
                truncated,
                error_kind: None,
                error_message: None,
            }
        }
        Err(err) => {
            let kind = classify_iris_error(&err);
            RichHttpResponse::error(fallback_url, kind, err.to_string())
        }
    }
}

pub(crate) async fn execute_rich_request(
    client: &reqwest::Client,
    no_redirect_client: &reqwest::Client,
    limiter: &HttpConcurrencyLimiter,
    req: RichHttpRequest,
    cancel: CancellationToken,
) -> RichHttpResponse {
    if cancel.is_cancelled() {
        return RichHttpResponse::error(
            req.url,
            HttpErrorKind::Cancelled,
            "operation cancelled".to_string(),
        );
    }

    let (method, parsed_url, header_map) = match parse_rich_request_parts(&req) {
        Ok(parts) => parts,
        Err(err_resp) => return err_resp,
    };

    let _permit = match limiter.acquire(parsed_url.host_str(), &cancel).await {
        Ok(p) => p,
        Err(kind) => {
            return RichHttpResponse::error(req.url, kind, "operation cancelled".to_string());
        }
    };

    let http_client = if req.follow_redirects {
        client
    } else {
        no_redirect_client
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
        _ = cancel.cancelled() => {
            return RichHttpResponse::error(req.url, HttpErrorKind::Cancelled, "operation cancelled".to_string());
        }
        res = builder.send() => match res {
            Ok(resp) => resp,
            Err(err) => return RichHttpResponse::from_reqwest_error(req.url, &err),
        },
    };

    read_rich_response(
        response,
        req.max_bytes.unwrap_or(DEFAULT_RICH_HTTP_MAX_BYTES),
        cancel,
    )
    .await
}

fn parse_rich_request_parts(
    req: &RichHttpRequest,
) -> Result<(Method, Url, reqwest::header::HeaderMap), RichHttpResponse> {
    let method_upper = req.method.trim().to_ascii_uppercase();
    let method = Method::from_bytes(method_upper.as_bytes()).map_err(|e| {
        RichHttpResponse::error(
            req.url.clone(),
            HttpErrorKind::Unknown,
            format!("invalid HTTP method: {e}"),
        )
    })?;

    let parsed_url = Url::parse(&req.url).map_err(|e| {
        RichHttpResponse::error(
            req.url.clone(),
            HttpErrorKind::InvalidUrl,
            format!("invalid request url '{}': {e}", req.url),
        )
    })?;

    let header_map = build_header_map(&req.headers)
        .map_err(|e| RichHttpResponse::error(req.url.clone(), HttpErrorKind::Unknown, e.to_string()))?;

    Ok((method, parsed_url, header_map))
}

async fn read_rich_response(
    mut response: reqwest::Response,
    max_bytes: usize,
    cancel: CancellationToken,
) -> RichHttpResponse {
    let final_url = response.url().to_string();
    let status = response.status().as_u16();
    let set_cookies = response
        .headers()
        .get_all(SET_COOKIE)
        .iter()
        .map(header_value_to_string)
        .collect();
    let mut headers: Vec<HeaderEntry> = response
        .headers()
        .iter()
        .map(|(name, value)| HeaderEntry {
            name: name.as_str().to_string(),
            value: header_value_to_string(value),
        })
        .collect();

    let mut body = Vec::new();
    let mut truncated = false;

    loop {
        let next = tokio::select! {
            biased;
            _ = cancel.cancelled() => {
                return RichHttpResponse::error(final_url, HttpErrorKind::Cancelled, "operation cancelled".to_string());
            }
            res = response.chunk() => res,
        };

        let chunk = match next {
            Ok(Some(c)) => c,
            Ok(None) => break,
            Err(err) => return RichHttpResponse::from_reqwest_error(final_url, &err),
        };

        if chunk.is_empty() {
            continue;
        }
        let remaining = max_bytes.saturating_sub(body.len());
        if remaining == 0 {
            truncated = true;
            break;
        }
        if chunk.len() > remaining {
            body.extend_from_slice(&chunk[..remaining]);
            truncated = true;
            break;
        }
        body.extend_from_slice(&chunk);
    }

    if truncated {
        headers.push(HeaderEntry {
            name: "x-iris-truncated".to_string(),
            value: "1".to_string(),
        });
    }

    RichHttpResponse {
        status,
        url: final_url,
        headers,
        set_cookies,
        body,
        truncated,
        error_kind: None,
        error_message: None,
    }
}

fn classify_iris_error(err: &IrisError) -> HttpErrorKind {
    match err {
        IrisError::Cancelled => HttpErrorKind::Cancelled,
        IrisError::InvalidInput(msg) => {
            if msg.to_ascii_lowercase().contains("url") {
                HttpErrorKind::InvalidUrl
            } else {
                HttpErrorKind::Unknown
            }
        }
        IrisError::Network(msg) => classify_error_message(msg),
        _ => HttpErrorKind::Unknown,
    }
}

fn classify_reqwest_error(err: &reqwest::Error) -> HttpErrorKind {
    if err.is_timeout() {
        return HttpErrorKind::Timeout;
    }

    let mut combined = err.to_string().to_ascii_lowercase();
    let mut source: Option<&dyn StdError> = err.source();
    while let Some(cause) = source {
        combined.push(' ');
        combined.push_str(&cause.to_string().to_ascii_lowercase());
        source = cause.source();
    }

    let kind = classify_error_message(&combined);
    if kind != HttpErrorKind::Unknown {
        return kind;
    }
    if err.is_connect() {
        return HttpErrorKind::Connection;
    }
    if err.is_builder() {
        return HttpErrorKind::InvalidUrl;
    }
    HttpErrorKind::Unknown
}

fn classify_error_message(msg: &str) -> HttpErrorKind {
    let lower = msg.to_ascii_lowercase();
    if lower.contains("timed out") || lower.contains("timeout") {
        return HttpErrorKind::Timeout;
    }
    if lower.contains("dns")
        || lower.contains("failed to lookup address")
        || lower.contains("name or service not known")
        || lower.contains("nodename nor servname")
        || lower.contains("no such host")
        || lower.contains("resolve")
    {
        return HttpErrorKind::Dns;
    }
    if lower.contains("tls")
        || lower.contains("ssl")
        || lower.contains("certificate")
        || lower.contains("handshake")
        || lower.contains("rustls")
        || lower.contains("webpki")
    {
        return HttpErrorKind::Tls;
    }
    if lower.contains("connection refused")
        || lower.contains("connection reset")
        || lower.contains("connection aborted")
        || lower.contains("broken pipe")
        || lower.contains("unexpected eof")
        || lower.contains("network unreachable")
        || lower.contains("host unreachable")
        || lower.contains("error trying to connect")
        || lower.contains("tcp connect error")
    {
        return HttpErrorKind::Connection;
    }
    if lower.contains("invalid url") || lower.contains("relative url") {
        return HttpErrorKind::InvalidUrl;
    }
    HttpErrorKind::Unknown
}

#[cfg(test)]
#[path = "rich_http_tests.rs"]
mod tests;
