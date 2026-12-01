//! Account identity, secure credential boundary, and session state machine.
//!
//! Enforces strict platform/account isolation, keeps all credentials exclusively inside
//! `SecretVault`, and ensures transient network/rate-limit errors transition to
//! `SessionStatus::PendingConfirm` rather than falsely marking sessions `Expired`.

use std::collections::{BTreeMap, HashMap};
use std::fmt;
use std::sync::{Arc, RwLock};

use async_trait::async_trait;
use iris_model::IrisError;
use serde::{Deserialize, Serialize};
use tokio_util::sync::CancellationToken;

use crate::redact::redact_sensitive_text;

/// Unique account identity scoped by platform and account ID.
///
/// The same `(platform, account_id)` may be reused across multiple sources within the
/// platform's authorization scope, while different platforms or accounts remain isolated.
#[derive(Debug, Clone, PartialEq, Eq, PartialOrd, Ord, Hash, Serialize, Deserialize)]
pub struct AccountKey {
    pub platform: String,
    pub account_id: String,
}

impl AccountKey {
    pub fn new(platform: impl Into<String>, account_id: impl Into<String>) -> Self {
        Self {
            platform: platform.into(),
            account_id: account_id.into(),
        }
    }

    /// Collision-free storage key inside `SecretVault`.
    pub fn vault_key(&self) -> String {
        format!(
            "iris_account:{}:{}:{}",
            self.platform.len(),
            self.platform,
            self.account_id
        )
    }
}

/// Observable lifecycle state of an account session.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum SessionStatus {
    Unauthenticated,
    Valid,
    Checking,
    PendingConfirm,
    Expired,
}

/// Result returned by a platform-specific `SessionVerifier`.
#[derive(Clone, PartialEq, Eq)]
pub enum SessionCheckOutcome {
    Valid {
        expires_at_ms: Option<i64>,
    },
    Refreshed {
        new_secret: String,
        expires_at_ms: Option<i64>,
    },
    TransientNetworkError(String),
    Unauthorized(String),
}

impl fmt::Debug for SessionCheckOutcome {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::Valid { expires_at_ms } => f
                .debug_struct("Valid")
                .field("expires_at_ms", expires_at_ms)
                .finish(),
            Self::Refreshed { expires_at_ms, .. } => f
                .debug_struct("Refreshed")
                .field("new_secret", &"***REDACTED***")
                .field("expires_at_ms", expires_at_ms)
                .finish(),
            Self::TransientNetworkError(msg) => f
                .debug_tuple("TransientNetworkError")
                .field(&redact_sensitive_text(msg))
                .finish(),
            Self::Unauthorized(msg) => f
                .debug_tuple("Unauthorized")
                .field(&redact_sensitive_text(msg))
                .finish(),
        }
    }
}

/// Safe, serializable account summary for UI, diagnostics, and settings pages.
///
/// Never contains any credential, cookie, or token field.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct AccountSummary {
    pub key: AccountKey,
    pub display_name: String,
    pub status: SessionStatus,
    pub last_checked_ms: Option<i64>,
    pub last_error: Option<String>,
}

/// Secure credential store boundary (isomorphic to `iris_core::SecureStore`).
pub trait SecretVault: Send + Sync {
    fn get(&self, key: &str) -> Result<Option<String>, IrisError>;
    fn set(&self, key: &str, value: &str) -> Result<(), IrisError>;
    fn delete(&self, key: &str) -> Result<(), IrisError>;
}

/// In-memory `SecretVault` implementation suitable for tests and ephemeral sessions.
#[derive(Default)]
pub struct InMemorySecretVault {
    entries: RwLock<HashMap<String, String>>,
}

impl InMemorySecretVault {
    pub fn new() -> Self {
        Self::default()
    }
}

impl SecretVault for InMemorySecretVault {
    fn get(&self, key: &str) -> Result<Option<String>, IrisError> {
        let guard = self
            .entries
            .read()
            .map_err(|_| IrisError::Storage("secret vault lock poisoned".to_string()))?;
        Ok(guard.get(key).cloned())
    }

    fn set(&self, key: &str, value: &str) -> Result<(), IrisError> {
        let mut guard = self
            .entries
            .write()
            .map_err(|_| IrisError::Storage("secret vault lock poisoned".to_string()))?;
        guard.insert(key.to_string(), value.to_string());
        Ok(())
    }

    fn delete(&self, key: &str) -> Result<(), IrisError> {
        let mut guard = self
            .entries
            .write()
            .map_err(|_| IrisError::Storage("secret vault lock poisoned".to_string()))?;
        guard.remove(key);
        Ok(())
    }
}

/// Platform-specific session verification and token refresh hook.
#[async_trait]
pub trait SessionVerifier: Send + Sync {
    async fn refresh_or_check(
        &self,
        key: &AccountKey,
        current_secret: &str,
        cancel: CancellationToken,
    ) -> SessionCheckOutcome;
}

#[derive(Debug, Clone)]
struct AccountRecord {
    display_name: String,
    status: SessionStatus,
    last_checked_ms: Option<i64>,
    expires_at_ms: Option<i64>,
    last_error: Option<String>,
}

