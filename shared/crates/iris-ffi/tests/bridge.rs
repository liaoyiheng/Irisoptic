use std::{sync::mpsc, time::Duration};

use iris_ffi::{FfiEventListener, FfiIrisCore, FfiMediaKey};
use serde_json::{Value, json};

#[test]
fn preview_exports_rpc_and_search_callbacks() {
    let cache = tempfile::tempdir().unwrap();
    let ffi = FfiIrisCore::open_preview(cache.path().to_str().unwrap().into()).unwrap();
    let status = ffi.call_json("core.status".into(), "{}".into()).unwrap();
    assert_eq!(
        serde_json::from_str::<Value>(&status).unwrap()["data"]["activePackInstalled"],
        true
    );
    let (send, receive) = mpsc::channel();
    let id = ffi
        .start_source_search(
            r#"{"query":"样本剧","siteKeys":["sample"]}"#.into(),
            Box::new(Listener(send)),
        )
        .unwrap();
    assert_eq!(
        receive.recv_timeout(Duration::from_secs(5)).unwrap()["kind"],
        "search_site_finished"
    );
    assert_eq!(
        receive.recv_timeout(Duration::from_secs(5)).unwrap(),
        json!({"kind":"search_finished","requestId":id,"outcome":"completed"})
    );
    ffi.remove_watch_history(FfiMediaKey {
        config_id: "fixture".into(),
        site_key: "a".into(),
        item_id: "item".into(),
    })
    .unwrap();
    ffi.clear_watch_history().unwrap();
}

#[test]
fn exported_playback_capture_matches_checked_fixture() {
    let cache = tempfile::tempdir().unwrap();
    let ffi = FfiIrisCore::open_preview(cache.path().to_str().unwrap().into()).unwrap();
    let fixture = include_str!("../../../../docs/rebuild/fixtures/playback-contract.json");
    let capture: Value =
        serde_json::from_str(&ffi.playback_contract_replay(fixture.into()).unwrap()).unwrap();
    let fixture: Value = serde_json::from_str(fixture).unwrap();
    assert_eq!(capture["initial"], fixture["initial"]);
    let expected: Vec<_> = fixture["steps"]
        .as_array()
        .unwrap()
        .iter()
        .map(|step| json!({"state":step["expected"],"commits":step["commits"]}))
        .collect();
    assert_eq!(capture["steps"], json!(expected));
}

struct Listener(mpsc::Sender<Value>);

impl FfiEventListener for Listener {
    fn on_event(&self, event_json: String) {
        let _ = self.0.send(serde_json::from_str(&event_json).unwrap());
    }
}
