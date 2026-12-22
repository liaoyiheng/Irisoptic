use std::{
    collections::HashMap,
    net::{IpAddr, Ipv4Addr, SocketAddr},
    pin::Pin,
    sync::Arc,
    time::{Duration, Instant},
};

use axum::{
    Router,
    extract::{Path, State},
    http::{HeaderMap, Method, StatusCode},
    response::{IntoResponse, Response},
    routing::get,
};
use iris_model::{
    Clock, ErrorCode, HttpHeaders, HttpRequest, IrisError, MediaFormatHint, ProxyRegistryPort,
    ProxyStreamKind, ProxyStreamSpec, ProxyStreamStats, ProxyTaskHandle, SystemClock,
};
use parking_lot::Mutex;
use tokio::{net::TcpListener, sync::OnceCell};
use tokio_util::sync::CancellationToken;
use url::Url;
use uuid::Uuid;

mod task;
#[cfg(test)]
mod torrent_tests;

#[derive(Clone)]
pub(crate) enum Input {
    Http(Source),
    Torrent(iris_model::TorrentStreamSource),
}
pub(crate) use task::{Source, Task};

pub struct ProxyRefreshTarget {
    pub upstream_url: String,
    pub headers: HttpHeaders,
}

pub type ProxyRefreshFuture =
    Pin<Box<dyn Future<Output = Result<ProxyRefreshTarget, IrisError>> + Send + 'static>>;
pub type ProxyRefreshCallback = Arc<dyn Fn() -> ProxyRefreshFuture + Send + Sync + 'static>;

#[derive(Default)]
pub struct ProxyStreamOptions {
    /// Opaque correlation alias for logs. Use a playback request ID, never a credential.
    pub request_id: Option<String>,
    /// Refresh the registered HTTP root once after an upstream 403 or 410.
    pub refresh_callback: Option<ProxyRefreshCallback>,
}

const MAX_TASKS: usize = 128;
const DEFAULT_IDLE_TTL_MS: u64 = 1_800_000;

struct Registered {
    task: Arc<Task>,
    aliases: HashMap<String, Endpoint>,
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum Endpoint {
    Loopback,
    Lan,
}

#[derive(Default)]
struct Registry(HashMap<String, Registered>);

impl Registry {
    fn resolve(&self, handle: &str) -> Option<(&str, &Registered, Endpoint)> {
        self.0.iter().find_map(|(root, entry)| {
            entry
                .aliases
                .get(handle)
                .map(|endpoint| (root.as_str(), entry, *endpoint))
        })
    }

    fn make_room(&mut self) -> Result<(), IrisError> {
        if self.0.len() < MAX_TASKS {
            return Ok(());
        }
        let now = Instant::now();
        let oldest = self
            .0
            .iter()
            .filter(|(_, entry)| entry.aliases.is_empty() || entry.task.is_expired(now))
            .min_by_key(|(_, entry)| *entry.task.last_used.lock())
            .map(|(key, _)| key.clone());
        let Some(oldest) = oldest else {
            return Err(IrisError::new(
                ErrorCode::RateLimited,
                "Proxy task capacity reached",
            ));
        };
        if let Some(entry) = self.0.remove(&oldest) {
            entry.task.cancel.cancel();
        }
        Ok(())
    }
}

struct ServerState {
    registry: Arc<Mutex<Registry>>,
    client: reqwest::Client,
    endpoint: Endpoint,
    origin: String,
}

pub struct StreamProxyServer {
    registry: Arc<Mutex<Registry>>,
    client: reqwest::Client,
    clock: SystemClock,
    loopback: OnceCell<SocketAddr>,
    lan: OnceCell<SocketAddr>,
    lan_ip: Option<IpAddr>,
    shutdown: CancellationToken,
}

impl StreamProxyServer {
    pub fn new() -> Result<Self, IrisError> {
        Self::with_lan(None)
    }

    pub fn with_lan(lan_ip: Option<IpAddr>) -> Result<Self, IrisError> {
        if lan_ip.is_some_and(|ip| ip.is_unspecified() || ip.is_multicast()) {
            return Err(IrisError::invalid_input(
                "A specific unicast LAN address is required",
            ));
        }
        let client = reqwest::Client::builder()
            .redirect(reqwest::redirect::Policy::none())
            .pool_max_idle_per_host(8)
            .pool_idle_timeout(Duration::from_secs(60))
            .connect_timeout(Duration::from_secs(10))
            .read_timeout(Duration::from_secs(20))
            .build()
            .map_err(|_| {
                IrisError::new(ErrorCode::Internal, "Cannot initialize media HTTP client")
            })?;
        Ok(Self {
            registry: Arc::default(),
            client,
            clock: SystemClock::default(),
            loopback: OnceCell::new(),
            lan: OnceCell::new(),
            lan_ip,
            shutdown: CancellationToken::new(),
        })
    }

