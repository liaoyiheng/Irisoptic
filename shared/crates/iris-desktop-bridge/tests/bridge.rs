use std::{
    ffi::{CStr, CString, c_char, c_void},
    sync::mpsc,
    time::Duration,
};

use iris_desktop_bridge::*;
use serde_json::{Value, json};

#[test]
fn c_bridge_lifecycle_and_stream() {
    let cache = tempfile::tempdir().unwrap();
    let path = CString::new(cache.path().to_str().unwrap()).unwrap();
    unsafe {
        let memory = iris_bridge_create(c"".as_ptr(), path.as_ptr());
        assert!(!memory.is_null());
        assert_eq!(
            rpc(memory, c"core.status", json!({}))["data"]["dbMode"],
            "memory"
        );
        iris_bridge_destroy(memory);
        let handle = iris_bridge_create_preview(path.as_ptr());
        assert!(!handle.is_null());
        let (send, receive) = mpsc::channel::<Value>();
        let params = CString::new(r#"{"query":"样本剧","siteKeys":["sample"]}"#).unwrap();
        let user_data = std::ptr::from_ref(&send).cast_mut().cast::<c_void>();
        let id = iris_bridge_search_stream(handle, params.as_ptr(), Some(event), user_data);
        assert_ne!(id, 0);
        let site = receive.recv_timeout(Duration::from_secs(5)).unwrap();
        assert_eq!(site["kind"], "search_site_finished");
        assert_eq!(site["requestId"], id);
        assert_eq!(
            receive.recv_timeout(Duration::from_secs(5)).unwrap(),
            json!({"kind":"search_finished","requestId":id,"outcome":"completed"})
        );
        let sub = iris_bridge_subscribe_events(handle, Some(event), user_data);
        assert_ne!(sub, 0);
        let key = json!({"config_id":"demo","site_key":"a","item_id":"media"});
        assert_eq!(
            rpc(
                handle,
                c"library.remove_watch_history",
                json!({"mediaKey":key})
            )["data"]["deleted"],
            true
        );
        assert_eq!(
            rpc(
                handle,
                c"library.set_source_favorite",
                json!({"mediaKey":key,"desired":true,"title":"Show","posterUrl":"https://fixture.invalid/p.png?api_key=private"})
            )["ok"],
            true
        );
        assert_eq!(
            receive.recv_timeout(Duration::from_secs(5)).unwrap()["collection"],
            "source_favorites"
        );
        iris_bridge_unsubscribe_events(handle, sub);
        assert!(
            !rpc(handle, c"backup.export", json!({}))
                .to_string()
                .contains("private")
        );
        assert_eq!(
            rpc(handle, c"settings.get_auto_next", json!({}))["data"]["enabled"],
            true
        );
        iris_bridge_destroy(handle);
    }
}

#[test]
fn c_playback_capture_matches_checked_fixture() {
    let cache = tempfile::tempdir().unwrap();
    let path = CString::new(cache.path().to_str().unwrap()).unwrap();
    let fixture: Value = serde_json::from_str(include_str!(
        "../../../../docs/rebuild/fixtures/playback-contract.json"
    ))
    .unwrap();
    let capture = unsafe {
        let handle = iris_bridge_create_preview(path.as_ptr());
        assert!(!handle.is_null());
        let capture = rpc(
            handle,
            c"playback.contract_replay",
            json!({"fixture":fixture}),
        );
        iris_bridge_destroy(handle);
        capture
    };
    assert_eq!(capture["ok"], true);
    assert_eq!(capture["data"]["initial"], fixture["initial"]);
    assert_eq!(
        capture["data"]["steps"][9]["commits"],
        fixture["steps"][9]["commits"]
    );
}

unsafe fn rpc(handle: *mut BridgeHandle, method: &CStr, params: Value) -> Value {
    let params = CString::new(params.to_string()).unwrap();
    let answer = unsafe { iris_bridge_call_json(handle, method.as_ptr(), params.as_ptr()) };
    assert!(!answer.is_null());
    let value = unsafe { serde_json::from_slice(CStr::from_ptr(answer).to_bytes()) };
    unsafe { iris_bridge_free_string(answer) };
    value.unwrap()
}

extern "C" fn event(message: *const c_char, user_data: *mut c_void) {
    let send = unsafe { &*user_data.cast::<mpsc::Sender<Value>>() };
    if let Ok(message) = serde_json::from_slice(unsafe { CStr::from_ptr(message) }.to_bytes()) {
        let _ = send.send(message);
    }
}
