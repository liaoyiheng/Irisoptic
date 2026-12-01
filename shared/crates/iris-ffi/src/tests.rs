use std::collections::HashMap;
use std::sync::Mutex;
use std::time::{SystemTime, UNIX_EPOCH};

use super::*;

struct MockPlatform;

impl FfiPlatformInfo for MockPlatform {
    fn platform_name(&self) -> String {
        "android-test".to_string()
    }

    fn supports_jar_spider(&self) -> bool {
        true
    }
}

#[derive(Default)]
struct MockSecureStore {
    data: Mutex<HashMap<String, String>>,
}

impl FfiSecureStore for MockSecureStore {
    fn get(&self, key: String) -> Result<Option<String>, FfiError> {
        Ok(self.data.lock().expect("lock").get(&key).cloned())
    }

    fn set(&self, key: String, value: String) -> Result<(), FfiError> {
        self.data.lock().expect("lock").insert(key, value);
        Ok(())
    }

    fn delete(&self, key: String) -> Result<(), FfiError> {
        self.data.lock().expect("lock").remove(&key);
        Ok(())
    }
}

fn new_test_core() -> std::sync::Arc<FfiIrisCore> {
    FfiIrisCore::new(
        Box::new(MockPlatform),
        Box::new(MockSecureStore::default()),
    )
}

#[tokio::test]
async fn ffi_iris_core_demo_resolve_play_works() {
    let core = new_test_core();

    assert_eq!(core.core_version(), "0.1.0");
    assert_eq!(core.ping(), "pong:0.1.0");
    assert_eq!(
        core.classify_source_hint(3, "csp_Demo".to_string()),
        FfiSourceProtocol::SpiderJar
    );

    let req = core
        .demo_resolve_play(
            FfiMediaKey {
                config_id: "cfg-1".to_string(),
                site_key: "site-1".to_string(),
                item_id: "item-1".to_string(),
            },
            "ep-1".to_string(),
            "line-1".to_string(),
            "https://stream.example.invalid/live/index.m3u8".to_string(),
        )
        .await
        .expect("ffi demo_resolve_play should succeed");

    assert_eq!(req.request_generation, 1);
    assert_eq!(req.format_hint.as_deref(), Some("hls"));
    assert!(req
        .headers
        .iter()
        .any(|h| h.name == "User-Agent" && h.value.contains("android-test")));
    assert!(req
        .headers
        .iter()
        .any(|h| h.name == "Referer" && h.value == "https://stream.example.invalid/"));
}

