use std::ffi::c_char;
use std::sync::OnceLock;

use iris_core::{IrisCore, SecureStore};
use iris_model::{MediaKey, SkipIntroOutro};
use serde_json::{Value, json};

use crate::secure_store::WindowsKeyringStore;
use crate::vod_abi::{ACTIVE_CONFIG_ID_SETTING_KEY, config_meta_setting_key};
use crate::{
    BridgeHandle, c_str_to_string, catch_ffi_string, handle_ref, into_c_string, json_error,
};

const BENCHMARK_MAX_CONCURRENCY: usize = 6;
const BENCHMARK_SITE_TIMEOUT_MS: u64 = 3_500;
const REMOTE_FETCH_TIMEOUT_MS: u64 = 10_000;

fn keyring_store() -> &'static WindowsKeyringStore {
    static STORE: OnceLock<WindowsKeyringStore> = OnceLock::new();
    STORE.get_or_init(WindowsKeyringStore::new)
}

fn bridge_ok_data(
    handle: *mut BridgeHandle,
    op: impl FnOnce(&BridgeHandle) -> Result<Value, String>,
) -> *mut c_char {
    catch_ffi_string(|| match handle_ref(handle).and_then(op) {
        Ok(data) => into_c_string(json!({ "ok": true, "data": data }).to_string()),
        Err(err) => json_error(err),
    })
}

fn is_http_url(text: &str) -> bool {
    let lower = text.trim().to_ascii_lowercase();
    lower.starts_with("http://") || lower.starts_with("https://")
}

fn resolve_active_config_id(core: &IrisCore) -> Option<String> {
    if let Ok(configs) = core.list_configs()
        && let Some(active) = configs.into_iter().find(|cfg| cfg.active)
    {
        return Some(active.id);
    }
    core.get_setting(ACTIVE_CONFIG_ID_SETTING_KEY)
        .ok()
        .flatten()
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
}

fn read_config_meta_json(core: &IrisCore, config_id: &str) -> Option<Value> {
    core.get_setting(&config_meta_setting_key(config_id))
        .ok()
        .flatten()
        .and_then(|raw| serde_json::from_str::<Value>(&raw).ok())
}

