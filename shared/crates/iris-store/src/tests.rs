use std::time::{SystemTime, UNIX_EPOCH};

use iris_model::{
    ConfigCandidate, ConfigDocumentKind, ConfigRecord, FavoriteRecord, IrisError, MediaKey,
    SiteDescriptor, SourceProtocol, WatchHistoryRecord,
};

use crate::{IrisStore, SiteOverride};

fn assert_send_sync<T: Send + Sync>() {}

fn sample_candidate(url: &str) -> ConfigCandidate {
    ConfigCandidate {
        source_url: url.to_string(),
        kind: ConfigDocumentKind::TvboxConfig,
        repos: Vec::new(),
        sites: vec![SiteDescriptor {
            key: "site-a".to_string(),
            name: "Site A".to_string(),
            raw_type: 1,
            protocol: SourceProtocol::CmsJson,
            api: "https://api.example.invalid/vod".to_string(),
            play_url: None,
            ext: None,
            searchable: true,
            quick_search: true,
            filterable: true,
            changeable: true,
            enabled: true,
            support_reason: None,
            jar: None,
            player_type: None,
            timeout_sec: None,
            click: None,
        }],
        parses: Vec::new(),
        lives: Vec::new(),
        spider: None,
        wallpaper: None,
        warnings: Vec::new(),
        flags: Vec::new(),
    }
}

fn sample_config(id: &str, active: bool, updated_at_ms: i64) -> (ConfigRecord, ConfigCandidate) {
    let url = format!("https://example.invalid/{id}.json");
    let record = ConfigRecord {
        id: id.to_string(),
        name: format!("Config {id}"),
        source_url: url.clone(),
        kind: ConfigDocumentKind::TvboxConfig,
        active,
        updated_at_ms,
        last_error: None,
    };
    (record, sample_candidate(&url))
}

#[test]
fn iris_store_is_send_and_sync() {
    assert_send_sync::<IrisStore>();
}

#[test]
fn idempotent_migrations_and_wal_reopen() {
    let unique = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .expect("system clock")
        .as_nanos();
    let db_path = std::env::temp_dir()
        .join(format!("iris_store_test_{unique}"))
        .join("iris.db");

    {
        let store = IrisStore::open(&db_path).expect("first open");
        store
            .set_setting("theme", "dark")
            .expect("write setting before reopen");
    }

    {
        let store = IrisStore::open(&db_path).expect("second idempotent open");
        assert_eq!(
            store.get_setting("theme").expect("read setting"),
            Some("dark".to_string())
        );

        let conn = store.lock_conn().expect("lock conn");
        let migration_count: i64 = conn
            .query_row("SELECT COUNT(*) FROM schema_migrations", [], |r| r.get(0))
            .expect("count migrations");
        assert_eq!(migration_count, 1);

        let journal_mode: String = conn
            .pragma_query_value(None, "journal_mode", |r| r.get(0))
            .expect("query journal_mode");
        assert!(journal_mode.eq_ignore_ascii_case("wal"));

        let fk: i64 = conn
            .pragma_query_value(None, "foreign_keys", |r| r.get(0))
            .expect("query foreign_keys");
        assert_eq!(fk, 1);
    }

    if let Some(dir) = db_path.parent() {
        let _ = std::fs::remove_dir_all(dir);
    }
}