#[test]
fn ffi_open_persists_configs_sites_favorites_history_and_settings() {
    let nanos = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .expect("clock")
        .as_nanos();
    let db_path = std::env::temp_dir().join(format!("irisoptic_ffi_test_{nanos}.db"));
    let db_path_str = db_path.to_string_lossy().into_owned();

    let raw_cfg = r#"{
        "sites": [
            {"key": "cms_a", "name": "Demo CMS A", "type": 1, "api": "https://api.example.invalid/vod"},
            {"key": "cms_b", "name": "Demo CMS B", "type": 0, "api": "https://api.example.invalid/xml"}
        ]
    }"#;

    {
        let core = FfiIrisCore::open(
            db_path_str.clone(),
            Box::new(MockPlatform),
            Box::new(MockSecureStore::default()),
        )
        .expect("open db");

        let candidate = core
            .preview_config_text(
                "https://cfg.example.invalid/main.json".to_string(),
                raw_cfg.to_string(),
            )
            .expect("preview config");
        assert_eq!(candidate.kind, FfiConfigDocumentKind::TvboxConfig);
        assert_eq!(candidate.sites.len(), 2);

        let rec1 = core
            .activate_config(
                "cfg-1".to_string(),
                "Main Config".to_string(),
                candidate.clone(),
                1_700_000_001,
            )
            .expect("activate cfg-1");
        assert!(rec1.active);

        let rec2 = core
            .activate_config(
                "cfg-2".to_string(),
                "Backup Config".to_string(),
                candidate,
                1_700_000_002,
            )
            .expect("activate cfg-2");
        assert!(rec2.active);

        let configs = core.list_configs().expect("list configs");
        assert_eq!(configs.len(), 2);
        assert_eq!(configs[0].id, "cfg-2");

        core.switch_active_config("cfg-1".to_string())
            .expect("switch to cfg-1");
        core.set_site_enabled("cms_b".to_string(), false)
            .expect("disable cms_b");

        let sites = core.active_sites().expect("active sites");
        assert_eq!(sites.len(), 2);
        assert!(sites.iter().any(|s| s.key == "cms_a" && s.enabled));
        assert!(sites.iter().any(|s| s.key == "cms_b" && !s.enabled));

        let key = FfiMediaKey {
            config_id: "cfg-1".to_string(),
            site_key: "cms_a".to_string(),
            item_id: "vid-1".to_string(),
        };
        core.upsert_favorite(FfiFavoriteRecord {
            media_key: key.clone(),
            title: "星海漫游".to_string(),
            poster_url: None,
            remarks: Some("HD".to_string()),
            added_at_ms: 1_700_000_010,
        })
        .expect("upsert favorite");
        assert!(core.is_favorite(key.clone()).expect("is favorite"));
        assert_eq!(core.list_favorites(10).expect("list favs").len(), 1);
        core.remove_favorite(key.clone()).expect("remove fav");
        assert!(core.list_favorites(10).expect("list favs empty").is_empty());

        core.save_watch_history(FfiWatchHistoryRecord {
            media_key: key.clone(),
            title: "星海漫游".to_string(),
            poster_url: None,
            line_key: "A".to_string(),
            episode_key: "A#1".to_string(),
            episode_name: "第1集".to_string(),
            position_ms: 35_000,
            duration_ms: Some(1_200_000),
            updated_at_ms: 1_700_000_020,
        })
        .expect("save watch history");
        assert_eq!(core.list_watch_history(10).expect("list history").len(), 1);

        core.set_setting("subtitle.lang".to_string(), "zh-Hans".to_string())
            .expect("set setting");
        core.set_skip_intro_outro(
            key.clone(),
            FfiSkipIntroOutro {
                intro_ms: 85_000,
                outro_ms: 110_000,
            },
        )
        .expect("set skip");
    }

    // Reopen same database to verify persistence across sessions.
    {
        let reopened = FfiIrisCore::open(
            db_path_str,
            Box::new(MockPlatform),
            Box::new(MockSecureStore::default()),
        )
        .expect("reopen db");

        assert_eq!(
            reopened
                .get_setting("subtitle.lang".to_string())
                .expect("get setting"),
            Some("zh-Hans".to_string())
        );
        assert_eq!(
            reopened.list_watch_history(10).expect("persisted history").len(),
            1
        );
        reopened.clear_watch_history().expect("clear history");
        assert!(reopened
            .list_watch_history(10)
            .expect("cleared history")
            .is_empty());

        assert!(reopened
            .list_search_history(10)
            .expect("search history")
            .is_empty());
        reopened.clear_search_history().expect("clear search history");
    }

    let _ = std::fs::remove_file(&db_path);
}

