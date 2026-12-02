use std::ffi::c_char;

use iris_core::{ImportConfigOrPackResult, IrisCore};
use iris_model::{EpisodeItem, ResolveOutcome, SiteDescriptor, SiteSearchStatus};
use serde_json::{Value, json};

use crate::{
    BridgeHandle, c_str_to_string, catch_ffi_string, handle_ref, into_c_string, json_error,
    now_millis,
};

pub(crate) const ACTIVE_CONFIG_ID_SETTING_KEY: &str = "desktop_active_config_id";
const DEFAULT_LEGACY_CONFIG_ID: &str = "desktop-active-config";

pub(crate) fn config_meta_setting_key(config_id: &str) -> String {
    format!("desktop_config_meta:{config_id}")
}

/// Derives a stable, deterministic `config_id` from `source_url` when the caller
/// passes an empty id or the legacy single-slot `"desktop-active-config"` placeholder.
pub(crate) fn derive_config_id(requested_id: &str, source_url: &str) -> String {
    let trimmed = requested_id.trim();
    if !trimmed.is_empty() && trimmed != DEFAULT_LEGACY_CONFIG_ID {
        return trimmed.to_string();
    }
    let normalized_url = source_url.trim();
    let mut hash: u64 = 0xcbf2_9ce4_8422_2325;
    for byte in normalized_url.as_bytes() {
        hash ^= u64::from(*byte);
        hash = hash.wrapping_mul(0x0000_0100_0000_01b3);
    }
    format!("cfg-{hash:016x}")
}

/// Persists `lives`, `parsers`, and `site_count` metadata for an imported config
/// alongside the active config pointer in `app_settings`.
pub(crate) fn persist_config_meta(
    core: &IrisCore,
    config_id: &str,
    site_count: usize,
    lives: &[iris_model::LiveListEntry],
    parsers: &[iris_model::ParseEntry],
) -> Result<(), String> {
    let meta = json!({
        "config_id": config_id,
        "site_count": site_count,
        "lives": lives,
        "parsers": parsers,
    });
    core.set_setting(&config_meta_setting_key(config_id), &meta.to_string())
        .map_err(|err| err.to_string())?;
    core.set_setting(ACTIVE_CONFIG_ID_SETTING_KEY, config_id)
        .map_err(|err| err.to_string())?;
    Ok(())
}

