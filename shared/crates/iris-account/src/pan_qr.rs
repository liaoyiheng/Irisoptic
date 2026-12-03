//! Cross-platform cloud-drive QR login session manager and QR matrix encoder.

use std::collections::{BTreeMap, HashMap};
use std::fmt;
use std::sync::Mutex;
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{Duration, Instant};

use iris_model::{HeaderEntry, IrisError, PanQrLoginState, PanQrSessionInfo};
use iris_net::{HttpErrorKind, HttpFetcher, RichHttpRequest, RichHttpResponse};
use qrcode::{Color, QrCode};
use serde_json::Value;
use tokio_util::sync::CancellationToken;

use crate::pan_qr_providers::{ProviderSessionData, poll_qr_session, start_qr_session};
use crate::redact::redact_sensitive_text;

pub(crate) const DESKTOP_USER_AGENT: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
const REQUEST_TIMEOUT_MS: u64 = 15_000;

/// Cloud-drive IDs supporting native QR code login.
pub const SUPPORTED_QR_PANS: &[&str] = &["quark", "uc", "aliyun", "baidu", "p115", "p189"];

const MAX_ACTIVE_QR_SESSIONS: usize = 32;
static SESSION_SEQ: AtomicU64 = AtomicU64::new(1);

/// Encodes `content` into a row-major binary QR matrix `(size, bits)`.
///
/// `'1'` denotes a dark module and `'0'` denotes a light module; `bits.len() == size * size`.
pub fn encode_qr_matrix(content: &str) -> Result<(u32, String), IrisError> {
    if content.is_empty() {
        return Err(IrisError::InvalidInput(
            "QR content cannot be empty".to_string(),
        ));
    }

    let code = QrCode::new(content.as_bytes())
        .map_err(|e| IrisError::InvalidInput(format!("failed to encode QR code: {e}")))?;
    let width = code.width();
    let size = u32::try_from(width)
        .map_err(|_| IrisError::Internal("QR matrix width overflow".to_string()))?;

    let mut bits = String::with_capacity(width * width);
    for y in 0..width {
        for x in 0..width {
            bits.push(match code[(x, y)] {
                Color::Dark => '1',
                Color::Light => '0',
            });
        }
    }
    Ok((size, bits))
}

/// Internal poll outcome including credentials when login reaches `Confirmed`.
#[derive(Clone, PartialEq, Eq)]
pub struct PanQrPollOutcome {
    pub state: PanQrLoginState,
    pub creds: Option<BTreeMap<String, String>>,
    pub nickname: Option<String>,
    pub message: Option<String>,
}

impl fmt::Debug for PanQrPollOutcome {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        let redacted_keys = self
            .creds
            .as_ref()
            .map(|m| m.keys().cloned().collect::<Vec<_>>());
        f.debug_struct("PanQrPollOutcome")
            .field("state", &self.state)
            .field("creds_keys", &redacted_keys)
            .field("nickname", &self.nickname)
            .field("message", &self.message)
            .finish()
    }
}

#[derive(Debug, Clone)]
struct ActiveQrSession {
    pan_id: String,
    data: ProviderSessionData,
    expires_at: Instant,
}

/// Stateful manager coordinating QR login sessions across supported cloud drives.
#[derive(Debug, Default)]
pub struct PanQrLoginManager {
    sessions: Mutex<HashMap<String, ActiveQrSession>>,
}

impl PanQrLoginManager {
    /// Creates a new `PanQrLoginManager`.
    pub fn new() -> Self {
        Self::default()
    }

    /// Returns the list of cloud-drive IDs supported by QR login.
    pub fn supported_pans() -> Vec<String> {
        SUPPORTED_QR_PANS.iter().map(|s| (*s).to_string()).collect()
    }

    /// Starts a QR login session for `pan_id` and returns QR metadata + binary matrix.
    pub async fn start_login(
        &self,
        fetcher: &dyn HttpFetcher,
        pan_id: &str,
        cancel: CancellationToken,
    ) -> Result<PanQrSessionInfo, IrisError> {
        if cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }

        let normalized_pan = pan_id.trim().to_ascii_lowercase();
        if !SUPPORTED_QR_PANS.contains(&normalized_pan.as_str()) {
            return Err(IrisError::NotSupported(format!(
                "QR login is not supported for pan '{normalized_pan}'"
            )));
        }

        {
            let mut guard = self.lock_sessions()?;
            prune_expired_sessions(&mut guard, Instant::now());
            if guard.len() >= MAX_ACTIVE_QR_SESSIONS {
                return Err(IrisError::InvalidInput(format!(
                    "too many active QR login sessions (limit {MAX_ACTIVE_QR_SESSIONS})"
                )));
            }
        }

        let started = start_qr_session(fetcher, &normalized_pan, cancel).await?;
        let (qr_size, qr_bits) = encode_qr_matrix(&started.qr_url)?;
        let session_id = next_session_id(&normalized_pan);
        let now = Instant::now();
        let expires_at = now + Duration::from_secs(started.expires_in_sec);

