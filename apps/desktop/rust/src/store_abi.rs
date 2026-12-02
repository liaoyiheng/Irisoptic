use std::ffi::c_char;
use std::net::{IpAddr, Ipv4Addr, SocketAddr, UdpSocket};
use std::path::{Path, PathBuf};

use iris_core::{PluginHostKind, PluginHostRuntimeConfig, PluginLaunchSpec};
use iris_model::{FavoriteRecord, MediaKey, WatchHistoryRecord};
use serde_json::json;

use crate::{
    BridgeHandle, c_str_to_string, catch_ffi_string, handle_ref, into_c_string, json_error,
    now_millis,
};

const PREFERRED_PYTHON: &str =
    r"D:\Dev\Envs\Python\cpython-3.13.18-windows-x86_64-none\python.exe";
const PY_HOST_SCRIPT_REL: &str = "py-host/iris_py_host.py";

pub(crate) fn detect_plugin_hosts() -> PluginHostRuntimeConfig {
    let mut roots = Vec::new();
    if let Ok(exe) = std::env::current_exe() {
        for anc in exe.ancestors().take(6) {
            roots.push(anc.to_path_buf());
        }
    }
    if let Ok(cwd) = std::env::current_dir() {
        for anc in cwd.ancestors().take(6) {
            if !roots.iter().any(|p| p == anc) {
                roots.push(anc.to_path_buf());
            }
        }
    }
    PluginHostRuntimeConfig {
        jar_host_cmd: find_jar_host(&roots),
        py_host_cmd: find_py_host(&roots),
        ..PluginHostRuntimeConfig::default()
    }
}

fn candidate_desktop_dirs(roots: &[PathBuf]) -> Vec<PathBuf> {
    let mut dirs = Vec::new();
    for root in roots {
        dirs.push(root.clone());
        dirs.push(root.join("apps").join("desktop"));
    }
    dirs
}

fn find_jar_host(roots: &[PathBuf]) -> Option<PluginLaunchSpec> {
    for base in candidate_desktop_dirs(roots) {
        // Portable runtime layout: jar-host/runtime/bin/java.exe and jar-host/runtime/jar-host.jar (or irisoptic-jar-host*.jar)
        let portable_java = base.join("jar-host").join("runtime").join("bin").join("java.exe");
        let portable_jar = base.join("jar-host").join("runtime").join("jar-host.jar");
        let mut resolved_java = portable_java;
        let mut resolved_jar = portable_jar;

        if !(resolved_java.is_file() && resolved_jar.is_file()) {
            // Fallback to dev layout: jar-host/build/runtime/bin/java.exe and jar-host/build/libs/irisoptic-jar-host-0.1.0-all.jar
            let dev_java = base.join("jar-host").join("build").join("runtime").join("bin").join("java.exe");
            let dev_jar = base.join("jar-host").join("build").join("libs").join("irisoptic-jar-host-0.1.0-all.jar");
            resolved_java = dev_java;
            resolved_jar = dev_jar;
        }

        if resolved_java.is_file() && resolved_jar.is_file() {
            let mut spec = PluginLaunchSpec::new(
                PluginHostKind::Jar,
                resolved_java,
                vec![
                    "-Xverify:none".to_string(),
                    "-XX:+UnlockDiagnosticVMOptions".to_string(),
                    "-XX:-BytecodeVerificationLocal".to_string(),
                    "-XX:-BytecodeVerificationRemote".to_string(),
                    "-Djava.net.useSystemProxies=true".to_string(),
                    "-jar".to_string(),
                    resolved_jar.to_string_lossy().into_owned(),
                ],
            );
            if let Some(parent) = resolved_jar.parent() {
                spec = spec.with_working_dir(parent.to_path_buf());
            }
            return Some(spec);
        }
    }
    None
}

fn find_py_host(roots: &[PathBuf]) -> Option<PluginLaunchSpec> {
    for base in candidate_desktop_dirs(roots) {
        let script = base.join(PY_HOST_SCRIPT_REL);
        if script.is_file() {
            let py_exe = if Path::new(PREFERRED_PYTHON).is_file() {
                PathBuf::from(PREFERRED_PYTHON)
            } else {
                PathBuf::from("python")
            };
            let mut spec = PluginLaunchSpec::new(
                PluginHostKind::Python,
                py_exe,
                vec![script.to_string_lossy().into_owned()],
            );
            if let Some(parent) = script.parent() {
                spec = spec.with_working_dir(parent.to_path_buf());
            }
            return Some(spec);
        }
    }
    None
}

