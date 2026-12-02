use std::collections::BTreeMap;
use std::ffi::c_char;

use serde::Serialize;
use serde_json::{Value, json};

use crate::{BridgeHandle, c_str_to_string, catch_ffi_string, handle_ref, into_c_string, json_error};

fn bridge_ok_data(
    handle: *mut BridgeHandle,
    op: impl FnOnce(&BridgeHandle) -> Result<Value, String>,
) -> *mut c_char {
    catch_ffi_string(|| match handle_ref(handle).and_then(op) {
        Ok(data) => into_c_string(json!({ "ok": true, "data": data }).to_string()),
        Err(err) => json_error(err),
    })
}

fn to_json_value<T: Serialize>(value: T) -> Result<Value, String> {
    serde_json::to_value(value).map_err(|e| format!("json serialize error: {e}"))
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_install_or_update_source_pack(
    handle: *mut BridgeHandle,
    manifest_url_utf8: *const c_char,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let manifest_url = c_str_to_string(manifest_url_utf8, "manifest_url_utf8")?;
        let status = bridge
            .runtime
            .block_on(bridge.core.install_or_update_source_pack(&manifest_url))
            .map_err(|e| e.to_string())?;
        to_json_value(status)
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_check_source_pack_update(handle: *mut BridgeHandle) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let status = bridge
            .runtime
            .block_on(bridge.core.check_source_pack_update())
            .map_err(|e| e.to_string())?;
        to_json_value(status)
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_restore_cached_source_pack(
    handle: *mut BridgeHandle,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let status = bridge
            .runtime
            .block_on(bridge.core.restore_cached_source_pack())
            .map_err(|e| e.to_string())?;
        to_json_value(status)
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_get_source_pack_status(handle: *mut BridgeHandle) -> *mut c_char {
    bridge_ok_data(handle, |bridge| to_json_value(bridge.core.source_pack_status()))
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_uninstall_source_pack(handle: *mut BridgeHandle) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        bridge
            .core
            .uninstall_source_pack()
            .map_err(|e| e.to_string())?;
        to_json_value(bridge.core.source_pack_status())
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_get_pan_capabilities(handle: *mut BridgeHandle) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let capabilities = bridge
            .runtime
            .block_on(bridge.core.get_pan_capabilities())
            .map_err(|e| e.to_string())?;
        to_json_value(capabilities)
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_list_pan_accounts(handle: *mut BridgeHandle) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let accounts = bridge
            .core
            .list_pan_account_summaries()
            .map_err(|e| e.to_string())?;
        to_json_value(accounts)
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_save_pan_creds(
    handle: *mut BridgeHandle,
    pan_id_utf8: *const c_char,
    creds_json_utf8: *const c_char,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let pan_id = c_str_to_string(pan_id_utf8, "pan_id_utf8")?;
        let creds_json = c_str_to_string(creds_json_utf8, "creds_json_utf8")?;
        let creds: BTreeMap<String, String> = serde_json::from_str(&creds_json)
            .map_err(|e| format!("invalid creds JSON: {e}"))?;
        let summary = bridge
            .core
            .save_pan_creds(&pan_id, &creds)
            .map_err(|e| e.to_string())?;
        to_json_value(summary)
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_delete_pan_creds(
    handle: *mut BridgeHandle,
    pan_id_utf8: *const c_char,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let pan_id = c_str_to_string(pan_id_utf8, "pan_id_utf8")?;
        bridge
            .core
            .delete_pan_creds(&pan_id)
            .map_err(|e| e.to_string())?;
        Ok(json!({ "pan_id": pan_id.trim(), "deleted": true }))
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_verify_pan_creds(
    handle: *mut BridgeHandle,
    pan_id_utf8: *const c_char,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let pan_id = c_str_to_string(pan_id_utf8, "pan_id_utf8")?;
        let result = bridge
            .runtime
            .block_on(bridge.core.verify_pan_creds(&pan_id))
            .map_err(|e| e.to_string())?;
        to_json_value(result)
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_cleanup_pan_temp(
    handle: *mut BridgeHandle,
    pan_id_utf8: *const c_char,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let pan_id = c_str_to_string(pan_id_utf8, "pan_id_utf8")?;
        let result = bridge
            .runtime
            .block_on(bridge.core.cleanup_pan_temp(&pan_id))
            .map_err(|e| e.to_string())?;
        to_json_value(result)
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_benchmark_source_pack_search(
    handle: *mut BridgeHandle,
    keyword_utf8: *const c_char,
    max_concurrency: u32,
    cancel_after_ms: i64,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let keyword = c_str_to_string(keyword_utf8, "keyword_utf8")?;
        let cancel_after = if cancel_after_ms <= 0 {
            None
        } else {
            Some(cancel_after_ms as u64)
        };
        let report = bridge
            .runtime
            .block_on(bridge.core.benchmark_source_pack_search(
                &keyword,
                max_concurrency as usize,
                cancel_after,
            ))
            .map_err(|e| e.to_string())?;
        to_json_value(report)
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_supported_pan_qr_ids(handle: *mut BridgeHandle) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        to_json_value(bridge.core.supported_pan_qr_ids())
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_start_pan_qr_login(
    handle: *mut BridgeHandle,
    pan_id_utf8: *const c_char,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let pan_id = c_str_to_string(pan_id_utf8, "pan_id_utf8")?;
        let session = bridge
            .runtime
            .block_on(bridge.core.start_pan_qr_login(&pan_id))
            .map_err(|e| e.to_string())?;
        to_json_value(session)
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_poll_pan_qr_login(
    handle: *mut BridgeHandle,
    session_id_utf8: *const c_char,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let session_id = c_str_to_string(session_id_utf8, "session_id_utf8")?;
        let result = bridge
            .runtime
            .block_on(bridge.core.poll_pan_qr_login(&session_id))
            .map_err(|e| e.to_string())?;
        to_json_value(result)
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_cancel_pan_qr_login(
    handle: *mut BridgeHandle,
    session_id_utf8: *const c_char,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let session_id = c_str_to_string(session_id_utf8, "session_id_utf8")?;
        let cancelled = bridge.core.cancel_pan_qr_login(&session_id);
        Ok(json!({
            "session_id": session_id.trim(),
            "cancelled": cancelled,
        }))
    })
}

#[cfg(test)]
mod tests {
    use std::ffi::{CStr, CString, c_char};

    use serde_json::Value;

    use super::*;
    use crate::{iris_bridge_create, iris_bridge_destroy, iris_desktop_free_string};

    fn take_json(ptr: *mut c_char) -> Value {
        assert!(!ptr.is_null());
        // SAFETY: Pointer was returned by an ABI function in this crate.
        let text = unsafe { CStr::from_ptr(ptr) }
            .to_str()
            .expect("valid UTF-8")
            .to_string();
        iris_desktop_free_string(ptr);
        serde_json::from_str(&text).expect("valid JSON")
    }

    #[test]
    fn source_pack_status_restore_and_uninstall_work() {
        let handle = iris_bridge_create(std::ptr::null());
        assert!(!handle.is_null());

        let status = take_json(iris_desktop_get_source_pack_status(handle));
        assert_eq!(status["ok"], true);
        assert_eq!(status["data"]["installed"], false);

        let restored = take_json(iris_desktop_restore_cached_source_pack(handle));
        assert_eq!(restored["ok"], true);
        assert_eq!(restored["data"]["installed"], false);

        let checked = take_json(iris_desktop_check_source_pack_update(handle));
        assert_eq!(checked["ok"], true);
        assert_eq!(checked["data"]["installed"], false);

        let bad_url = CString::new("ftp://invalid.example/manifest.json").unwrap();
        let install_err = take_json(iris_desktop_install_or_update_source_pack(
            handle,
            bad_url.as_ptr(),
        ));
        assert_eq!(install_err["ok"], false);
        assert!(install_err["error"].as_str().is_some_and(|e| !e.is_empty()));

        let uninstalled = take_json(iris_desktop_uninstall_source_pack(handle));
        assert_eq!(uninstalled["ok"], true);
        assert_eq!(uninstalled["data"]["installed"], false);

        iris_bridge_destroy(handle);
    }

    #[test]
    fn pan_creds_save_masked_list_and_delete_roundtrip() {
        let handle = iris_bridge_create(std::ptr::null());
        assert!(!handle.is_null());

        let initial = take_json(iris_desktop_list_pan_accounts(handle));
        assert_eq!(initial["ok"], true);
        assert_eq!(initial["data"].as_array().unwrap().len(), 0);

        let pan_id = CString::new("quark").unwrap();
        let secret = "secret-cookie-value-998877";
        let creds_json = CString::new(format!(r#"{{"cookie":"{secret}"}}"#)).unwrap();
        let saved = take_json(iris_desktop_save_pan_creds(
            handle,
            pan_id.as_ptr(),
            creds_json.as_ptr(),
        ));
        assert_eq!(saved["ok"], true);
        assert_eq!(saved["data"]["pan_id"], "quark");
        assert_eq!(saved["data"]["configured"], true);
        assert_eq!(saved["data"]["field_keys"], json!(["cookie"]));
        let saved_hint = saved["data"]["masked_hint"].as_str().unwrap_or("");
        assert!(!saved_hint.is_empty());
        assert!(!saved.to_string().contains(secret));

        let listed = take_json(iris_desktop_list_pan_accounts(handle));
        assert_eq!(listed["ok"], true);
        let accounts = listed["data"].as_array().unwrap();
        assert_eq!(accounts.len(), 1);
        assert_eq!(accounts[0]["pan_id"], "quark");
        assert_eq!(accounts[0]["configured"], true);
        assert!(!listed.to_string().contains(secret));

        let deleted = take_json(iris_desktop_delete_pan_creds(handle, pan_id.as_ptr()));
        assert_eq!(deleted["ok"], true);
        assert_eq!(deleted["data"]["deleted"], true);

        let after_delete = take_json(iris_desktop_list_pan_accounts(handle));
        assert_eq!(after_delete["ok"], true);
        assert_eq!(after_delete["data"].as_array().unwrap().len(), 0);

        iris_bridge_destroy(handle);
    }

    #[test]
    fn runtime_ops_return_structured_error_without_source_pack() {
        let handle = iris_bridge_create(std::ptr::null());
        assert!(!handle.is_null());

        let pan_id = CString::new("quark").unwrap();
        let caps = take_json(iris_desktop_get_pan_capabilities(handle));
        assert_eq!(caps["ok"], true);
        assert_eq!(caps["data"].as_array().unwrap().len(), 9);

        let verify = take_json(iris_desktop_verify_pan_creds(handle, pan_id.as_ptr()));
        assert_eq!(verify["ok"], true);
        assert_eq!(verify["data"]["valid"], false);

        let cleanup = take_json(iris_desktop_cleanup_pan_temp(handle, pan_id.as_ptr()));
        assert_eq!(cleanup["ok"], true);
        assert_eq!(cleanup["data"]["deleted_count"], 0);

        let kw = CString::new("test").unwrap();
        let bench = take_json(iris_desktop_benchmark_source_pack_search(
            handle,
            kw.as_ptr(),
            10,
            0,
        ));
        assert_eq!(bench["ok"], false);

        iris_bridge_destroy(handle);
    }

    #[test]
    fn pan_qr_supported_ids_and_cancel_work() {
        let handle = iris_bridge_create(std::ptr::null());
        assert!(!handle.is_null());

        let ids = take_json(iris_desktop_supported_pan_qr_ids(handle));
        assert_eq!(ids["ok"], true);
        let id_list = ids["data"].as_array().expect("supported pan QR IDs array");
        assert!(!id_list.is_empty());
        assert!(id_list.iter().all(|v| v.as_str().is_some_and(|s| !s.is_empty())));

        let unknown_session = CString::new("nonexistent-qr-session").unwrap();
        let cancelled = take_json(iris_desktop_cancel_pan_qr_login(
            handle,
            unknown_session.as_ptr(),
        ));
        assert_eq!(cancelled["ok"], true);
        assert_eq!(cancelled["data"]["session_id"], "nonexistent-qr-session");
        assert_eq!(cancelled["data"]["cancelled"], false);

        let null_cancel = take_json(iris_desktop_cancel_pan_qr_login(handle, std::ptr::null()));
        assert_eq!(null_cancel["ok"], false);

        iris_bridge_destroy(handle);
    }
}
