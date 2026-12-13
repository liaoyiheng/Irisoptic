use std::{
    collections::HashMap,
    sync::Arc,
    time::{Duration, Instant},
};

use base64::{Engine as _, engine::general_purpose::URL_SAFE_NO_PAD};
use iris_model::{CancellationToken, ErrorCode, IrisError, PanId};
use parking_lot::Mutex;
use sha2::{Digest, Sha256};
use uuid::Uuid;

use crate::{
    capabilities::{AuthMethod, AuthPlatform, capabilities},
    credentials::{CredentialFields, PanCredentials},
};

const TTL: Duration = Duration::from_secs(300);

mod input;
mod types;

use input::{Operation, bind_input, random_secret, validate_challenge};
pub use types::*;

pub struct PanAuthManager {
    platform: AuthPlatform,
    credentials: PanCredentials,
    backend: Arc<dyn PanAuthBackend>,
    state: Mutex<ManagerState>,
}

#[derive(Default)]
struct ManagerState {
    requests: HashMap<Uuid, Request>,
    attempts: HashMap<Uuid, Attempt>,
}

struct Request {
    entry: AuthEntry,
    expires: Instant,
    revision: u64,
    active: Option<Uuid>,
}

struct Attempt {
    method: AuthMethod,
    snapshot: AuthSnapshot,
    entry: AuthEntry,
    revision: u64,
    cancel: CancellationToken,
    provider: Option<ProviderStart>,
    qr_fields: Option<CredentialFields>,
    pkce: Option<Pkce>,
    continuation_consumed: bool,
    retry_at: Option<Instant>,
}

struct Pkce {
    state: String,
    verifier: String,
}

impl PanAuthManager {
    pub fn new(
        platform: AuthPlatform,
        credentials: PanCredentials,
        backend: Arc<dyn PanAuthBackend>,
    ) -> Self {
        Self {
            platform,
            credentials,
            backend,
            state: Mutex::default(),
        }
    }

    pub fn open_pan_authorization(&self, entry: AuthEntry) -> Result<AuthRequest, IrisError> {
        let pan = entry.pan();
        if let AuthEntry::Playback(playback) = &entry
            && !matches!(
                playback.requirement.error.code,
                ErrorCode::PanAuthRequired | ErrorCode::PanAuthExpired
            )
        {
            return Err(IrisError::invalid_input("播放请求不需要网盘授权"));
        }
        let methods = capabilities(pan)
            .methods
            .into_iter()
            .map(|method| method.method_id)
            .filter(|method| self.backend.available(self.platform, &entry, *method))
            .collect();
        let mut state = self.state.lock();
        let account = self.credentials.load(pan)?;
        let now = Instant::now();
        state.requests.retain(|_, request| now < request.expires);
        state.attempts.retain(|_, attempt| {
            if now < attempt.snapshot.expires_at + TTL {
                true
            } else {
                attempt.cancel.cancel();
                false
            }
        });
        let request_id = Uuid::new_v4();
        state.requests.insert(
            request_id,
            Request {
                entry,
                expires: now + TTL,
                revision: account.credential_revision,
                active: None,
            },
        );
        Ok(AuthRequest {
            request_id,
            pan,
            methods,
            configured: account.account_ref.is_some(),
        })
    }

    pub async fn start_pan_authorization(
        &self,
        request_id: Uuid,
        method: AuthMethod,
    ) -> Result<AuthSnapshot, IrisError> {
        let (id, pan, cancel, pkce) = self.start_attempt(request_id, method)?;
        let Some(cancel) = cancel else {
            return self.snapshot(id);
        };
        let mut flight = Flight {
            manager: self,
            id,
            fallback: AuthState::Cancelled,
        };
        let started = self.backend.begin(pan, method, pkce, cancel).await?;
        let mut state = self.state.lock();
        let attempt = state.attempts.get_mut(&id).ok_or_else(expired)?;
        if attempt.snapshot.state == AuthState::Verifying && !attempt.cancel.is_cancelled() {
            validate_challenge(method, &started, attempt.pkce.as_ref())?;
            attempt.snapshot.expires_at = attempt
                .snapshot
                .expires_at
                .min(Instant::now() + started.expires_in.min(TTL));
            attempt.snapshot.challenge = Some(started.challenge.clone());
            attempt.snapshot.state = AuthState::AwaitingUser;
            attempt.provider = Some(started);
        }
        flight.fallback = AuthState::AwaitingUser;
        Ok(attempt.snapshot.clone())
    }