#[test]
fn config_active_uniqueness_and_crud() {
    let store = IrisStore::open_in_memory().expect("open memory");
    let (cfg1, cand1) = sample_config("cfg-1", true, 100);
    let (cfg2, cand2) = sample_config("cfg-2", false, 200);

    store.upsert_config(&cfg1, &cand1).expect("upsert cfg-1");
    store.upsert_config(&cfg2, &cand2).expect("upsert cfg-2");

    let (active_rec, active_cand) = store
        .get_active_config()
        .expect("get active")
        .expect("some active");
    assert_eq!(active_rec.id, "cfg-1");
    assert_eq!(active_cand, cand1);

    // Switching active config must deactivate previous active config atomically.
    store.set_active_config("cfg-2").expect("activate cfg-2");
    let configs = store.list_configs().expect("list configs");
    assert_eq!(configs.len(), 2);
    assert_eq!(configs[0].id, "cfg-2");
    assert!(configs[0].active);
    assert_eq!(configs[1].id, "cfg-1");
    assert!(!configs[1].active);

    // Activating a non-existent config must fail and preserve existing active config.
    let err = store
        .set_active_config("missing")
        .expect_err("missing config should error");
    assert!(matches!(err, IrisError::InvalidInput(_)));
    let (still_active, _) = store
        .get_active_config()
        .expect("get active after error")
        .expect("still active");
    assert_eq!(still_active.id, "cfg-2");

    // Upserting another active config also preserves uniqueness.
    let (cfg3, cand3) = sample_config("cfg-3", true, 300);
    store.upsert_config(&cfg3, &cand3).expect("upsert cfg-3");
    let active_count = store
        .list_configs()
        .expect("list configs")
        .into_iter()
        .filter(|c| c.active)
        .count();
    assert_eq!(active_count, 1);

    // Deleting active config clears it.
    store.delete_config("cfg-3").expect("delete cfg-3");
    assert!(store.get_active_config().expect("get active").is_none());
}

#[test]
fn site_overrides_toggle_and_delete_cleanup() {
    let store = IrisStore::open_in_memory().expect("open memory");
    let (cfg1, cand1) = sample_config("cfg-1", true, 100);
    store.upsert_config(&cfg1, &cand1).expect("upsert cfg-1");

    store
        .set_site_enabled("cfg-1", "site-b", false)
        .expect("disable site-b");
    store
        .set_site_enabled("cfg-1", "site-a", true)
        .expect("enable site-a");
    store
        .set_site_enabled("cfg-1", "site-b", true)
        .expect("re-enable site-b");

    let overrides = store
        .get_site_overrides("cfg-1")
        .expect("get site overrides");
    assert_eq!(
        overrides,
        vec![
            SiteOverride {
                config_id: "cfg-1".to_string(),
                site_key: "site-a".to_string(),
                enabled: true,
                searchable: None,
                quick_search: None,
            },
            SiteOverride {
                config_id: "cfg-1".to_string(),
                site_key: "site-b".to_string(),
                enabled: true,
                searchable: None,
                quick_search: None,
            },
        ]
    );

    store.delete_config("cfg-1").expect("delete cfg-1");
    assert!(
        store
            .get_site_overrides("cfg-1")
            .expect("overrides after delete")
            .is_empty()
    );
}

#[test]
fn favorites_crud_ordering_and_clear() {
    let store = IrisStore::open_in_memory().expect("open memory");
    let key1 = MediaKey {
        config_id: "cfg-1".to_string(),
        site_key: "site-a".to_string(),
        item_id: "100".to_string(),
    };
    let key2 = MediaKey {
        config_id: "cfg-1".to_string(),
        site_key: "site-b".to_string(),
        item_id: "100".to_string(),
    };

    let fav1 = FavoriteRecord {
        media_key: key1.clone(),
        title: "Alpha".to_string(),
        poster_url: Some("https://img.example.invalid/a.jpg".to_string()),
        remarks: Some("HD".to_string()),
        added_at_ms: 1_000,
    };
    let fav2 = FavoriteRecord {
        media_key: key2.clone(),
        title: "Beta".to_string(),
        poster_url: None,
        remarks: None,
        added_at_ms: 2_000,
    };

    store.upsert_favorite(&fav1).expect("insert fav1");
    store.upsert_favorite(&fav2).expect("insert fav2");
    assert!(store.is_favorite(&key1).expect("check fav1"));
    assert!(store.is_favorite(&key2).expect("check fav2"));

    let listed = store.list_favorites(10).expect("list favorites");
    assert_eq!(listed, vec![fav2.clone(), fav1.clone()]);
    assert_eq!(store.list_favorites(1).expect("limit 1"), vec![fav2]);

    store.remove_favorite(&key1).expect("remove fav1");
    assert!(!store.is_favorite(&key1).expect("fav1 removed"));
    assert!(store.is_favorite(&key2).expect("fav2 remains"));

    store.clear_favorites().expect("clear favorites");
    assert!(store.list_favorites(10).expect("empty list").is_empty());
}

