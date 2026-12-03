//! Localhost Range-capable streaming HTTP proxy for long-lived media playback.

use std::io;
use std::sync::Arc;
use std::sync::atomic::AtomicU64;
use std::time::{Duration, Instant};

use axum::http::{HeaderMap, Method, StatusCode, header};
use iris_model::{HeaderEntry, IrisError};
use tokio::net::{TcpListener, TcpStream};
use tokio::sync::{Mutex, OnceCell};
use tokio_util::sync::CancellationToken;
use url::Url;

use crate::stream_proxy_hls::{parse_proxy_route, response_looks_like_hls, url_looks_like_hls};
use crate::stream_proxy_hls_prefetch::{HlsPrefetcher, warm_hls_stream};
pub(crate) use crate::stream_proxy_http::{
    fetch_with_redirects, fetch_with_url, read_http_request, write_hls_playlist_response,
    write_passthrough_response, write_passthrough_with_prefetch, write_simple_response,
};
use crate::stream_proxy_range::{
    BLOCK_SIZE, ParsedRange, ProbeState, extract_probe_meta_from_response,
    handle_initial_probe_get, parse_single_range_header, warm_range_stream,
    write_concurrent_range_response,
};
use crate::stream_proxy_registry::{
    StreamRegistry, TokenLookup, clamp_ttl_seconds, next_token,
};
use crate::stream_proxy_scheduler::RangeScheduler;
use crate::{BoxFuture, apply_proxy, build_header_map};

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

    /// Optional non-blocking hint to warm up a recently registered local proxy URL
    /// (pre-resolves redirects and prefetches initial Range blocks or HLS segments).
    fn warm_stream(&self, _proxy_url: &str) {}
}

pub(crate) struct StreamProxyInner {
    pub(crate) upstream: reqwest::Client,
    pub(crate) range_upstream: reqwest::Client,
    registry: Mutex<StreamRegistry>,
    port: OnceCell<u16>,
    token_seq: AtomicU64,
    pub(crate) shutdown: CancellationToken,
    pub(crate) scheduler: Arc<RangeScheduler>,
    pub(crate) hls_prefetcher: Arc<HlsPrefetcher>,
}

impl StreamProxyInner {
    fn purge_caches(&self, seqs: &[u64]) {
        for &seq in seqs {
            self.scheduler.remove_stream(seq);
            self.hls_prefetcher.remove_stream(seq);
        }
    }
}

struct StreamProxyHandle {
    inner: Arc<StreamProxyInner>,
}

impl Drop for StreamProxyHandle {
    fn drop(&mut self) {
        self.inner.shutdown.cancel();
    }
}

/// Local `127.0.0.1:0` HTTP streaming proxy supporting concurrent multi-socket `Range`
/// scheduling, HLS concurrent `.ts` prefetching, warm-up, and redirect header rules.
#[derive(Clone)]
pub struct StreamProxyServer {
    handle: Arc<StreamProxyHandle>,
}

fn build_proxy_client(
    proxy_url: Option<&str>,
    http1_only: bool,
    connect_timeout: Duration,
    read_timeout: Duration,
    pool_max_idle_per_host: usize,
) -> Result<reqwest::Client, IrisError> {
    let mut builder = reqwest::Client::builder()
        .connect_timeout(connect_timeout)
        .read_timeout(read_timeout)
        .redirect(reqwest::redirect::Policy::none())
        .no_gzip()
        .no_brotli()
        .no_deflate()
        .tcp_nodelay(true)
        .tcp_keepalive(Some(Duration::from_secs(30)))
        .pool_idle_timeout(Duration::from_secs(90))
        .pool_max_idle_per_host(pool_max_idle_per_host);
    if http1_only {
        builder = builder.http1_only();
    }
    let builder = if proxy_url.map(str::trim).filter(|s| !s.is_empty()).is_some() {
        apply_proxy(builder, proxy_url)?
    } else {
        builder.no_proxy()
    };
    builder
        .build()
        .map_err(|e| IrisError::Network(format!("failed to build stream proxy client: {e}")))
}