impl AccountRecord {
    fn to_summary(&self, key: &AccountKey) -> AccountSummary {
        AccountSummary {
            key: key.clone(),
            display_name: self.display_name.clone(),
            status: self.status,
            last_checked_ms: self.last_checked_ms,
            last_error: self.last_error.clone(),
        }
    }
}

/// Central account & session state machine.
///
/// Credentials are stored exclusively in `SecretVault`; account metadata holds only
/// non-sensitive status and redacted diagnostic fields.
pub struct AccountManager {
    vault: Arc<dyn SecretVault>,
    accounts: RwLock<BTreeMap<AccountKey, AccountRecord>>,
}

impl AccountManager {
    pub fn new(vault: Arc<dyn SecretVault>) -> Self {
        Self {
            vault,
            accounts: RwLock::new(BTreeMap::new()),
        }
    }

    /// Registers an account entry in `Unauthenticated` state if not yet tracked.
    pub fn register_account(
        &self,
        key: AccountKey,
        display_name: impl Into<String>,
    ) -> Result<AccountSummary, IrisError> {
        let name = display_name.into();
        let mut guard = self.write_accounts()?;
        let record = guard.entry(key.clone()).or_insert_with(|| AccountRecord {
            display_name: name.clone(),
            status: SessionStatus::Unauthenticated,
            last_checked_ms: None,
            expires_at_ms: None,
            last_error: None,
        });
        if !name.is_empty() {
            record.display_name = name;
        }
        Ok(record.to_summary(&key))
    }

    /// Persists a login credential into `SecretVault` and marks the session `Valid`.
    pub fn store_login(
        &self,
        key: AccountKey,
        display_name: impl Into<String>,
        secret: &str,
        expires_at_ms: Option<i64>,
        now_ms: i64,
    ) -> Result<AccountSummary, IrisError> {
        if key.platform.trim().is_empty() || key.account_id.trim().is_empty() {
            return Err(IrisError::InvalidInput(
                "account platform and account_id must be non-empty".to_string(),
            ));
        }
        if secret.trim().is_empty() {
            return Err(IrisError::InvalidInput(
                "login secret cannot be empty".to_string(),
            ));
        }

        self.vault.set(&key.vault_key(), secret)?;
        let mut guard = self.write_accounts()?;
        let record = AccountRecord {
            display_name: display_name.into(),
            status: SessionStatus::Valid,
            last_checked_ms: Some(now_ms),
            expires_at_ms,
            last_error: None,
        };
        let summary = record.to_summary(&key);
        guard.insert(key, record);
        Ok(summary)
    }

    /// Returns the non-sensitive summary for a specific account.
    pub fn get_summary(&self, key: &AccountKey) -> Result<Option<AccountSummary>, IrisError> {
        let guard = self.read_accounts()?;
        Ok(guard.get(key).map(|rec| rec.to_summary(key)))
    }

    /// Lists all tracked account summaries sorted by `(platform, account_id)`.
    pub fn list_summaries(&self) -> Result<Vec<AccountSummary>, IrisError> {
        let guard = self.read_accounts()?;
        Ok(guard
            .iter()
            .map(|(k, rec)| rec.to_summary(k))
            .collect())
    }

    /// Lists all tracked account summaries belonging to a single platform.
    pub fn list_by_platform(&self, platform: &str) -> Result<Vec<AccountSummary>, IrisError> {
        let guard = self.read_accounts()?;
        Ok(guard
            .iter()
            .filter(|(k, _)| k.platform == platform)
            .map(|(k, rec)| rec.to_summary(k))
            .collect())
    }

    /// Reads the stored secret for a specific account if it is authenticated.
    ///
    /// Enforces isolation: callers must specify the exact `AccountKey` for the target platform.
    pub fn get_secret_for_platform(
        &self,
        key: &AccountKey,
        expected_platform: &str,
    ) -> Result<Option<String>, IrisError> {
        if key.platform != expected_platform {
            return Err(IrisError::InvalidInput(format!(
                "cross-platform credential reuse denied: account '{}' cannot be used on '{}'",
                key.platform, expected_platform
            )));
        }
        let guard = self.read_accounts()?;
        let Some(record) = guard.get(key) else {
            return Ok(None);
        };
        if record.status == SessionStatus::Unauthenticated {
            return Ok(None);
        }
        self.vault.get(&key.vault_key())
    }

    /// Returns whether an account should run an on-demand check before use.
    ///
    /// Avoids aggressive keepalive polling: only recommends checking when the session is
    /// `PendingConfirm`, approaching expiry, or past `min_interval_ms` since last check.
    pub fn should_check_before_use(
        &self,
        key: &AccountKey,
        now_ms: i64,
        min_interval_ms: i64,
    ) -> Result<bool, IrisError> {
        let guard = self.read_accounts()?;
        let Some(rec) = guard.get(key) else {
            return Ok(false);
        };
        match rec.status {
            SessionStatus::PendingConfirm => Ok(true),
            SessionStatus::Valid => {
                if let Some(exp) = rec.expires_at_ms {
                    if now_ms >= exp {
                        return Ok(true);
                    }
                }
                Ok(rec
                    .last_checked_ms
                    .map(|last| now_ms.saturating_sub(last) >= min_interval_ms)
                    .unwrap_or(true))
            }
            SessionStatus::Unauthenticated | SessionStatus::Checking | SessionStatus::Expired => {
                Ok(false)
            }
        }
    }

