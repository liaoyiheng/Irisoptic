//! Localhost Range-capable streaming HTTP proxy for long-lived media playback.

use std::collections::{HashMap, VecDeque};
use std::hash::{BuildHasher, Hasher, RandomState};
use std::io;
use std::sync::Arc;
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

use axum::http::{HeaderMap, HeaderName, HeaderValue, Method, StatusCode, header};
use iris_model::{HeaderEntry, IrisError};
use reqwest::header::{AUTHORIZATION, COOKIE, HeaderMap as ReqwestHeaderMap, HOST, LOCATION};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};
use tokio::sync::{Mutex, OnceCell};
use tokio_util::sync::CancellationToken;
use url::Url;

use crate::stream_proxy_hls::{
    MAX_PLAYLIST_BYTES, parse_proxy_route, response_looks_like_hls, rewrite_hls_playlist,
    url_looks_like_hls,
};
use crate::stream_proxy_range::{
    BLOCK_SIZE, BlockCache, ParsedRange, ProbeState, extract_probe_meta_from_response,
    handle_initial_probe_get, parse_single_range_header, write_concurrent_range_response,
};
use crate::{BoxFuture, apply_proxy, build_header_map};

const DEFAULT_STREAM_TTL_SECS: u64 = 1_800;
const MIN_STREAM_TTL_SECS: u64 = 30;
const MAX_STREAM_TTL_SECS: u64 = 7_200;
const MAX_ACTIVE_STREAMS: usize = 128;
const MAX_TOMBSTONES: usize = 256;
const TOMBSTONE_GRACE: Duration = Duration::from_secs(600);
const MAX_REDIRECT_HOPS: usize = 5;
const MAX_REQUEST_HEADER_BYTES: usize = 16 * 1024;

const PASSTHROUGH_RESPONSE_HEADERS: [HeaderName; 6] = [
    header::CONTENT_TYPE,
    header::CONTENT_LENGTH,
    header::CONTENT_RANGE,
    header::ACCEPT_RANGES,
    header::ETAG,
    header::LAST_MODIFIED,
];

/// Registration descriptor for a proxied upstream media stream.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ProxyStreamSpec {
    pub url: String,
    pub headers: Vec<HeaderEntry>,
    pub ttl_seconds: u64,
    pub preserve_headers_on_redirect: bool,
}

/// Trait abstracting stream proxy registration for source runtimes and tests.
pub trait StreamProxyRegistrar: Send + Sync {
    fn register_stream(&self, spec: ProxyStreamSpec) -> BoxFuture<'_, Result<String, IrisError>>;
}

#[derive(Debug, Clone)]
struct ActiveStream {
    spec: ProxyStreamSpec,
    expires_at: Instant,
    seq: u64,
    probe: Arc<Mutex<ProbeState>>,
}

#[derive(Debug, Default)]
struct StreamRegistry {
    active: HashMap<String, ActiveStream>,
    tombstones: HashMap<String, Instant>,
    tombstone_order: VecDeque<String>,
    seq_counter: u64,
}

impl StreamRegistry {
    fn purge_expired(&mut self, now: Instant) {
        let expired_tokens: Vec<String> = self
            .active
            .iter()
            .filter_map(|(token, entry)| (entry.expires_at <= now).then(|| token.clone()))
            .collect();
        for token in expired_tokens {
            self.active.remove(&token);
            self.record_tombstone(token, now);
        }

        while let Some(oldest) = self.tombstone_order.front() {
            let remove = match self.tombstones.get(oldest) {
                Some(expired_at) => now.saturating_duration_since(*expired_at) >= TOMBSTONE_GRACE,
                None => true,
            };
            if !remove {
                break;
            }
            if let Some(tok) = self.tombstone_order.pop_front() {
                self.tombstones.remove(&tok);
            }
        }
    }

    fn record_tombstone(&mut self, token: String, now: Instant) {
        if self.tombstones.insert(token.clone(), now).is_none() {
            self.tombstone_order.push_back(token);
        }
        while self.tombstone_order.len() > MAX_TOMBSTONES {
            if let Some(oldest) = self.tombstone_order.pop_front() {
                self.tombstones.remove(&oldest);
            }
        }
    }

    fn evict_one_if_full(&mut self, now: Instant) {
        if self.active.len() < MAX_ACTIVE_STREAMS {
            return;
        }
        if let Some(victim) = self
            .active
            .iter()
            .min_by_key(|(_, entry)| (entry.expires_at, entry.seq))
            .map(|(k, _)| k.clone())
        {
            self.active.remove(&victim);
            self.record_tombstone(victim, now);
        }
    }