pub(crate) fn format_search_entry(
    site: &SiteDescriptor,
    status: &SiteSearchStatus,
    elapsed_ms: Option<u64>,
) -> Value {
    let mut entry = match status {
        SiteSearchStatus::Results(page) => json!({
            "site": site,
            "status": "results",
            "items": page.items,
            "page": page.page,
            "page_count": page.page_count,
        }),
        SiteSearchStatus::Empty => json!({ "site": site, "status": "empty", "items": [] }),
        SiteSearchStatus::Failed(err) => json!({ "site": site, "status": "failed", "items": [], "error": err }),
        SiteSearchStatus::Cancelled => json!({ "site": site, "status": "cancelled", "items": [] }),
        SiteSearchStatus::Searching => json!({ "site": site, "status": "searching", "items": [] }),
    };
    if let Some(elapsed_ms) = elapsed_ms {
        entry["elapsed_ms"] = json!(elapsed_ms);
    }
    entry
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_bridge_import_config_url_json(
    handle: *mut BridgeHandle,
    id: *const c_char,
    name: *const c_char,
    url: *const c_char,
) -> *mut c_char {
    catch_ffi_string(|| {
        let bridge = match handle_ref(handle) {
            Ok(b) => b,
            Err(err) => return json_error(err),
        };
        let config_id = if id.is_null() {
            String::new()
        } else {
            match c_str_to_string(id, "id") {
                Ok(v) => v,
                Err(err) => return json_error(err),
            }
        };
        let config_name = match c_str_to_string(name, "name") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        let source_url = match c_str_to_string(url, "url") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };

        let effective_id = derive_config_id(&config_id, &source_url);
        let outcome = match bridge.runtime.block_on(
            bridge.core.import_config_or_source_pack_url(
                effective_id,
                config_name,
                &source_url,
                now_millis(),
            ),
        ) {
            Ok(outcome) => outcome,
            Err(err) => return json_error(err.to_string()),
        };

        match outcome {
            ImportConfigOrPackResult::TvboxConfig { record, candidate } => {
                let site_count = candidate.sites.len();
                let lives = candidate.lives;
                let parsers = candidate.parses;

                if let Err(err) =
                    persist_config_meta(&bridge.core, &record.id, site_count, &lives, &parsers)
                {
                    return json_error(err);
                }

                match bridge.core.active_sites() {
                    Ok(sites) => into_c_string(
                        json!({
                            "ok": true,
                            "config_id": record.id,
                            "sites": sites,
                            "lives": lives,
                            "parsers": parsers,
                            "is_source_pack": false,
                        })
                        .to_string(),
                    ),
                    Err(err) => json_error(err.to_string()),
                }
            }
            ImportConfigOrPackResult::SourcePack { status } => match bridge.core.active_sites() {
                Ok(sites) => into_c_string(
                    json!({
                        "ok": true,
                        "is_source_pack": true,
                        "source_pack_status": status,
                        "config_id": "",
                        "sites": sites,
                        "lives": [],
                        "parsers": [],
                    })
                    .to_string(),
                ),
                Err(err) => json_error(err.to_string()),
            },
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_bridge_site_home_json(
    handle: *mut BridgeHandle,
    site_key: *const c_char,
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

        match bridge.runtime.block_on(bridge.core.site_home(&site_key)) {
            Ok(data) => into_c_string(json!({ "ok": true, "data": data }).to_string()),
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_bridge_site_list_json(
    handle: *mut BridgeHandle,
    site_key: *const c_char,
    category_id: *const c_char,
    filters_json: *const c_char,
    page: u32,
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
        let category_id = match c_str_to_string(category_id, "category_id") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        let filters_raw = if filters_json.is_null() {
            String::new()
        } else {
            match c_str_to_string(filters_json, "filters_json") {
                Ok(v) => v,
                Err(err) => return json_error(err),
            }
        };
        let filters = match iris_core::IrisCore::parse_filter_map_json(&filters_raw) {
            Ok(f) => f,
            Err(err) => return json_error(err.to_string()),
        };

        let page_num = page.max(1);
        match bridge.runtime.block_on(
            bridge
                .core
                .site_list(&site_key, &category_id, &filters, page_num),
        ) {
            Ok(data) => into_c_string(json!({ "ok": true, "data": data }).to_string()),
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_bridge_site_detail_json(
    handle: *mut BridgeHandle,
    site_key: *const c_char,
    item_id: *const c_char,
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

        match bridge
            .runtime
            .block_on(bridge.core.site_detail_rich(&site_key, &item_id))
        {
            Ok(outcome) => {
                let mut detail_val = match serde_json::to_value(&outcome.detail) {
                    Ok(v) => v,
                    Err(err) => return json_error(format!("serialize site detail failed: {err}")),
                };
                if let Some(obj) = detail_val.as_object_mut() {
                    let notice_val = match serde_json::to_value(&outcome.pan_notice) {
                        Ok(v) => v,
                        Err(err) => {
                            return json_error(format!("serialize pan_notice failed: {err}"));
                        }
                    };
                    obj.insert("pan_notice".to_string(), notice_val);
                }
                into_c_string(json!({ "ok": true, "detail": detail_val }).to_string())
            }
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_bridge_search_active_sites_json(
    handle: *mut BridgeHandle,
    keyword: *const c_char,
) -> *mut c_char {
    catch_ffi_string(|| {
        let bridge = match handle_ref(handle) {
            Ok(b) => b,
            Err(err) => return json_error(err),
        };
        let keyword = match c_str_to_string(keyword, "keyword") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };

        match bridge
            .runtime
            .block_on(bridge.core.search_active_sites(&keyword, now_millis()))
        {
            Ok(entries) => {
                let results: Vec<Value> = entries
                    .iter()
                    .map(|(site, status)| format_search_entry(site, status, None))
                    .collect();
                into_c_string(json!({ "ok": true, "results": results }).to_string())
            }
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_bridge_resolve_episode_json(
    handle: *mut BridgeHandle,
    site_key: *const c_char,
    item_id: *const c_char,
    line_key: *const c_char,
    ep_key: *const c_char,
    ep_name: *const c_char,
    ep_token: *const c_char,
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
        let line_key = match c_str_to_string(line_key, "line_key") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        let ep_key = match c_str_to_string(ep_key, "ep_key") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        let ep_name = match c_str_to_string(ep_name, "ep_name") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        let ep_token = match c_str_to_string(ep_token, "ep_token") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };

        let episode = EpisodeItem {
            key: ep_key,
            name: ep_name,
            token: ep_token,
        };

        match bridge.runtime.block_on(
            bridge
                .core
                .resolve_episode_rich(&site_key, &item_id, &line_key, &episode),
        ) {
            Ok(rich) => {
                let mut outcome_json = match rich.outcome {
                    ResolveOutcome::Direct(req) => json!({
                        "kind": "direct",
                        "url": req.url,
                        "headers": req.headers,
                        "start_position_ms": req.start_position_ms,
                        "format_hint": req.format_hint,
                        "play_request": req,
                    }),
                    ResolveOutcome::NeedsParser { raw_url, headers } => json!({
                        "kind": "needs_parser",
                        "raw_url": raw_url,
                        "headers": headers,
                    }),
                    ResolveOutcome::Unsupported { reason } => json!({
                        "kind": "unsupported",
                        "reason": reason,
                    }),
                };
                if let Some(obj) = outcome_json.as_object_mut() {
                    let notice_val = match serde_json::to_value(&rich.pan_notice) {
                        Ok(v) => v,
                        Err(err) => {
                            return json_error(format!("serialize pan_notice failed: {err}"));
                        }
                    };
                    let options_val = match serde_json::to_value(&rich.quality_options) {
                        Ok(v) => v,
                        Err(err) => {
                            return json_error(format!("serialize quality_options failed: {err}"));
                        }
                    };
                    obj.insert("pan_notice".to_string(), notice_val);
                    obj.insert("quality_options".to_string(), options_val);
                    obj.insert("pan".to_string(), json!(rich.pan));
                }
                into_c_string(json!({ "ok": true, "outcome": outcome_json }).to_string())
            }
            Err(err) => json_error(err.to_string()),
        }
    })
}