    /// Runs on-demand session verification/refresh through `verifier`.
    ///
    /// Invariants:
    /// - `Refreshed` writes the new secret to `SecretVault` and transitions to `Valid`.
    /// - `TransientNetworkError` transitions to `PendingConfirm` (never `Expired`).
    /// - `Unauthorized` transitions to `Expired`.
    pub async fn check_or_refresh(
        &self,
        key: &AccountKey,
        verifier: &dyn SessionVerifier,
        now_ms: i64,
        cancel: CancellationToken,
    ) -> Result<AccountSummary, IrisError> {
        if cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }

        let Some(current_secret) = self.vault.get(&key.vault_key())? else {
            let mut guard = self.write_accounts()?;
            let rec = guard.entry(key.clone()).or_insert_with(|| AccountRecord {
                display_name: key.account_id.clone(),
                status: SessionStatus::Unauthenticated,
                last_checked_ms: Some(now_ms),
                expires_at_ms: None,
                last_error: None,
            });
            rec.status = SessionStatus::Unauthenticated;
            rec.last_checked_ms = Some(now_ms);
            return Ok(rec.to_summary(key));
        };

        let previous_status = {
            let mut guard = self.write_accounts()?;
            let rec = guard.entry(key.clone()).or_insert_with(|| AccountRecord {
                display_name: key.account_id.clone(),
                status: SessionStatus::Valid,
                last_checked_ms: None,
                expires_at_ms: None,
                last_error: None,
            });
            let prev = rec.status;
            rec.status = SessionStatus::Checking;
            prev
        };

        let outcome = verifier
            .refresh_or_check(key, &current_secret, cancel.clone())
            .await;

        if cancel.is_cancelled() {
            let mut guard = self.write_accounts()?;
            if let Some(rec) = guard.get_mut(key) {
                rec.status = previous_status;
            }
            return Err(IrisError::Cancelled);
        }

        self.apply_check_outcome(key, outcome, now_ms)
    }

    /// Logs out an account: removes its secret from `SecretVault` and sets `Unauthenticated`.
    pub fn logout(&self, key: &AccountKey) -> Result<Option<AccountSummary>, IrisError> {
        self.vault.delete(&key.vault_key())?;
        let mut guard = self.write_accounts()?;
        let Some(rec) = guard.get_mut(key) else {
            return Ok(None);
        };
        rec.status = SessionStatus::Unauthenticated;
        rec.expires_at_ms = None;
        rec.last_error = None;
        Ok(Some(rec.to_summary(key)))
    }

    fn apply_check_outcome(
        &self,
        key: &AccountKey,
        outcome: SessionCheckOutcome,
        now_ms: i64,
    ) -> Result<AccountSummary, IrisError> {
        if let SessionCheckOutcome::Refreshed { ref new_secret, .. } = outcome {
            self.vault.set(&key.vault_key(), new_secret)?;
        }

        let mut guard = self.write_accounts()?;
        let rec = guard.entry(key.clone()).or_insert_with(|| AccountRecord {
            display_name: key.account_id.clone(),
            status: SessionStatus::Unauthenticated,
            last_checked_ms: None,
            expires_at_ms: None,
            last_error: None,
        });

        rec.last_checked_ms = Some(now_ms);
        match outcome {
            SessionCheckOutcome::Valid { expires_at_ms }
            | SessionCheckOutcome::Refreshed { expires_at_ms, .. } => {
                rec.status = SessionStatus::Valid;
                rec.expires_at_ms = expires_at_ms;
                rec.last_error = None;
            }
            SessionCheckOutcome::TransientNetworkError(detail) => {
                rec.status = SessionStatus::PendingConfirm;
                rec.last_error = Some(redact_sensitive_text(&detail));
            }
            SessionCheckOutcome::Unauthorized(detail) => {
                rec.status = SessionStatus::Expired;
                rec.last_error = Some(redact_sensitive_text(&detail));
            }
        }

        Ok(rec.to_summary(key))
    }

    fn read_accounts(
        &self,
    ) -> Result<std::sync::RwLockReadGuard<'_, BTreeMap<AccountKey, AccountRecord>>, IrisError> {
        self.accounts
            .read()
            .map_err(|_| IrisError::Internal("account registry lock poisoned".to_string()))
    }

    fn write_accounts(
        &self,
    ) -> Result<std::sync::RwLockWriteGuard<'_, BTreeMap<AccountKey, AccountRecord>>, IrisError> {
        self.accounts
            .write()
            .map_err(|_| IrisError::Internal("account registry lock poisoned".to_string()))
    }
}

#[cfg(test)]
#[path = "session_tests.rs"]
mod tests;