fn fetch_url_or_raw_text(bridge: &BridgeHandle, input: &str) -> Result<String, String> {
    let trimmed = input.trim();
    if is_http_url(trimmed) {
        bridge
            .runtime
            .block_on(bridge.core.fetch_remote_text(trimmed, REMOTE_FETCH_TIMEOUT_MS))
            .map_err(|err| err.to_string())
    } else {
        Ok(input.to_string())
    }
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_list_configs(handle: *mut BridgeHandle) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let configs = bridge.core.list_configs().map_err(|err| err.to_string())?;
        let active_site_count = bridge.core.active_sites().map(|s| s.len()).unwrap_or(0);
        let items: Vec<Value> = configs
            .into_iter()
            .map(|cfg| {
                let meta_count = read_config_meta_json(&bridge.core, &cfg.id)
                    .and_then(|v| v.get("site_count").and_then(Value::as_u64))
                    .unwrap_or(0) as usize;
                let site_count = if cfg.active {
                    active_site_count
                } else {
                    meta_count
                };
                json!({
                    "config_id": cfg.id,
                    "name": cfg.name,
                    "source_url": cfg.source_url,
                    "active": cfg.active,
                    "site_count": site_count,
                    "updated_at_ms": cfg.updated_at_ms,
                })
            })
            .collect();
        Ok(json!(items))
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_set_active_config(
    handle: *mut BridgeHandle,
    config_id_utf8: *const c_char,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let config_id = c_str_to_string(config_id_utf8, "config_id_utf8")?;
        bridge
            .core
            .switch_active_config(&config_id)
            .map_err(|err| err.to_string())?;
        bridge
            .core
            .set_setting(ACTIVE_CONFIG_ID_SETTING_KEY, &config_id)
            .map_err(|err| err.to_string())?;
        let sites = bridge.core.active_sites().map_err(|err| err.to_string())?;
        Ok(json!({
            "config_id": config_id,
            "sites": sites,
        }))
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_get_active_config_meta(handle: *mut BridgeHandle) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let Some(config_id) = resolve_active_config_id(&bridge.core) else {
            return Ok(json!({ "config_id": "", "lives": [], "parsers": [] }));
        };
        let meta = read_config_meta_json(&bridge.core, &config_id);
        let lives = meta
            .as_ref()
            .and_then(|v| v.get("lives"))
            .cloned()
            .unwrap_or_else(|| json!([]));
        let parsers = meta
            .as_ref()
            .and_then(|v| v.get("parsers"))
            .cloned()
            .unwrap_or_else(|| json!([]));
        Ok(json!({
            "config_id": config_id,
            "lives": lives,
            "parsers": parsers,
        }))
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_benchmark_sites(handle: *mut BridgeHandle) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let results = bridge
            .runtime
            .block_on(
                bridge
                    .core
                    .benchmark_active_sites(BENCHMARK_MAX_CONCURRENCY, BENCHMARK_SITE_TIMEOUT_MS),
            )
            .map_err(|err| err.to_string())?;
        Ok(json!(results))
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_parse_live_playlist(
    handle: *mut BridgeHandle,
    url_or_text_utf8: *const c_char,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let input = c_str_to_string(url_or_text_utf8, "url_or_text_utf8")?;
        let raw = fetch_url_or_raw_text(bridge, &input)?;
        let groups = bridge
            .core
            .parse_live_playlist(&raw)
            .map_err(|err| err.to_string())?;
        let mapped: Vec<Value> = groups
            .into_iter()
            .map(|group| {
                let group_name = group.name;
                let channels: Vec<Value> = group
                    .channels
                    .into_iter()
                    .map(|ch| {
                        let urls: Vec<String> = ch.streams.into_iter().map(|s| s.url).collect();
                        let primary_url = urls.first().cloned().unwrap_or_default();
                        json!({
                            "name": ch.name,
                            "url": primary_url,
                            "group": group_name,
                            "logo": ch.logo_url,
                            "epg_id": ch.tvg_id,
                            "urls": urls,
                        })
                    })
                    .collect();
                json!({
                    "name": group_name,
                    "channels": channels,
                })
            })
            .collect();
        Ok(json!(mapped))
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_parse_xmltv_guide(
    handle: *mut BridgeHandle,
    url_or_xml_utf8: *const c_char,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let input = c_str_to_string(url_or_xml_utf8, "url_or_xml_utf8")?;
        let xml = fetch_url_or_raw_text(bridge, &input)?;
        let guide = bridge
            .core
            .parse_xmltv_guide(&xml)
            .map_err(|err| err.to_string())?;
        Ok(json!(guide))
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_get_setting(
    handle: *mut BridgeHandle,
    key_utf8: *const c_char,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let key = c_str_to_string(key_utf8, "key_utf8")?;
        let val = bridge
            .core
            .get_setting(&key)
            .map_err(|err| err.to_string())?;
        Ok(json!(val))
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_set_setting(
    handle: *mut BridgeHandle,
    key_utf8: *const c_char,
    value_utf8: *const c_char,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let key = c_str_to_string(key_utf8, "key_utf8")?;
        let value = c_str_to_string(value_utf8, "value_utf8")?;
        bridge
            .core
            .set_setting(&key, &value)
            .map_err(|err| err.to_string())?;
        Ok(json!(true))
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_get_skip_intro_outro(
    handle: *mut BridgeHandle,
    site_key_utf8: *const c_char,
    item_id_utf8: *const c_char,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let site_key = c_str_to_string(site_key_utf8, "site_key_utf8")?;
        let item_id = c_str_to_string(item_id_utf8, "item_id_utf8")?;
        let config_id =
            resolve_active_config_id(&bridge.core).unwrap_or_else(|| "default".to_string());
        let key = MediaKey {
            config_id,
            site_key,
            item_id,
        };
        let skip = bridge
            .core
            .get_skip_intro_outro(&key)
            .map_err(|err| err.to_string())?;
        Ok(json!(skip))
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_set_skip_intro_outro(
    handle: *mut BridgeHandle,
    site_key_utf8: *const c_char,
    item_id_utf8: *const c_char,
    intro_ms: i64,
    outro_ms: i64,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let site_key = c_str_to_string(site_key_utf8, "site_key_utf8")?;
        let item_id = c_str_to_string(item_id_utf8, "item_id_utf8")?;
        let intro = u64::try_from(intro_ms)
            .map_err(|_| "intro_ms must be non-negative".to_string())?;
        let outro = u64::try_from(outro_ms)
            .map_err(|_| "outro_ms must be non-negative".to_string())?;
        let config_id =
            resolve_active_config_id(&bridge.core).unwrap_or_else(|| "default".to_string());
        let key = MediaKey {
            config_id,
            site_key,
            item_id,
        };
        let skip = SkipIntroOutro {
            intro_ms: intro,
            outro_ms: outro,
        };
        bridge
            .core
            .set_skip_intro_outro(&key, &skip)
            .map_err(|err| err.to_string())?;
        Ok(json!(true))
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_restore_backup_json(
    handle: *mut BridgeHandle,
    json_utf8: *const c_char,
    overwrite: u8,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let raw_json = c_str_to_string(json_utf8, "json_utf8")?;
        let summary = bridge
            .core
            .restore_local_backup_json(&raw_json, overwrite != 0)
            .map_err(|err| err.to_string())?;
        Ok(json!(summary))
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_delete_watch_history(
    handle: *mut BridgeHandle,
    site_key_utf8: *const c_char,
    item_id_utf8: *const c_char,
) -> *mut c_char {
    bridge_ok_data(handle, |bridge| {
        let site_key = c_str_to_string(site_key_utf8, "site_key_utf8")?;
        let item_id = c_str_to_string(item_id_utf8, "item_id_utf8")?;
        if site_key.trim().is_empty() || item_id.trim().is_empty() {
            return Err("site_key and item_id must not be empty".to_string());
        }
        let history = bridge
            .core
            .list_watch_history(u32::MAX)
            .map_err(|err| err.to_string())?;
        let mut deleted_any = false;
        for rec in history {
            if rec.media_key.site_key == site_key && rec.media_key.item_id == item_id {
                bridge
                    .core
                    .remove_watch_history(&rec.media_key)
                    .map_err(|err| err.to_string())?;
                deleted_any = true;
            }
        }
        if !deleted_any {
            let config_id =
                resolve_active_config_id(&bridge.core).unwrap_or_else(|| "default".to_string());
            let key = MediaKey {
                config_id,
                site_key,
                item_id,
            };
            bridge
                .core
                .remove_watch_history(&key)
                .map_err(|err| err.to_string())?;
        }
        Ok(json!(true))
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_save_credential(
    key_utf8: *const c_char,
    secret_utf8: *const c_char,
) -> *mut c_char {
    catch_ffi_string(|| {
        let key = match c_str_to_string(key_utf8, "key_utf8") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        let secret = match c_str_to_string(secret_utf8, "secret_utf8") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        match keyring_store().set(&key, &secret) {
            Ok(()) => into_c_string(json!({ "ok": true, "data": true }).to_string()),
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_get_credential(key_utf8: *const c_char) -> *mut c_char {
    catch_ffi_string(|| {
        let key = match c_str_to_string(key_utf8, "key_utf8") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        match keyring_store().get(&key) {
            Ok(secret) => into_c_string(json!({ "ok": true, "data": secret }).to_string()),
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_delete_credential(key_utf8: *const c_char) -> *mut c_char {
    catch_ffi_string(|| {
        let key = match c_str_to_string(key_utf8, "key_utf8") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        match keyring_store().delete(&key) {
            Ok(()) => into_c_string(json!({ "ok": true, "data": true }).to_string()),
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[cfg(test)]
#[path = "desktop_extra_abi_tests.rs"]
mod tests;