impl StreamProxyServer {
    /// Creates a lazily started `StreamProxyServer` using an optional outbound proxy URL.
    pub fn new(proxy_url: Option<String>) -> Result<Self, IrisError> {
        let upstream = build_proxy_client(
            proxy_url.as_deref(),
            false,
            Duration::from_secs(10),
            Duration::from_secs(20),
            24,
        )?;
        // Dedicated HTTP/1.1 client so concurrent Range/HLS workers establish truly
        // independent TCP connections and bypass per-connection CDN throttling.
        let range_upstream = build_proxy_client(
            proxy_url.as_deref(),
            true,
            Duration::from_secs(8),
            Duration::from_secs(15),
            32,
        )?;

        let inner = Arc::new(StreamProxyInner {
            upstream,
            range_upstream,
            registry: Mutex::new(StreamRegistry::default()),
            port: OnceCell::new(),
            token_seq: AtomicU64::new(1),
            shutdown: CancellationToken::new(),
            scheduler: Arc::new(RangeScheduler::default()),
            hls_prefetcher: Arc::new(HlsPrefetcher::default()),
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

        let evicted = {
            let mut reg = self.handle.inner.registry.lock().await;
            reg.insert(token.clone(), spec, ttl, Instant::now())
        };
        self.handle.inner.purge_caches(&evicted);

        Ok(format!("http://127.0.0.1:{port}/proxy/stream/{token}"))
    }

    /// Spawns a non-blocking background warm-up for a registered proxy URL so redirects,
    /// initial Range blocks, or HLS playlists + initial `.ts` segments are ready before playback starts.
    pub fn warm_stream(&self, proxy_url: &str) {
        let Ok(parsed) = Url::parse(proxy_url) else {
            return;
        };
        let Some((token_str, None)) = parse_proxy_route(parsed.path()) else {
            return;
        };
        let token = token_str.to_string();
        let inner = Arc::clone(&self.handle.inner);
        tokio::spawn(async move {
            let (lookup, evicted) = {
                let mut reg = inner.registry.lock().await;
                reg.resolve(&token, Instant::now())
            };
            inner.purge_caches(&evicted);
            let TokenLookup::Active(spec, stream_seq, probe_cell) = lookup else {
                return;
            };
            if url_looks_like_hls(&spec.url) {
                warm_hls_stream(inner, token, stream_seq, spec).await;
            } else {
                warm_range_stream(inner, stream_seq, spec, probe_cell).await;
            }
        });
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

    fn warm_stream(&self, proxy_url: &str) {
        StreamProxyServer::warm_stream(self, proxy_url);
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

async fn handle_stream_request(
    socket: &mut TcpStream,
    state: Arc<StreamProxyInner>,
    token: &str,
    sub_url: Option<String>,
    method: Method,
    downstream_headers: &HeaderMap,
    keep_alive: bool,
) -> io::Result<bool> {
    let Some((base_spec, stream_seq, probe_cell)) =
        resolve_active_token(socket, &state, token, keep_alive).await?
    else {
        return Ok(keep_alive);
    };

    let is_head = method == Method::HEAD;
    let is_sub_request = sub_url.is_some();
    let mut spec = base_spec.clone();
    if let Some(target) = sub_url {
        spec.url = target;
    }

    if let Some(can_reuse) = try_serve_hls_fast_paths(
        socket,
        &state,
        stream_seq,
        &base_spec,
        &spec,
        is_head,
        is_sub_request,
        downstream_headers,
        keep_alive,
    )
    .await?
    {
        return Ok(can_reuse);
    }

    if let Some(can_reuse) = try_serve_range_fast_path(
        socket,
        &state,
        token,
        stream_seq,
        &spec,
        &probe_cell,
        is_head,
        is_sub_request,
        downstream_headers,
        keep_alive,
    )
    .await?
    {
        return Ok(can_reuse);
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

    write_passthrough_with_prefetch(
        socket,
        upstream,
        is_head,
        token,
        keep_alive,
        Some((&state, stream_seq, &base_spec)),
    )
    .await
}

async fn resolve_active_token(
    socket: &mut TcpStream,
    state: &Arc<StreamProxyInner>,
    token: &str,
    keep_alive: bool,
) -> io::Result<Option<(ProxyStreamSpec, u64, Arc<Mutex<ProbeState>>)>> {
    let (lookup, evicted) = {
        let mut reg = state.registry.lock().await;
        reg.resolve(token, Instant::now())
    };
    state.purge_caches(&evicted);

    match lookup {
        TokenLookup::Active(spec, seq, probe) => Ok(Some((spec, seq, probe))),
        TokenLookup::Expired => {
            write_simple_response(
                socket,
                StatusCode::GONE,
                "stream token expired",
                None,
                keep_alive,
            )
            .await?;
            Ok(None)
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
            Ok(None)
        }
    }
}

#[allow(clippy::too_many_arguments)]
async fn try_serve_hls_fast_paths(
    socket: &mut TcpStream,
    state: &Arc<StreamProxyInner>,
    stream_seq: u64,
    base_spec: &ProxyStreamSpec,
    spec: &ProxyStreamSpec,
    is_head: bool,
    is_sub_request: bool,
    downstream_headers: &HeaderMap,
    keep_alive: bool,
) -> io::Result<Option<bool>> {
    if is_head {
        return Ok(None);
    }
    if !is_sub_request && url_looks_like_hls(&spec.url) {
        if let Some(rewritten) = state.hls_prefetcher.take_warm_playlist(stream_seq) {
            write_hls_playlist_response(socket, &rewritten, keep_alive).await?;
            return Ok(Some(keep_alive));
        }
    }
    if is_sub_request
        && !downstream_headers.contains_key(header::RANGE)
        && state.hls_prefetcher.is_known_segment(stream_seq, &spec.url)
    {
        return state
            .hls_prefetcher
            .serve_segment(socket, state, stream_seq, base_spec, &spec.url, keep_alive)
            .await;
    }
    Ok(None)
}

#[allow(clippy::too_many_arguments)]
async fn try_serve_range_fast_path(
    socket: &mut TcpStream,
    state: &Arc<StreamProxyInner>,
    token: &str,
    stream_seq: u64,
    spec: &ProxyStreamSpec,
    probe_cell: &Arc<Mutex<ProbeState>>,
    is_head: bool,
    is_sub_request: bool,
    downstream_headers: &HeaderMap,
    keep_alive: bool,
) -> io::Result<Option<bool>> {
    if is_sub_request || url_looks_like_hls(&spec.url) {
        return Ok(None);
    }
    let raw_range = downstream_headers
        .get(header::RANGE)
        .and_then(|v| v.to_str().ok());
    let Some(parsed) = (match raw_range {
        None => Some(None),
        Some(raw) => parse_single_range_header(raw).map(Some),
    }) else {
        return Ok(None);
    };

    let current_probe = probe_cell.lock().await.clone();
    match current_probe {
        ProbeState::RangeCapable(meta) => {
            let can_reuse = write_concurrent_range_response(
                socket,
                Arc::clone(state),
                stream_seq,
                spec.clone(),
                meta,
                parsed,
                is_head,
                keep_alive,
            )
            .await?;
            Ok(Some(can_reuse))
        }
        ProbeState::Unknown if !is_head && should_concurrent_probe(parsed) => {
            let can_reuse = handle_initial_probe_get(
                socket,
                Arc::clone(state),
                token,
                stream_seq,
                spec.clone(),
                Arc::clone(probe_cell),
                parsed,
                downstream_headers,
                keep_alive,
            )
            .await?;
            Ok(Some(can_reuse))
        }
        _ => Ok(None),
    }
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

#[cfg(test)]
#[path = "stream_proxy_tests.rs"]
mod tests;
