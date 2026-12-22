use serde_json::{Value, json};

use crate::IrisCore;

async fn call(core: &IrisCore, method: &str, params: Value) -> Value {
    serde_json::from_str(&core.call_json(method, &params.to_string()).await).unwrap()
}

#[tokio::test]
async fn library_collections_settings_and_search_history_survive_backup_round_trip() {
    let directory = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(directory.path().to_owned()).unwrap();
    for (key, value) in [
        ("glassTransparency", "1.5"),
        ("catalogPreferences", r#"{"language":"en-US","region":"US","certification":"PG-13","includeAdult":true}"#),
        ("liveDanmakuBlocklist", r#"["spoiler","spam"]"#),
    ] {
        let saved = call(&core, "settings.set", json!({"key":key,"value":value})).await;
        assert_eq!(saved["ok"], true, "{saved}");
    }
    call(&core, "catalog.set_bangumi_config", json!({"imageBase":"https://img.example.invalid"})).await;
    call(&core, "library.follow_anchor", json!({"platform":"bilibili","roomId":"123","anchorName":"Anchor","avatar":"https://img.example.invalid/a.png?token=secret","title":"Live"})).await;
    call(&core, "library.favorite_channel", json!({"channelId":"cctv1","name":"CCTV 1","group":"News","logo":"https://img.example.invalid/logo.png","url":"https://tv.example.invalid/live?token=secret"})).await;
    call(&core, "library.add_search_history", json!({"keyword":"night train"})).await;

    let backup = call(&core, "backup.export", json!({})).await;
    assert_eq!(backup["ok"], true, "{backup}");
    let payload = backup["data"].clone();
    assert_eq!(payload["settings"]["glassTransparency"], 1.0);
    assert!(payload["settings"]["bangumiConfig"].is_object());
    assert_eq!(payload["settings"]["followedAnchors"][0]["avatar"], "https://img.example.invalid/a.png");
    assert_eq!(payload["settings"]["favoriteChannels"][0]["url"], "https://tv.example.invalid/live");
    assert!(payload["settings"].get("playbackSpeed").is_none());
    assert!(payload["settings"].to_string().find("secret").is_none());

    call(&core, "library.unfollow_anchor", json!({"platform":"bilibili","roomId":"123"})).await;
    call(&core, "library.unfavorite_channel", json!({"channelId":"cctv1"})).await;
    call(&core, "library.clear_search_history", json!({})).await;
    call(&core, "settings.delete", json!({"key":"catalogPreferences"})).await;
    let mut events = core.subscribe_events();
    let restored = call(&core, "backup.import", json!({"payload":payload.to_string(),"overwriteExisting":true})).await;
    assert_eq!(restored["ok"], true, "{restored}");
    assert_eq!(restored["data"]["settingsWritten"], 6);
    let notifications: Vec<Value> = std::iter::from_fn(|| events.try_recv().ok())
        .map(|event| serde_json::from_str(&event).unwrap())
        .collect();
    for collection in ["followed_anchors", "favorite_channels"] {
        assert!(notifications.contains(&json!({"kind":"library_changed","collection":collection})), "{notifications:?}");
    }
    assert_eq!(call(&core, "library.followed_anchors", json!({})).await["data"]["items"].as_array().unwrap().len(), 1);
    assert_eq!(call(&core, "library.favorite_channels", json!({})).await["data"]["items"].as_array().unwrap().len(), 1);
    assert_eq!(call(&core, "library.search_history", json!({})).await["data"]["items"][0]["keyword"], "night train");
    let transparency = call(&core, "settings.get", json!({"key":"glassTransparency"})).await;
    assert_eq!(transparency["data"]["value"].as_str().unwrap().parse::<f64>().unwrap(), 1.0);
    assert!(call(&core, "settings.get", json!({"key":"catalogPreferences"})).await["data"]["value"].as_str().unwrap().contains("en-US"));
}

#[tokio::test]
async fn catalog_preferences_require_the_stable_fields_and_glass_value_is_clamped() {
    let directory = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(directory.path().to_owned()).unwrap();
    let clamped = call(&core, "settings.set", json!({"key":"glassTransparency","value":"-2"})).await;
    assert_eq!(clamped["data"]["value"], "0");
    let invalid = call(&core, "settings.set", json!({"key":"catalogPreferences","value":"{}"})).await;
    assert_eq!(invalid["ok"], false);
}