    fn insert(&mut self, token: String, spec: ProxyStreamSpec, ttl: Duration, now: Instant) {
        self.purge_expired(now);
        self.evict_one_if_full(now);
        self.seq_counter = self.seq_counter.wrapping_add(1);
        let entry = ActiveStream {
            spec,
            expires_at: now + ttl,
            seq: self.seq_counter,
            probe: Arc::new(Mutex::new(ProbeState::Unknown)),
        };
        self.active.insert(token, entry);
    }

    fn resolve(&mut self, token: &str, now: Instant) -> TokenLookup {
        self.purge_expired(now);
        if let Some(entry) = self.active.get(token) {
            return TokenLookup::Active(entry.spec.clone(), entry.seq, Arc::clone(&entry.probe));
        }
        if self.tombstones.contains_key(token) {
            return TokenLookup::Expired;
        }
        TokenLookup::Unknown
    }
}

enum TokenLookup {
    Active(ProxyStreamSpec, u64, Arc<Mutex<ProbeState>>),
    Expired,
    Unknown,
}

pub(crate) struct StreamProxyInner {
    pub(crate) upstream: reqwest::Client,
    registry: Mutex<StreamRegistry>,
    port: OnceCell<u16>,
    token_seq: AtomicU64,
    pub(crate) shutdown: CancellationToken,
    pub(crate) block_cache: std::sync::Mutex<BlockCache>,
}

struct StreamProxyHandle {
    inner: Arc<StreamProxyInner>,
}

impl Drop for StreamProxyHandle {
    fn drop(&mut self) {
        self.inner.shutdown.cancel();
    }
}

/// Local `127.0.0.1:0` HTTP streaming proxy supporting concurrent `Range` prefetch and redirect header rules.
#[derive(Clone)]
pub struct StreamProxyServer {
    handle: Arc<StreamProxyHandle>,
}

impl StreamProxyServer {
    /// Creates a lazily started `StreamProxyServer` using an optional outbound proxy URL.
    pub fn new(proxy_url: Option<String>) -> Result<Self, IrisError> {
        let builder = reqwest::Client::builder()
            .connect_timeout(Duration::from_secs(15))
            .read_timeout(Duration::from_secs(30))
            .redirect(reqwest::redirect::Policy::none())
            .no_gzip()
            .no_brotli()
            .no_deflate()
            .pool_idle_timeout(Duration::from_secs(90))
            .pool_max_idle_per_host(16);
        let builder = if proxy_url.as_deref().map(str::trim).filter(|s| !s.is_empty()).is_some() {
            apply_proxy(builder, proxy_url.as_deref())?
        } else {
            builder.no_proxy()
        };
        let upstream = builder
            .build()
            .map_err(|e| IrisError::Network(format!("failed to build stream proxy client: {e}")))?;

        let inner = Arc::new(StreamProxyInner {
            upstream,
            registry: Mutex::new(StreamRegistry::default()),
            port: OnceCell::new(),
            token_seq: AtomicU64::new(1),
            shutdown: CancellationToken::new(),
            block_cache: std::sync::Mutex::new(BlockCache::default()),
        });

        Ok(Self {
            handle: Arc::new(StreamProxyHandle { inner }),
        })
    }

    /// Registers a stream specification and returns its local `http://127.0.0.1:<port>/proxy/stream/<token>` URL.
    pub async fn register_stream(&self, spec: ProxyStreamSpec) -> Result<String, IrisError> {
        Url::parse(&spec.url).map_err(|e| {
            IrisError::InvalidInput(format!("invalid stream proxy target url '{}': {e}", spec.url))
        })?;
        let _ = build_header_map(&spec.headers)?;

        let port = self.ensure_started().await?;
        let ttl = Duration::from_secs(clamp_ttl_seconds(spec.ttl_seconds));
        let token = next_token(&self.handle.inner.token_seq);

        {
            let mut reg = self.handle.inner.registry.lock().await;
            reg.insert(token.clone(), spec, ttl, Instant::now());
        }

        Ok(format!("http://127.0.0.1:{port}/proxy/stream/{token}"))
    }

