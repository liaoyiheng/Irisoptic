mod logging;
#[cfg(windows)]
mod windows_store;

use std::{
    ffi::{CStr, CString, c_char, c_void},
    panic::{AssertUnwindSafe, catch_unwind},
    path::Path,
    ptr,
    sync::Arc,
};

use iris_core::{EventSubscriptions, IrisCore};
use iris_model::{IrisError, MemorySecureStore, SecureStore};
use tokio::runtime::Runtime;

pub struct BridgeHandle {
    subscriptions: EventSubscriptions,
    core: IrisCore,
    runtime: Runtime,
}

type EventCallback = extern "C" fn(*const c_char, *mut c_void);

#[derive(Clone, Copy)]
struct CallbackContext(*mut c_void);

// The caller keeps user_data valid until unsubscribed or until search_finished.
unsafe impl Send for CallbackContext {}

impl CallbackContext {
    fn dispatch(self, callback: EventCallback, event: String) {
        if let Ok(event) = CString::new(event) {
            callback(event.as_ptr(), self.0);
        }
    }
}

fn guarded<T>(fallback: T, call: impl FnOnce() -> T) -> T {
    catch_unwind(AssertUnwindSafe(call)).unwrap_or(fallback)
}

unsafe fn utf8<'a>(value: *const c_char) -> Option<&'a str> {
    if value.is_null() {
        return None;
    }
    unsafe { CStr::from_ptr(value) }.to_str().ok()
}

fn owned_string(value: String) -> *mut c_char {
    CString::new(value).map_or(ptr::null_mut(), CString::into_raw)
}

fn create(open: impl FnOnce() -> Result<IrisCore, IrisError>) -> Option<*mut BridgeHandle> {
    let runtime = Runtime::new().ok()?;
    let core = {
        let _entered = runtime.enter();
        open().ok()?
    };
    Some(Box::into_raw(Box::new(BridgeHandle {
        subscriptions: EventSubscriptions::default(),
        core,
        runtime,
    })))
}

fn secure_store(db_path: &str) -> Arc<dyn SecureStore> {
    #[cfg(windows)]
    if !db_path.is_empty() {
        return Arc::new(windows_store::WindowsSecureStore);
    }
    let _ = db_path;
    Arc::new(MemorySecureStore::default())
}

/// # Safety
/// Inputs are valid NUL-terminated UTF-8 strings for the duration of the call.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn iris_bridge_create(
    db_path: *const c_char,
    cache_dir: *const c_char,
) -> *mut BridgeHandle {
    guarded(ptr::null_mut(), || {
        let Some((db_path, cache_dir)) = (unsafe { utf8(db_path).zip(utf8(cache_dir)) }) else {
            return ptr::null_mut();
        };
        logging::init(Path::new(cache_dir));
        let bridge = create(|| {
            let http = Arc::new(iris_net::ReqwestHttpFetcher::new()?);
            let secrets = secure_store(db_path);
            if db_path.is_empty() {
                IrisCore::open_in_memory(cache_dir.into(), secrets, http)
            } else {
                IrisCore::open(Path::new(db_path), cache_dir.into(), secrets, http)
            }
        });
        if bridge.is_some() {
            tracing::info!(target: "iris_desktop_bridge", "bridge initialized");
        }
        bridge.unwrap_or(ptr::null_mut())
    })
}

/// # Safety
/// Input is a valid NUL-terminated UTF-8 string for the duration of the call.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn iris_bridge_create_preview(cache_dir: *const c_char) -> *mut BridgeHandle {
    guarded(ptr::null_mut(), || {
        let Some(cache_dir) = (unsafe { utf8(cache_dir) }) else {
            return ptr::null_mut();
        };
        create(|| IrisCore::open_preview(cache_dir.into())).unwrap_or(ptr::null_mut())
    })
}

/// # Safety
/// Pass a live handle once, after concurrent calls and callbacks have finished, or NULL.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn iris_bridge_destroy(handle: *mut BridgeHandle) {
    if !handle.is_null() {
        guarded((), || drop(unsafe { Box::from_raw(handle) }));
    }
}

/// # Safety
/// Pass a string allocated by this library exactly once, or NULL.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn iris_bridge_free_string(value: *mut c_char) {
    if !value.is_null() {
        drop(unsafe { CString::from_raw(value) });
    }
}

/// # Safety
/// The handle and strings must remain valid until this call returns.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn iris_bridge_call_json(
    handle: *mut BridgeHandle,
    method: *const c_char,
    params: *const c_char,
) -> *mut c_char {
    guarded(ptr::null_mut(), || {
        let Some(handle) = (unsafe { handle.as_ref() }) else {
            return ptr::null_mut();
        };
        let Some((method, params)) = (unsafe { utf8(method).zip(utf8(params)) }) else {
            return owned_string(iris_core::envelope(Err(IrisError::invalid_input(
                "Expected UTF-8 method and parameters",
            ))));
        };
        owned_string(
            handle
                .runtime
                .block_on(handle.core.call_json(method, params)),
        )
    })
}

/// # Safety
/// The handle and parameters must remain valid during the call. The callback and
/// its data must remain valid until search_finished has returned or destruction.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn iris_bridge_search_stream(
    handle: *mut BridgeHandle,
    params: *const c_char,
    callback: Option<EventCallback>,
    user_data: *mut c_void,
) -> u64 {
    guarded(0, || {
        let (Some(handle), Some(params), Some(callback)) = (
            unsafe { handle.as_ref() },
            unsafe { utf8(params) },
            callback,
        ) else {
            return 0;
        };
        let events = handle.core.subscribe_events();
        let Ok(request_id) = handle
            .runtime
            .block_on(handle.core.start_source_search_stream(params))
        else {
            return 0;
        };
        let context = CallbackContext(user_data);
        if handle
            .subscriptions
            .subscribe_search(
                handle.runtime.handle().clone(),
                events,
                request_id,
                handle.core.search_outcome_checker(),
                move |event| context.dispatch(callback, event),
            )
            .is_err()
        {
            handle.core.cancel_request(request_id);
            return 0;
        }
        request_id
    })
}

/// # Safety
/// The handle must remain valid for the duration of the call.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn iris_bridge_cancel_request(handle: *mut BridgeHandle, request_id: u64) {
    guarded((), || {
        if let Some(handle) = unsafe { handle.as_ref() } {
            handle.core.cancel_request(request_id);
        }
    });
}

/// # Safety
/// The handle must remain valid during the call. The callback and its data must
/// remain valid until unsubscribed or destroyed.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn iris_bridge_subscribe_events(
    handle: *mut BridgeHandle,
    callback: Option<EventCallback>,
    user_data: *mut c_void,
) -> u64 {
    guarded(0, || {
        let (Some(handle), Some(callback)) = (unsafe { handle.as_ref() }, callback) else {
            return 0;
        };
        let context = CallbackContext(user_data);
        handle
            .subscriptions
            .subscribe(
                handle.runtime.handle().clone(),
                handle.core.subscribe_events(),
                None,
                move |event| context.dispatch(callback, event),
            )
            .unwrap_or(0)
    })
}

/// # Safety
/// The handle must remain valid for the duration of the call.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn iris_bridge_unsubscribe_events(handle: *mut BridgeHandle, sub_id: u64) {
    guarded((), || {
        if let Some(handle) = unsafe { handle.as_ref() } {
            handle.subscriptions.unsubscribe(sub_id);
        }
    });
}
