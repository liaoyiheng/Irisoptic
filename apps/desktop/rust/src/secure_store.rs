use std::collections::HashMap;
use std::sync::{Arc, Mutex};

use iris_core::SecureStore;
use iris_model::IrisError;

/// Service identifier used when storing credentials in Windows Credential Manager.
pub const SERVICE_NAME: &str = "Irisoptic";

/// In-memory secure store used for `--smoke-test` and unit tests so they never
/// pollute the host Windows Credential Manager.
#[derive(Default)]
pub struct MemorySecureStore {
    entries: Mutex<HashMap<String, String>>,
}

impl SecureStore for MemorySecureStore {
    fn get(&self, key: &str) -> Result<Option<String>, IrisError> {
        let guard = self
            .entries
            .lock()
            .map_err(|e| IrisError::Internal(format!("secure store mutex poisoned: {e}")))?;
        Ok(guard.get(key).cloned())
    }

    fn set(&self, key: &str, value: &str) -> Result<(), IrisError> {
        let mut guard = self
            .entries
            .lock()
            .map_err(|e| IrisError::Internal(format!("secure store mutex poisoned: {e}")))?;
        guard.insert(key.to_string(), value.to_string());
        Ok(())
    }

    fn delete(&self, key: &str) -> Result<(), IrisError> {
        let mut guard = self
            .entries
            .lock()
            .map_err(|e| IrisError::Internal(format!("secure store mutex poisoned: {e}")))?;
        guard.remove(key);
        Ok(())
    }
}

/// Windows Credential Manager backed `SecureStore` implementation.
///
/// All operations are serialized through a `Mutex` to avoid concurrent write/delete
/// races against the native Windows Credential Manager API.
pub struct WindowsKeyringStore {
    service: String,
    lock: Mutex<()>,
}

impl WindowsKeyringStore {
    pub fn new() -> Self {
        Self::with_service(SERVICE_NAME)
    }

    pub fn with_service(service: impl Into<String>) -> Self {
        Self {
            service: service.into(),
            lock: Mutex::new(()),
        }
    }

    #[cfg(test)]
    pub fn service_name(&self) -> &str {
        &self.service
    }

    fn validate_key<'a>(&self, key: &'a str) -> Result<&'a str, IrisError> {
        let trimmed = key.trim();
        if trimmed.is_empty() {
            return Err(IrisError::InvalidInput(
                "secure store key must not be empty".to_string(),
            ));
        }
        Ok(trimmed)
    }

    fn entry(&self, key: &str) -> Result<keyring::Entry, IrisError> {
        keyring::Entry::new(&self.service, key)
            .map_err(|e| IrisError::Storage(format!("windows keyring entry error: {e}")))
    }
}

impl Default for WindowsKeyringStore {
    fn default() -> Self {
        Self::new()
    }
}

impl SecureStore for WindowsKeyringStore {
    fn get(&self, key: &str) -> Result<Option<String>, IrisError> {
        let key = self.validate_key(key)?;
        let _guard = self
            .lock
            .lock()
            .map_err(|e| IrisError::Internal(format!("windows keyring mutex poisoned: {e}")))?;
        let entry = self.entry(key)?;
        match entry.get_password() {
            Ok(secret) => Ok(Some(secret)),
            Err(keyring::Error::NoEntry) => Ok(None),
            Err(err) => Err(IrisError::Storage(format!(
                "windows keyring get failed: {err}"
            ))),
        }
    }

    fn set(&self, key: &str, value: &str) -> Result<(), IrisError> {
        let key = self.validate_key(key)?;
        let _guard = self
            .lock
            .lock()
            .map_err(|e| IrisError::Internal(format!("windows keyring mutex poisoned: {e}")))?;
        let entry = self.entry(key)?;
        entry
            .set_password(value)
            .map_err(|err| IrisError::Storage(format!("windows keyring set failed: {err}")))
    }

    fn delete(&self, key: &str) -> Result<(), IrisError> {
        let key = self.validate_key(key)?;
        let _guard = self
            .lock
            .lock()
            .map_err(|e| IrisError::Internal(format!("windows keyring mutex poisoned: {e}")))?;
        let entry = self.entry(key)?;
        match entry.delete_credential() {
            Ok(()) | Err(keyring::Error::NoEntry) => Ok(()),
            Err(err) => Err(IrisError::Storage(format!(
                "windows keyring delete failed: {err}"
            ))),
        }
    }
}

/// Selects `WindowsKeyringStore` for real desktop sessions (non-empty `db_path`)
/// and `MemorySecureStore` for in-memory / `--smoke-test` sessions.
pub fn select_secure_store(db_path: &str) -> Arc<dyn SecureStore> {
    if db_path.trim().is_empty() {
        Arc::new(MemorySecureStore::default())
    } else {
        Arc::new(WindowsKeyringStore::new())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn memory_secure_store_roundtrip_and_delete() {
        let store = MemorySecureStore::default();
        assert_eq!(store.get("acct:demo").unwrap(), None);

        store.set("acct:demo", "token-v1").unwrap();
        assert_eq!(store.get("acct:demo").unwrap().as_deref(), Some("token-v1"));

        store.set("acct:demo", "token-v2").unwrap();
        assert_eq!(store.get("acct:demo").unwrap().as_deref(), Some("token-v2"));

        store.delete("acct:demo").unwrap();
        assert_eq!(store.get("acct:demo").unwrap(), None);
        // Deleting a non-existent key is idempotent.
        store.delete("acct:demo").unwrap();
    }

    #[test]
    fn windows_keyring_store_defaults_and_rejects_blank_keys() {
        let store = WindowsKeyringStore::new();
        assert_eq!(store.service_name(), SERVICE_NAME);

        // Blank keys fail validation before touching Windows Credential Manager.
        assert!(matches!(store.get("   "), Err(IrisError::InvalidInput(_))));
        assert!(matches!(
            store.set("", "secret"),
            Err(IrisError::InvalidInput(_))
        ));
        assert!(matches!(
            store.delete("\t"),
            Err(IrisError::InvalidInput(_))
        ));
    }

    #[test]
    fn select_secure_store_uses_memory_for_empty_db_path() {
        let store = select_secure_store("   ");
        store.set("smoke_key", "smoke_val").unwrap();
        assert_eq!(
            store.get("smoke_key").unwrap().as_deref(),
            Some("smoke_val")
        );
        store.delete("smoke_key").unwrap();
        assert_eq!(store.get("smoke_key").unwrap(), None);
    }
}