    async fn ensure_started(&self) -> Result<u16, IrisError> {
        let inner = self.handle.inner.clone();
        self.handle
            .inner
            .port
            .get_or_try_init(|| async move {
                let listener = TcpListener::bind("127.0.0.1:0")
                    .await
                    .map_err(|e| IrisError::Network(format!("stream proxy bind failed: {e}")))?;
                let port = listener
                    .local_addr()
                    .map_err(|e| IrisError::Network(format!("stream proxy local_addr failed: {e}")))?
                    .port();
                let shutdown = inner.shutdown.clone();

                tokio::spawn(async move {
                    accept_loop(listener, inner, shutdown).await;
                });

                Ok(port)
            })
            .await
            .copied()
    }
}

impl StreamProxyRegistrar for StreamProxyServer {
    fn register_stream(&self, spec: ProxyStreamSpec) -> BoxFuture<'_, Result<String, IrisError>> {
        Box::pin(async move { StreamProxyServer::register_stream(self, spec).await })
    }
}

async fn accept_loop(
    listener: TcpListener,
    state: Arc<StreamProxyInner>,
    shutdown: CancellationToken,
) {
    loop {
        let accepted = tokio::select! {
            biased;
            _ = shutdown.cancelled() => break,
            res = listener.accept() => res,
        };
        let Ok((socket, _)) = accepted else {
            break;
        };
        let _ = socket.set_nodelay(true);
        let state = Arc::clone(&state);
        tokio::spawn(async move {
            let _ = serve_connection(socket, state).await;
        });
    }
}

async fn serve_connection(mut socket: TcpStream, state: Arc<StreamProxyInner>) -> io::Result<()> {
    let mut read_buf = Vec::with_capacity(2048);
    loop {
        let Some((method, path, headers, keep_alive)) =
            read_http_request(&mut socket, &mut read_buf).await?
        else {
            return Ok(());
        };

        let Some((token, sub_url)) = parse_proxy_route(&path) else {
            write_simple_response(&mut socket, StatusCode::NOT_FOUND, "not found", None, false)
                .await?;
            return Ok(());
        };

        if method != Method::GET && method != Method::HEAD {
            write_simple_response(
                &mut socket,
                StatusCode::METHOD_NOT_ALLOWED,
                "method not allowed",
                None,
                false,
            )
            .await?;
            return Ok(());
        }

        let can_reuse = handle_stream_request(
            &mut socket,
            Arc::clone(&state),
            token,
            sub_url,
            method,
            &headers,
            keep_alive,
        )
        .await?;
        if !can_reuse {
            return Ok(());
        }
    }
}

async fn read_http_request(
    socket: &mut TcpStream,
    buf: &mut Vec<u8>,
) -> io::Result<Option<(Method, String, HeaderMap, bool)>> {
    let header_end = loop {
        if let Some(pos) = find_header_end(buf) {
            break pos;
        }
        if buf.len() >= MAX_REQUEST_HEADER_BYTES {
            return Err(io::Error::new(io::ErrorKind::InvalidData, "request headers too large"));
        }
        let mut tmp = [0u8; 2048];
        let n = socket.read(&mut tmp).await?;
        if n == 0 {
            return Ok(None);
        }
        buf.extend_from_slice(&tmp[..n]);
    };

    let raw_head = String::from_utf8_lossy(&buf[..header_end]).into_owned();
    buf.drain(..header_end + 4);

    let mut lines = raw_head.split("\r\n");
    let first_line = lines.next().unwrap_or("");
    let mut parts = first_line.split_whitespace();
    let method_str = parts.next().unwrap_or("");
    let path = parts.next().unwrap_or("").to_string();
    let version = parts.next().unwrap_or("HTTP/1.1");
    let method = Method::from_bytes(method_str.as_bytes()).unwrap_or(Method::GET);

    let mut headers = HeaderMap::new();
    for line in lines {
        let Some((name, val)) = line.split_once(':') else {
            continue;
        };
        if let (Ok(hname), Ok(hval)) = (
            HeaderName::from_bytes(name.trim().as_bytes()),
            HeaderValue::from_str(val.trim()),
        ) {
            headers.append(hname, hval);
        }
    }

    let conn_hdr = headers
        .get(header::CONNECTION)
        .and_then(|v| v.to_str().ok())
        .map(str::to_ascii_lowercase);
    let keep_alive = match conn_hdr.as_deref() {
        Some(v) if v.contains("close") => false,
        Some(v) if v.contains("keep-alive") => true,
        _ => version.eq_ignore_ascii_case("HTTP/1.1"),
    };

    Ok(Some((method, path, headers, keep_alive)))
}