    async fn endpoint(&self, endpoint: Endpoint) -> Result<SocketAddr, IrisError> {
        let (cell, ip) = match endpoint {
            Endpoint::Loopback => (&self.loopback, Ipv4Addr::LOCALHOST.into()),
            Endpoint::Lan => (
                &self.lan,
                self.lan_ip.ok_or_else(|| {
                    IrisError::new(ErrorCode::NotConfigured, "LAN relay address is unavailable")
                })?,
            ),
        };
        cell.get_or_try_init(|| async {
            let failed = |_| IrisError::new(ErrorCode::Network, "Cannot bind media proxy endpoint");
            let listener = TcpListener::bind((ip, 0)).await.map_err(failed)?;
            let local = listener.local_addr().map_err(failed)?;
            let state = Arc::new(ServerState {
                registry: self.registry.clone(),
                client: self.client.clone(),
                endpoint,
                origin: format!("http://{local}"),
            });
            let shutdown = self.shutdown.clone();
            let router = Router::new()
                .route("/proxy/stream/{token}", get(serve_root))
                .route("/proxy/stream/{token}/{child}", get(serve_child))
                .with_state(state);
            tokio::spawn(async move {
                let _ = axum::serve(listener, router)
                    .with_graceful_shutdown(shutdown.cancelled_owned())
                    .await;
            });
            Ok(local)
        })
        .await
        .copied()
    }

    pub async fn register_stream(
        &self,
        spec: ProxyStreamSpec,
    ) -> Result<ProxyTaskHandle, IrisError> {
        self.register_stream_with_options(spec, ProxyStreamOptions::default())
            .await
    }

    pub async fn register_stream_with_options(
        &self,
        spec: ProxyStreamSpec,
        mut options: ProxyStreamOptions,
    ) -> Result<ProxyTaskHandle, IrisError> {
        if spec.kind == ProxyStreamKind::Torrent {
            return Err(IrisError::invalid_input("Torrent stream handle required"));
        }
        let url = HttpRequest::get(spec.upstream_url).resolved_url()?;
        if options.request_id.is_none() && spec.request_id != 0 {
            options.request_id = Some(spec.request_id.to_string());
        }
        let source = Input::Http(Source {
            url,
            headers: spec.headers,
            hls: spec.kind == ProxyStreamKind::Hls || spec.format_hint == MediaFormatHint::Hls,
            depth: 0,
        });
        let ttl = if spec.ttl_ms == 0 {
            DEFAULT_IDLE_TTL_MS
        } else {
            spec.ttl_ms.clamp(30_000, 7_200_000)
        };
        self.register(
            source,
            spec.allowed_domains,
            ttl,
            spec.kind,
            spec.format_hint,
            options,
        )
        .await
    }

    pub async fn register_torrent_stream(
        &self,
        source: iris_model::TorrentStreamSource,
    ) -> Result<ProxyTaskHandle, IrisError> {
        if source.size_bytes() == 0 {
            return Err(IrisError::invalid_input("Empty torrent stream"));
        }
        self.register(
            Input::Torrent(source),
            vec![],
            DEFAULT_IDLE_TTL_MS,
            ProxyStreamKind::Torrent,
            MediaFormatHint::Auto,
            ProxyStreamOptions::default(),
        )
        .await
    }

