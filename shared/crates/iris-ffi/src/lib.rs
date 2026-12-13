use std::{path::Path, sync::Arc};

use iris_core::{EventSubscriptions, IrisCore};
use iris_model::{ErrorCode, IrisError, MediaKey, MemorySecureStore, SecureStore};
use tokio::runtime::Runtime;

mod android_log;

uniffi::setup_scaffolding!();

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum FfiError {
    #[error("{code}: {detail}")]
    Core {
        code: String,
        detail: String,
        retryable: bool,
    },
}

impl From<IrisError> for FfiError {
    fn from(error: IrisError) -> Self {
        Self::Core {
            code: error.code.as_wire_code().into(),
            detail: iris_core::sanitize_error_message(&error.message),
            retryable: error.retryable,
        }
    }
}

#[derive(uniffi::Record)]
pub struct FfiMediaKey {
    pub config_id: String,
    pub site_key: String,
    pub item_id: String,
}

impl From<FfiMediaKey> for MediaKey {
    fn from(key: FfiMediaKey) -> Self {
        Self {
            config_id: key.config_id,
            site_key: key.site_key,
            item_id: key.item_id,
        }
    }
}

#[derive(uniffi::Record)]
pub struct FfiCatalogKey {
    pub provider: String,
    pub kind: String,
    pub id: String,
}

#[uniffi::export(callback_interface)]
pub trait FfiSecureStore: Send + Sync {
    fn get(&self, scope: String, key: String) -> Result<Option<String>, FfiError>;
    fn set(&self, scope: String, key: String, value: String) -> Result<(), FfiError>;
    fn delete(&self, scope: String, key: String) -> Result<(), FfiError>;
    fn list_keys(&self, scope: String) -> Result<Vec<String>, FfiError>;
}

#[uniffi::export(callback_interface)]
pub trait FfiEventListener: Send + Sync {
    fn on_event(&self, event_json: String);
}

struct SecureStoreCallback(Box<dyn FfiSecureStore>);

impl SecureStore for SecureStoreCallback {
    fn get(&self, scope: &str, key: &str) -> Result<Option<String>, IrisError> {
        self.0.get(scope.into(), key.into()).map_err(secure_error)
    }

    fn set(&self, scope: &str, key: &str, value: &str) -> Result<(), IrisError> {
        self.0
            .set(scope.into(), key.into(), value.into())
            .map_err(secure_error)
    }

    fn delete(&self, scope: &str, key: &str) -> Result<(), IrisError> {
        self.0
            .delete(scope.into(), key.into())
            .map_err(secure_error)
    }

    fn list_keys(&self, scope: &str) -> Result<Vec<String>, IrisError> {
        self.0.list_keys(scope.into()).map_err(secure_error)
    }
}

fn secure_error(error: FfiError) -> IrisError {
    let FfiError::Core { retryable, .. } = error;
    IrisError::new(ErrorCode::Storage, "Secure store callback failed").retryable(retryable)
}

#[derive(uniffi::Object)]
pub struct FfiIrisCore {
    subscriptions: EventSubscriptions,
    core: Arc<IrisCore>,
    runtime: Arc<Runtime>,
}

#[uniffi::export]
impl FfiIrisCore {
    #[uniffi::constructor]
    pub fn open(
        db_path: String,
        cache_dir: String,
        secure_store: Box<dyn FfiSecureStore>,
    ) -> Result<Arc<Self>, FfiError> {
        android_log::init();
        Self::with_runtime(move || {
            let http = Arc::new(iris_net::ReqwestHttpFetcher::new()?);
            if db_path.is_empty() {
                IrisCore::open_in_memory(
                    cache_dir.into(),
                    Arc::new(MemorySecureStore::default()),
                    http,
                )
            } else {
                IrisCore::open(
                    Path::new(&db_path),
                    cache_dir.into(),
                    Arc::new(SecureStoreCallback(secure_store)),
                    http,
                )
            }
        })
    }

    #[uniffi::constructor]
    pub fn open_preview(cache_dir: String) -> Result<Arc<Self>, FfiError> {
        android_log::init();
        Self::with_runtime(|| IrisCore::open_preview(cache_dir.into()))
    }

    pub fn call_json(&self, method: String, params_json: String) -> Result<String, FfiError> {
        Ok(self
            .runtime
            .block_on(self.core.call_json(&method, &params_json)))
    }

    pub fn start_source_search(
        &self,
        params_json: String,
        listener: Box<dyn FfiEventListener>,
    ) -> Result<u64, FfiError> {
        let events = self.core.subscribe_events();
        let request_id = self
            .runtime
            .block_on(self.core.start_source_search_stream(&params_json))?;
        if let Err(error) = self.subscriptions.subscribe_search(
            self.runtime.handle().clone(),
            events,
            request_id,
            self.core.search_outcome_checker(),
            move |event| listener.on_event(event),
        ) {
            self.core.cancel_request(request_id);
            return Err(error.into());
        }
        Ok(request_id)
    }

    pub fn cancel_request(&self, request_id: u64) {
        self.core.cancel_request(request_id);
    }

    pub fn subscribe_events(&self, listener: Box<dyn FfiEventListener>) -> u64 {
        self.subscriptions
            .subscribe(
                self.runtime.handle().clone(),
                self.core.subscribe_events(),
                None,
                move |event| listener.on_event(event),
            )
            .unwrap_or(0)
    }

    pub fn unsubscribe_events(&self, sub_id: u64) {
        self.subscriptions.unsubscribe(sub_id);
    }

    pub fn remove_watch_history(&self, key: FfiMediaKey) -> Result<(), FfiError> {
        Ok(self.core.remove_watch_history(&key.into())?)
    }

    pub fn clear_watch_history(&self) -> Result<(), FfiError> {
        Ok(self.core.clear_watch_history()?)
    }

    pub fn playback_contract_replay(&self, fixture_json: String) -> Result<String, FfiError> {
        Ok(iris_core::playback_contract_replay(&fixture_json)?)
    }
}

impl FfiIrisCore {
    fn with_runtime(
        open: impl FnOnce() -> Result<IrisCore, IrisError>,
    ) -> Result<Arc<Self>, FfiError> {
        let runtime = Arc::new(
            Runtime::new()
                .map_err(|_| IrisError::new(ErrorCode::Internal, "Cannot start Tokio runtime"))?,
        );
        let core = {
            let _guard = runtime.enter();
            Arc::new(open()?)
        };
        Ok(Arc::new(Self {
            subscriptions: EventSubscriptions::default(),
            core,
            runtime,
        }))
    }
}
