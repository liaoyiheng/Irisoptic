use std::collections::{BTreeMap, HashMap};
use std::sync::Arc;
use std::time::Duration;

use iris_model::{
    ConfigDocumentKind, EpisodeItem, FavoriteRecord, IrisError, MediaKey, ResolveOutcome,
    SiteSearchStatus, SourceProtocol, WatchHistoryRecord,
};

use crate::IrisCore;
use crate::tests::{
    MemorySecureStore, MockRouterFetcher, TestPlatform, make_core_with_fetcher,
};

const SAMPLE_TVBOX: &str = include_str!("../../../fixtures/sample_tvbox_config.json");
const SAMPLE_CMS_JSON: &str = include_str!("../../../fixtures/sample_cms_json.json");
const SAMPLE_TYPE4: &str = include_str!("../../../fixtures/sample_type4.json");

#[tokio::test]
async fn config_import_activation_site_support_and_overrides_work() {
    let fetcher = MockRouterFetcher::new(|url| {
        if url == "https://cfg.example.invalid/main.json" {
            Ok(SAMPLE_TVBOX.to_string())
        } else {
            Err(IrisError::Network(format!("unexpected url: {url}")))
        }
    });
    let desktop_core = make_core_with_fetcher(TestPlatform::desktop(), fetcher.clone());

    let candidate = desktop_core
        .preview_config_url("https://cfg.example.invalid/main.json")
        .await
        .expect("preview_config_url");
    assert_eq!(candidate.kind, ConfigDocumentKind::TvboxConfig);
    assert_eq!(candidate.sites.len(), 6);

    let record = desktop_core
        .activate_config("cfg-1".to_string(), "Main Repo".to_string(), candidate, 1_000)
        .expect("activate_config");
    assert!(record.active);
    assert_eq!(desktop_core.list_configs().expect("list").len(), 1);

    let sites = desktop_core.active_sites().expect("active_sites");
    let jar_site = sites.iter().find(|s| s.key == "demo_spider_jar").expect("jar");
    assert_eq!(jar_site.protocol, SourceProtocol::SpiderJar);
    assert!(jar_site.support_reason.is_some());

    let t4_site = sites.iter().find(|s| s.key == "demo_type4_http").expect("t4");
    assert_eq!(t4_site.protocol, SourceProtocol::Type4Http);
    assert!(t4_site.support_reason.is_none());
    assert!(t4_site.enabled);

    desktop_core
        .set_site_enabled("demo_type4_http", false)
        .expect("disable site");
    let updated_sites = desktop_core.active_sites().expect("active_sites after disable");
    let t4_disabled = updated_sites
        .iter()
        .find(|s| s.key == "demo_type4_http")
        .expect("t4");
    assert!(!t4_disabled.enabled);

    let android_core = make_core_with_fetcher(TestPlatform::android(), fetcher);
    let android_candidate = android_core
        .preview_config_text("https://cfg.example.invalid/main.json", SAMPLE_TVBOX)
        .expect("android preview");
    android_core
        .activate_config(
            "cfg-android".to_string(),
            "Android Repo".to_string(),
            android_candidate,
            2_000,
        )
        .expect("activate android");
    let android_sites = android_core.active_sites().expect("android active_sites");
    let android_jar = android_sites
        .iter()
        .find(|s| s.key == "demo_spider_jar")
        .expect("android jar");
    assert!(android_jar.support_reason.is_none());
}

