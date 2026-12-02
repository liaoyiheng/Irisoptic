use iris_account::PanQrLoginManager;
use iris_model::{IrisError, PanQrLoginState, PanQrPollResult, PanQrSessionInfo};
use tokio_util::sync::CancellationToken;

use crate::IrisCore;

impl IrisCore {
    /// Returns the list of cloud-drive IDs supported by native QR login.
    pub fn supported_pan_qr_ids(&self) -> Vec<String> {
        PanQrLoginManager::supported_pans()
    }

    /// Starts a cloud-drive QR login session for `pan_id` and returns QR metadata and matrix bits.
    pub async fn start_pan_qr_login(&self, pan_id: &str) -> Result<PanQrSessionInfo, IrisError> {
        let normalized = pan_id.trim().to_ascii_lowercase();
        if normalized.is_empty() {
            return Err(IrisError::InvalidInput(
                "pan_id cannot be empty".to_string(),
            ));
        }

        let info = self
            .pan_qr
            .start_login(self.fetcher.as_ref(), &normalized, CancellationToken::new())
            .await?;

        self.insert_pan_qr_session(info.session_id.clone(), info.pan_id.clone())?;
        Ok(info)
    }

    /// Polls an active QR login session and persists credentials directly into `SecureStore` on confirmation.
    pub async fn poll_pan_qr_login(&self, session_id: &str) -> Result<PanQrPollResult, IrisError> {
        let trimmed_id = session_id.trim();
        if trimmed_id.is_empty() {
            return Err(IrisError::InvalidInput(
                "session_id cannot be empty".to_string(),
            ));
        }

        let Some(pan_id) = self.lookup_pan_qr_session(trimmed_id)? else {
            return Err(IrisError::InvalidInput(format!(
                "unknown or closed QR session '{trimmed_id}'"
            )));
        };

        let outcome = match self
            .pan_qr
            .poll_login(self.fetcher.as_ref(), trimmed_id, CancellationToken::new())
            .await
        {
            Ok(outcome) => outcome,
            Err(err) => {
                if matches!(err, IrisError::InvalidInput(_)) {
                    self.remove_pan_qr_session(trimmed_id);
                }
                return Err(err);
            }
        };

        if matches!(
            outcome.state,
            PanQrLoginState::Confirmed | PanQrLoginState::Expired | PanQrLoginState::Cancelled
        ) {
            self.remove_pan_qr_session(trimmed_id);
        }

        if outcome.state == PanQrLoginState::Confirmed {
            let Some(creds) = outcome
                .creds
                .as_ref()
                .filter(|c| !c.is_empty() && c.values().any(|v| !v.trim().is_empty()))
            else {
                return Ok(PanQrPollResult {
                    session_id: trimmed_id.to_string(),
                    pan_id,
                    state: PanQrLoginState::Failed,
                    nickname: outcome.nickname,
                    message: Some("QR login confirmed without usable credentials".to_string()),
                    account_summary: None,
                });
            };

            let summary = self.save_pan_creds(&pan_id, creds)?;
            tracing::info!(
                pan_id = %pan_id,
                session_id = %trimmed_id,
                "pan QR login confirmed and credentials saved"
            );
            return Ok(PanQrPollResult {
                session_id: trimmed_id.to_string(),
                pan_id,
                state: PanQrLoginState::Confirmed,
                nickname: outcome.nickname,
                message: outcome.message,
                account_summary: Some(summary),
            });
        }

        Ok(PanQrPollResult {
            session_id: trimmed_id.to_string(),
            pan_id,
            state: outcome.state,
            nickname: outcome.nickname,
            message: outcome.message,
            account_summary: None,
        })
    }

    /// Cancels and removes an active QR login session, returning whether it existed.
    pub fn cancel_pan_qr_login(&self, session_id: &str) -> bool {
        let trimmed_id = session_id.trim();
        if trimmed_id.is_empty() {
            return false;
        }
        let removed_mgr = self.pan_qr.cancel_login(trimmed_id);
        let removed_map = self.remove_pan_qr_session(trimmed_id);
        removed_mgr || removed_map
    }

    fn insert_pan_qr_session(&self, session_id: String, pan_id: String) -> Result<(), IrisError> {
        let mut guard = self
            .pan_qr_sessions
            .lock()
            .map_err(|_| IrisError::Internal("pan QR session map lock poisoned".to_string()))?;
        guard.insert(session_id, pan_id);
        Ok(())
    }

    fn lookup_pan_qr_session(&self, session_id: &str) -> Result<Option<String>, IrisError> {
        let guard = self
            .pan_qr_sessions
            .lock()
            .map_err(|_| IrisError::Internal("pan QR session map lock poisoned".to_string()))?;
        Ok(guard.get(session_id).cloned())
    }

    fn remove_pan_qr_session(&self, session_id: &str) -> bool {
        let Ok(mut guard) = self.pan_qr_sessions.lock() else {
            return false;
        };
        guard.remove(session_id).is_some()
    }
}