fn find_header_end(buf: &[u8]) -> Option<usize> {
    buf.windows(4).position(|w| w == b"\r\n\r\n")
}

async fn handle_stream_request(
    socket: &mut TcpStream,
    state: Arc<StreamProxyInner>,
    token: &str,
    sub_url: Option<String>,
    method: Method,
    downstream_headers: &HeaderMap,
    keep_alive: bool,
) -> io::Result<bool> {
    let (mut spec, stream_seq, probe_cell) = {
        let mut reg = state.registry.lock().await;
        match reg.resolve(token, Instant::now()) {
            TokenLookup::Active(spec, seq, probe) => (spec, seq, probe),
            TokenLookup::Expired => {
                write_simple_response(socket, StatusCode::GONE, "stream token expired", None, keep_alive)
                    .await?;
                return Ok(keep_alive);
            }
            TokenLookup::Unknown => {
                write_simple_response(
                    socket,
                    StatusCode::NOT_FOUND,
                    "stream token not found",
                    None,
                    keep_alive,
                )
                .await?;
                return Ok(keep_alive);
            }
        }
    };

    let is_head = method == Method::HEAD;
    let is_sub_request = sub_url.is_some();
    if let Some(target) = sub_url {
        spec.url = target;
    }

    if !is_sub_request && !url_looks_like_hls(&spec.url) {
        let raw_range = downstream_headers
            .get(header::RANGE)
            .and_then(|v| v.to_str().ok());
        let parsed_range = match raw_range {
            None => Some(None),
            Some(raw) => parse_single_range_header(raw).map(Some),
        };

        if let Some(parsed) = parsed_range {
            let current_probe = probe_cell.lock().await.clone();
            match current_probe {
                ProbeState::RangeCapable(meta) => {
                    return write_concurrent_range_response(
                        socket, state, stream_seq, spec, meta, parsed, is_head, keep_alive, None,
                    )
                    .await;
                }
                ProbeState::Unknown if !is_head && should_concurrent_probe(parsed) => {
                    return handle_initial_probe_get(
                        socket,
                        state,
                        token,
                        stream_seq,
                        spec,
                        probe_cell,
                        parsed,
                        downstream_headers,
                        keep_alive,
                    )
                    .await;
                }
                _ => {}
            }
        }
    }

    let upstream_method = if is_head {
        reqwest::Method::HEAD
    } else {
        reqwest::Method::GET
    };

    let upstream = match fetch_with_redirects(
        &state.upstream,
        &spec,
        upstream_method,
        downstream_headers,
    )
    .await
    {
        Ok(resp) => resp,
        Err((status, msg)) => {
            write_simple_response(socket, status, &msg, None, false).await?;
            return Ok(false);
        }
    };

    if !is_head && !is_sub_request && !response_looks_like_hls(&upstream) {
        if let Some(meta) = extract_probe_meta_from_response(&upstream) {
            let mut guard = probe_cell.lock().await;
            if matches!(*guard, ProbeState::Unknown) {
                *guard = ProbeState::RangeCapable(meta);
            }
        }
    }

    write_passthrough_response(socket, upstream, is_head, token, keep_alive).await
}

fn should_concurrent_probe(parsed: Option<ParsedRange>) -> bool {
    match parsed {
        None | Some(ParsedRange::From { .. }) => true,
        Some(ParsedRange::Bounded { start, end }) => {
            end.saturating_sub(start).saturating_add(1) > BLOCK_SIZE
        }
        Some(ParsedRange::Suffix { len }) => len > BLOCK_SIZE,
    }
}

pub(crate) async fn write_simple_response(
    socket: &mut TcpStream,
    status: StatusCode,
    body: &str,
    extra_headers: Option<&str>,
    keep_alive: bool,
) -> io::Result<()> {
    let mut head = format!(
        "HTTP/1.1 {} {}\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: {}\r\n",
        status.as_u16(),
        status.canonical_reason().unwrap_or("Error"),
        body.len()
    );
    if let Some(extra) = extra_headers {
        head.push_str(extra);
    }
    head.push_str(if keep_alive {
        "Connection: keep-alive\r\n\r\n"
    } else {
        "Connection: close\r\n\r\n"
    });
    socket.write_all(head.as_bytes()).await?;
    if !body.is_empty() {
        socket.write_all(body.as_bytes()).await?;
    }
    socket.flush().await
}

