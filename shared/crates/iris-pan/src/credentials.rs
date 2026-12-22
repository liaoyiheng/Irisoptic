use std::{collections::BTreeMap, sync::Arc};

use iris_model::{ErrorCode, IrisError, PanId, SecureStore};
use parking_lot::Mutex;
use serde::{Deserialize, Serialize};
use uuid::Uuid;

use crate::capabilities::credential_scope;

pub type CredentialFields = BTreeMap<String, String>;

#[derive(Clone, Default, Deserialize, Serialize)]
pub struct AccountCredentials {
    pub credential_revision: u64,
    pub account_ref: Option<String>,
    pub fields: CredentialFields,
}

/// Use a single shared instance for account settings, authorization and drivers.
#[derive(Clone)]
pub struct PanCredentials {
    secure: Arc<dyn SecureStore>,
    gate: Arc<Mutex<()>>,
}

impl PanCredentials {
    pub fn new(secure: Arc<dyn SecureStore>) -> Self {
        Self {
            secure,
            gate: Arc::default(),
        }
    }

    pub fn load(&self, pan: PanId) -> Result<AccountCredentials, IrisError> {
        let _guard = self.gate.lock();
        self.read(pan)
    }

    fn read(&self, pan: PanId) -> Result<AccountCredentials, IrisError> {
        let scope = credential_scope(pan);
        match self.secure.get(&scope, "account")? {
            Some(value) => serde_json::from_str(&value)
                .map_err(|_| IrisError::new(ErrorCode::Storage, "网盘账户记录损坏")),
            None => Ok(AccountCredentials::default()),
        }
    }

    /// Merge source-pack updates under the same lock as native revision checks.
    pub fn merge_non_empty(
        &self,
        pan: PanId,
        fields: &BTreeMap<String, String>,
    ) -> Result<bool, IrisError> {
        let _guard = self.gate.lock();
        let mut patch = fields
            .iter()
            .filter(|(_, v)| !v.trim().is_empty())
            .peekable();
        if patch.peek().is_none() {
            return Ok(false);
        }
        let mut current = self.read(pan)?;
        current
            .fields
            .extend(patch.map(|(k, v)| (k.clone(), v.clone())));
        current
            .account_ref
            .get_or_insert_with(|| Uuid::new_v4().to_string());
        self.write(pan, current)?;
        Ok(true)
    }

    pub fn replace(
        &self,
        pan: PanId,
        expected: u64,
        fields: CredentialFields,
    ) -> Result<Option<AccountCredentials>, IrisError> {
        self.update(pan, Some(expected), false, fields)
    }

    pub fn refresh(
        &self,
        pan: PanId,
        expected: u64,
        fields: CredentialFields,
    ) -> Result<Option<AccountCredentials>, IrisError> {
        self.update(pan, Some(expected), true, fields)
    }

    pub fn clear(&self, pan: PanId) -> Result<(), IrisError> {
        self.update(pan, None, false, CredentialFields::new())?;
        Ok(())
    }

    fn update(
        &self,
        pan: PanId,
        expected: Option<u64>,
        refresh: bool,
        fields: CredentialFields,
    ) -> Result<Option<AccountCredentials>, IrisError> {
        let _guard = self.gate.lock();
        let old = self.read(pan)?;
        if expected.is_some_and(|revision| revision != old.credential_revision)
            || (refresh && old.account_ref.is_none())
        {
            return Ok(None);
        }
        if refresh && old.fields == fields {
            return Ok(Some(old));
        }
        let account_ref = if fields.is_empty() {
            None
        } else if refresh {
            old.account_ref
        } else {
            Some(Uuid::new_v4().to_string())
        };
        self.write(
            pan,
            AccountCredentials {
                credential_revision: old.credential_revision,
                account_ref,
                fields,
            },
        )
        .map(Some)
    }

    fn write(
        &self,
        pan: PanId,
        mut value: AccountCredentials,
    ) -> Result<AccountCredentials, IrisError> {
        value.credential_revision = value
            .credential_revision
            .checked_add(1)
            .ok_or_else(|| IrisError::new(ErrorCode::Storage, "网盘凭据修订号耗尽"))?;
        let encoded = serde_json::to_string(&value)
            .map_err(|_| IrisError::new(ErrorCode::Storage, "网盘凭据无法保存"))?;
        self.secure
            .set(&credential_scope(pan), "account", &encoded)?;
        Ok(value)
    }
}