    async fn register(
        &self,
        source: Input,
        allowed_domains: Vec<String>,
        ttl: u64,
        kind: ProxyStreamKind,
        hint: MediaFormatHint,
        options: ProxyStreamOptions,
    ) -> Result<ProxyTaskHandle, IrisError> {
        let addr = self.endpoint(Endpoint::Loopback).await?;
        let now = Instant::now();
        let expires_at_ms = self.clock.now_ms().saturating_add(ttl as i64);
        let ttl = Duration::from_millis(ttl);
        let id = token();
        let task = Arc::new(Task {
            source,
            log_alias: iris_model::proxy_task_alias(&id),
            request_id: options.request_id.filter(|id| {
                !id.is_empty()
                    && id.len() <= 128
                    && id
                        .bytes()
                        .all(|b| b.is_ascii_alphanumeric() || b"_.-".contains(&b))
            }),
            refresh: task::Refresh::new(options.refresh_callback),
            allowed_domains,
            expires: Mutex::new(now + ttl),
            sliding_ttl: ttl,
            last_used: Mutex::new(now),
            resources: Mutex::default(),
            cancel: self.shutdown.child_token(),
            speed: Mutex::default(),
            ranges: crate::transfer::RangeSession::new(kind, hint),
            requests: Arc::new(tokio::sync::Semaphore::new(16)),
        });
        let mut registry = self.registry.lock();
        registry.make_room()?;
        tracing::debug!(req = task.request_id.as_deref(), task = %task.log_alias, "media proxy task registered");
        registry.0.insert(
            id.clone(),
            Registered {
                task,
                aliases: HashMap::from([(id.clone(), Endpoint::Loopback)]),
            },
        );
        Ok(handle(id, addr, expires_at_ms))
    }

    pub async fn release_stream(&self, task_id: &str) -> Result<(), IrisError> {
        let mut registry = self.registry.lock();
        if let Some((root, _, _)) = registry.resolve(task_id) {
            let root = root.to_owned();
            let entry = registry.0.get_mut(&root).expect("registered task");
            entry.aliases.remove(task_id);
            entry.task.ranges.release(task_id);
            if entry.aliases.is_empty() {
                entry.task.cancel.cancel();
                registry.0.remove(&root);
            }
        }
        Ok(())
    }

    pub fn lookup_loopback_task_id(&self, uri: &str) -> Option<String> {
        let url = Url::parse(uri).ok()?;
        let port = self.loopback.get()?.port();
        if url.scheme() != "http"
            || !matches!(url.host_str(), Some("127.0.0.1" | "localhost"))
            || url.port_or_known_default() != Some(port)
        {
            return None;
        }
        let mut segments = url.path().strip_prefix("/proxy/stream/")?.split('/');
        let token = segments.next().filter(|token| !token.is_empty())?;
        if segments.any(|segment| !segment.is_empty()) {
            return None;
        }
        let registry = self.registry.lock();
        let entry = registry.0.get(token)?;
        (entry.aliases.get(token) == Some(&Endpoint::Loopback)
            && !entry.task.is_expired(Instant::now()))
        .then(|| token.to_owned())
    }

    pub async fn get_stream_stats(&self, task_id: &str) -> Result<ProxyStreamStats, IrisError> {
        let registry = self.registry.lock();
        let (_, entry, _) = registry.resolve(task_id).ok_or_else(invalid_task)?;
        let now = Instant::now();
        if entry.task.is_expired(now) {
            return Err(invalid_task());
        }
        let torrent = match &entry.task.source {
            Input::Torrent(stream) => Some(stream.stats_snapshot()),
            Input::Http(_) => None,
        };
        let mut speed = entry.task.speed.lock();
        speed.trim(now);
        Ok(ProxyStreamStats {
            upstream_media_bytes: speed.total,
            download_bytes_per_sec: torrent.as_ref().map(|s| s.download_speed_bps).or_else(|| {
                (!speed.samples.is_empty())
                    .then(|| speed.samples.iter().map(|(_, n)| n).sum::<u64>() / 3)
            }),
            torrent,
        })
    }

    pub async fn register_lan_relay(&self, task_id: &str) -> Result<ProxyTaskHandle, IrisError> {
        let addr = self.endpoint(Endpoint::Lan).await?;
        let mut registry = self.registry.lock();
        let (root, entry, _) = registry.resolve(task_id).ok_or_else(invalid_task)?;
        if entry.task.is_expired(Instant::now()) {
            return Err(invalid_task());
        }
        if entry.aliases.len() >= MAX_TASKS {
            return Err(IrisError::new(
                ErrorCode::RateLimited,
                "Proxy relay capacity reached",
            ));
        }
        let root = root.to_owned();
        let entry = registry.0.get_mut(&root).expect("registered task");
        let id = token();
        entry.aliases.insert(id.clone(), Endpoint::Lan);
        let remaining = entry
            .task
            .deadline()
            .saturating_duration_since(Instant::now());
        Ok(handle(
            id,
            addr,
            self.clock
                .now_ms()
                .saturating_add(remaining.as_millis() as i64),
        ))
    }
}

impl Drop for StreamProxyServer {
    fn drop(&mut self) {
        self.shutdown.cancel();
    }
}

#[async_trait::async_trait]
impl ProxyRegistryPort for StreamProxyServer {
    fn lookup_loopback_task_id(&self, uri: &str) -> Option<String> {
        Self::lookup_loopback_task_id(self, uri)
    }

