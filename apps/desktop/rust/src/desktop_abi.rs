use std::ffi::{CString, c_char, c_void};

use iris_model::{EpisodeItem, PlayLine, TmdbConfig};
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};

use crate::vod_abi::format_search_entry;
use crate::{
    BridgeHandle, c_str_to_string, catch_ffi_string, handle_ref, into_c_string,
    iris_bridge_free_string, json_error, now_millis,
};

pub type SiteSearchCallback = extern "C" fn(user_data: *mut c_void, item_json: *const c_char);

fn ok_json<T: Serialize>(data: &T) -> *mut c_char {
    into_c_string(json!({ "ok": true, "data": data }).to_string())
}

fn with_bridge_json<T: Serialize>(
    handle: *mut BridgeHandle,
    op: impl FnOnce(&BridgeHandle) -> Result<T, String>,
) -> *mut c_char {
    catch_ffi_string(|| {
        let bridge = match handle_ref(handle) {
            Ok(b) => b,
            Err(err) => return json_error(err),
        };
        match op(bridge) {
            Ok(data) => ok_json(&data),
            Err(err) => json_error(err),
        }
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_free_string(ptr: *mut c_char) {
    iris_bridge_free_string(ptr);
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_get_tmdb_config(handle: *mut BridgeHandle) -> *mut c_char {
    with_bridge_json(handle, |bridge| {
        bridge.core.get_tmdb_config().map_err(|e| e.to_string())
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_set_tmdb_config(
    handle: *mut BridgeHandle,
    config_json_utf8: *const c_char,
) -> *mut c_char {
    with_bridge_json(handle, |bridge| {
        let raw_json = c_str_to_string(config_json_utf8, "config_json_utf8")?;
        let config: TmdbConfig = serde_json::from_str(&raw_json)
            .map_err(|e| format!("invalid config_json_utf8: {e}"))?;
        bridge
            .core
            .set_tmdb_config(config)
            .map_err(|e| e.to_string())?;
        Ok(true)
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_test_tmdb_connection(
    handle: *mut BridgeHandle,
    config_json_utf8: *const c_char,
) -> *mut c_char {
    with_bridge_json(handle, |bridge| {
        let override_cfg: Option<TmdbConfig> = if config_json_utf8.is_null() {
            None
        } else {
            let raw_json = c_str_to_string(config_json_utf8, "config_json_utf8")?;
            let trimmed = raw_json.trim();
            if trimmed.is_empty() {
                None
            } else {
                serde_json::from_str::<Option<TmdbConfig>>(trimmed)
                    .map_err(|e| format!("invalid config_json_utf8: {e}"))?
            }
        };
        bridge
            .runtime
            .block_on(bridge.core.test_tmdb_connection(override_cfg))
            .map_err(|e| e.to_string())
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_tmdb_home_feed(handle: *mut BridgeHandle) -> *mut c_char {
    with_bridge_json(handle, |bridge| {
        bridge
            .runtime
            .block_on(bridge.core.tmdb_home_feed())
            .map_err(|e| e.to_string())
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_tmdb_detail(
    handle: *mut BridgeHandle,
    media_type_utf8: *const c_char,
    tmdb_id: u64,
) -> *mut c_char {
    with_bridge_json(handle, |bridge| {
        let media_type = c_str_to_string(media_type_utf8, "media_type_utf8")?;
        bridge
            .runtime
            .block_on(bridge.core.tmdb_detail(&media_type, tmdb_id))
            .map_err(|e| e.to_string())
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_tmdb_season_detail(
    handle: *mut BridgeHandle,
    series_id: u64,
    season_number: u32,
) -> *mut c_char {
    with_bridge_json(handle, |bridge| {
        bridge
            .runtime
            .block_on(bridge.core.tmdb_season_detail(series_id, season_number))
            .map_err(|e| e.to_string())
    })
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_desktop_tmdb_collection_detail(
    handle: *mut BridgeHandle,
    collection_id: u64,
) -> *mut c_char {
    with_bridge_json(handle, |bridge| {
        bridge
            .runtime
            .block_on(bridge.core.tmdb_collection_detail(collection_id))
            .map_err(|e| e.to_string())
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

        let result = bridge.runtime.block_on(bridge.core.search_active_sites_streaming_timed(
            &keyword,
            effective_now_ms,
            |site, status, elapsed_ms| {
                if let Some(cb) = on_site_cb {
                    let text = format_search_entry(&site, &status, elapsed_ms).to_string();
                    let sanitized = if text.as_bytes().contains(&0) {
                        text.replace('\0', "")
                    } else {
                        text
                    };
                    if let Ok(cstr) = CString::new(sanitized) {
                        cb(user_data, cstr.as_ptr());
                    }
                }
            },
        ));

        match result {
            Ok(entries) => {
                let results: Vec<Value> = entries
                    .iter()
                    .map(|(site, status, elapsed_ms)| format_search_entry(site, status, *elapsed_ms))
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
        assert_eq!(initial["data"], "tmdb");

        let off_mode = CString::new("off").unwrap();
        let set_res = take_json(iris_desktop_set_home_recommend_mode(
            handle,
            off_mode.as_ptr(),
        ));
        assert_eq!(set_res["ok"], true);
        assert_eq!(set_res["data"], true);

        let updated = take_json(iris_desktop_get_home_recommend_mode(handle));
        assert_eq!(updated["ok"], true);
        assert_eq!(updated["data"], "off");

        let legacy_site = CString::new("site").unwrap();
        let legacy_res = take_json(iris_desktop_set_home_recommend_mode(
            handle,
            legacy_site.as_ptr(),
        ));
        assert_eq!(legacy_res["ok"], true);
        let migrated = take_json(iris_desktop_get_home_recommend_mode(handle));
        assert_eq!(migrated["data"], "tmdb");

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
    fn desktop_abi_tmdb_config_and_validation() {
        assert_eq!(
            take_json(iris_desktop_get_tmdb_config(std::ptr::null_mut()))["ok"],
            false
        );
        assert_eq!(
            take_json(iris_desktop_tmdb_home_feed(std::ptr::null_mut()))["ok"],
            false
        );

        let handle = iris_bridge_create(std::ptr::null());
        assert!(!handle.is_null());

        let initial = take_json(iris_desktop_get_tmdb_config(handle));
        assert_eq!(initial["ok"], true);
        assert_eq!(initial["data"]["api_key"], "");
        assert_eq!(initial["data"]["region"], "CN");
        assert_eq!(initial["data"]["language"], "zh-CN");

        let cfg_json = CString::new(
            json!({
                "api_key": "  v3_test_key  ",
                "region": "us",
                "language": "en-US",
                "api_base_url": "https://tmdb-proxy.example/3/",
                "image_base_url": "https://img-proxy.example/t/p/"
            })
            .to_string(),
        )
        .unwrap();
        let saved = take_json(iris_desktop_set_tmdb_config(handle, cfg_json.as_ptr()));
        assert_eq!(saved["ok"], true);
        assert_eq!(saved["data"], true);

        let loaded = take_json(iris_desktop_get_tmdb_config(handle));
        assert_eq!(loaded["ok"], true);
        assert_eq!(loaded["data"]["api_key"], "v3_test_key");
        assert_eq!(loaded["data"]["region"], "US");
        assert_eq!(loaded["data"]["language"], "en-US");
        assert_eq!(loaded["data"]["api_base_url"], "https://tmdb-proxy.example/3");
        assert_eq!(
            loaded["data"]["image_base_url"],
            "https://img-proxy.example/t/p"
        );

        let empty_override = CString::new(r#"{"api_key":""}"#).unwrap();
        let test_res = take_json(iris_desktop_test_tmdb_connection(
            handle,
            empty_override.as_ptr(),
        ));
        assert_eq!(test_res["ok"], true);
        assert_eq!(test_res["data"]["ok"], false);
        assert!(
            test_res["data"]["message"]
                .as_str()
                .unwrap_or_default()
                .contains("TMDB_KEY_MISSING:")
        );

        let bad_media = CString::new("anime").unwrap();
        let bad_detail = take_json(iris_desktop_tmdb_detail(handle, bad_media.as_ptr(), 550));
        assert_eq!(bad_detail["ok"], false);

        let null_media = take_json(iris_desktop_tmdb_detail(handle, std::ptr::null(), 550));
        assert_eq!(null_media["ok"], false);

        // Clear key and verify endpoints report missing-key error cleanly.
        let clear_json = CString::new(r#"{"api_key":""}"#).unwrap();
        assert_eq!(
            take_json(iris_desktop_set_tmdb_config(handle, clear_json.as_ptr()))["ok"],
            true
        );
        let feed_missing = take_json(iris_desktop_tmdb_home_feed(handle));
        assert_eq!(feed_missing["ok"], false);
        assert!(
            feed_missing["error"]
                .as_str()
                .unwrap_or_default()
                .contains("TMDB_KEY_MISSING:")
        );
        let season_missing = take_json(iris_desktop_tmdb_season_detail(handle, 1399, 1));
        assert_eq!(season_missing["ok"], false);
        let col_missing = take_json(iris_desktop_tmdb_collection_detail(handle, 10));
        assert_eq!(col_missing["ok"], false);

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
        assert!(final_arr[0]["elapsed_ms"].as_u64().is_some());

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
