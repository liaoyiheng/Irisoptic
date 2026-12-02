mod cast_abi;
mod desktop_abi;
mod desktop_extra_abi;
mod secure_store;
mod smtc;
mod source_pack_abi;
mod store_abi;
mod update_abi;
mod vod_abi;

pub use cast_abi::{
    iris_desktop_cast_to_dlna_renderer, iris_desktop_discover_dlna_renderers,
    iris_desktop_playback_health, iris_desktop_report_playback_verified,
};
pub use desktop_abi::{
    iris_desktop_clear_search_history, iris_desktop_fetch_danmaku, iris_desktop_free_string,
    iris_desktop_get_home_recommend_mode, iris_desktop_get_tmdb_config,
    iris_desktop_list_search_history, iris_desktop_probe_play_lines,
    iris_desktop_search_active_sites_stream, iris_desktop_set_home_recommend_mode,
    iris_desktop_set_tmdb_config, iris_desktop_strip_m3u8_ads, iris_desktop_test_tmdb_connection,
    iris_desktop_tmdb_collection_detail, iris_desktop_tmdb_detail, iris_desktop_tmdb_home_feed,
    iris_desktop_tmdb_season_detail,
};
pub use desktop_extra_abi::{
    iris_desktop_benchmark_sites, iris_desktop_delete_credential,
    iris_desktop_delete_watch_history, iris_desktop_get_active_config_meta,
    iris_desktop_get_credential, iris_desktop_get_setting, iris_desktop_get_skip_intro_outro,
    iris_desktop_list_configs, iris_desktop_parse_live_playlist, iris_desktop_parse_xmltv_guide,
    iris_desktop_restore_backup_json, iris_desktop_save_credential,
    iris_desktop_set_active_config, iris_desktop_set_setting, iris_desktop_set_skip_intro_outro,
};

pub use smtc::{
    iris_bridge_smtc_init, iris_bridge_smtc_poll_action, iris_bridge_smtc_set_playback,
    iris_bridge_smtc_update_metadata,
};
pub use source_pack_abi::{
    iris_desktop_benchmark_source_pack_search, iris_desktop_cancel_pan_qr_login,
    iris_desktop_check_source_pack_update, iris_desktop_cleanup_pan_temp,
    iris_desktop_delete_pan_creds, iris_desktop_get_pan_capabilities,
    iris_desktop_get_source_pack_status, iris_desktop_install_or_update_source_pack,
    iris_desktop_list_pan_accounts, iris_desktop_poll_pan_qr_login,
    iris_desktop_restore_cached_source_pack, iris_desktop_save_pan_creds,
    iris_desktop_start_pan_qr_login, iris_desktop_supported_pan_qr_ids,
    iris_desktop_uninstall_source_pack, iris_desktop_verify_pan_creds,
};
pub use store_abi::{
    iris_bridge_export_backup_json, iris_bridge_list_favorites_json,
    iris_bridge_list_watch_history_json, iris_bridge_remove_favorite_json,
    iris_bridge_save_watch_history_json, iris_bridge_start_lan_server_json,
    iris_bridge_upsert_favorite_json, iris_desktop_clear_watch_history,
};
pub use update_abi::{
    iris_desktop_cancel_app_update_download, iris_desktop_check_app_update,
    iris_desktop_download_app_update, iris_desktop_get_app_update_config,
    iris_desktop_get_app_update_download_status, iris_desktop_reset_app_update_download_status,
    iris_desktop_save_app_update_config, iris_desktop_set_ignored_update_version,
};
pub use vod_abi::{
    iris_bridge_import_config_url_json, iris_bridge_resolve_episode_json,
    iris_bridge_search_active_sites_json, iris_bridge_site_detail_json,
    iris_bridge_site_home_json, iris_bridge_site_list_json,
};

use std::ffi::{CStr, CString, c_char};
use std::net::SocketAddr;
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::sync::{Arc, Mutex};
use std::time::{SystemTime, UNIX_EPOCH};

use iris_core::{IrisCore, LanServerHandle, PlatformInfo};
use iris_model::MediaKey;
use serde_json::json;

struct DesktopPlatformInfo {
    jar_spider_supported: bool,
}

impl PlatformInfo for DesktopPlatformInfo {
    fn platform_name(&self) -> String {
        "windows-desktop".to_string()
    }

    fn supports_jar_spider(&self) -> bool {
        self.jar_spider_supported
    }
}

/// Opaque handle exposed over the C ABI to the Qt/C++ desktop host.
pub struct BridgeHandle {
    pub(crate) core: IrisCore,
    pub(crate) runtime: tokio::runtime::Runtime,
    pub(crate) smtc: Mutex<smtc::SmtcController>,
    pub(crate) lan_server: Mutex<Option<(SocketAddr, LanServerHandle)>>,
}

