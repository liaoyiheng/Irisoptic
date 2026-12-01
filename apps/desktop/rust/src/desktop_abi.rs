use std::ffi::{CString, c_char, c_void};

use iris_model::{EpisodeItem, PlayLine};
use serde::Deserialize;
use serde_json::{Value, json};

use crate::vod_abi::format_search_entry;
use crate::{
    BridgeHandle, c_str_to_string, catch_ffi_string, handle_ref, into_c_string,
    iris_bridge_free_string, json_error, now_millis,
};

pub type SiteSearchCallback = extern "C" fn(user_data: *mut c_void, item_json: *const c_char);

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_free_string(ptr: *mut c_char) {
    iris_bridge_free_string(ptr);
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_douban_recommendations(
    handle: *mut BridgeHandle,
    category_utf8: *const c_char,
    page: u32,
) -> *mut c_char {
    catch_ffi_string(|| {
        let bridge = match handle_ref(handle) {
            Ok(b) => b,
            Err(err) => return json_error(err),
        };
        let category = if category_utf8.is_null() {
            "all".to_string()
        } else {
            match c_str_to_string(category_utf8, "category_utf8") {
                Ok(v) => v,
                Err(err) => return json_error(err),
            }
        };

        let page_num = page.max(1);
        match bridge
            .runtime
            .block_on(bridge.core.douban_recommendations(&category, page_num))
        {
            Ok(data) => {
                let has_more = match data.page_count {
                    Some(total) => data.page < total,
                    None => !data.items.is_empty(),
                };
                into_c_string(
                    json!({
                        "ok": true,
                        "data": {
                            "page": data.page,
                            "page_count": data.page_count,
                            "items": data.items,
                            "has_more": has_more,
                        },
                    })
                    .to_string(),
                )
            }
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_get_home_recommend_mode(handle: *mut BridgeHandle) -> *mut c_char {
    catch_ffi_string(|| {
        let bridge = match handle_ref(handle) {
            Ok(b) => b,
            Err(err) => return json_error(err),
        };
        match bridge.core.get_home_recommend_mode() {
            Ok(mode) => into_c_string(json!({ "ok": true, "data": mode }).to_string()),
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_set_home_recommend_mode(
    handle: *mut BridgeHandle,
    mode_utf8: *const c_char,
) -> *mut c_char {
    catch_ffi_string(|| {
        let bridge = match handle_ref(handle) {
            Ok(b) => b,
            Err(err) => return json_error(err),
        };
        let mode = match c_str_to_string(mode_utf8, "mode_utf8") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        match bridge.core.set_home_recommend_mode(&mode) {
            Ok(()) => into_c_string(json!({ "ok": true, "data": true }).to_string()),
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_list_search_history(
    handle: *mut BridgeHandle,
    limit: u32,
) -> *mut c_char {
    catch_ffi_string(|| {
        let bridge = match handle_ref(handle) {
            Ok(b) => b,
            Err(err) => return json_error(err),
        };
        let effective = if limit == 0 { 12 } else { limit };
        match bridge.core.list_search_history(effective) {
            Ok(items) => into_c_string(json!({ "ok": true, "data": items }).to_string()),
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_clear_search_history(handle: *mut BridgeHandle) -> *mut c_char {
    catch_ffi_string(|| {
        let bridge = match handle_ref(handle) {
            Ok(b) => b,
            Err(err) => return json_error(err),
        };
        match bridge.core.clear_search_history() {
            Ok(()) => into_c_string(json!({ "ok": true, "data": true }).to_string()),
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_search_active_sites_stream(
    handle: *mut BridgeHandle,
    keyword_utf8: *const c_char,
    now_ms: i64,
    on_site_cb: Option<SiteSearchCallback>,
    user_data: *mut c_void,
) -> *mut c_char {
    catch_ffi_string(|| {
        let bridge = match handle_ref(handle) {
            Ok(b) => b,
            Err(err) => return json_error(err),
        };
        let keyword = match c_str_to_string(keyword_utf8, "keyword_utf8") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        let effective_now_ms = if now_ms <= 0 { now_millis() } else { now_ms };

        let result = bridge.runtime.block_on(
            bridge
                .core
                .search_active_sites_streaming(&keyword, effective_now_ms, |site, status| {
                    if let Some(cb) = on_site_cb {
                        let text = format_search_entry(&site, &status).to_string();
                        let sanitized = if text.as_bytes().contains(&0) {
                            text.replace('\0', "")
                        } else {
                            text
                        };
                        if let Ok(cstr) = CString::new(sanitized) {
                            cb(user_data, cstr.as_ptr());
                        }
                    }
                }),
        );

        match result {
            Ok(entries) => {
                let results: Vec<Value> = entries
                    .iter()
                    .map(|(site, status)| format_search_entry(site, status))
                    .collect();
                into_c_string(json!({ "ok": true, "data": results }).to_string())
            }
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_strip_m3u8_ads(
    playlist_utf8: *const c_char,
    base_url_utf8: *const c_char,
) -> *mut c_char {
    catch_ffi_string(|| {
        let playlist = match c_str_to_string(playlist_utf8, "playlist_utf8") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        let base_url = if base_url_utf8.is_null() {
            String::new()
        } else {
            match c_str_to_string(base_url_utf8, "base_url_utf8") {
                Ok(v) => v,
                Err(err) => return json_error(err),
            }
        };
        let res = iris_probe::strip_m3u8_ads(&playlist, &base_url);
        let best_variant_url = if res.is_master {
            iris_probe::select_best_variant_url(&playlist, &base_url)
        } else {
            None
        };
        into_c_string(
            json!({
                "ok": true,
                "data": {
                    "cleaned_playlist": res.cleaned_playlist,
                    "removed_segments": res.removed_segments,
                    "removed_duration_secs": res.removed_duration_secs,
                    "is_master": res.is_master,
                    "best_variant_url": best_variant_url,
                }
            })
            .to_string(),
        )
    })
}

#[derive(Deserialize)]
struct ProbeEpisodeInput {
    #[serde(default)]
    key: String,
    #[serde(default)]
    name: String,
    #[serde(default)]
    token: String,
}

#[derive(Deserialize)]
struct ProbeLineInput {
    #[serde(default)]
    key: String,
    #[serde(default)]
    name: String,
    #[serde(default)]
    episodes: Vec<ProbeEpisodeInput>,
}

fn optional_c_str(ptr: *const c_char, field_name: &str) -> Result<Option<String>, String> {
    if ptr.is_null() {
        return Ok(None);
    }
    let text = c_str_to_string(ptr, field_name)?;
    let trimmed = text.trim();
    if trimmed.is_empty() {
        Ok(None)
    } else {
        Ok(Some(trimmed.to_string()))
    }
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_probe_play_lines(
    handle: *mut BridgeHandle,
    lines_json_utf8: *const c_char,
    max_lines: u32,
) -> *mut c_char {
    catch_ffi_string(|| {
        let bridge = match handle_ref(handle) {
            Ok(b) => b,
            Err(err) => return json_error(err),
        };
        let raw_json = match c_str_to_string(lines_json_utf8, "lines_json_utf8") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        let inputs: Vec<ProbeLineInput> = match serde_json::from_str(&raw_json) {
            Ok(v) => v,
            Err(err) => return json_error(format!("invalid lines_json_utf8: {err}")),
        };
        let lines: Vec<PlayLine> = inputs
            .into_iter()
            .enumerate()
            .map(|(idx, line)| {
                let name = if line.name.is_empty() {
                    if line.key.is_empty() {
                        format!("line_{idx}")
                    } else {
                        line.key.clone()
                    }
                } else {
                    line.name
                };
                let key = if line.key.is_empty() {
                    name.clone()
                } else {
                    line.key
                };
                let episodes = line
                    .episodes
                    .into_iter()
                    .enumerate()
                    .map(|(eidx, ep)| EpisodeItem {
                        key: if ep.key.is_empty() {
                            format!("{key}#{}", eidx + 1)
                        } else {
                            ep.key
                        },
                        name: if ep.name.is_empty() {
                            format!("{}", eidx + 1)
                        } else {
                            ep.name
                        },
                        token: ep.token,
                    })
                    .collect();
                PlayLine {
                    key,
                    name,
                    episodes,
                }
            })
            .collect();

        let effective_max = if max_lines == 0 {
            iris_core::DEFAULT_PROBE_MAX_LINES
        } else {
            max_lines as usize
        };
        let statuses = bridge
            .runtime
            .block_on(bridge.core.probe_play_lines(&lines, effective_max));
        into_c_string(json!({ "ok": true, "data": statuses }).to_string())
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_fetch_danmaku(
    handle: *mut BridgeHandle,
    title_utf8: *const c_char,
    episode_name_utf8: *const c_char,
    year_utf8: *const c_char,
    direct_url_utf8: *const c_char,
) -> *mut c_char {
    catch_ffi_string(|| {
        let bridge = match handle_ref(handle) {
            Ok(b) => b,
            Err(err) => return json_error(err),
        };
        let title = match optional_c_str(title_utf8, "title_utf8") {
            Ok(v) => v.unwrap_or_default(),
            Err(err) => return json_error(err),
        };
        let episode_name = match optional_c_str(episode_name_utf8, "episode_name_utf8") {
            Ok(v) => v.unwrap_or_default(),
            Err(err) => return json_error(err),
        };
        let year = match optional_c_str(year_utf8, "year_utf8") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };
        let direct_url = match optional_c_str(direct_url_utf8, "direct_url_utf8") {
            Ok(v) => v,
            Err(err) => return json_error(err),
        };

        match bridge.runtime.block_on(bridge.core.fetch_danmaku(
            &title,
            &episode_name,
            year.as_deref(),
            direct_url.as_deref(),
        )) {
            Ok(items) => into_c_string(json!({ "ok": true, "data": items }).to_string()),
            Err(err) => json_error(err.to_string()),
        }
    })
}

#[cfg(test)]
mod tests {
    use std::ffi::{CStr, CString};
    use std::sync::Mutex;

    use serde_json::Value;

    use super::*;
    use crate::{
        iris_bridge_active_sites_json, iris_bridge_create, iris_bridge_destroy,
        iris_bridge_import_and_activate_json,
    };

    fn take_json(ptr: *mut c_char) -> Value {
        assert!(!ptr.is_null());
        let text = unsafe { CStr::from_ptr(ptr) }
            .to_str()
            .expect("valid UTF-8")
            .to_string();
        iris_desktop_free_string(ptr);
        serde_json::from_str(&text).expect("valid JSON")
    }

    #[test]
    fn desktop_abi_home_recommend_mode_roundtrip_and_validation() {
        let handle = iris_bridge_create(std::ptr::null());
        assert!(!handle.is_null());

        let initial = take_json(iris_desktop_get_home_recommend_mode(handle));
        assert_eq!(initial["ok"], true);
        assert_eq!(initial["data"], "douban");

        let site_mode = CString::new("site").unwrap();
        let set_res = take_json(iris_desktop_set_home_recommend_mode(
            handle,
            site_mode.as_ptr(),
        ));
        assert_eq!(set_res["ok"], true);
        assert_eq!(set_res["data"], true);

        let updated = take_json(iris_desktop_get_home_recommend_mode(handle));
        assert_eq!(updated["ok"], true);
        assert_eq!(updated["data"], "site");

        let bad_mode = CString::new("invalid").unwrap();
        let err_res = take_json(iris_desktop_set_home_recommend_mode(
            handle,
            bad_mode.as_ptr(),
        ));
        assert_eq!(err_res["ok"], false);

        let null_res = take_json(iris_desktop_set_home_recommend_mode(
            handle,
            std::ptr::null(),
        ));
        assert_eq!(null_res["ok"], false);

        iris_bridge_destroy(handle);
    }

    #[test]
    fn desktop_abi_douban_rejects_invalid_category_and_null_handle() {
        let null_res = take_json(iris_desktop_douban_recommendations(
            std::ptr::null_mut(),
            std::ptr::null(),
            1,
        ));
        assert_eq!(null_res["ok"], false);

        let handle = iris_bridge_create(std::ptr::null());
        assert!(!handle.is_null());

        let bad_cat = CString::new("unknown_cat").unwrap();
        let bad_res = take_json(iris_desktop_douban_recommendations(
            handle,
            bad_cat.as_ptr(),
            1,
        ));
        assert_eq!(bad_res["ok"], false);

        iris_bridge_destroy(handle);
    }

    extern "C" fn collect_stream_item(user_data: *mut c_void, item_json: *const c_char) {
        assert!(!user_data.is_null());
        assert!(!item_json.is_null());
        let bucket = unsafe { &*(user_data as *const Mutex<Vec<Value>>) };
        let text = unsafe { CStr::from_ptr(item_json) }
            .to_str()
            .expect("valid UTF-8");
        let parsed: Value = serde_json::from_str(text).expect("valid JSON");
        bucket.lock().unwrap().push(parsed);
    }

    #[test]
    fn desktop_abi_streaming_search_callbacks_history_and_site_descriptor_fields() {
        let handle = iris_bridge_create(std::ptr::null());
        assert!(!handle.is_null());

        let cfg_id = CString::new("cfg-stream").unwrap();
        let name = CString::new("Stream Test").unwrap();
        let src_url = CString::new("file:///stream.json").unwrap();
        let raw_text = CString::new(
            r#"{
                "sites": [
                    {
                        "key": "unsupported_site",
                        "name": "Unsupported Site",
                        "type": 99,
                        "api": "custom_proto",
                        "searchable": 1,
                        "quickSearch": 1,
                        "filterable": 1
                    }
                ]
            }"#,
        )
        .unwrap();

        let import_res = take_json(iris_bridge_import_and_activate_json(
            handle,
            cfg_id.as_ptr(),
            name.as_ptr(),
            src_url.as_ptr(),
            raw_text.as_ptr(),
        ));
        assert_eq!(import_res["ok"], true);

        let active = take_json(iris_bridge_active_sites_json(handle));
        let site0 = &active["sites"][0];
        for field in [
            "filterable",
            "searchable",
            "quick_search",
            "enabled",
            "protocol",
            "key",
            "name",
        ] {
            assert!(
                !site0[field].is_null(),
                "expected SiteDescriptor field '{field}' to be present"
            );
        }

        let streamed: Mutex<Vec<Value>> = Mutex::new(Vec::new());
        let kw = CString::new("星际穿越").unwrap();
        let stream_res = take_json(iris_desktop_search_active_sites_stream(
            handle,
            kw.as_ptr(),
            1_700_000_000_000,
            Some(collect_stream_item),
            &streamed as *const Mutex<Vec<Value>> as *mut c_void,
        ));
        assert_eq!(stream_res["ok"], true);
        let final_arr = stream_res["data"].as_array().expect("data array");
        assert_eq!(final_arr.len(), 1);
        assert_eq!(final_arr[0]["site"]["key"], "unsupported_site");
        assert_eq!(final_arr[0]["status"], "failed");

        let cb_items = streamed.lock().unwrap();
        assert_eq!(cb_items.len(), 1);
        assert_eq!(cb_items[0], final_arr[0]);

        let hist = take_json(iris_desktop_list_search_history(handle, 12));
        assert_eq!(hist["ok"], true);
        assert_eq!(hist["data"], json!(["星际穿越"]));

        let cleared = take_json(iris_desktop_clear_search_history(handle));
        assert_eq!(cleared["ok"], true);
        assert_eq!(cleared["data"], true);

        let hist_after = take_json(iris_desktop_list_search_history(handle, 12));
        assert_eq!(hist_after["ok"], true);
        assert_eq!(hist_after["data"], json!([]));

        iris_bridge_destroy(handle);
    }

    #[test]
    fn desktop_abi_probe_play_lines_and_fetch_danmaku_work_end_to_end() {
        use std::io::{Read, Write};
        use std::net::TcpListener;

        let listener = TcpListener::bind("127.0.0.1:0").expect("bind local listener");
        let addr = listener.local_addr().expect("local addr");
        let server = std::thread::spawn(move || {
            for _ in 0..3 {
                let Ok((mut stream, _)) = listener.accept() else { break };
                let mut buf = [0u8; 2048];
                let n = stream.read(&mut buf).unwrap_or(0);
                let req = String::from_utf8_lossy(&buf[..n]);
                let (status, body) = if req.starts_with("GET /ok.m3u8 ") {
                    ("206 Partial Content", "#EXTM3U\n#EXTINF:5,\nseg.ts\n")
                } else if req.starts_with("GET /bad.m3u8 ") {
                    ("502 Bad Gateway", "bad")
                } else if req.starts_with("GET /dm.xml ") {
                    ("200 OK", r#"<i><d p="1.5,5,25,16711680">桌面弹幕</d></i>"#)
                } else {
                    ("404 Not Found", "")
                };
                let resp = format!(
                    "HTTP/1.1 {status}\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}",
                    body.len()
                );
                let _ = stream.write_all(resp.as_bytes());
            }
        });

        let handle = iris_bridge_create(std::ptr::null());
        assert!(!handle.is_null());

        let lines_json = CString::new(
            json!([
                { "key": "l1", "name": "直链快线", "episodes": [{ "token": format!("http://{addr}/ok.m3u8") }] },
                { "key": "l2", "episodes": [{ "token": format!("http://{addr}/bad.m3u8") }] },
                { "name": "爬虫线", "episodes": [{ "token": "spider_id_99" }] }
            ])
            .to_string(),
        )
        .unwrap();
        let probe_res = take_json(iris_desktop_probe_play_lines(handle, lines_json.as_ptr(), 0));
        assert_eq!(probe_res["ok"], true);
        let arr = probe_res["data"].as_array().expect("probe data array");
        assert_eq!(arr.len(), 3);
        assert_eq!(arr[0]["line_key"], "l1");
        assert_eq!(arr[0]["status"], "ok");
        assert_eq!(arr[1]["line_key"], "l2");
        assert_eq!(arr[1]["status"], "failed");
        assert_eq!(arr[2]["line_name"], "爬虫线");
        assert_eq!(arr[2]["status"], "unknown");

        let dm_url = CString::new(format!("http://{addr}/dm.xml")).unwrap();
        let dm_res = take_json(iris_desktop_fetch_danmaku(
            handle,
            std::ptr::null(),
            std::ptr::null(),
            std::ptr::null(),
            dm_url.as_ptr(),
        ));
        assert_eq!(dm_res["ok"], true);
        let items = dm_res["data"].as_array().expect("danmaku array");
        assert_eq!(items.len(), 1);
        assert_eq!(items[0]["time_ms"], 1500);
        assert_eq!(items[0]["text"], "桌面弹幕");

        let null_res = take_json(iris_desktop_probe_play_lines(
            std::ptr::null_mut(),
            lines_json.as_ptr(),
            6,
        ));
        assert_eq!(null_res["ok"], false);

        iris_bridge_destroy(handle);
        let _ = server.join();
    }
}