    fn start_attempt(
        &self,
        request_id: Uuid,
        method: AuthMethod,
    ) -> Result<(Uuid, PanId, Option<CancellationToken>, Option<PkceStart>), IrisError> {
        let mut state = self.state.lock();
        let request = state
            .requests
            .get(&request_id)
            .filter(|request| Instant::now() < request.expires)
            .ok_or_else(expired)?;
        let (active, entry, revision, expires) = (
            request.active,
            request.entry.clone(),
            request.revision,
            request.expires,
        );
        if self.credentials.load(entry.pan())?.credential_revision != revision {
            return Err(expired());
        }
        if !self.backend.available(self.platform, &entry, method) {
            return Err(IrisError::new(
                ErrorCode::NotConfigured,
                "该网盘授权方式当前不可用",
            ));
        }
        if let Some(attempt) = active.and_then(|id| state.attempts.get_mut(&id)) {
            if attempt.method == method
                && !matches!(
                    attempt.snapshot.state,
                    AuthState::Cancelled | AuthState::Expired
                )
                && Instant::now() < attempt.snapshot.expires_at
            {
                return Ok((attempt.snapshot.auth_attempt_id, entry.pan(), None, None));
            }
            cancel_attempt(attempt);
        }
        let pan = entry.pan();
        let id = Uuid::new_v4();
        let cancel = CancellationToken::new();
        let pkce = (method == AuthMethod::BrowserOauth).then(|| Pkce {
            state: random_secret(),
            verifier: random_secret(),
        });
        let pkce_start = pkce.as_ref().map(|value| PkceStart {
            state: value.state.clone(),
            challenge: URL_SAFE_NO_PAD.encode(Sha256::digest(value.verifier.as_bytes())),
            challenge_method: "S256",
        });
        let challenge = (method == AuthMethod::Manual).then(|| AuthChallenge::Manual {
            fields: capabilities(pan).fields,
        });
        let auth_state = if challenge.is_some() {
            AuthState::AwaitingUser
        } else {
            AuthState::Verifying
        };
        let snapshot = AuthSnapshot {
            auth_attempt_id: id,
            pan,
            state: auth_state,
            challenge,
            expires_at: expires,
            retry_after: None,
            credential_revision: None,
        };
        state.attempts.insert(
            id,
            Attempt {
                method,
                snapshot,
                entry,
                revision,
                cancel: cancel.clone(),
                provider: None,
                qr_fields: None,
                pkce,
                continuation_consumed: false,
                retry_at: None,
            },
        );
        state
            .requests
            .get_mut(&request_id)
            .expect("current request")
            .active = Some(id);
        Ok((
            id,
            pan,
            (method != AuthMethod::Manual).then_some(cancel),
            pkce_start,
        ))
    }

    pub async fn advance_pan_authorization(
        &self,
        id: Uuid,
        input: AuthInput,
    ) -> Result<AuthSnapshot, IrisError> {
        let operation = {
            let mut state = self.state.lock();
            let attempt = state.attempts.get_mut(&id).ok_or_else(expired)?;
            if !matches!(
                attempt.snapshot.state,
                AuthState::AwaitingUser | AuthState::AwaitingConfirmation
            ) {
                return Ok(attempt.snapshot.clone());
            }
            if Instant::now() >= attempt.snapshot.expires_at
                || self
                    .credentials
                    .load(attempt.snapshot.pan)?
                    .credential_revision
                    != attempt.revision
            {
                expire_attempt(attempt);
                return Ok(attempt.snapshot.clone());
            }
            if attempt.retry_at.is_some_and(|until| Instant::now() < until) {
                return Ok(attempt.snapshot.clone());
            }
            let operation = bind_input(attempt, input)?;
            let previous = attempt.snapshot.state;
            attempt.snapshot.state = AuthState::Verifying;
            attempt.snapshot.retry_after = None;
            attempt.retry_at = None;
            (
                attempt.snapshot.pan,
                attempt.method,
                attempt.cancel.clone(),
                operation,
                previous,
            )
        };
        let (pan, method, cancel, operation, previous) = operation;
        let _flight = Flight {
            manager: self,
            id,
            fallback: previous,
        };
        let progress = match operation {
            Operation::Verify(fields) => ProviderProgress::Confirmed(fields),
            Operation::Provider(session_ref, input) => {
                self.backend
                    .advance(pan, method, &session_ref, input, cancel.clone())
                    .await?
            }
        };
        let fields = match progress {
            ProviderProgress::Pending { retry_after } => {
                return self.poll_state(id, AuthState::AwaitingUser, retry_after);
            }
            ProviderProgress::Scanned { retry_after } => {
                return self.poll_state(id, AuthState::AwaitingConfirmation, retry_after);
            }
            ProviderProgress::Expired => return self.poll_state(id, AuthState::Expired, None),
            ProviderProgress::Cancelled => return self.poll_state(id, AuthState::Cancelled, None),
            ProviderProgress::Confirmed(fields) => fields,
        };
        if method == AuthMethod::ProviderQr {
            let mut state = self.state.lock();
            let attempt = state.attempts.get_mut(&id).ok_or_else(expired)?;
            if attempt.snapshot.state != AuthState::Verifying {
                return Ok(attempt.snapshot.clone());
            }
            attempt.provider = None;
            attempt.qr_fields = Some(fields.clone());
        }
        let verified = self.backend.verify(pan, fields, cancel).await?;
        if verified.is_empty() {
            return Err(IrisError::new(ErrorCode::Protocol, "授权结果缺少网盘凭据"));
        }
        self.commit(id, verified)
    }

