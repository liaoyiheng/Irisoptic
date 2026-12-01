use std::ffi::c_char;

use iris_model::{EpisodeItem, ResolveOutcome, SiteDescriptor, SiteSearchStatus};
use serde_json::{Value, json};

use crate::{
    BridgeHandle, c_str_to_string, catch_ffi_string, handle_ref, into_c_string, json_error,
    now_millis,
};

pub(crate) fn format_search_entry(site: &SiteDescriptor, status: &SiteSearchStatus) -> Value {
    match status {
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
    }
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
        let config_id = match c_str_to_string(id, "id") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        let config_name = match c_str_to_string(name, "name") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        let source_url = match c_str_to_string(url, "url") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };

        let candidate = match bridge
            .runtime
            .block_on(bridge.core.preview_config_url(&source_url))
        {
            Ok(c) => c,
            Err(err) => return json_error(err.to_string()),
        };

        if let Err(err) =
            bridge
                .core
                .activate_config(config_id, config_name, candidate, now_millis())
        {
            return json_error(err.to_string());
        }

        match bridge.core.active_sites() {
            Ok(sites) => into_c_string(json!({ "ok": true, "sites": sites }).to_string()),
            Err(err) => json_error(err.to_string()),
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
            .block_on(bridge.core.site_detail(&site_key, &item_id))
        {
            Ok(detail) => into_c_string(json!({ "ok": true, "detail": detail }).to_string()),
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
                    .map(|(site, status)| format_search_entry(site, status))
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
                .resolve_episode(&site_key, &item_id, &line_key, &episode),
        ) {
            Ok(ResolveOutcome::Direct(req)) => into_c_string(
                json!({
                    "ok": true,
                    "outcome": {
                        "kind": "direct",
                        "url": req.url,
                        "headers": req.headers,
                        "start_position_ms": req.start_position_ms,
                        "format_hint": req.format_hint,
                        "play_request": req,
                    }
                })
                .to_string(),
            ),
            Ok(ResolveOutcome::NeedsParser { raw_url, headers }) => into_c_string(
                json!({ "ok": true, "outcome": { "kind": "needs_parser", "raw_url": raw_url, "headers": headers } })
                    .to_string(),
            ),
            Ok(ResolveOutcome::Unsupported { reason }) => into_c_string(
                json!({ "ok": true, "outcome": { "kind": "unsupported", "reason": reason } })
                    .to_string(),
            ),
            Err(err) => json_error(err.to_string()),
        }
    })
}