#[test]
fn watch_history_isolation_and_resume_update() {
    let store = IrisStore::open_in_memory().expect("open memory");
    let key_cfg1 = MediaKey {
        config_id: "cfg-1".to_string(),
        site_key: "site-a".to_string(),
        item_id: "vod-42".to_string(),
    };
    let key_cfg2 = MediaKey {
        config_id: "cfg-2".to_string(),
        site_key: "site-a".to_string(),
        item_id: "vod-42".to_string(),
    };

    let rec1 = WatchHistoryRecord {
        media_key: key_cfg1.clone(),
        title: "Movie 42".to_string(),
        poster_url: None,
        line_key: "line-1".to_string(),
        episode_key: "ep-1".to_string(),
        episode_name: "Episode 1".to_string(),
        position_ms: 15_000,
        duration_ms: Some(90_000),
        updated_at_ms: 1_000,
    };
    let rec2 = WatchHistoryRecord {
        media_key: key_cfg2.clone(),
        title: "Movie 42 (Other Config)".to_string(),
        poster_url: None,
        line_key: "line-2".to_string(),
        episode_key: "ep-3".to_string(),
        episode_name: "Episode 3".to_string(),
        position_ms: 45_000,
        duration_ms: None,
        updated_at_ms: 2_000,
    };

    store.upsert_watch_history(&rec1).expect("insert rec1");
    store.upsert_watch_history(&rec2).expect("insert rec2");

    // Update resume progress for cfg-1 only; cfg-2 must stay isolated.
    let rec1_updated = WatchHistoryRecord {
        position_ms: 60_500,
        episode_key: "ep-2".to_string(),
        episode_name: "Episode 2".to_string(),
        updated_at_ms: 3_000,
        ..rec1.clone()
    };
    store
        .upsert_watch_history(&rec1_updated)
        .expect("update rec1");

    assert_eq!(
        store.get_watch_history(&key_cfg1).expect("get cfg1"),
        Some(rec1_updated.clone())
    );
    assert_eq!(
        store.get_watch_history(&key_cfg2).expect("get cfg2"),
        Some(rec2.clone())
    );

    let list = store.list_watch_history(10).expect("list history");
    assert_eq!(list, vec![rec1_updated, rec2]);

    store
        .remove_watch_history(&key_cfg1)
        .expect("remove cfg1 history");
    assert!(
        store
            .get_watch_history(&key_cfg1)
            .expect("cfg1 removed")
            .is_none()
    );

    store.clear_watch_history().expect("clear history");
    assert!(
        store
            .list_watch_history(10)
            .expect("empty history")
            .is_empty()
    );
}

#[test]
fn search_history_dedup_ordering_and_clear() {
    let store = IrisStore::open_in_memory().expect("open memory");

    store
        .record_search_keyword("dune", 1_000)
        .expect("record dune");
    store
        .record_search_keyword("blade runner", 2_000)
        .expect("record blade runner");
    store
        .record_search_keyword("   ", 2_500)
        .expect("ignore blank");
    store
        .record_search_keyword("  dune  ", 3_000)
        .expect("refresh dune");

    let list = store.list_search_history(10).expect("list search");
    assert_eq!(list, vec!["dune".to_string(), "blade runner".to_string()]);
    assert_eq!(
        store.list_search_history(1).expect("limit 1"),
        vec!["dune".to_string()]
    );

    store.clear_search_history().expect("clear search");
    assert!(
        store
            .list_search_history(10)
            .expect("empty search")
            .is_empty()
    );
}

#[test]
fn app_settings_read_write_and_overwrite() {
    let store = IrisStore::open_in_memory().expect("open memory");

    assert_eq!(store.get_setting("auto_switch_line").expect("missing"), None);
    store
        .set_setting("auto_switch_line", "true")
        .expect("set true");
    assert_eq!(
        store.get_setting("auto_switch_line").expect("read true"),
        Some("true".to_string())
    );

    store
        .set_setting("auto_switch_line", "false")
        .expect("overwrite false");
    assert_eq!(
        store.get_setting("auto_switch_line").expect("read false"),
        Some("false".to_string())
    );
}