        {
            let mut guard = self.lock_sessions()?;
            prune_expired_sessions(&mut guard, now);
            if guard.len() >= MAX_ACTIVE_QR_SESSIONS {
                return Err(IrisError::InvalidInput(format!(
                    "too many active QR login sessions (limit {MAX_ACTIVE_QR_SESSIONS})"
                )));
            }
            guard.insert(
                session_id.clone(),
                ActiveQrSession {
                    pan_id: normalized_pan.clone(),
                    data: started.data,
                    expires_at,
                },
            );
        }

        tracing::debug!(pan_id = %normalized_pan, session_id = %session_id, "started pan QR session");

        Ok(PanQrSessionInfo {
            session_id,
            pan_id: normalized_pan,
            qr_url: started.qr_url,
            qr_size,
            qr_bits,
            expires_in_sec: started.expires_in_sec,
            tip: started.tip,
        })
    }

    /// Polls an active QR login session and removes it once a terminal state is reached.
    pub async fn poll_login(
        &self,
        fetcher: &dyn HttpFetcher,
        session_id: &str,
        cancel: CancellationToken,
    ) -> Result<PanQrPollOutcome, IrisError> {
        if cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }

        let (pan_id, data) = {
            let mut guard = self.lock_sessions()?;
            let now = Instant::now();
            if let Some(existing) = guard.get(session_id)
                && now >= existing.expires_at
            {
                guard.remove(session_id);
                prune_expired_sessions(&mut guard, now);
                return Ok(PanQrPollOutcome {
                    state: PanQrLoginState::Expired,
                    creds: None,
                    nickname: None,
                    message: Some("二维码已过期".to_string()),
                });
            }
            prune_expired_sessions(&mut guard, now);
            let session = guard.get(session_id).ok_or_else(|| {
                IrisError::InvalidInput(format!("unknown or closed QR session '{session_id}'"))
            })?;
            (session.pan_id.clone(), session.data.clone())
        };

        let outcome = poll_qr_session(fetcher, &data, cancel).await?;
        tracing::debug!(
            pan_id = %pan_id,
            session_id = %session_id,
            state = outcome.state.as_str(),
            "polled pan QR session"
        );

        if matches!(
            outcome.state,
            PanQrLoginState::Confirmed | PanQrLoginState::Expired | PanQrLoginState::Cancelled
        ) {
            let mut guard = self.lock_sessions()?;
            guard.remove(session_id);
        }

        Ok(outcome)
    }

    /// Cancels and removes an active QR login session, returning whether it existed.
    pub fn cancel_login(&self, session_id: &str) -> bool {
        let Ok(mut guard) = self.lock_sessions() else {
            return false;
        };
        prune_expired_sessions(&mut guard, Instant::now());
        guard.remove(session_id).is_some()
    }

    #[cfg(test)]
    pub(crate) fn insert_test_session_with_ttl(
        &self,
        session_id: &str,
        pan_id: &str,
        expires_at: Instant,
    ) {
        if let Ok(mut guard) = self.lock_sessions() {
            guard.insert(
                session_id.to_string(),
                ActiveQrSession {
                    pan_id: pan_id.to_string(),
                    data: ProviderSessionData::Aliyun {
                        t: "1".to_string(),
                        ck: "ck".to_string(),
                    },
                    expires_at,
                },
            );
        }
    }

    #[cfg(test)]
    pub(crate) fn active_session_count(&self) -> usize {
        self.lock_sessions().map(|g| g.len()).unwrap_or(0)
    }

    fn lock_sessions(
        &self,
    ) -> Result<std::sync::MutexGuard<'_, HashMap<String, ActiveQrSession>>, IrisError> {
        self.sessions
            .lock()
            .map_err(|_| IrisError::Internal("pan QR session lock poisoned".to_string()))
    }
}

fn prune_expired_sessions(sessions: &mut HashMap<String, ActiveQrSession>, now: Instant) {
    sessions.retain(|_, session| now < session.expires_at);
}

fn next_session_id(pan_id: &str) -> String {
    let seq = SESSION_SEQ.fetch_add(1, Ordering::Relaxed);
    format!("qr-{pan_id}-{seq}")
}

pub(crate) async fn send_http_and_parse_json(
    fetcher: &dyn HttpFetcher,
    method: &str,
    url: &str,
    extra_headers: &[(&str, &str)],
    body: Option<Vec<u8>>,
    cancel: CancellationToken,
) -> Result<(RichHttpResponse, Value), IrisError> {
    send_http_and_parse_json_with_timeout(
        fetcher,
        method,
        url,
        extra_headers,
        body,
        REQUEST_TIMEOUT_MS,
        false,
        cancel,
    )
    .await?
    .ok_or_else(|| IrisError::Internal("unexpected empty response without allow_timeout".to_string()))
}