#[tokio::test]
async fn e2e_vod_flow_resolve_headers_resume_and_cross_line_match() {
    let fetcher = MockRouterFetcher::new(|url| {
        if url.contains("play=") {
            Ok(SAMPLE_TYPE4.to_string())
        } else if url.starts_with("https://t4.example.invalid/vod/demo") {
            Ok(SAMPLE_CMS_JSON.to_string())
        } else {
            Err(IrisError::Network(format!("unexpected url: {url}")))
        }
    });
    let core = make_core_with_fetcher(TestPlatform::desktop(), fetcher);

    let candidate = core
        .preview_config_text("https://cfg.example.invalid/main.json", SAMPLE_TVBOX)
        .expect("preview");
    core.activate_config("cfg-e2e".to_string(), "E2E".to_string(), candidate, 1_000)
        .expect("activate");

    let home = core.site_home("demo_type4_http").await.expect("site_home");
    assert_eq!(home.categories.len(), 2);
    assert_eq!(home.recommendations.len(), 2);

    let list = core
        .site_list("demo_type4_http", "11", &BTreeMap::new(), 1)
        .await
        .expect("site_list");
    assert_eq!(list.items.len(), 2);

    let detail = core
        .site_detail("demo_type4_http", "v101")
        .await
        .expect("site_detail");
    assert_eq!(detail.title, "星海漫游");
    assert_eq!(detail.lines.len(), 2);

    let ep2_line_a = &detail.lines[0].episodes[1];
    assert_eq!(ep2_line_a.name, "第2集");

    let matched_line_b = core
        .match_episode_for_line(&detail.lines[1], " 第２集 ")
        .expect("match ep2 on line B");
    assert_eq!(matched_line_b.token, "b02");

    let first = core
        .resolve_episode("demo_type4_http", "v101", &detail.lines[0].key, ep2_line_a)
        .await
        .expect("first resolve");
    match first {
        ResolveOutcome::Direct(req) => {
            assert_eq!(req.url, "https://stream.example.invalid/vod/v101/ep2.m3u8");
            assert_eq!(req.request_generation, 1);
            assert_eq!(req.start_position_ms, 0);
            assert!(req
                .headers
                .iter()
                .any(|h| h.name == "User-Agent" && h.value == "IrisopticTest/1.0"));
            assert!(req
                .headers
                .iter()
                .any(|h| h.name == "Referer" && h.value == "https://ref.example.invalid/"));
        }
        other => panic!("expected Direct, got {other:?}"),
    }

    core.save_watch_history(&WatchHistoryRecord {
        media_key: MediaKey {
            config_id: "cfg-e2e".to_string(),
            site_key: "demo_type4_http".to_string(),
            item_id: "v101".to_string(),
        },
        title: detail.title.clone(),
        poster_url: detail.poster_url.clone(),
        line_key: detail.lines[0].key.clone(),
        episode_key: ep2_line_a.key.clone(),
        episode_name: ep2_line_a.name.clone(),
        position_ms: 42_500,
        duration_ms: Some(120_000),
        updated_at_ms: 2_000,
    })
    .expect("save watch history");

    let second = core
        .resolve_episode("demo_type4_http", "v101", &detail.lines[0].key, ep2_line_a)
        .await
        .expect("second resolve");
    match second {
        ResolveOutcome::Direct(req) => {
            assert_eq!(req.request_generation, 2);
            assert_eq!(req.start_position_ms, 42_500);
        }
        other => panic!("expected Direct, got {other:?}"),
    }

    let ep1_line_a = &detail.lines[0].episodes[0];
    let third = core
        .resolve_episode("demo_type4_http", "v101", &detail.lines[0].key, ep1_line_a)
        .await
        .expect("third resolve");
    match third {
        ResolveOutcome::Direct(req) => {
            assert_eq!(req.request_generation, 3);
            assert_eq!(req.start_position_ms, 0);
        }
        other => panic!("expected Direct, got {other:?}"),
    }
}

#[tokio::test]
async fn resolve_episode_cancels_previous_inflight_request() {
    let fetcher = MockRouterFetcher::with_delay(Duration::from_millis(80), |_| {
        Ok(SAMPLE_TYPE4.to_string())
    });
    let core = Arc::new(make_core_with_fetcher(TestPlatform::desktop(), fetcher));
    let candidate = core
        .preview_config_text("https://cfg.example.invalid/main.json", SAMPLE_TVBOX)
        .expect("preview");
    core.activate_config("cfg-cancel".to_string(), "Cancel".to_string(), candidate, 1_000)
        .expect("activate");

    let ep = EpisodeItem {
        key: "A#2".to_string(),
        name: "第2集".to_string(),
        token: "a02".to_string(),
    };

    let core_first = Arc::clone(&core);
    let ep_first = ep.clone();
    let first_handle = tokio::spawn(async move {
        core_first
            .resolve_episode("demo_type4_http", "v101", "A", &ep_first)
            .await
    });

    tokio::time::sleep(Duration::from_millis(15)).await;

    let second = core
        .resolve_episode("demo_type4_http", "v101", "A", &ep)
        .await
        .expect("second resolve succeeds");
    assert!(matches!(second, ResolveOutcome::Direct(req) if req.request_generation == 2));

    let first_res = first_handle.await.expect("join first");
    assert_eq!(first_res, Err(IrisError::Cancelled));
}