    fn poll_state(
        &self,
        id: Uuid,
        next: AuthState,
        retry_after: Option<Duration>,
    ) -> Result<AuthSnapshot, IrisError> {
        let mut state = self.state.lock();
        let attempt = state.attempts.get_mut(&id).ok_or_else(expired)?;
        if attempt.snapshot.state == AuthState::Verifying {
            match next {
                AuthState::Cancelled => cancel_attempt(attempt),
                AuthState::Expired => expire_attempt(attempt),
                _ if Instant::now() >= attempt.snapshot.expires_at => expire_attempt(attempt),
                _ => {
                    attempt.snapshot.state = next;
                    attempt.snapshot.retry_after = retry_after;
                    attempt.retry_at = retry_after.and_then(|delay| Instant::now().checked_add(delay));
                }
            }
        }
        Ok(attempt.snapshot.clone())
    }

    fn commit(&self, id: Uuid, fields: CredentialFields) -> Result<AuthSnapshot, IrisError> {
        let mut state = self.state.lock();
        let attempt = state.attempts.get_mut(&id).ok_or_else(expired)?;
        if attempt.snapshot.state != AuthState::Verifying {
            return Ok(attempt.snapshot.clone());
        }
        if Instant::now() >= attempt.snapshot.expires_at {
            expire_attempt(attempt);
            return Ok(attempt.snapshot.clone());
        }
        let saved = self
            .credentials
            .replace(attempt.snapshot.pan, attempt.revision, fields)?;
        if let Some(account) = saved {
            attempt.snapshot.state = AuthState::Authorized;
            attempt.snapshot.credential_revision = Some(account.credential_revision);
            attempt.snapshot.challenge = None;
            attempt.provider = None;
            attempt.qr_fields = None;
            attempt.pkce = None;
        } else {
            expire_attempt(attempt);
        }
        Ok(attempt.snapshot.clone())
    }

    pub fn cancel_pan_authorization(&self, id: Uuid) {
        if let Some(attempt) = self.state.lock().attempts.get_mut(&id) {
            cancel_attempt(attempt);
        }
    }

    pub fn clear_credentials(&self, pan: PanId) -> Result<(), IrisError> {
        let mut state = self.state.lock();
        self.credentials.clear(pan)?;
        state
            .requests
            .retain(|_, request| request.entry.pan() != pan);
        for attempt in state
            .attempts
            .values_mut()
            .filter(|attempt| attempt.snapshot.pan == pan)
        {
            cancel_attempt(attempt);
        }
        Ok(())
    }

    pub fn take_continuation_once(
        &self,
        id: Uuid,
        current_selection_epoch: u64,
    ) -> Result<Continuation, IrisError> {
        let mut state = self.state.lock();
        let attempt = state.attempts.get_mut(&id).ok_or_else(expired)?;
        let AuthEntry::Playback(playback) = &attempt.entry else {
            return Ok(Continuation::None);
        };
        let revision = self
            .credentials
            .load(attempt.snapshot.pan)?
            .credential_revision;
        if attempt.snapshot.state != AuthState::Authorized
            || attempt.continuation_consumed
            || Instant::now() >= attempt.snapshot.expires_at
            || Some(revision) != attempt.snapshot.credential_revision
            || playback.continuation.selection_epoch != current_selection_epoch
        {
            if playback.continuation.selection_epoch != current_selection_epoch {
                attempt.continuation_consumed = true;
            }
            return Ok(Continuation::Stale);
        }
        attempt.continuation_consumed = true;
        Ok(Continuation::Once(playback.continuation.clone()))
    }

    fn snapshot(&self, id: Uuid) -> Result<AuthSnapshot, IrisError> {
        self.state
            .lock()
            .attempts
            .get(&id)
            .map(|attempt| attempt.snapshot.clone())
            .ok_or_else(expired)
    }
}

struct Flight<'a> {
    manager: &'a PanAuthManager,
    id: Uuid,
    fallback: AuthState,
}

impl Drop for Flight<'_> {
    fn drop(&mut self) {
        if let Some(attempt) = self.manager.state.lock().attempts.get_mut(&self.id)
            && attempt.snapshot.state == AuthState::Verifying
        {
            if self.fallback == AuthState::Cancelled
                || (attempt.method == AuthMethod::BrowserOauth && attempt.pkce.is_none())
            {
                cancel_attempt(attempt);
            } else {
                attempt.snapshot.state = self.fallback;
            }
        }
    }
}

fn expired() -> IrisError {
    IrisError::new(ErrorCode::Cancelled, "网盘授权请求已失效")
}
fn expire_attempt(attempt: &mut Attempt) {
    cancel_attempt(attempt);
    attempt.snapshot.state = AuthState::Expired;
}
fn cancel_attempt(attempt: &mut Attempt) {
    attempt.cancel.cancel();
    attempt.snapshot.state = AuthState::Cancelled;
    attempt.snapshot.challenge = None;
    attempt.snapshot.retry_after = None;
    attempt.retry_at = None;
    attempt.provider = None;
    attempt.qr_fields = None;
    attempt.pkce = None;
}
