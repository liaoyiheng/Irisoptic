use std::{
    net::IpAddr,
    sync::Arc,
    time::{Duration, Instant},
};

use axum::{
    Router,
    body::{Body, to_bytes},
    extract::{Request, State},
    http::{HeaderMap, StatusCode, header},
    response::{Html, IntoResponse, Response},
    routing::{get, post},
};
use iris_model::{
    Clock, IrisError, LanEvent, SearchInputAccepted, SearchInputSessionInfo, SearchMode,
    SystemClock,
};
use parking_lot::Mutex;
use rand::{TryRngCore, rngs::OsRng};
use serde::Deserialize;
use tokio::{
    net::TcpListener,
    sync::{Mutex as AsyncMutex, broadcast},
};
use tokio_util::sync::CancellationToken;

use crate::{check_bind_address, network_error};

const TTL: Duration = Duration::from_secs(180);
const REPLAY_TTL: Duration = Duration::from_secs(20);
const MAX_BODY: usize = 4096;
const MAX_PER_SECOND: u8 = 8;

pub struct SearchInputServer {
    bind_ip: IpAddr,
    events: broadcast::Sender<LanEvent>,
    active: AsyncMutex<Option<Arc<Session>>>,
    clock: SystemClock,
    accept: Arc<dyn Fn(&SearchInputAccepted) -> bool + Send + Sync>,
}

struct Session {
    route_id: u64,
    mode: SearchMode,
    token: String,
    authority: String,
    origin: String,
    expiry: Instant,
    stop: CancellationToken,
    events: broadcast::Sender<LanEvent>,
    accept: Arc<dyn Fn(&SearchInputAccepted) -> bool + Send + Sync>,
    usage: Mutex<Usage>,
}

struct Usage {
    window: Instant,
    submissions: u8,
    accepted: Option<(String, Instant)>,
}

impl SearchInputServer {
    pub fn new(
        bind_ip: IpAddr,
        accept: impl Fn(&SearchInputAccepted) -> bool + Send + Sync + 'static,
    ) -> Result<Self, IrisError> {
        check_bind_address(bind_ip)?;
        let (events, _) = broadcast::channel(16);
        Ok(Self {
            bind_ip,
            events,
            active: AsyncMutex::new(None),
            clock: SystemClock::default(),
            accept: Arc::new(accept),
        })
    }

    pub fn subscribe_events(&self) -> broadcast::Receiver<LanEvent> {
        self.events.subscribe()
    }

    pub async fn start_search_input(
        &self,
        route_id: u64,
        mode: SearchMode,
    ) -> Result<SearchInputSessionInfo, IrisError> {
        let mut active = self.active.lock().await;
        if let Some(old) = active.take() {
            old.close();
        }
        let listener = TcpListener::bind((self.bind_ip, 0))
            .await
            .map_err(|_| network_error("Cannot bind search input listener"))?;
        let authority = listener
            .local_addr()
            .map_err(|_| network_error("Search input listener address unavailable"))?
            .to_string();
        let origin = format!("http://{authority}");
        let mut bytes = [0; 16];
        OsRng
            .try_fill_bytes(&mut bytes)
            .map_err(|_| network_error("Cannot generate search input token"))?;
        let token = hex::encode(bytes);
        let now = Instant::now();
        let session = Arc::new(Session {
            route_id,
            mode,
            token: token.clone(),
            authority,
            origin: origin.clone(),
            expiry: now + TTL,
            stop: CancellationToken::new(),
            events: self.events.clone(),
            accept: self.accept.clone(),
            usage: Mutex::new(Usage {
                window: now,
                submissions: 0,
                accepted: None,
            }),
        });
        let router = Router::new()
            .route("/search-input", get(page))
            .route("/api/search-input", post(submit))
            .with_state(session.clone());
        let served = session.clone();
        tokio::spawn(async move {
            let shutdown = async move {
                tokio::select! {
                    _ = served.stop.cancelled() => {},
                    _ = tokio::time::sleep_until(served.expiry.into()) => served.close(),
                }
            };
            let _ = axum::serve(listener, router)
                .with_graceful_shutdown(shutdown)
                .await;
        });
        *active = Some(session);
        Ok(SearchInputSessionInfo {
            route_id,
            mode,
            url: format!("{origin}/search-input#{token}"),
            expires_at_ms: self.clock.now_ms().saturating_add(TTL.as_millis() as i64),
        })
    }

    pub async fn stop_search_input(&self, route_id: u64) {
        let mut active = self.active.lock().await;
        if active
            .as_ref()
            .is_some_and(|entry| entry.route_id == route_id)
            && let Some(session) = active.take()
        {
            session.close();
        }
    }
}

impl Drop for SearchInputServer {
    fn drop(&mut self) {
        if let Some(active) = self.active.get_mut().take() {
            active.close();
        }
    }
}

