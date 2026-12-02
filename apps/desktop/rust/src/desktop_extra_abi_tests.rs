use std::ffi::{CStr, CString};
use std::io::{Read, Write};
use std::net::TcpListener;

use serde_json::Value;

use super::*;
use crate::{
    iris_bridge_create, iris_bridge_destroy, iris_bridge_export_backup_json,
    iris_bridge_import_and_activate_json, iris_bridge_list_watch_history_json,
    iris_bridge_save_watch_history_json, iris_desktop_free_string,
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
fn extra_abi_configs_meta_settings_skip_backup_and_history_delete() {
    let handle = iris_bridge_create(std::ptr::null());
    assert!(!handle.is_null());

    let legacy_id = CString::new("desktop-active-config").unwrap();
    let name1 = CString::new("Repo One").unwrap();
    let url1 = CString::new("https://repo.example.invalid/one.json").unwrap();
    let raw1 = CString::new(r#"{
        "sites": [{"key": "s1", "name": "Site 1", "type": 1, "api": "https://s1.invalid/api"}],
        "lives": [{"name": "IPTV-1", "url": "https://live.invalid/1.m3u"}],
        "parses": [{"name": "P1", "type": 1, "url": "https://jx.invalid/api?url="}]
    }"#).unwrap();
    let imp1 = take_json(iris_bridge_import_and_activate_json(
        handle, legacy_id.as_ptr(), name1.as_ptr(), url1.as_ptr(), raw1.as_ptr(),
    ));
    assert_eq!(imp1["ok"], true);
    let cfg1_id = imp1["config_id"].as_str().expect("cfg1_id").to_string();
    assert!(cfg1_id.starts_with("cfg-"));
    assert_eq!(imp1["lives"].as_array().unwrap().len(), 1);
    assert_eq!(imp1["parsers"].as_array().unwrap().len(), 1);

    let name2 = CString::new("Repo Two").unwrap();
    let url2 = CString::new("https://repo.example.invalid/two.json").unwrap();
    let raw2 = CString::new(r#"{
        "sites": [
            {"key": "s2a", "name": "Site 2A", "type": 1, "api": "https://s2a.invalid/api"},
            {"key": "s2b", "name": "Site 2B", "type": 1, "api": "https://s2b.invalid/api"}
        ]
    }"#).unwrap();
    let imp2 = take_json(iris_bridge_import_and_activate_json(
        handle, legacy_id.as_ptr(), name2.as_ptr(), url2.as_ptr(), raw2.as_ptr(),
    ));
    assert_eq!(imp2["ok"], true);
    let cfg2_id = imp2["config_id"].as_str().expect("cfg2_id").to_string();
    assert_ne!(cfg1_id, cfg2_id);

    let list = take_json(iris_desktop_list_configs(handle));
    assert_eq!(list["ok"], true);
    assert_eq!(list["data"].as_array().unwrap().len(), 2);

    let c_cfg1 = CString::new(cfg1_id.as_str()).unwrap();
    let switched = take_json(iris_desktop_set_active_config(handle, c_cfg1.as_ptr()));
    assert_eq!(switched["ok"], true);
    assert_eq!(switched["data"]["config_id"], cfg1_id);
    assert_eq!(switched["data"]["sites"].as_array().unwrap().len(), 1);

    let meta = take_json(iris_desktop_get_active_config_meta(handle));
    assert_eq!(meta["ok"], true);
    assert_eq!(meta["data"]["config_id"], cfg1_id);
    assert_eq!(meta["data"]["lives"][0]["name"], "IPTV-1");
    assert_eq!(meta["data"]["parsers"][0]["name"], "P1");

    let k = CString::new("desktop.theme").unwrap();
    let v = CString::new("oled-dark").unwrap();
    assert_eq!(take_json(iris_desktop_set_setting(handle, k.as_ptr(), v.as_ptr()))["data"], true);
    assert_eq!(take_json(iris_desktop_get_setting(handle, k.as_ptr()))["data"], "oled-dark");

    let sk = CString::new("s1").unwrap();
    let item = CString::new("ep-42").unwrap();
    assert!(take_json(iris_desktop_get_skip_intro_outro(handle, sk.as_ptr(), item.as_ptr()))["data"].is_null());
    assert_eq!(take_json(iris_desktop_set_skip_intro_outro(handle, sk.as_ptr(), item.as_ptr(), 90_000, 120_000))["data"], true);
    let skip = take_json(iris_desktop_get_skip_intro_outro(handle, sk.as_ptr(), item.as_ptr()));
    assert_eq!(skip["data"], json!({ "intro_ms": 90_000, "outro_ms": 120_000 }));
    assert_eq!(take_json(iris_desktop_set_skip_intro_outro(handle, sk.as_ptr(), item.as_ptr(), -1, 0))["ok"], false);

    let rec = CString::new(json!({
        "media_key": { "config_id": cfg1_id, "site_key": "s1", "item_id": "ep-42" },
        "title": "Test Show", "poster_url": null, "line_key": "l1",
        "episode_key": "e1", "episode_name": "E1", "position_ms": 5000, "duration_ms": 60000, "updated_at_ms": 100
    }).to_string()).unwrap();
    assert_eq!(take_json(iris_bridge_save_watch_history_json(handle, rec.as_ptr()))["ok"], true);
    let backup = take_json(iris_bridge_export_backup_json(handle));
    let backup_str = CString::new(backup["backup"].as_str().unwrap()).unwrap();
    assert_eq!(take_json(iris_desktop_delete_watch_history(handle, sk.as_ptr(), item.as_ptr()))["data"], true);
    assert!(take_json(iris_bridge_list_watch_history_json(handle, 20))["history"].as_array().unwrap().is_empty());

    let restored = take_json(iris_desktop_restore_backup_json(handle, backup_str.as_ptr(), 1));
    assert_eq!(restored["ok"], true);
    assert_eq!(restored["data"]["history_restored"], 1);
    assert_eq!(take_json(iris_bridge_list_watch_history_json(handle, 20))["history"].as_array().unwrap().len(), 1);

    // Blank credential keys fail cleanly without touching Windows Credential Manager.
    let blank = CString::new("  ").unwrap();
    let sec = CString::new("secret").unwrap();
    assert_eq!(take_json(iris_desktop_save_credential(blank.as_ptr(), sec.as_ptr()))["ok"], false);
    assert_eq!(take_json(iris_desktop_get_credential(blank.as_ptr()))["ok"], false);
    assert_eq!(take_json(iris_desktop_delete_credential(blank.as_ptr()))["ok"], false);

    iris_bridge_destroy(handle);
}

#[test]
fn extra_abi_live_xmltv_and_site_benchmark_work_with_local_http() {
    let listener = TcpListener::bind("127.0.0.1:0").expect("bind listener");
    let addr = listener.local_addr().expect("local addr");
    let server = std::thread::spawn(move || {
        for _ in 0..4 {
            let Ok((mut stream, _)) = listener.accept() else { break };
            let mut buf = [0u8; 1024];
            let n = stream.read(&mut buf).unwrap_or(0);
            let req = String::from_utf8_lossy(&buf[..n]);
            let (status, body) = if req.starts_with("GET /live.m3u ") {
                ("200 OK", "#EXTM3U\n#EXTINF:-1 tvg-id=\"cctv1\" tvg-logo=\"https://img/1.png\" group-title=\"央视\",CCTV-1\nhttps://stream.invalid/cctv1.m3u8\n")
            } else if req.starts_with("GET /epg.xml ") {
                ("200 OK", r#"<tv><channel id="cctv1"><display-name>CCTV-1</display-name></channel><programme channel="cctv1" start="20261130190000 +0800" stop="20261130193000 +0800"><title>新闻联播</title></programme></tv>"#)
            } else if req.starts_with("GET /ok_api ") {
                ("200 OK", r#"{"list":[]}"#)
            } else {
                ("503 Service Unavailable", "down")
            };
            let resp = format!("HTTP/1.1 {status}\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}", body.len());
            let _ = stream.write_all(resp.as_bytes());
        }
    });

    let handle = iris_bridge_create(std::ptr::null());
    assert!(!handle.is_null());

    let m3u_url = CString::new(format!("http://{addr}/live.m3u")).unwrap();
    let live_res = take_json(iris_desktop_parse_live_playlist(handle, m3u_url.as_ptr()));
    assert_eq!(live_res["ok"], true);
    assert_eq!(live_res["data"][0]["name"], "央视");
    assert_eq!(live_res["data"][0]["channels"][0]["name"], "CCTV-1");
    assert_eq!(live_res["data"][0]["channels"][0]["epg_id"], "cctv1");
    assert_eq!(live_res["data"][0]["channels"][0]["logo"], "https://img/1.png");
    assert_eq!(live_res["data"][0]["channels"][0]["urls"], json!(["https://stream.invalid/cctv1.m3u8"]));

    let epg_url = CString::new(format!("http://{addr}/epg.xml")).unwrap();
    let epg_res = take_json(iris_desktop_parse_xmltv_guide(handle, epg_url.as_ptr()));
    assert_eq!(epg_res["ok"], true);
    assert_eq!(epg_res["data"]["channels"][0]["id"], "cctv1");
    assert_eq!(epg_res["data"]["programs"][0]["title"], "新闻联播");

    let cfg_id = CString::new("cfg-bench").unwrap();
    let name = CString::new("Bench").unwrap();
    let src = CString::new("file:///bench.json").unwrap();
    let raw = CString::new(json!({
        "sites": [
            { "key": "fast", "name": "Fast", "type": 1, "api": format!("http://{addr}/ok_api") },
            { "key": "down", "name": "Down", "type": 1, "api": format!("http://{addr}/fail_api") }
        ]
    }).to_string()).unwrap();
    assert_eq!(take_json(iris_bridge_import_and_activate_json(
        handle, cfg_id.as_ptr(), name.as_ptr(), src.as_ptr(), raw.as_ptr()
    ))["ok"], true);

    let bench = take_json(iris_desktop_benchmark_sites(handle));
    assert_eq!(bench["ok"], true);
    let arr = bench["data"].as_array().expect("bench array");
    assert_eq!(arr.len(), 2);
    assert_eq!(arr[0]["site_key"], "fast");
    assert_eq!(arr[0]["ok"], true);
    assert!(arr[0]["bars"].as_u64().unwrap() >= 2);
    assert_eq!(arr[1]["site_key"], "down");
    assert_eq!(arr[1]["ok"], false);
    assert_eq!(arr[1]["bars"], 0);
    assert_eq!(arr[1]["status"], "err");

    iris_bridge_destroy(handle);
    let _ = server.join();
}