pub(crate) async fn write_passthrough_response(
    socket: &mut TcpStream,
    mut upstream: reqwest::Response,
    is_head: bool,
    token: &str,
    keep_alive: bool,
) -> io::Result<bool> {
    if !is_head && response_looks_like_hls(&upstream) {
        let within_cap = upstream
            .content_length()
            .map(|len| len <= MAX_PLAYLIST_BYTES as u64)
            .unwrap_or(true);
        if within_cap {
            let base_url = upstream.url().clone();
            let raw_bytes = upstream
                .bytes()
                .await
                .map_err(|e| io::Error::new(io::ErrorKind::BrokenPipe, e))?;
            if let Ok(text) = std::str::from_utf8(&raw_bytes) {
                if let Some(rewritten) = rewrite_hls_playlist(text, &base_url, token) {
                    let body = rewritten.as_bytes();
                    let head = format!(
                        "HTTP/1.1 200 OK\r\nContent-Type: application/vnd.apple.mpegurl\r\nContent-Length: {}\r\nConnection: {}\r\n\r\n",
                        body.len(),
                        if keep_alive { "keep-alive" } else { "close" }
                    );
                    socket.write_all(head.as_bytes()).await?;
                    socket.write_all(body).await?;
                    socket.flush().await?;
                    return Ok(keep_alive);
                }
            }
            let head = format!(
                "HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: {}\r\nConnection: {}\r\n\r\n",
                raw_bytes.len(),
                if keep_alive { "keep-alive" } else { "close" }
            );
            socket.write_all(head.as_bytes()).await?;
            socket.write_all(&raw_bytes).await?;
            socket.flush().await?;
            return Ok(keep_alive);
        }
    }

    let status = StatusCode::from_u16(upstream.status().as_u16()).unwrap_or(StatusCode::BAD_GATEWAY);
    let has_content_length = upstream.headers().contains_key(header::CONTENT_LENGTH.as_str());
    let can_keep_alive = keep_alive && (is_head || has_content_length);
    let mut head = format!(
        "HTTP/1.1 {} {}\r\n",
        status.as_u16(),
        status.canonical_reason().unwrap_or("OK")
    );
    for name in PASSTHROUGH_RESPONSE_HEADERS {
        if let Some(val) = upstream.headers().get(name.as_str()).and_then(|v| v.to_str().ok()) {
            head.push_str(&format!("{}: {}\r\n", name.as_str(), val));
        }
    }
    head.push_str(if can_keep_alive {
        "Connection: keep-alive\r\n\r\n"
    } else {
        "Connection: close\r\n\r\n"
    });
    socket.write_all(head.as_bytes()).await?;

    if !is_head {
        while let Some(chunk) = upstream
            .chunk()
            .await
            .map_err(|e| io::Error::new(io::ErrorKind::BrokenPipe, e))?
        {
            socket.write_all(&chunk).await?;
        }
    }
    socket.flush().await?;
    Ok(can_keep_alive)
}

fn clamp_ttl_seconds(ttl_seconds: u64) -> u64 {
    if ttl_seconds == 0 {
        DEFAULT_STREAM_TTL_SECS
    } else {
        ttl_seconds.clamp(MIN_STREAM_TTL_SECS, MAX_STREAM_TTL_SECS)
    }
}

fn next_token(seq: &AtomicU64) -> String {
    let counter = seq.fetch_add(1, Ordering::Relaxed);
    let nanos = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_nanos())
        .unwrap_or(0);
    let mut h1 = RandomState::new().build_hasher();
    h1.write_u64(counter);
    h1.write_u128(nanos);
    let mut h2 = RandomState::new().build_hasher();
    h2.write_u64(h1.finish());
    h2.write_u64(counter ^ 0x9E37_79B9_7F4A_7C15);
    format!("{:016x}{:016x}", h1.finish(), h2.finish())
}