impl Session {
    fn close(&self) {
        let _usage = self.usage.lock();
        if !self.stop.is_cancelled() {
            self.stop.cancel();
            let _ = self.events.send(LanEvent::SearchInputClosed {
                route_id: self.route_id,
            });
        }
    }

    fn alive(&self, now: Instant) -> bool {
        now < self.expiry && !self.stop.is_cancelled()
    }

    fn submit(&self, submission: Submission) -> StatusCode {
        let mut usage = self.usage.lock();
        let now = Instant::now();
        if !self.alive(now) {
            return StatusCode::GONE;
        }
        let token_matches = same_token(self.token.as_bytes(), submission.token.as_bytes());
        if token_matches && let Some((previous, accepted_at)) = usage.accepted.as_ref() {
            return if previous == &submission.submission_id
                && now.duration_since(*accepted_at) < REPLAY_TTL
            {
                StatusCode::OK
            } else {
                StatusCode::GONE
            };
        }
        if now.duration_since(usage.window) >= Duration::from_secs(1) {
            usage.window = now;
            usage.submissions = 0;
        }
        if usage.submissions >= MAX_PER_SECOND {
            return StatusCode::TOO_MANY_REQUESTS;
        }
        usage.submissions += 1;
        if !token_matches {
            return StatusCode::FORBIDDEN;
        }
        if !submission.valid() {
            return StatusCode::BAD_REQUEST;
        }
        let event = SearchInputAccepted {
            route_id: self.route_id,
            mode: self.mode,
            submission_id: submission.submission_id,
            text: submission.text,
        };
        if !(self.accept)(&event) {
            return StatusCode::GONE;
        }
        usage.accepted = Some((event.submission_id.clone(), now));
        let _ = self.events.send(LanEvent::SearchInputAccepted(event));
        StatusCode::OK
    }
}

fn same_token(expected: &[u8], actual: &[u8]) -> bool {
    expected.len() == actual.len()
        && expected
            .iter()
            .zip(actual)
            .fold(0, |difference, (expected, actual)| {
                difference | (expected ^ actual)
            })
            == 0
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct Submission {
    token: String,
    submission_id: String,
    text: String,
}

impl Submission {
    fn valid(&self) -> bool {
        !self.submission_id.is_empty()
            && self.submission_id.len() <= 128
            && !self.submission_id.chars().any(char::is_control)
            && !self.text.trim().is_empty()
            && self.text.chars().count() <= 256
            && !self
                .text
                .chars()
                .any(|character| character.is_control() && !matches!(character, '\r' | '\n' | '\t'))
    }
}

async fn submit(State(session): State<Arc<Session>>, request: Request<Body>) -> StatusCode {
    let headers = request.headers();
    if !header_matches(headers, header::HOST, &session.authority)
        || !header_matches(headers, header::ORIGIN, &session.origin)
    {
        return StatusCode::FORBIDDEN;
    }
    if !session.alive(Instant::now()) {
        return StatusCode::GONE;
    }
    let content_type = headers
        .get(header::CONTENT_TYPE)
        .and_then(|value| value.to_str().ok())
        .and_then(|value| value.split(';').next());
    if !content_type.is_some_and(|value| value.trim().eq_ignore_ascii_case("application/json")) {
        return StatusCode::BAD_REQUEST;
    }
    let body = tokio::select! {
        _ = session.stop.cancelled() => return StatusCode::GONE,
        result = tokio::time::timeout(Duration::from_secs(5), to_bytes(request.into_body(), MAX_BODY)) => match result {
            Ok(Ok(body)) => body,
            Ok(Err(error)) if std::error::Error::source(&error).is_some_and(|source| source.is::<http_body_util::LengthLimitError>()) => return StatusCode::PAYLOAD_TOO_LARGE,
            _ => return StatusCode::BAD_REQUEST,
        },
    };
    match serde_json::from_slice(&body) {
        Ok(submission) => session.submit(submission),
        Err(_) => StatusCode::BAD_REQUEST,
    }
}

fn header_matches(headers: &HeaderMap, name: header::HeaderName, expected: &str) -> bool {
    let mut entries = headers.get_all(name).iter();
    entries.next().and_then(|value| value.to_str().ok()) == Some(expected)
        && entries.next().is_none()
}

async fn page(State(session): State<Arc<Session>>, headers: HeaderMap) -> Response {
    if !header_matches(&headers, header::HOST, &session.authority) {
        return StatusCode::FORBIDDEN.into_response();
    }
    if !session.alive(Instant::now()) {
        return StatusCode::GONE.into_response();
    }
    ([(header::CACHE_CONTROL, "no-store"), (header::REFERRER_POLICY, "no-referrer"),
        (header::CONTENT_SECURITY_POLICY, "default-src 'none'; script-src 'unsafe-inline'; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'"),
        (header::X_CONTENT_TYPE_OPTIONS, "nosniff")], Html(include_str!("search_input.html"))).into_response()
}

#[cfg(test)]
mod tests;
