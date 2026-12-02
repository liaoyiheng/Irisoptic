use std::ffi::c_char;
use std::path::Path;

use iris_core::AppUpdatePackage;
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

fn parse_mirror_urls_json(raw: &str) -> Result<Vec<String>, String> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Ok(Vec::new());
    }
    serde_json::from_str::<Vec<String>>(trimmed)
        .map_err(|e| format!("invalid mirror_urls_json_utf8: {e}"))
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_get_app_update_config(handle: *mut BridgeHandle) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let config = bridge
            .core
            .get_app_update_config()
            .map_err(|e| e.to_string())?;
        to_json_value(config)
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_save_app_update_config(
    handle: *mut BridgeHandle,
    manifest_url_utf8: *const c_char,
    mirror_urls_json_utf8: *const c_char,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let manifest_url = c_str_to_string(manifest_url_utf8, "manifest_url_utf8")?;
        let mirror_urls_raw = c_str_to_string(mirror_urls_json_utf8, "mirror_urls_json_utf8")?;
        let mirror_urls = parse_mirror_urls_json(&mirror_urls_raw)?;
        let saved = bridge
            .core
            .save_app_update_config(&manifest_url, &mirror_urls)
            .map_err(|e| e.to_string())?;
        to_json_value(saved)
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_set_ignored_update_version(
    handle: *mut BridgeHandle,
    version_utf8: *const c_char,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let version = c_str_to_string(version_utf8, "version_utf8")?;
        bridge
            .core
            .set_ignored_update_version(&version)
            .map_err(|e| e.to_string())?;
        Ok(json!({ "ignored_version": version.trim() }))
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_check_app_update(
    handle: *mut BridgeHandle,
    current_version_utf8: *const c_char,
    include_ignored: u8,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let current_version = c_str_to_string(current_version_utf8, "current_version_utf8")?;
        let result = bridge
            .runtime
            .block_on(bridge.core.check_app_update(
                &current_version,
                0,
                "windows",
                "x64",
                include_ignored != 0,
            ))
            .map_err(|e| e.to_string())?;
        to_json_value(result)
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_download_app_update(
    handle: *mut BridgeHandle,
    version_utf8: *const c_char,
    package_json_utf8: *const c_char,
    cache_dir_utf8: *const c_char,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let version = c_str_to_string(version_utf8, "version_utf8")?;
        let package_json = c_str_to_string(package_json_utf8, "package_json_utf8")?;
        let cache_dir = c_str_to_string(cache_dir_utf8, "cache_dir_utf8")?;
        let trimmed_cache = cache_dir.trim();
        if trimmed_cache.is_empty() {
            return Err("cache_dir_utf8 must not be empty".to_string());
        }
        let package: AppUpdatePackage = serde_json::from_str(&package_json)
            .map_err(|e| format!("invalid package_json_utf8: {e}"))?;
        let status = bridge
            .runtime
            .block_on(bridge.core.download_app_update(
                &version,
                &package,
                Path::new(trimmed_cache),
            ))
            .map_err(|e| e.to_string())?;
        to_json_value(status)
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_get_app_update_download_status(
    handle: *mut BridgeHandle,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        to_json_value(bridge.core.get_app_update_download_status())
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_cancel_app_update_download(
    handle: *mut BridgeHandle,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let cancelled = bridge.core.cancel_app_update_download();
        Ok(json!({ "cancelled": cancelled }))
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_reset_app_update_download_status(
    handle: *mut BridgeHandle,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        bridge.core.reset_app_update_download_status();
        to_json_value(bridge.core.get_app_update_download_status())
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
    fn app_update_config_and_download_status_roundtrip() {
        let handle = iris_bridge_create(std::ptr::null());
        assert!(!handle.is_null());

        let initial = take_json(iris_desktop_get_app_update_config(handle));
        assert_eq!(initial["ok"], true);
        assert_eq!(initial["data"]["manifest_url"], "");
        assert_eq!(initial["data"]["mirror_urls"], json!([]));
        assert_eq!(initial["data"]["ignored_version"], "");

        let manifest = CString::new("https://example.com/update-manifest.json").unwrap();
        let empty_mirrors = CString::new("").unwrap();
        let saved_empty = take_json(iris_desktop_save_app_update_config(
            handle,
            manifest.as_ptr(),
            empty_mirrors.as_ptr(),
        ));
        assert_eq!(saved_empty["ok"], true);
        assert_eq!(
            saved_empty["data"]["manifest_url"],
            "https://example.com/update-manifest.json"
        );
        assert_eq!(saved_empty["data"]["mirror_urls"], json!([]));

        let mirrors =
            CString::new(r#"["https://mirror.example.com/update-manifest.json"]"#).unwrap();
        let saved = take_json(iris_desktop_save_app_update_config(
            handle,
            manifest.as_ptr(),
            mirrors.as_ptr(),
        ));
        assert_eq!(saved["ok"], true);
        assert_eq!(
            saved["data"]["mirror_urls"],
            json!(["https://mirror.example.com/update-manifest.json"])
        );

        let ignored = CString::new("0.2.0").unwrap();
        let set_ignored = take_json(iris_desktop_set_ignored_update_version(
            handle,
            ignored.as_ptr(),
        ));
        assert_eq!(set_ignored["ok"], true);
        assert_eq!(set_ignored["data"]["ignored_version"], "0.2.0");

        let reloaded = take_json(iris_desktop_get_app_update_config(handle));
        assert_eq!(reloaded["ok"], true);
        assert_eq!(reloaded["data"]["ignored_version"], "0.2.0");

        let status = take_json(iris_desktop_get_app_update_download_status(handle));
        assert_eq!(status["ok"], true);
        assert_eq!(status["data"]["state"], "idle");

        let cancelled = take_json(iris_desktop_cancel_app_update_download(handle));
        assert_eq!(cancelled["ok"], true);
        assert_eq!(cancelled["data"]["cancelled"], false);

        let reset = take_json(iris_desktop_reset_app_update_download_status(handle));
        assert_eq!(reset["ok"], true);
        assert_eq!(reset["data"]["state"], "idle");

        iris_bridge_destroy(handle);
    }

    #[test]
    fn app_update_package_deserialize_supports_camel_and_snake_case() {
        let camel: AppUpdatePackage = serde_json::from_str(
            r#"{"platform":"windows","arch":"x64","packageType":"installer","url":"https://example.com/a.exe","sha256":"abcd"}"#,
        )
        .expect("camelCase package");
        assert_eq!(camel.package_type, "installer");

        let snake: AppUpdatePackage = serde_json::from_str(
            r#"{"platform":"windows","arch":"x64","package_type":"portable_zip","url":"https://example.com/a.zip","sha256":"abcd"}"#,
        )
        .expect("snake_case package");
        assert_eq!(snake.package_type, "portable_zip");
    }
}
