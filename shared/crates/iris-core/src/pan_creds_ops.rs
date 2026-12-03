use std::collections::BTreeMap;

use iris_model::{
    IrisError, PanAccountSummary, PanCapability, PanCleanupResult, PanVerifyResult,
};
use iris_pan::driver::PanError;
use tokio_util::sync::CancellationToken;

use crate::{IrisCore, SecureStore};

const PAN_CREDS_KEY_PREFIX: &str = "pan_creds:";
const PAN_CONFIGURED_IDS_SETTING_KEY: &str = "pan_configured_ids";

impl IrisCore {
    /// Saves cloud-drive credentials to `SecureStore` and records only the `pan_id` in `app_settings`.
    pub fn save_pan_creds(
        &self,
        pan_id: &str,
        creds: &BTreeMap<String, String>,
    ) -> Result<PanAccountSummary, IrisError> {
        let trimmed_id = normalize_pan_id(pan_id)?;
        if creds.is_empty() || creds.keys().any(|k| k.trim().is_empty()) {
            return Err(IrisError::InvalidInput(
                "pan credentials must contain at least one non-empty field key".to_string(),
            ));
        }

        let json = serde_json::to_string(creds)
            .map_err(|e| IrisError::Internal(format!("serialize pan creds failed: {e}")))?;
        self.secure_store.set(&pan_creds_key(&trimmed_id), &json)?;

        let mut ids = self.read_configured_pan_ids()?;
        if !ids.iter().any(|existing| existing == &trimmed_id) {
            ids.push(trimmed_id.clone());
            ids.sort();
            self.write_configured_pan_ids(&ids)?;
        }
        self.invalidate_detail_cache();

        Ok(PanAccountSummary {
            pan_id: trimmed_id,
            configured: true,
            field_keys: creds.keys().cloned().collect(),
            masked_hint: build_masked_hint(creds),
        })
    }

    /// Deletes stored credentials for `pan_id` from `SecureStore` and removes it from configured IDs.
    pub fn delete_pan_creds(&self, pan_id: &str) -> Result<(), IrisError> {
        let trimmed_id = normalize_pan_id(pan_id)?;
        self.secure_store.delete(&pan_creds_key(&trimmed_id))?;

        let mut ids = self.read_configured_pan_ids()?;
        let original_len = ids.len();
        ids.retain(|existing| existing != &trimmed_id);
        if ids.len() != original_len {
            self.write_configured_pan_ids(&ids)?;
        }
        self.invalidate_detail_cache();
        Ok(())
    }

    /// Lists masked summaries for all configured cloud-drive accounts without exposing plaintext secrets.
    pub fn list_pan_account_summaries(&self) -> Result<Vec<PanAccountSummary>, IrisError> {
        let ids = self.read_configured_pan_ids()?;
        let mut summaries = Vec::with_capacity(ids.len());
        for pan_id in ids {
            match read_pan_creds_map(self.secure_store.as_ref(), &pan_id)? {
                Some(creds) if !creds.is_empty() => {
                    summaries.push(PanAccountSummary {
                        pan_id,
                        configured: true,
                        field_keys: creds.keys().cloned().collect(),
                        masked_hint: build_masked_hint(&creds),
                    });
                }
                _ => {
                    summaries.push(PanAccountSummary {
                        pan_id,
                        configured: false,
                        field_keys: Vec::new(),
                        masked_hint: String::new(),
                    });
                }
            }
        }
        Ok(summaries)
    }

    /// Returns capability schemas for all 9 native cloud-drive drivers.
    pub async fn get_pan_capabilities(&self) -> Result<Vec<PanCapability>, IrisError> {
        Ok(self.pan_engine.all_capabilities())
    }

    /// Verifies stored credentials for `pan_id` via the native `PanEngine` without leaking secrets.
    pub async fn verify_pan_creds(&self, pan_id: &str) -> Result<PanVerifyResult, IrisError> {
        let trimmed_id = normalize_pan_id(pan_id)?;
        let creds = read_pan_creds_map(self.secure_store.as_ref(), &trimmed_id)?
            .unwrap_or_default();
        match self
            .pan_engine
            .verify(
                self.fetcher.as_ref(),
                &trimmed_id,
                &creds,
                CancellationToken::new(),
            )
            .await
        {
            Ok(outcome) => {
                self.persist_updated_pan_creds(&trimmed_id, outcome.updated_creds);
                Ok(outcome.result)
            }
            Err(PanError::Cancelled) => Err(IrisError::Cancelled),
            Err(pan_err) => Ok(PanVerifyResult {
                valid: false,
                nickname: None,
                is_vip: None,
                vip_expire_at: None,
                used_bytes: None,
                total_bytes: None,
                error_code: Some(pan_err.error_code()),
                message: Some(pan_err.message().to_string()),
            }),
        }
    }

