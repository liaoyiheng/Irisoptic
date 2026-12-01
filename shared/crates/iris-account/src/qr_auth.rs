//! On-demand QR authorization flow and playback continuation.
//!
//! When playback or directory browsing encounters an expired/unauthenticated session,
//! the original entry is suspended in `PendingContinuation` and resumed automatically
//! once QR authorization reaches `QrAuthState::Confirmed`.

use iris_model::{IrisError, MediaKey};
use serde::{Deserialize, Serialize};

use crate::redact::redact_sensitive_text;
use crate::session::SessionStatus;

/// Lifecycle state of an on-demand QR authorization flow.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum QrAuthState {
    WaitingScan { qr_url: String, expires_at_ms: i64 },
    ScannedPendingConfirm,
    Confirmed { account_id: String },
    QrExpired,
    Cancelled,
    Failed(String),
}

/// Suspended playback/browsing target waiting for authorization to complete.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PendingContinuation {
    pub media_key: MediaKey,
    pub line_key: String,
    pub episode_key: String,
    pub reason: String,
}

/// Stateful controller for a single on-demand QR login attempt with playback continuation.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct QrAuthSession {
    platform: String,
    state: QrAuthState,
    continuation: Option<PendingContinuation>,
}

impl QrAuthSession {
    /// Starts a new QR authorization session, optionally suspending a media entry to resume.
    pub fn start(
        platform: impl Into<String>,
        qr_url: impl Into<String>,
        expires_at_ms: i64,
        continuation: Option<PendingContinuation>,
    ) -> Self {
        Self {
            platform: platform.into(),
            state: QrAuthState::WaitingScan {
                qr_url: qr_url.into(),
                expires_at_ms,
            },
            continuation,
        }
    }

    /// Returns whether the given `SessionStatus` requires initiating on-demand login.
    ///
    /// `SessionStatus::PendingConfirm` (transient network/rate-limit) does NOT require re-login.
    pub fn requires_auth(status: SessionStatus) -> bool {
        matches!(
            status,
            SessionStatus::Unauthenticated | SessionStatus::Expired
        )
    }

    pub fn platform(&self) -> &str {
        &self.platform
    }

    pub fn state(&self) -> &QrAuthState {
        &self.state
    }

    pub fn pending_continuation(&self) -> Option<&PendingContinuation> {
        self.continuation.as_ref()
    }

    /// Transitions `WaitingScan` -> `ScannedPendingConfirm`.
    pub fn mark_scanned(&mut self) -> Result<(), IrisError> {
        match &self.state {
            QrAuthState::WaitingScan { .. } => {
                self.state = QrAuthState::ScannedPendingConfirm;
                Ok(())
            }
            other => Err(IrisError::InvalidInput(format!(
                "cannot mark scanned from state {other:?}"
            ))),
        }
    }

    /// Transitions `WaitingScan` or `ScannedPendingConfirm` -> `Confirmed`.
    pub fn confirm(&mut self, account_id: impl Into<String>) -> Result<(), IrisError> {
        let account_id = account_id.into();
        if account_id.trim().is_empty() {
            return Err(IrisError::InvalidInput(
                "confirmed account_id cannot be empty".to_string(),
            ));
        }

        match &self.state {
            QrAuthState::WaitingScan { .. } | QrAuthState::ScannedPendingConfirm => {
                self.state = QrAuthState::Confirmed { account_id };
                Ok(())
            }
            other => Err(IrisError::InvalidInput(format!(
                "cannot confirm QR auth from state {other:?}"
            ))),
        }
    }

    /// Checks whether an active QR code has passed its expiration timestamp.
    pub fn check_expiry(&mut self, now_ms: i64) -> bool {
        if let QrAuthState::WaitingScan { expires_at_ms, .. } = self.state {
            if now_ms >= expires_at_ms {
                self.state = QrAuthState::QrExpired;
                return true;
            }
        }
        false
    }

    /// Marks the QR code as expired explicitly.
    pub fn mark_expired(&mut self) {
        self.state = QrAuthState::QrExpired;
    }