#[allow(clippy::too_many_arguments)]
pub(crate) async fn send_http_and_parse_json_with_timeout(
    fetcher: &dyn HttpFetcher,
    method: &str,
    url: &str,
    extra_headers: &[(&str, &str)],
    body: Option<Vec<u8>>,
    timeout_ms: u64,
    allow_timeout: bool,
    cancel: CancellationToken,
) -> Result<Option<(RichHttpResponse, Value)>, IrisError> {
    if cancel.is_cancelled() {
        return Err(IrisError::Cancelled);
    }

    let mut headers = Vec::with_capacity(extra_headers.len() + 1);
    headers.push(HeaderEntry {
        name: "User-Agent".to_string(),
        value: DESKTOP_USER_AGENT.to_string(),
    });
    for (name, value) in extra_headers {
        headers.push(HeaderEntry {
            name: (*name).to_string(),
            value: (*value).to_string(),
        });
    }

    let resp = fetcher
        .send_rich_request(
            RichHttpRequest {
                method: method.to_string(),
                url: url.to_string(),
                headers,
                body,
                follow_redirects: true,
                timeout_ms: Some(timeout_ms),
                max_bytes: None,
            },
            cancel.clone(),
        )
        .await;

    let label = safe_url_label(url);
    if let Some(kind) = resp.error_kind {
        if kind == HttpErrorKind::Cancelled || cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }
        if allow_timeout && kind == HttpErrorKind::Timeout {
            return Ok(None);
        }
        let detail = resp
            .error_message
            .map(|m| redact_sensitive_text(&m))
            .unwrap_or_else(|| format!("http {:?} error", kind));
        return Err(IrisError::Network(format!("{label}: {detail}")));
    }

    if !(200..300).contains(&resp.status) {
        return Err(IrisError::Network(format!(
            "{label}: unexpected HTTP status {}",
            resp.status
        )));
    }

    let json = serde_json::from_slice::<Value>(&resp.body)
        .map_err(|e| IrisError::Parse(format!("{label}: invalid JSON response: {e}")))?;
    Ok(Some((resp, json)))
}

pub(crate) fn outcome_state(state: PanQrLoginState, message: Option<String>) -> PanQrPollOutcome {
    PanQrPollOutcome {
        state,
        creds: None,
        nickname: None,
        message,
    }
}

pub(crate) fn outcome_confirmed(
    cred_key: &str,
    cred_value: String,
    nickname: Option<String>,
) -> PanQrPollOutcome {
    let mut creds = BTreeMap::new();
    creds.insert(cred_key.to_string(), cred_value);
    outcome_confirmed_map(creds, nickname)
}

pub(crate) fn outcome_confirmed_map(
    creds: BTreeMap<String, String>,
    nickname: Option<String>,
) -> PanQrPollOutcome {
    PanQrPollOutcome {
        state: PanQrLoginState::Confirmed,
        creds: Some(creds),
        nickname,
        message: None,
    }
}

pub(crate) fn collect_set_cookies(resp: &RichHttpResponse, jar: &mut BTreeMap<String, String>) {
    let mut raw_cookies: Vec<&str> = resp.set_cookies.iter().map(String::as_str).collect();
    if raw_cookies.is_empty() {
        raw_cookies.extend(
            resp.headers
                .iter()
                .filter(|h| h.name.eq_ignore_ascii_case("set-cookie"))
                .map(|h| h.value.as_str()),
        );
    }
    for raw in raw_cookies {
        let kv = raw.split(';').next().unwrap_or("").trim();
        if let Some((name, value)) = kv.split_once('=') {
            let name = name.trim();
            let value = value.trim();
            if !name.is_empty() {
                jar.insert(name.to_string(), value.to_string());
            }
        }
    }
}

pub(crate) fn format_cookie_jar(jar: &BTreeMap<String, String>) -> String {
    jar.iter()
        .map(|(k, v)| format!("{k}={v}"))
        .collect::<Vec<_>>()
        .join("; ")
}

pub(crate) fn extract_non_empty_str(
    obj: &Value,
    key: &str,
    pan_id: &str,
) -> Result<String, IrisError> {
    obj.get(key)
        .and_then(Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(str::to_string)
        .ok_or_else(|| IrisError::Parse(format!("{pan_id} response missing field '{key}'")))
}

pub(crate) fn extract_scalar_string(
    obj: &Value,
    key: &str,
    pan_id: &str,
) -> Result<String, IrisError> {
    obj.get(key)
        .and_then(value_to_non_empty_string)
        .ok_or_else(|| IrisError::Parse(format!("{pan_id} response missing field '{key}'")))
}

pub(crate) fn value_to_non_empty_string(v: &Value) -> Option<String> {
    match v {
        Value::String(s) => {
            let trimmed = s.trim();
            (!trimmed.is_empty()).then(|| trimmed.to_string())
        }
        Value::Number(n) => Some(n.to_string()),
        _ => None,
    }
}

pub(crate) fn url_encode(input: &str) -> String {
    url::form_urlencoded::byte_serialize(input.as_bytes()).collect()
}

pub(crate) fn safe_url_label(raw_url: &str) -> String {
    match url::Url::parse(raw_url) {
        Ok(u) => format!("{}://{}{}", u.scheme(), u.host_str().unwrap_or(""), u.path()),
        Err(_) => raw_url.split('?').next().unwrap_or(raw_url).to_string(),
    }
}
