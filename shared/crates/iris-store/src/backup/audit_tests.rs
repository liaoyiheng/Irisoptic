use serde_json::{Value, json};

use super::IrisStore;

#[test]
fn preserves_local_stream_and_valid_url_history_keys() {
    let store = IrisStore::open_in_memory().unwrap();
    let backup = json!({
        "schema_version": 2,
        "exported_at_ms": 16,
        "settings": {"favoriteChannels": [
            {"channelId":"cctv1", "name":"CCTV", "url":"http://192.168.1.5/live?id=cctv1&Token=redact&%61uth=redact&profile=high%20res", "logo":"http://192.168.1.5/logo"},
            {"channelId":"news", "name":"News", "url":"udp://239.0.0.1:1234?key=redact"}
        ]},
        "watch_history": [
            history("valid", "line://primary", "https://vod.example.org/show/1?id=42"),
            history("user-info", "line://primary", "https://user:pass@vod.example.org/play"),
            history("query-creds", "https://vod.example.org/play?%61ccess_token=redact", "episode://one")
        ]
    });
    let report = store.restore_local_backup_json(&backup.to_string(), true).unwrap();
    assert_eq!(report.watch_history_written, 1);
    let exported = store.export_local_backup_json(17).unwrap();
    assert!(!exported.contains("redact"));
    let value: Value = serde_json::from_str(&exported).unwrap();
    assert_eq!(value["watch_history"][0]["line_key"], "line://primary");
    assert_eq!(value["watch_history"][0]["episode_key"], "https://vod.example.org/show/1?id=42");
    let channels = &value["settings"]["favoriteChannels"];
    assert_eq!(channels[0]["url"], "http://192.168.1.5/live?id=cctv1&profile=high%20res");
    assert!(channels[0]["logo"].is_null());
    assert_eq!(channels[1]["url"], "udp://239.0.0.1:1234");
}

fn history(id: &str, line: &str, episode: &str) -> Value {
    json!({
        "media_key":{"config_id":"pack", "site_key":"site", "item_id":id},
        "title":"Fixture", "line_key":line, "episode_key":episode, "episode_name":"One",
        "position_ms":200, "updated_at_ms":3
    })
}

#[test]
fn settings_round_trip_and_overwrite_clears_library_collections() {
    let store = IrisStore::open_in_memory().unwrap();
    let preferences = [
        ("dark_theme", "darkTheme", "false", json!(false)),
        ("reduced_motion", "reducedMotion", "true", json!(true)),
        ("tv_sound_fx_enabled", "tvSoundFxEnabled", "false", json!(false)),
        ("vod_auto_next_enabled", "vodAutoNextEnabled", "true", json!(true)),
        ("default_player_engine", "defaultPlayerEngine", "MPV", json!("MPV")),
        ("always_show_playback_info", "alwaysShowPlaybackInfo", "true", json!(true)),
        ("appearance.renderTierOverride", "renderTierOverride", "high", json!("high")),
    ];
    for (key, _, raw, _) in &preferences {
        store.set_setting(key, raw).unwrap();
    }
    store.set_setting("tmdb.config", r#"{"apiBase":"https://tmdb.example.org/3?apiKey=redact","imageBase":"https://img.example.org/t/p","language":"zh-CN","region":"CN","watchRegion":"CN","token":"redact","apiKey":"redact"}"#).unwrap();
    let exported = store.export_local_backup_json(10).unwrap();
    let payload: Value = serde_json::from_str(&exported).unwrap();
    let config = json!({"apiBase":"https://tmdb.example.org/3", "imageBase":"https://img.example.org/t/p", "language":"zh-CN", "region":"CN"});
    assert_eq!(payload["settings"]["tmdbConfig"], config);
    assert!(!exported.contains("redact"));

    let copy = IrisStore::open_in_memory().unwrap();
    for key in ["library.followed_anchors", "library.favorite_channels"] {
        copy.set_setting(key, r#"[{"stale":true}]"#).unwrap();
    }
    copy.restore_local_backup_json(&exported, false).unwrap();
    for key in ["library.followed_anchors", "library.favorite_channels"] {
        assert!(copy.get_setting(key).unwrap().is_some());
    }
    copy.restore_local_backup_json(&exported, true).unwrap();
    for key in ["library.followed_anchors", "library.favorite_channels"] {
        assert!(copy.get_setting(key).unwrap().is_none());
    }
    for (key, wire, raw, expected) in &preferences {
        assert_eq!(&payload["settings"][wire], expected);
        assert_eq!(copy.get_setting(key).unwrap().as_deref(), Some(*raw));
    }
    let restored: Value = serde_json::from_str(&copy.get_setting("tmdb.config").unwrap().unwrap()).unwrap();
    assert_eq!(restored, config);
}