#[tokio::test]
async fn search_active_sites_runs_in_parallel_isolates_failures_and_records_history() {
    let fetcher = MockRouterFetcher::new(|url| {
        if url.starts_with("https://api.example.invalid/api.php/provide/vod/at/xml/") {
            Err(IrisError::Network("simulated xml timeout".to_string()))
        } else if url.starts_with("https://api.example.invalid/api.php/provide/vod/")
            || url.starts_with("https://t4.example.invalid/vod/demo")
        {
            Ok(SAMPLE_CMS_JSON.to_string())
        } else {
            Err(IrisError::Network(format!("unexpected url: {url}")))
        }
    });
    let core = make_core_with_fetcher(TestPlatform::desktop(), fetcher);

    let candidate = core
        .preview_config_text("https://cfg.example.invalid/main.json", SAMPLE_TVBOX)
        .expect("preview");
    core.activate_config("cfg-search".to_string(), "Search".to_string(), candidate, 1_000)
        .expect("activate");

    core.set_site_enabled("demo_spider_js", false)
        .expect("disable js site");

    let results = core
        .search_active_sites("星海", 5_000)
        .await
        .expect("search_active_sites");

    assert_eq!(results.len(), 4);

    let by_key: HashMap<&str, &SiteSearchStatus> = results
        .iter()
        .map(|(site, status)| (site.key.as_str(), status))
        .collect();

    assert!(matches!(
        by_key.get("demo_cms_xml"),
        Some(SiteSearchStatus::Failed(msg)) if msg.contains("simulated xml timeout")
    ));
    assert!(matches!(
        by_key.get("demo_cms_json"),
        Some(SiteSearchStatus::Results(page)) if page.items.len() == 2
    ));
    assert!(matches!(
        by_key.get("demo_spider_jar"),
        Some(SiteSearchStatus::Failed(msg)) if msg.contains("plugin host not configured")
    ));
    assert!(matches!(
        by_key.get("demo_type4_http"),
        Some(SiteSearchStatus::Results(page)) if page.items.len() == 2
    ));

    let history = core.list_search_history(10).expect("search history");
    assert_eq!(history, vec!["星海".to_string()]);
}

#[test]
fn store_forwarding_and_file_backed_open_work() {
    let temp_db = std::env::temp_dir().join(format!(
        "iris_core_test_{}_{}.sqlite3",
        std::process::id(),
        std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .expect("time")
            .as_nanos()
    ));

    let core = IrisCore::open(
        &temp_db,
        TestPlatform::desktop(),
        Arc::new(MemorySecureStore::default()),
    )
    .expect("open file-backed core");

    let key = MediaKey {
        config_id: "cfg-1".to_string(),
        site_key: "site-1".to_string(),
        item_id: "v1".to_string(),
    };

    core.upsert_favorite(&FavoriteRecord {
        media_key: key.clone(),
        title: "Test Movie".to_string(),
        poster_url: None,
        remarks: Some("HD".to_string()),
        added_at_ms: 100,
    })
    .expect("upsert favorite");
    assert!(core.is_favorite(&key).expect("is_favorite"));
    assert_eq!(core.list_favorites(10).expect("list_favorites").len(), 1);
    core.remove_favorite(&key).expect("remove_favorite");
    assert!(!core.is_favorite(&key).expect("is_favorite after remove"));

    core.set_setting("theme", "dark").expect("set_setting");
    assert_eq!(
        core.get_setting("theme").expect("get_setting").as_deref(),
        Some("dark")
    );

    drop(core);
    let _ = std::fs::remove_file(&temp_db);
    let _ = std::fs::remove_file(temp_db.with_extension("sqlite3-wal"));
    let _ = std::fs::remove_file(temp_db.with_extension("sqlite3-shm"));
}