fn detect_lan_display_ip(bound: SocketAddr) -> IpAddr {
    if !bound.ip().is_unspecified() {
        return bound.ip();
    }
    if let Ok(sock) = UdpSocket::bind("0.0.0.0:0")
        && sock.connect("8.8.8.8:80").is_ok()
        && let Ok(local) = sock.local_addr()
        && !local.ip().is_unspecified()
    {
        return local.ip();
    }
    IpAddr::V4(Ipv4Addr::LOCALHOST)
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_bridge_list_favorites_json(
    handle: *mut BridgeHandle,
    limit: u32,
) -> *mut c_char {
    catch_ffi_string(|| {
        let bridge = match handle_ref(handle) {
            Ok(b) => b,
            Err(err) => return json_error(err),
        };
        let effective = if limit == 0 { 100 } else { limit };
        match bridge.core.list_favorites(effective) {
            Ok(favorites) => into_c_string(json!({ "ok": true, "favorites": favorites }).to_string()),
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_bridge_upsert_favorite_json(
    handle: *mut BridgeHandle,
    fav_json: *const c_char,
) -> *mut c_char {
    catch_ffi_string(|| {
        let bridge = match handle_ref(handle) {
            Ok(b) => b,
            Err(err) => return json_error(err),
        };
        let raw = match c_str_to_string(fav_json, "fav_json") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        let mut fav: FavoriteRecord = match serde_json::from_str(&raw) {
            Ok(v) => v,
            Err(err) => return json_error(format!("invalid favorite json: {err}")),
        };
        if fav.added_at_ms <= 0 {
            fav.added_at_ms = now_millis();
        }
        match bridge.core.upsert_favorite(&fav) {
            Ok(()) => into_c_string(json!({ "ok": true }).to_string()),
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_bridge_remove_favorite_json(
    handle: *mut BridgeHandle,
    config_id: *const c_char,
    site_key: *const c_char,
    item_id: *const c_char,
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
        let site_key = match c_str_to_string(site_key, "site_key") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        let item_id = match c_str_to_string(item_id, "item_id") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        let key = MediaKey { config_id, site_key, item_id };
        match bridge.core.remove_favorite(&key) {
            Ok(()) => into_c_string(json!({ "ok": true }).to_string()),
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_bridge_list_watch_history_json(
    handle: *mut BridgeHandle,
    limit: u32,
) -> *mut c_char {
    catch_ffi_string(|| {
        let bridge = match handle_ref(handle) {
            Ok(b) => b,
            Err(err) => return json_error(err),
        };
        let effective = if limit == 0 { 100 } else { limit };
        match bridge.core.list_watch_history(effective) {
            Ok(history) => into_c_string(json!({ "ok": true, "history": history }).to_string()),
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_bridge_save_watch_history_json(
    handle: *mut BridgeHandle,
    rec_json: *const c_char,
) -> *mut c_char {
    catch_ffi_string(|| {
        let bridge = match handle_ref(handle) {
            Ok(b) => b,
            Err(err) => return json_error(err),
        };
        let raw = match c_str_to_string(rec_json, "rec_json") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        let mut rec: WatchHistoryRecord = match serde_json::from_str(&raw) {
            Ok(v) => v,
            Err(err) => return json_error(format!("invalid watch history json: {err}")),
        };
        if rec.updated_at_ms <= 0 {
            rec.updated_at_ms = now_millis();
        }
        match bridge.core.save_watch_history(&rec) {
            Ok(()) => into_c_string(json!({ "ok": true }).to_string()),
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_clear_watch_history(handle: *mut BridgeHandle) -> *mut c_char {
    catch_ffi_string(|| {
        let bridge = match handle_ref(handle) {
            Ok(b) => b,
            Err(err) => return json_error(err),
        };
        match bridge.core.clear_watch_history() {
            Ok(()) => into_c_string(json!({ "ok": true, "data": true }).to_string()),
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_bridge_start_lan_server_json(
    handle: *mut BridgeHandle,
    device_name: *const c_char,
) -> *mut c_char {
    catch_ffi_string(|| {
        let bridge = match handle_ref(handle) {
            Ok(b) => b,
            Err(err) => return json_error(err),
        };
        let dev_name = if device_name.is_null() {
            "Irisoptic Desktop".to_string()
        } else {
            match c_str_to_string(device_name, "device_name") {
                Ok(v) if !v.trim().is_empty() => v.trim().to_string(),
                Ok(_) => "Irisoptic Desktop".to_string(),
                Err(err) => return json_error(err),
            }
        };

        let mut guard = bridge
            .lan_server
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        if let Some((addr, _)) = guard.as_ref() {
            let ip = detect_lan_display_ip(*addr);
            let url = format!("http://{ip}:{}", addr.port());
            return into_c_string(
                json!({ "ok": true, "port": addr.port(), "bind_addr": addr.to_string(), "url": url })
                    .to_string(),
            );
        }

        let primary_bind = SocketAddr::new(IpAddr::V4(Ipv4Addr::UNSPECIFIED), 0);
        let fallback_bind = SocketAddr::new(IpAddr::V4(Ipv4Addr::LOCALHOST), 0);
        let started = bridge
            .runtime
            .block_on(bridge.core.start_lan_server(primary_bind, dev_name.clone()))
            .or_else(|_| {
                bridge
                    .runtime
                    .block_on(bridge.core.start_lan_server(fallback_bind, dev_name))
            });

        match started {
            Ok((addr, lan_handle)) => {
                let ip = detect_lan_display_ip(addr);
                let url = format!("http://{ip}:{}", addr.port());
                *guard = Some((addr, lan_handle));
                into_c_string(
                    json!({ "ok": true, "port": addr.port(), "bind_addr": addr.to_string(), "url": url })
                        .to_string(),
                )
            }
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_bridge_export_backup_json(handle: *mut BridgeHandle) -> *mut c_char {
    catch_ffi_string(|| {
        let bridge = match handle_ref(handle) {
            Ok(b) => b,
            Err(err) => return json_error(err),
        };
        match bridge.core.export_local_backup_json(now_millis()) {
            Ok(backup) => into_c_string(json!({ "ok": true, "backup": backup }).to_string()),
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[cfg(test)]
mod tests {
    use std::ffi::{CStr, CString};
    use serde_json::Value;

    use super::*;
    use crate::{iris_bridge_create, iris_bridge_destroy, iris_bridge_free_string};

    fn take_json(ptr: *mut c_char) -> Value {
        assert!(!ptr.is_null());
        let text = unsafe { CStr::from_ptr(ptr) }.to_str().expect("valid UTF-8").to_string();
        iris_bridge_free_string(ptr);
        serde_json::from_str(&text).expect("valid JSON")
    }

    #[test]
    fn vod_abi_favorites_history_and_backup_roundtrip() {
        let handle = iris_bridge_create(std::ptr::null());
        assert!(!handle.is_null());

        let fav_json = CString::new(json!({
            "media_key": { "config_id": "cfg-1", "site_key": "site-a", "item_id": "item-1" },
            "title": "星际穿越",
            "poster_url": "https://img.example.invalid/poster.jpg",
            "remarks": "4K HDR",
            "added_at_ms": 0
        }).to_string()).unwrap();
        assert_eq!(take_json(iris_bridge_upsert_favorite_json(handle, fav_json.as_ptr()))["ok"], true);

        let favs = take_json(iris_bridge_list_favorites_json(handle, 20));
        assert_eq!(favs["ok"], true);
        assert_eq!(favs["favorites"].as_array().unwrap().len(), 1);
        assert_eq!(favs["favorites"][0]["title"], "星际穿越");

        save_sample_watch_history(handle);

        let hist = take_json(iris_bridge_list_watch_history_json(handle, 20));
        assert_eq!(hist["ok"], true);
        assert_eq!(hist["history"].as_array().unwrap().len(), 1);
        assert_eq!(hist["history"][0]["position_ms"], 42000);

        let backup = take_json(iris_bridge_export_backup_json(handle));
        assert_eq!(backup["ok"], true);
        assert!(backup["backup"].as_str().unwrap().contains("星际穿越"));

        let cfg = CString::new("cfg-1").unwrap();
        let site = CString::new("site-a").unwrap();
        let item = CString::new("item-1").unwrap();
        assert_eq!(take_json(iris_bridge_remove_favorite_json(handle, cfg.as_ptr(), site.as_ptr(), item.as_ptr()))["ok"], true);
        assert!(take_json(iris_bridge_list_favorites_json(handle, 20))["favorites"].as_array().unwrap().is_empty());

        iris_bridge_destroy(handle);
    }

    fn save_sample_watch_history(handle: *mut BridgeHandle) {
        let rec_json = CString::new(json!({
            "media_key": { "config_id": "cfg-1", "site_key": "site-a", "item_id": "item-1" },
            "title": "星际穿越",
            "poster_url": null,
            "line_key": "line-1",
            "episode_key": "ep-1",
            "episode_name": "正片",
            "position_ms": 42000,
            "duration_ms": 7200000,
            "updated_at_ms": 0
        }).to_string()).unwrap();
        assert_eq!(take_json(iris_bridge_save_watch_history_json(handle, rec_json.as_ptr()))["ok"], true);
    }

    #[test]
    fn clear_watch_history_leaves_list_empty() {
        let handle = iris_bridge_create(std::ptr::null());
        assert!(!handle.is_null());
        save_sample_watch_history(handle);
        assert_eq!(
            take_json(iris_bridge_list_watch_history_json(handle, 20))["history"]
                .as_array()
                .unwrap()
                .len(),
            1,
        );

        let result = take_json(iris_desktop_clear_watch_history(handle));
        assert_eq!(result, json!({ "ok": true, "data": true }));
        let history = take_json(iris_bridge_list_watch_history_json(handle, 20));
        assert_eq!(history, json!({ "ok": true, "history": [] }));

        iris_bridge_destroy(handle);
    }

    #[test]
    fn vod_abi_start_lan_server_returns_valid_port_and_url() {
        let handle = iris_bridge_create(std::ptr::null());
        assert!(!handle.is_null());

        let name = CString::new("Irisoptic Test Desktop").unwrap();
        let res = take_json(iris_bridge_start_lan_server_json(handle, name.as_ptr()));
        assert_eq!(res["ok"], true);
        let port = res["port"].as_u64().expect("port number");
        assert!(port > 0);
        let url = res["url"].as_str().expect("url string");
        assert!(url.starts_with("http://") && url.ends_with(&format!(":{port}")));

        let res2 = take_json(iris_bridge_start_lan_server_json(handle, name.as_ptr()));
        assert_eq!(res2["ok"], true);
        assert_eq!(res2["port"].as_u64(), Some(port));

        iris_bridge_destroy(handle);
    }
}
