use serde_json::{Value, json};

use crate::IrisCore;

async fn call(core: &IrisCore, method: &str, params: Value) -> Value {
    serde_json::from_str(&core.call_json(method, &params.to_string()).await).unwrap()
}

#[tokio::test]
async fn live_room_exposes_line_index_and_super_chat_collection_compatibly() {
    let directory = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(directory.path().to_owned()).unwrap();
    let mut events = core.subscribe_events();
    let entered = call(&core, "live.enter_room", json!({"platform":"bilibili","roomId":"42","qualityId":"10000","lineIndex":0})).await;
    assert_eq!(entered["ok"], true, "{entered}");
    assert_eq!(entered["data"]["lineIndex"], 0);
    assert_eq!(entered["data"]["room"]["room"]["isReplay"], false);
    let event: Value = serde_json::from_str(&events.recv().await.unwrap()).unwrap();
    assert_eq!(event["kind"], "live_danmaku");
    assert!(event["messages"].is_array());
    assert!(event["items"].is_array());
    assert_eq!(event["superChats"], json!([]));

    let invalid_line = call(&core, "live.enter_room", json!({"platform":"bilibili","roomId":"42","qualityId":"10000","lineIndex":2})).await;
    assert_eq!(invalid_line["ok"], false);
}

#[tokio::test]
async fn live_danmaku_filters_saved_words_and_advertises_huya_as_unsupported() {
    let directory = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(directory.path().to_owned()).unwrap();
    core.store.set_setting("liveDanmakuBlocklist", r#"[" ROOM 42 "]"#).unwrap();
    let mut events = core.subscribe_events();
    let entered = call(&core, "live.enter_room", json!({"platform":"bilibili","roomId":"42"})).await;
    assert_eq!(entered["ok"], true, "{entered}");
    assert!(entered["data"]["danmakuError"].is_null());
    assert!(matches!(events.try_recv(), Err(tokio::sync::broadcast::error::TryRecvError::Empty)));

    let platforms = call(&core, "live.platforms", json!({})).await;
    for (id, expected) in [("bilibili", true), ("huya", false), ("douyu", true)] {
        let platform = platforms["data"]["platforms"].as_array().unwrap().iter()
            .find(|platform| platform["id"] == id).unwrap();
        assert_eq!(platform["canReadDanmaku"], expected, "{platform}");
    }
}