pub(crate) fn into_c_string(text: String) -> *mut c_char {
    let sanitized = if text.as_bytes().contains(&0) {
        text.replace('\0', "")
    } else {
        text
    };
    CString::new(sanitized)
        .expect("sanitized string contains no interior NUL")
        .into_raw()
}

pub(crate) fn json_error(message: impl Into<String>) -> *mut c_char {
    into_c_string(
        json!({
            "ok": false,
            "error": message.into(),
        })
        .to_string(),
    )
}

pub(crate) fn c_str_to_string(ptr: *const c_char, field_name: &str) -> Result<String, String> {
    if ptr.is_null() {
        return Err(format!("{field_name} must not be null"));
    }
    // SAFETY: Caller passes a valid NUL-terminated C string; null check is above.
    let cstr = unsafe { CStr::from_ptr(ptr) };
    cstr.to_str()
        .map(|s| s.to_string())
        .map_err(|e| format!("{field_name} is not valid UTF-8: {e}"))
}

pub(crate) fn handle_ref<'a>(handle: *mut BridgeHandle) -> Result<&'a BridgeHandle, String> {
    if handle.is_null() {
        return Err("bridge handle must not be null".to_string());
    }
    // SAFETY: Caller owns a live BridgeHandle returned by iris_bridge_create.
    Ok(unsafe { &*handle })
}

pub(crate) fn catch_ffi_string<F>(f: F) -> *mut c_char
where
    F: FnOnce() -> *mut c_char,
{
    match catch_unwind(AssertUnwindSafe(f)) {
        Ok(ptr) => ptr,
        Err(_) => json_error("unexpected panic in iris-desktop-bridge"),
    }
}

pub(crate) fn now_millis() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_bridge_create(db_path_utf8: *const c_char) -> *mut BridgeHandle {
    let result = catch_unwind(AssertUnwindSafe(|| {
        let runtime = match tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
            .enable_all()
            .build()
        {
            Ok(rt) => rt,
            Err(_) => return std::ptr::null_mut(),
        };

        let mut plugin_cfg = store_abi::detect_plugin_hosts();
        let jar_supported = plugin_cfg.jar_host_cmd.is_some();
        let platform: Arc<dyn PlatformInfo> = Arc::new(DesktopPlatformInfo {
            jar_spider_supported: jar_supported,
        });

        let db_path = if db_path_utf8.is_null() {
            String::new()
        } else {
            match c_str_to_string(db_path_utf8, "db_path_utf8") {
                Ok(p) => p.trim().to_string(),
                Err(_) => return std::ptr::null_mut(),
            }
        };

        let secure_store = secure_store::select_secure_store(&db_path);

        if !db_path.is_empty() {
            if let Some(parent) = std::path::Path::new(&db_path).parent() {
                let plugin_cache_dir = parent.join("plugins");
                let _ = std::fs::create_dir_all(&plugin_cache_dir);
                plugin_cfg.cache_dir = Some(plugin_cache_dir);
            }
        }

        let core = if db_path.is_empty() {
            IrisCore::new(platform, secure_store)
        } else {
            match IrisCore::open(db_path.clone(), platform, secure_store) {
                Ok(c) => c,
                Err(_) => return std::ptr::null_mut(),
            }
        };
        core.set_plugin_host_config(plugin_cfg);

        Box::into_raw(Box::new(BridgeHandle {
            core,
            runtime,
            smtc: Mutex::new(smtc::SmtcController::default()),
            lan_server: Mutex::new(None),
        }))
    }));

    result.unwrap_or(std::ptr::null_mut())
}