    /// Retains backward-compatible cleanup API; temporary save dirs are cleaned automatically before playback.
    pub async fn cleanup_pan_temp(&self, pan_id: &str) -> Result<PanCleanupResult, IrisError> {
        let _ = normalize_pan_id(pan_id)?;
        Ok(PanCleanupResult {
            deleted_count: 0,
            freed_bytes: None,
            error_code: None,
            message: Some("已由客户端播放转存前自动管理临时空间，无需手动清理".to_string()),
        })
    }

    /// Merges updated driver credential fields into stored secrets without dropping other fields.
    pub(crate) fn persist_updated_pan_creds(
        &self,
        pan_id: &str,
        updated: Option<BTreeMap<String, String>>,
    ) {
        let Some(updated) = updated else {
            return;
        };
        if updated.is_empty() {
            return;
        }
        let mut merged = match read_pan_creds_map(self.secure_store.as_ref(), pan_id) {
            Ok(Some(existing)) => existing,
            Ok(None) => BTreeMap::new(),
            Err(err) => {
                tracing::warn!(pan_id = %pan_id, error = %err, "failed to read existing pan creds before merge");
                return;
            }
        };
        for (key, value) in updated {
            if !key.trim().is_empty() {
                merged.insert(key, value);
            }
        }
        if let Err(err) = self.save_pan_creds(pan_id, &merged) {
            tracing::warn!(pan_id = %pan_id, error = %err, "failed to persist updated pan creds");
        }
    }

    fn read_configured_pan_ids(&self) -> Result<Vec<String>, IrisError> {
        let Some(raw) = self.store.get_setting(PAN_CONFIGURED_IDS_SETTING_KEY)? else {
            return Ok(Vec::new());
        };
        let trimmed = raw.trim();
        if trimmed.is_empty() {
            return Ok(Vec::new());
        }
        serde_json::from_str::<Vec<String>>(trimmed)
            .map_err(|e| IrisError::Parse(format!("invalid pan_configured_ids JSON: {e}")))
    }

    fn write_configured_pan_ids(&self, ids: &[String]) -> Result<(), IrisError> {
        let json = serde_json::to_string(ids)
            .map_err(|e| IrisError::Internal(format!("serialize pan_configured_ids failed: {e}")))?;
        self.store.set_setting(PAN_CONFIGURED_IDS_SETTING_KEY, &json)
    }
}

fn normalize_pan_id(pan_id: &str) -> Result<String, IrisError> {
    let trimmed = pan_id.trim();
    if trimmed.is_empty() {
        return Err(IrisError::InvalidInput("pan_id cannot be empty".to_string()));
    }
    Ok(trimmed.to_string())
}

fn pan_creds_key(pan_id: &str) -> String {
    format!("{PAN_CREDS_KEY_PREFIX}{pan_id}")
}

pub(crate) fn read_pan_creds_map(
    secure_store: &dyn SecureStore,
    pan_id: &str,
) -> Result<Option<BTreeMap<String, String>>, IrisError> {
    let Some(raw) = secure_store.get(&pan_creds_key(pan_id))? else {
        return Ok(None);
    };
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Ok(None);
    }
    let parsed = serde_json::from_str::<BTreeMap<String, String>>(trimmed)
        .map_err(|e| IrisError::Parse(format!("invalid stored pan creds JSON for {pan_id}: {e}")))?;
    Ok(Some(parsed))
}

fn build_masked_hint(creds: &BTreeMap<String, String>) -> String {
    const PREFERRED_KEYS: &[&str] = &[
        "cookie",
        "token",
        "refresh_token",
        "access_token",
        "session_key",
        "authorization",
        "passport",
        "username",
        "account",
    ];
    let preferred = PREFERRED_KEYS
        .iter()
        .find_map(|key| creds.get(*key).map(String::as_str).filter(|v| !v.trim().is_empty()));
    let fallback = creds
        .values()
        .map(String::as_str)
        .find(|v| !v.trim().is_empty());

    match preferred.or(fallback) {
        Some(secret) => mask_secret_value(secret),
        None => String::new(),
    }
}

fn mask_secret_value(secret: &str) -> String {
    let chars: Vec<char> = secret.trim().chars().collect();
    if chars.is_empty() {
        return String::new();
    }
    if chars.len() <= 4 {
        return "****".to_string();
    }
    if chars.len() <= 6 {
        return format!("{}****{}", chars[0], chars[chars.len() - 1]);
    }
    let head: String = chars[..2].iter().collect();
    let tail: String = chars[chars.len() - 2..].iter().collect();
    format!("{head}****{tail}")
}