    async fn register_stream(&self, spec: ProxyStreamSpec) -> Result<ProxyTaskHandle, IrisError> {
        Self::register_stream(self, spec).await
    }

    async fn register_torrent_stream(
        &self,
        source: iris_model::TorrentStreamSource,
    ) -> Result<ProxyTaskHandle, IrisError> {
        Self::register_torrent_stream(self, source).await
    }

    async fn release_stream(&self, id: &str) -> Result<(), IrisError> {
        Self::release_stream(self, id).await
    }

    async fn get_stream_stats(&self, id: &str) -> Result<ProxyStreamStats, IrisError> {
        Self::get_stream_stats(self, id).await
    }

    async fn register_lan_relay(&self, id: &str) -> Result<ProxyTaskHandle, IrisError> {
        Self::register_lan_relay(self, id).await
    }
}

fn token() -> String {
    Uuid::new_v4().simple().to_string()
}
fn handle(id: String, addr: SocketAddr, expires_at_ms: i64) -> ProxyTaskHandle {
    ProxyTaskHandle {
        engine_uri: format!("http://{addr}/proxy/stream/{id}"),
        task_id: id,
        expires_at_ms,
    }
}
fn invalid_task() -> IrisError {
    IrisError::new(
        ErrorCode::ProxyTaskInvalid,
        "Media proxy task is unavailable",
    )
}

pub fn classify_proxy_status(status: u16, local: bool) -> ErrorCode {
    match (status, local) {
        (401 | 403 | 404 | 410, true) => ErrorCode::ProxyTaskInvalid,
        (401 | 403 | 404 | 410, false) | (424, _) => ErrorCode::UpstreamRejected,
        (502 | 503, _) => ErrorCode::UpstreamOffline,
        (504, _) => ErrorCode::Timeout,
        _ => ErrorCode::Network,
    }
}

async fn serve_root(
    State(state): State<Arc<ServerState>>,
    Path(token): Path<String>,
    method: Method,
    headers: HeaderMap,
) -> Response {
    serve(state, token, None, method, headers).await
}

async fn serve_child(
    State(state): State<Arc<ServerState>>,
    Path((token, child)): Path<(String, String)>,
    method: Method,
    headers: HeaderMap,
) -> Response {
    serve(state, token, Some(child), method, headers).await
}

async fn serve(
    state: Arc<ServerState>,
    token: String,
    child: Option<String>,
    method: Method,
    headers: HeaderMap,
) -> Response {
    let result = resolve_request(&state, &token, child.as_deref());
    let (task, source) = match result {
        Ok(found) => found,
        Err(status) => return status.into_response(),
    };
    let origin = format!("{}/proxy/stream/{token}", state.origin);
    let result = match source {
        Input::Http(source) => {
            crate::transfer::respond(
                &state.client,
                task.clone(),
                source,
                &origin,
                method,
                headers,
            )
            .await
        }
        Input::Torrent(stream) => {
            crate::transfer::torrent::respond(task.clone(), stream, &origin, method, headers).await
        }
    };
    if let Err(status) = result {
        tracing::warn!(req = task.request_id.as_deref(), task = %task.log_alias, status = status.as_u16(), "media proxy request failed");
    }
    result.unwrap_or_else(IntoResponse::into_response)
}

fn resolve_request(
    state: &ServerState,
    token: &str,
    child: Option<&str>,
) -> Result<(Arc<Task>, Input), StatusCode> {
    let registry = state.registry.lock();
    let (_, entry, endpoint) = registry.resolve(token).ok_or(StatusCode::NOT_FOUND)?;
    if endpoint != state.endpoint {
        return Err(StatusCode::NOT_FOUND);
    }
    let now = Instant::now();
    if entry.task.is_expired(now) {
        return Err(StatusCode::GONE);
    }
    let source = match child {
        Some(child) => Input::Http(
            entry
                .task
                .resources
                .lock()
                .resolve(child, now)
                .cloned()
                .ok_or(StatusCode::NOT_FOUND)?,
        ),
        None => entry.task.source.clone(),
    };
    entry.task.touch(now);
    Ok((entry.task.clone(), source))
}

#[cfg(test)]
mod tests;