    /// Refreshes the QR code after expiry/failure/cancellation while preserving `continuation`.
    pub fn refresh_qr(&mut self, qr_url: impl Into<String>, expires_at_ms: i64) {
        self.state = QrAuthState::WaitingScan {
            qr_url: qr_url.into(),
            expires_at_ms,
        };
    }

    /// Cancels the current QR authorization flow.
    pub fn cancel(&mut self) {
        self.state = QrAuthState::Cancelled;
    }

    /// Marks the QR authorization flow as failed with a redacted diagnostic message.
    pub fn fail(&mut self, reason: impl AsRef<str>) {
        self.state = QrAuthState::Failed(redact_sensitive_text(reason.as_ref()));
    }

    /// Takes the suspended `PendingContinuation` once authorization is `Confirmed`.
    ///
    /// Returns `None` if authorization is not yet confirmed or continuation was already taken.
    pub fn take_continuation(&mut self) -> Option<PendingContinuation> {
        if matches!(self.state, QrAuthState::Confirmed { .. }) {
            self.continuation.take()
        } else {
            None
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_continuation() -> PendingContinuation {
        PendingContinuation {
            media_key: MediaKey {
                config_id: "cfg-1".to_string(),
                site_key: "quark-share".to_string(),
                item_id: "file-99".to_string(),
            },
            line_key: "quark".to_string(),
            episode_key: "ep-03".to_string(),
            reason: "session expired during playback".to_string(),
        }
    }

    #[test]
    fn continuation_only_released_after_confirmed() {
        let mut session = QrAuthSession::start(
            "quark",
            "https://qr.example.invalid/1",
            10_000,
            Some(sample_continuation()),
        );

        assert!(session.take_continuation().is_none());
        session.mark_scanned().expect("mark scanned");
        assert_eq!(session.state(), &QrAuthState::ScannedPendingConfirm);
        assert!(session.take_continuation().is_none());

        session.confirm("user-42").expect("confirm login");
        assert_eq!(
            session.state(),
            &QrAuthState::Confirmed {
                account_id: "user-42".to_string()
            }
        );

        let resumed = session
            .take_continuation()
            .expect("continuation should be returned after confirmation");
        assert_eq!(resumed.episode_key, "ep-03");
        assert_eq!(resumed.media_key.item_id, "file-99");
        assert!(session.take_continuation().is_none());
    }

    #[test]
    fn expiry_and_refresh_preserve_pending_continuation() {
        let mut session = QrAuthSession::start(
            "aliyun",
            "https://qr.example.invalid/old",
            5_000,
            Some(sample_continuation()),
        );

        assert!(!session.check_expiry(4_999));
        assert!(session.check_expiry(5_000));
        assert_eq!(session.state(), &QrAuthState::QrExpired);
        assert!(session.take_continuation().is_none());

        session.refresh_qr("https://qr.example.invalid/new", 15_000);
        assert_eq!(
            session.state(),
            &QrAuthState::WaitingScan {
                qr_url: "https://qr.example.invalid/new".to_string(),
                expires_at_ms: 15_000,
            }
        );
        assert!(session.pending_continuation().is_some());

        session.confirm("ali-1").expect("confirm after refresh");
        assert!(session.take_continuation().is_some());
    }

    #[test]
    fn failure_redacts_secrets_and_pending_confirm_does_not_require_auth() {
        assert!(QrAuthSession::requires_auth(SessionStatus::Expired));
        assert!(QrAuthSession::requires_auth(SessionStatus::Unauthenticated));
        assert!(!QrAuthSession::requires_auth(SessionStatus::PendingConfirm));
        assert!(!QrAuthSession::requires_auth(SessionStatus::Valid));

        let mut session = QrAuthSession::start("uc", "https://qr.example.invalid/uc", 9_000, None);
        session.fail("qr poll failed: token=secret123");
        assert_eq!(
            session.state(),
            &QrAuthState::Failed("qr poll failed: token=***REDACTED***".to_string())
        );

        session.cancel();
        assert_eq!(session.state(), &QrAuthState::Cancelled);
    }
}