#[test]
fn ffi_playback_recovery_skip_and_danmaku_work() {
    let core = new_test_core();

    let lines = vec![
        FfiPlayLine {
            key: "A".to_string(),
            name: "线路A".to_string(),
            episodes: vec![FfiEpisodeItem {
                key: "A#1".to_string(),
                name: "第2集".to_string(),
                token: "a02".to_string(),
            }],
        },
        FfiPlayLine {
            key: "B".to_string(),
            name: "线路B".to_string(),
            episodes: vec![FfiEpisodeItem {
                key: "B#1".to_string(),
                name: "第2集".to_string(),
                token: "b02".to_string(),
            }],
        },
    ];

    let action = core.decide_playback_recovery(
        lines,
        "A".to_string(),
        "第2集".to_string(),
        vec![],
        FfiPlayerErrorKind::Network,
        true,
    );
    assert_eq!(
        action,
        FfiPlaybackRecoveryAction::SwitchLine {
            line_key: "B".to_string(),
            episode: FfiEpisodeItem {
                key: "B#1".to_string(),
                name: "第2集".to_string(),
                token: "b02".to_string(),
            },
        }
    );

    let skip = FfiSkipIntroOutro {
        intro_ms: 90_000,
        outro_ms: 120_000,
    };
    assert_eq!(core.compute_effective_start_ms(0, Some(skip.clone())), 90_000);
    assert!(core.should_skip_outro(900_000, Some(1_000_000), Some(skip)));

    let dm = core
        .parse_danmaku_auto(r#"<i><d p="1.5,5,25,16711680">测试弹幕</d></i>"#.to_string())
        .expect("parse danmaku via ffi");
    assert_eq!(dm.len(), 1);
    assert_eq!(dm[0].time_ms, 1500);
    assert_eq!(dm[0].mode, FfiDanmakuMode::Top);
    assert_eq!(dm[0].color_rgb, 0xFF0000);
    assert_eq!(dm[0].text, "测试弹幕");
}

#[test]
fn ffi_live_playlist_epg_and_backup_exports_work() {
    let core = new_test_core();

    let m3u = "#EXTM3U\n#EXTINF:-1 tvg-id=\"cctv1\" group-title=\"央视\",CCTV-1\nhttps://stream.example.invalid/cctv1.m3u8\n";
    let groups = core
        .parse_live_playlist(m3u.to_string())
        .expect("parse live playlist");
    assert_eq!(groups.len(), 1);
    assert_eq!(groups[0].name, "央视");
    assert_eq!(groups[0].channels[0].name, "CCTV-1");
    assert_eq!(groups[0].channels[0].streams.len(), 1);

    let xmltv = r#"<?xml version="1.0" encoding="UTF-8"?>
<tv>
  <channel id="cctv1"><display-name>CCTV-1</display-name></channel>
  <programme start="20261130190000 +0800" stop="20261130193000 +0800" channel="cctv1">
    <title>新闻联播</title>
  </programme>
</tv>"#;
    let guide = core
        .parse_xmltv_guide(xmltv.to_string())
        .expect("parse xmltv guide");
    assert_eq!(guide.channels.len(), 1);
    assert_eq!(guide.channels[0].id, "cctv1");
    assert_eq!(guide.programs.len(), 1);
    assert_eq!(guide.programs[0].title, "新闻联播");

    let key = FfiMediaKey {
        config_id: "cfg-b".to_string(),
        site_key: "site-b".to_string(),
        item_id: "item-b".to_string(),
    };
    core.upsert_favorite(FfiFavoriteRecord {
        media_key: key.clone(),
        title: "流浪地球".to_string(),
        poster_url: None,
        remarks: Some("4K".to_string()),
        added_at_ms: 1_700_000_100,
    })
    .expect("upsert favorite");

    let backup_json = core
        .export_local_backup_json(1_700_000_500)
        .expect("export backup");
    assert!(backup_json.contains("流浪地球"));

    core.remove_favorite(key).expect("remove favorite");
    assert!(core.list_favorites(10).expect("list favs").is_empty());

    let summary = core
        .restore_local_backup_json(backup_json, true)
        .expect("restore backup");
    assert_eq!(summary.favorites_restored, 1);
    assert_eq!(core.list_favorites(10).expect("list restored favs").len(), 1);
}

#[tokio::test]
async fn ffi_site_home_and_vod_pipeline_work_via_inline_js_spider() {
    let core = new_test_core();
    let inline_js = r#"
function home(ext) {
    return JSON.stringify({
        class: [{ type_id: "1", type_name: "电影" }],
        list: [{ vod_id: "v1", vod_name: "深空漫游", vod_remarks: "HD" }]
    });
}
function category(tid, pg, filter, extend) {
    return JSON.stringify({
        page: Number(pg),
        pagecount: 2,
        list: [{ vod_id: "v2", vod_name: "星际穿越" }]
    });
}
function detail(ids) {
    return JSON.stringify({
        list: [{
            vod_id: "v1",
            vod_name: "深空漫游",
            vod_play_from: "主线",
            vod_play_url: "第1集$https://cdn.example.invalid/v1.m3u8"
        }]
    });
}
function search(key, quick, pg) {
    return JSON.stringify({
        page: Number(pg),
        pagecount: 1,
        list: [{ vod_id: "v1", vod_name: key + " 精选" }]
    });
}
function play(flag, id, flags) {
    return JSON.stringify({ parse: 0, url: id });
}
"#;

    let candidate = FfiConfigCandidate {
        source_url: "https://cfg.example.invalid/js.json".to_string(),
        kind: FfiConfigDocumentKind::TvboxConfig,
        repos: Vec::new(),
        sites: vec![FfiSiteDescriptor {
            key: "inline_js".to_string(),
            name: "Inline JS".to_string(),
            raw_type: 3,
            protocol: FfiSourceProtocol::SpiderJs,
            api: inline_js.to_string(),
            play_url: None,
            ext: None,
            searchable: true,
            quick_search: true,
            filterable: true,
            changeable: true,
            enabled: true,
            support_reason: None,
        }],
        parses: Vec::new(),
        lives: Vec::new(),
        spider: None,
        wallpaper: None,
        warnings: Vec::new(),
    };
    core.activate_config(
        "cfg-js".to_string(),
        "JS".to_string(),
        candidate,
        1_700_000_000,
    )
    .expect("activate js config");

    let home = core
        .site_home("inline_js".to_string())
        .await
        .expect("ffi site_home");
    assert_eq!(home.categories.len(), 1);
    assert_eq!(home.recommendations.len(), 1);
    assert_eq!(home.recommendations[0].title, "深空漫游");

    let list = core
        .site_list(
            "inline_js".to_string(),
            "1".to_string(),
            r#"{"year":"2026"}"#.to_string(),
            1,
        )
        .await
        .expect("ffi site_list");
    assert_eq!(list.items.len(), 1);
    assert_eq!(list.items[0].title, "星际穿越");

    let detail = core
        .site_detail("inline_js".to_string(), "v1".to_string())
        .await
        .expect("ffi site_detail");
    assert_eq!(detail.title, "深空漫游");
    assert_eq!(detail.lines.len(), 1);

    let search = core
        .search_site("inline_js".to_string(), "深空".to_string(), 1)
        .await
        .expect("ffi search_site");
    assert_eq!(search.items.len(), 1);
    assert!(search.items[0].title.contains("深空"));

    let ep = detail.lines[0].episodes[0].clone();
    let outcome = core
        .resolve_episode(
            "inline_js".to_string(),
            "v1".to_string(),
            detail.lines[0].key.clone(),
            ep,
        )
        .await
        .expect("ffi resolve_episode");
    assert!(matches!(
        outcome,
        FfiResolveOutcome::Direct { request } if request.url == "https://cdn.example.invalid/v1.m3u8"
    ));
}

#[test]
fn ffi_home_recommend_mode_roundtrip_and_validation() {
    let core = new_test_core();
    assert_eq!(
        core.get_home_recommend_mode().expect("default mode"),
        "douban"
    );
    core.set_home_recommend_mode("site".to_string())
        .expect("set site");
    assert_eq!(core.get_home_recommend_mode().expect("site mode"), "site");
    core.set_home_recommend_mode("off".to_string())
        .expect("set off");
    assert_eq!(core.get_home_recommend_mode().expect("off mode"), "off");
    assert!(core
        .set_home_recommend_mode("unknown".to_string())
        .is_err());
}
