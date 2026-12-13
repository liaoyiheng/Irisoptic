use std::time::{Duration, Instant};

use iris_model::{
    CancellationToken, IrisError, MediaKey, PanAuthRequirement, PanFieldSchema, PanId,
};
use url::Url;
use uuid::Uuid;

use crate::{
    capabilities::{AuthMethod, AuthPlatform},
    credentials::CredentialFields,
};

#[derive(Clone)]
pub enum AuthEntry {
    Settings(PanId),
    Playback(PlaybackRequirement),
}

#[derive(Clone)]
pub struct PlaybackRequirement {
    pub requirement: PanAuthRequirement,
    pub continuation: PlaybackContinuation,
}

#[derive(Clone, PartialEq, Eq)]
pub struct PlaybackContinuation {
    pub media_key: MediaKey,
    pub line_key: String,
    pub episode_key: Option<String>,
    pub episode_token: String,
    pub file_id: Option<String>,
    pub position_ms: u64,
    pub selection_epoch: u64,
}

impl AuthEntry {
    pub fn pan(&self) -> PanId {
        match self {
            Self::Settings(pan) => *pan,
            Self::Playback(value) => value.requirement.pan,
        }
    }
}

pub struct AuthRequest {
    pub request_id: Uuid,
    pub pan: PanId,
    pub methods: Vec<AuthMethod>,
    pub configured: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum AuthState {
    AwaitingUser,
    AwaitingConfirmation,
    Verifying,
    Authorized,
    Cancelled,
    Expired,
}

#[derive(Clone)]
pub enum AuthChallenge {
    Manual {
        fields: Vec<PanFieldSchema>,
    },
    Qr {
        scan_url: String,
    },
    Browser {
        launch_url: Url,
    },
    Device {
        verification_uri: Url,
        user_code: String,
    },
}

#[derive(Clone)]
pub struct AuthSnapshot {
    pub auth_attempt_id: Uuid,
    pub pan: PanId,
    pub state: AuthState,
    pub challenge: Option<AuthChallenge>,
    pub expires_at: Instant,
    pub retry_after: Option<Duration>,
    pub credential_revision: Option<u64>,
}

pub enum AuthInput {
    Manual(CredentialFields),
    Poll,
    BrowserCallback { pan: PanId, url: Url },
}

pub enum ProviderInput {
    Poll,
    BrowserCode { code: String, verifier: String },
}

pub enum ProviderProgress {
    Pending { retry_after: Option<Duration> },
    Scanned { retry_after: Option<Duration> },
    Expired,
    Cancelled,
    Confirmed(CredentialFields),
}

pub struct PkceStart {
    pub state: String,
    pub challenge: String,
    pub challenge_method: &'static str,
}

pub struct ProviderStart {
    pub challenge: AuthChallenge,
    pub session_ref: String,
    pub callback: Option<Url>,
    pub issuer: Option<String>,
    pub expires_in: Duration,
}

/// Host-side integration. Availability covers approvals, supported purposes and platform callback capability.
#[async_trait::async_trait]
pub trait PanAuthBackend: Send + Sync {
    fn available(&self, platform: AuthPlatform, entry: &AuthEntry, method: AuthMethod) -> bool;
    async fn begin(
        &self,
        pan: PanId,
        method: AuthMethod,
        pkce: Option<PkceStart>,
        cancel: CancellationToken,
    ) -> Result<ProviderStart, IrisError>;
    async fn advance(
        &self,
        pan: PanId,
        method: AuthMethod,
        session_ref: &str,
        input: ProviderInput,
        cancel: CancellationToken,
    ) -> Result<ProviderProgress, IrisError>;
    async fn verify(
        &self,
        pan: PanId,
        fields: CredentialFields,
        cancel: CancellationToken,
    ) -> Result<CredentialFields, IrisError>;
}

pub enum Continuation {
    None,
    Once(PlaybackContinuation),
    Stale,
}