pub(crate) async fn fetch_with_url(
    client: &reqwest::Client,
    spec: &ProxyStreamSpec,
    target_url: &Url,
    method: reqwest::Method,
    downstream_headers: &HeaderMap,
) -> Result<reqwest::Response, (StatusCode, String)> {
    let initial_url = Url::parse(&spec.url)
        .map_err(|e| (StatusCode::BAD_GATEWAY, format!("invalid upstream url: {e}")))?;
    let base_headers = build_header_map(&spec.headers)
        .map_err(|e| (StatusCode::BAD_REQUEST, format!("invalid spec headers: {e}")))?;
    let is_redirect_hop = target_url != &initial_url;
    let strip_sensitive =
        is_redirect_hop && !spec.preserve_headers_on_redirect && !same_origin(&initial_url, target_url);
    let req_headers =
        build_hop_headers(&base_headers, downstream_headers, is_redirect_hop, strip_sensitive);

    let resp = client
        .request(method.clone(), target_url.clone())
        .headers(req_headers)
        .send()
        .await
        .map_err(|e| (StatusCode::BAD_GATEWAY, format!("upstream request failed: {e}")))?;

    if matches!(resp.status().as_u16(), 301 | 302 | 303 | 307 | 308) {
        return fetch_with_redirects(client, spec, method, downstream_headers).await;
    }
    Ok(resp)
}

pub(crate) async fn fetch_with_redirects(
    client: &reqwest::Client,
    spec: &ProxyStreamSpec,
    mut method: reqwest::Method,
    downstream_headers: &HeaderMap,
) -> Result<reqwest::Response, (StatusCode, String)> {
    let initial_url = Url::parse(&spec.url)
        .map_err(|e| (StatusCode::BAD_GATEWAY, format!("invalid upstream url: {e}")))?;
    let base_headers = build_header_map(&spec.headers)
        .map_err(|e| (StatusCode::BAD_REQUEST, format!("invalid spec headers: {e}")))?;
    let mut current_url = initial_url.clone();

    for hop in 0..=MAX_REDIRECT_HOPS {
        let strip_sensitive =
            hop > 0 && !spec.preserve_headers_on_redirect && !same_origin(&initial_url, &current_url);
        let req_headers =
            build_hop_headers(&base_headers, downstream_headers, hop > 0, strip_sensitive);

        let resp = client
            .request(method.clone(), current_url.clone())
            .headers(req_headers)
            .send()
            .await
            .map_err(|e| (StatusCode::BAD_GATEWAY, format!("upstream request failed: {e}")))?;

        let code = resp.status().as_u16();
        if !matches!(code, 301 | 302 | 303 | 307 | 308) {
            return Ok(resp);
        }
        let Some(location) = resp.headers().get(LOCATION).and_then(|v| v.to_str().ok()) else {
            return Ok(resp);
        };
        if hop == MAX_REDIRECT_HOPS {
            return Err((StatusCode::BAD_GATEWAY, "too many upstream redirects".to_string()));
        }

        current_url = current_url
            .join(location)
            .map_err(|e| (StatusCode::BAD_GATEWAY, format!("invalid redirect location: {e}")))?;
        if code == 303 && method != reqwest::Method::HEAD {
            method = reqwest::Method::GET;
        }
    }

    Err((StatusCode::BAD_GATEWAY, "too many upstream redirects".to_string()))
}

fn build_hop_headers(
    base_headers: &ReqwestHeaderMap,
    downstream_headers: &HeaderMap,
    is_redirect_hop: bool,
    strip_sensitive: bool,
) -> ReqwestHeaderMap {
    let mut out = ReqwestHeaderMap::with_capacity(base_headers.len() + 2);
    for (name, value) in base_headers {
        let lower = name.as_str();
        if matches!(
            lower,
            "sec-fetch-dest" | "sec-fetch-mode" | "sec-fetch-site" | "upgrade-insecure-requests"
        ) {
            continue;
        }
        if is_redirect_hop && name == HOST {
            continue;
        }
        if strip_sensitive && (name == COOKIE || name == AUTHORIZATION) {
            continue;
        }
        out.append(name.clone(), value.clone());
    }

    for key in [header::RANGE, header::IF_RANGE] {
        if let Some(val) = downstream_headers.get(&key) {
            if let Ok(req_val) = reqwest::header::HeaderValue::from_bytes(val.as_bytes()) {
                if let Ok(req_name) =
                    reqwest::header::HeaderName::from_bytes(key.as_str().as_bytes())
                {
                    out.insert(req_name, req_val);
                }
            }
        }
    }
    out
}

fn same_origin(a: &Url, b: &Url) -> bool {
    a.scheme() == b.scheme()
        && a.host_str().map(str::to_ascii_lowercase) == b.host_str().map(str::to_ascii_lowercase)
        && a.port_or_known_default() == b.port_or_known_default()
}

#[cfg(test)]
#[path = "stream_proxy_tests.rs"]
mod tests;