#[unsafe(no_mangle)]
#[allow(clippy::not_unsafe_ptr_arg_deref)]
pub extern "C" fn iris_bridge_destroy(handle: *mut BridgeHandle) {
    if handle.is_null() {
        return;
    }
    let _ = catch_unwind(AssertUnwindSafe(|| {
        // SAFETY: Pointer was created by Box::into_raw in iris_bridge_create.
        unsafe {
            let boxed = Box::from_raw(handle);
            let lan = boxed
                .lan_server
                .lock()
                .unwrap_or_else(|p| p.into_inner())
                .take();
            if let Some((_, lan_handle)) = lan {
                boxed.runtime.block_on(lan_handle.shutdown_and_wait());
            }
            drop(boxed);
        }
    }));
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_bridge_core_version(handle: *mut BridgeHandle) -> *mut c_char {
    catch_ffi_string(|| match handle_ref(handle) {
        Ok(bridge) => into_c_string(bridge.core.core_version()),
        Err(_) => into_c_string(String::new()),
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_bridge_import_and_activate_json(
    handle: *mut BridgeHandle,
    config_id: *const c_char,
    name: *const c_char,
    source_url: *const c_char,
    raw_text: *const c_char,
) -> *mut c_char {
    catch_ffi_string(|| {
        let bridge = match handle_ref(handle) {
            Ok(b) => b,
            Err(err) => return json_error(err),
        };
        let config_id = match c_str_to_string(config_id, "config_id") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        let name = match c_str_to_string(name, "name") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        let source_url = match c_str_to_string(source_url, "source_url") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        let raw_text = match c_str_to_string(raw_text, "raw_text") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };

        let candidate = match bridge.core.preview_config_text(&source_url, &raw_text) {
            Ok(c) => c,
            Err(err) => return json_error(err.to_string()),
        };

        let effective_id = vod_abi::derive_config_id(&config_id, &source_url);
        let site_count = candidate.sites.len();
        let lives = candidate.lives.clone();
        let parsers = candidate.parses.clone();

        if let Err(err) = bridge
            .core
            .activate_config(effective_id.clone(), name, candidate, now_millis())
        {
            return json_error(err.to_string());
        }

        if let Err(err) =
            vod_abi::persist_config_meta(&bridge.core, &effective_id, site_count, &lives, &parsers)
        {
            return json_error(err);
        }

        match bridge.core.active_sites() {
            Ok(sites) => into_c_string(
                json!({
                    "ok": true,
                    "config_id": effective_id,
                    "sites": sites,
                    "lives": lives,
                    "parsers": parsers,
                })
                .to_string(),
            ),
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_bridge_active_sites_json(handle: *mut BridgeHandle) -> *mut c_char {
    catch_ffi_string(|| {
        let bridge = match handle_ref(handle) {
            Ok(b) => b,
            Err(err) => return json_error(err),
        };

        match bridge.core.active_sites() {
            Ok(sites) => into_c_string(json!({ "ok": true, "sites": sites }).to_string()),
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_bridge_set_site_enabled(
    handle: *mut BridgeHandle,
    site_key: *const c_char,
    enabled: bool,
) -> *mut c_char {
    catch_ffi_string(|| {
        let bridge = match handle_ref(handle) {
            Ok(b) => b,
            Err(err) => return json_error(err),
        };
        let site_key = match c_str_to_string(site_key, "site_key") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };

        if let Err(err) = bridge.core.set_site_enabled(&site_key, enabled) {
            return json_error(err.to_string());
        }

        match bridge.core.active_sites() {
            Ok(sites) => into_c_string(json!({ "ok": true, "sites": sites }).to_string()),
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_bridge_demo_resolve_play_json(
    handle: *mut BridgeHandle,
    site_key: *const c_char,
    item_id: *const c_char,
    episode_key: *const c_char,
    line_key: *const c_char,
    test_url: *const c_char,
) -> *mut c_char {
    catch_ffi_string(|| {
        let bridge = match handle_ref(handle) {
            Ok(b) => b,
            Err(err) => return json_error(err),
        };
        let site_key = match c_str_to_string(site_key, "site_key") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        let item_id = match c_str_to_string(item_id, "item_id") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        let episode_key = match c_str_to_string(episode_key, "episode_key") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        let line_key = match c_str_to_string(line_key, "line_key") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        let test_url = match c_str_to_string(test_url, "test_url") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };

        let media_key = MediaKey {
            config_id: "active".to_string(),
            site_key,
            item_id,
        };

        match bridge
            .runtime
            .block_on(
                bridge
                    .core
                    .demo_resolve_play(media_key, episode_key, line_key, test_url),
            ) {
            Ok(play_request) => into_c_string(
                json!({
                    "ok": true,
                    "play_request": play_request,
                })
                .to_string(),
            ),
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[unsafe(no_mangle)]
#[allow(clippy::not_unsafe_ptr_arg_deref)]
pub extern "C" fn iris_bridge_free_string(ptr: *mut c_char) {
    if ptr.is_null() {
        return;
    }
    let _ = catch_unwind(AssertUnwindSafe(|| {
        // SAFETY: Pointer was created by CString::into_raw in this library.
        unsafe {
            drop(CString::from_raw(ptr));
        }
    }));
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::Value;

    fn take_c_string(ptr: *mut c_char) -> String {
        assert!(!ptr.is_null(), "expected non-null C string");
        // SAFETY: ptr came from iris_bridge_* and is freed immediately below.
        let s = unsafe { CStr::from_ptr(ptr) }
            .to_str()
            .expect("valid UTF-8")
            .to_string();
        iris_bridge_free_string(ptr);
        s
    }

    #[test]
    fn bridge_create_import_activate_and_toggle_site() {
        let handle = iris_bridge_create(std::ptr::null());
        assert!(!handle.is_null(), "in-memory bridge handle should be created");

        let version = take_c_string(iris_bridge_core_version(handle));
        assert!(!version.is_empty(), "core version should be non-empty");

        let config_id = CString::new("cfg-demo").unwrap();
        let name = CString::new("Demo Config").unwrap();
        let source_url = CString::new("file:///sample_tvbox_config.json").unwrap();
        let raw_text = CString::new(
            r#"{
                "sites": [
                    {
                        "key": "demo_cms_json",
                        "name": "Demo CMS JSON",
                        "type": 1,
                        "api": "https://api.example.invalid/api.php/provide/vod/",
                        "searchable": 1
                    },
                    {
                        "key": "demo_spider_jar",
                        "name": "Demo JAR Spider",
                        "type": 3,
                        "api": "csp_DemoSpider",
                        "searchable": 1
                    }
                ]
            }"#,
        )
        .unwrap();

        let import_json = take_c_string(iris_bridge_import_and_activate_json(
            handle,
            config_id.as_ptr(),
            name.as_ptr(),
            source_url.as_ptr(),
            raw_text.as_ptr(),
        ));
        let parsed: Value = serde_json::from_str(&import_json).expect("valid JSON");
        assert_eq!(parsed["ok"], true);
        let sites = parsed["sites"].as_array().expect("sites array");
        assert_eq!(sites.len(), 2);

        let jar_site = sites.iter().find(|s| s["key"] == "demo_spider_jar").expect("jar site present");
        if store_abi::detect_plugin_hosts().jar_host_cmd.is_some() {
            assert!(jar_site["support_reason"].is_null());
        } else {
            assert!(jar_site["support_reason"].as_str().is_some_and(|r| !r.is_empty()));
        }

        let key = CString::new("demo_cms_json").unwrap();
        let toggle_json = take_c_string(iris_bridge_set_site_enabled(handle, key.as_ptr(), false));
        let toggle_parsed: Value = serde_json::from_str(&toggle_json).expect("valid JSON");
        assert_eq!(toggle_parsed["ok"], true);

        let active_json = take_c_string(iris_bridge_active_sites_json(handle));
        let active_parsed: Value = serde_json::from_str(&active_json).expect("valid JSON");
        assert_eq!(active_parsed["ok"], true);
        let cms_site = active_parsed["sites"]
            .as_array()
            .unwrap()
            .iter()
            .find(|s| s["key"] == "demo_cms_json")
            .expect("cms site present");
        assert_eq!(cms_site["enabled"], false);

        iris_bridge_destroy(handle);
    }

    #[test]
    fn bridge_demo_resolve_play_json_returns_play_request() {
        let handle = iris_bridge_create(std::ptr::null());
        assert!(!handle.is_null());

        let site_key = CString::new("demo_cms_json").unwrap();
        let item_id = CString::new("vod-100").unwrap();
        let episode_key = CString::new("ep-1").unwrap();
        let line_key = CString::new("line-1").unwrap();
        let test_url = CString::new("https://stream.example.invalid/demo/index.m3u8").unwrap();

        let resolved_json = take_c_string(iris_bridge_demo_resolve_play_json(
            handle,
            site_key.as_ptr(),
            item_id.as_ptr(),
            episode_key.as_ptr(),
            line_key.as_ptr(),
            test_url.as_ptr(),
        ));
        let parsed: Value = serde_json::from_str(&resolved_json).expect("valid JSON");
        assert_eq!(parsed["ok"], true);
        assert_eq!(
            parsed["play_request"]["url"],
            "https://stream.example.invalid/demo/index.m3u8"
        );
        assert_eq!(parsed["play_request"]["format_hint"], "hls");
        let headers = parsed["play_request"]["headers"]
            .as_array()
            .expect("headers array");
        assert!(headers.iter().any(|h| {
            h["name"] == "User-Agent"
                && h["value"]
                    .as_str()
                    .is_some_and(|v| v.contains("windows-desktop"))
        }));

        let err_json = take_c_string(iris_bridge_demo_resolve_play_json(
            handle,
            site_key.as_ptr(),
            item_id.as_ptr(),
            episode_key.as_ptr(),
            line_key.as_ptr(),
            std::ptr::null(),
        ));
        let err_parsed: Value = serde_json::from_str(&err_json).expect("valid error JSON");
        assert_eq!(err_parsed["ok"], false);
        assert!(err_parsed["error"].as_str().is_some_and(|e| !e.is_empty()));

        iris_bridge_destroy(handle);
    }
}
