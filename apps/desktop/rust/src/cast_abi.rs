use std::ffi::c_char;

use serde_json::{Value, json};

use crate::{
    BridgeHandle, c_str_to_string, catch_ffi_string, handle_ref, into_c_string, json_error,
};

fn bridge_json(
    handle: *mut BridgeHandle,
    operation: impl FnOnce(&BridgeHandle) -> Result<Value, String>,
) -> *mut c_char {
    catch_ffi_string(|| match handle_ref(handle).and_then(operation) {
        Ok(data) => into_c_string(json!({ "ok": true, "data": data }).to_string()),
        Err(err) => json_error(err),
    })
}

fn required_string(ptr: *const c_char, name: &str) -> Result<String, String> {
    let value = c_str_to_string(ptr, name)?;
    if value.trim().is_empty() {
        return Err(format!("{name} must not be empty"));
    }
    Ok(value)
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_discover_dlna_renderers(
    handle: *mut BridgeHandle,
    timeout_ms: u64,
) -> *mut c_char {
    bridge_json(handle, |bridge| {
        let devices = bridge
            .runtime
            .block_on(bridge.core.discover_dlna_renderers(timeout_ms));
        Ok(json!(devices))
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_cast_to_dlna_renderer(
    handle: *mut BridgeHandle,
    location: *const c_char,
    uri: *const c_char,
    metadata_nullable: *const c_char,
) -> *mut c_char {
    bridge_json(handle, |bridge| {
        let location = required_string(location, "location")?;
        let uri = required_string(uri, "uri")?;
        let metadata = (!metadata_nullable.is_null())
            .then(|| c_str_to_string(metadata_nullable, "metadata"))
            .transpose()?;
        bridge
            .runtime
            .block_on(
                bridge
                    .core
                    .cast_to_dlna_renderer(&location, &uri, metadata.as_deref()),
            )
            .map_err(|err| err.to_string())?;
        Ok(json!(true))
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_report_playback_verified(
    handle: *mut BridgeHandle,
    candidate_id: *const c_char,
    startup_latency_ms_or_minus_one: i64,
    checked_at_ms: i64,
) -> *mut c_char {
    bridge_json(handle, |bridge| {
        let candidate_id = required_string(candidate_id, "candidate_id")?;
        let latency = match startup_latency_ms_or_minus_one {
            -1 => None,
            value => Some(u32::try_from(value).map_err(|_| "invalid startup latency".to_string())?),
        };
        bridge
            .core
            .report_playback_verified(&candidate_id, latency, checked_at_ms);
        Ok(json!(true))
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_playback_health(
    handle: *mut BridgeHandle,
    candidate_id: *const c_char,
) -> *mut c_char {
    bridge_json(handle, |bridge| {
        let candidate_id = required_string(candidate_id, "candidate_id")?;
        Ok(json!(bridge.core.playback_health(&candidate_id)))
    })
}

#[cfg(test)]
mod tests {
    use std::ffi::CStr;
    use std::ptr::{null, null_mut};

    use super::*;
    use crate::{iris_bridge_create, iris_bridge_destroy, iris_desktop_free_string};

    struct TestBridge(*mut BridgeHandle);

    impl TestBridge {
        fn new() -> Self {
            let handle = iris_bridge_create(null());
            assert!(!handle.is_null());
            Self(handle)
        }
    }

    impl Drop for TestBridge {
        fn drop(&mut self) {
            iris_bridge_destroy(self.0);
        }
    }

    fn response(ptr: *mut c_char) -> Value {
        assert!(!ptr.is_null());
        // SAFETY: These pointers come from the ABI and are freed after copying.
        let bytes = unsafe { CStr::from_ptr(ptr) }.to_bytes().to_vec();
        iris_desktop_free_string(ptr);
        serde_json::from_slice(&bytes).expect("valid bridge JSON")
    }

    #[test]
    fn rejects_invalid_inputs() {
        let bridge = TestBridge::new();
        let handle = bridge.0;
        let candidate = c"config/site/item/line".as_ptr();
        for ptr in [
            iris_desktop_discover_dlna_renderers(null_mut(), 3000),
            iris_desktop_cast_to_dlna_renderer(
                handle,
                null(),
                c"https://example.invalid/video".as_ptr(),
                null(),
            ),
            iris_desktop_cast_to_dlna_renderer(
                handle,
                c"https://example.invalid/device".as_ptr(),
                c"file:///video".as_ptr(),
                null(),
            ),
            iris_desktop_report_playback_verified(handle, candidate, -2, 1000),
            iris_desktop_playback_health(handle, c" ".as_ptr()),
        ] {
            assert_eq!(response(ptr)["ok"], false);
        }
    }

    #[test]
    fn reports_and_reads_playback_health() {
        let bridge = TestBridge::new();
        let handle = bridge.0;
        let candidate = c"config/site/item/line".as_ptr();
        assert_eq!(
            response(iris_desktop_playback_health(handle, candidate)),
            json!({ "ok": true, "data": null })
        );
        assert_eq!(
            response(iris_desktop_report_playback_verified(
                handle, candidate, 150, 1000
            ))["ok"],
            true
        );
        let record = response(iris_desktop_playback_health(handle, candidate));
        assert_eq!(record["ok"], true);
        assert_eq!(record["data"]["candidate_id"], "config/site/item/line");
        assert_eq!(record["data"]["playback_ok"], true);
        assert_eq!(record["data"]["latency_ms"], 150);
        assert_eq!(record["data"]["last_checked_ms"], 1000);

        let no_latency = c"no-latency".as_ptr();
        assert_eq!(
            response(iris_desktop_report_playback_verified(
                handle, no_latency, -1, 2000
            ))["ok"],
            true
        );
        let unknown_latency_record = response(iris_desktop_playback_health(handle, no_latency));
        assert_eq!(unknown_latency_record["data"]["playback_ok"], true);
        assert_eq!(unknown_latency_record["data"]["latency_ms"], Value::Null);
    }
}
