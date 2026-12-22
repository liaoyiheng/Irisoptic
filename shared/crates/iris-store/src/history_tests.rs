use super::*;
use iris_model::SourceFavoriteRecord;

#[test]
fn get_watch_history_returns_matching_record_or_none() {
    let store = IrisStore::open_in_memory().unwrap();
    let saved = target("pack:one", "site", "42", "ep1");
    let other_pack = target("pack:two", "site", "42", "ep2");
    let missing = target("pack:one", "other-site", "42", "ep1");
    let checkpoint = start(&store, &saved, 100);
    start(&store, &other_pack, 101);

    let record = store.get_watch_history(&saved.media_key).unwrap().unwrap();
    assert_eq!(record.media_key, saved.media_key);
    assert_eq!(record.episode_key, saved.episode_key);
    assert_eq!(record.position_ms, checkpoint.position_ms);
    assert!(
        store
            .get_watch_history(&missing.media_key)
            .unwrap()
            .is_none()
    );
}

#[test]
fn watch_history_isolation_and_resume_update() {
    let store = IrisStore::open_in_memory().unwrap();
    let a = target("pack:one", "a|b", "c", "ep1");
    let b = target("pack:one", "a", "b|c", "ep1");
    let c = target("pack:two", "a|b", "c", "ep1");
    let initial_a = start(&store, &a, 100);
    let initial_b = start(&store, &b, 100);
    let initial_c = start(&store, &c, 100);
    store
        .upsert_source_favorite(&SourceFavoriteRecord {
            media_key: a.media_key.clone(),
            title: a.title.clone(),
            poster_url: None,
            remarks: None,
            site_name: None,
            pack_name: None,
            added_at_ms: 1,
        })
        .unwrap();
    let progress = next(&initial_a, 2, 700, 101);
    assert!(store.save_vod_checkpoint(&progress).unwrap());
    assert!(
        !store
            .bind_history_thumb_cas(&initial_a, "main", "ep1", "old.png", 100)
            .unwrap()
    );
    assert!(
        !store
            .bind_history_thumb_cas(&progress, "main", "ep2", "wrong.png", 700)
            .unwrap()
    );
    assert!(
        store
            .bind_history_thumb_cas(&progress, "main", "ep1", "ok.png", 710)
            .unwrap()
    );
    let page = store.list_watch_history_keyset(None, 2).unwrap();
    assert_eq!(page[0].position_ms, 700);
    assert_eq!(page[0].thumb_ref.as_deref(), Some("ok.png"));
    assert_eq!(page[0].thumb_position_ms, Some(710));
    assert_eq!(page[1].media_key, b.media_key);
    let cursor = WatchHistoryCursor {
        media_key: page[1].media_key.clone(),
        updated_at_ms: page[1].updated_at_ms,
    };
    assert_eq!(
        store.list_watch_history_keyset(Some(&cursor), 2).unwrap()[0].media_key,
        c.media_key
    );
    assert_eq!(
        store
            .list_continue_watching(HistoryScope::Anime, 10)
            .unwrap()
            .len(),
        3
    );
    assert!(store.remove_watch_history(&a.media_key).unwrap());
    assert!(
        !store
            .save_vod_checkpoint(&next(&progress, 3, 900, 102))
            .unwrap()
    );
    assert!(
        !store
            .bind_history_thumb_cas(&progress, "main", "ep1", "late.png", 700)
            .unwrap()
    );
    assert_eq!(store.clear_watch_history().unwrap(), 2);
    for former in [initial_b, initial_c] {
        assert!(
            !store
                .save_vod_checkpoint(&next(&former, 2, 900, 102))
                .unwrap()
        );
    }
    assert!(
        store
            .list_watch_history_keyset(None, 10)
            .unwrap()
            .is_empty()
    );
    assert!(store.is_source_favorite(&a.media_key).unwrap());
}

#[test]
fn vod_history_writer_lease_rejects_stale_and_unconfirmed() {
    let store = IrisStore::open_in_memory().unwrap();
    let a = target("pack:one", "site", "42", "ep1");
    let old = start(&store, &a, 100);
    let mut b = a.clone();
    b.episode_key = "ep2".into();
    b.episode_name = "Second".into();
    b.history_scope = None;
    b.file_id = Some("f2".into());
    b.file_name = Some("second.mp4".into());
    b.pack_name = Some("Pack".into());
    b.season_number = Some(1);
    b.episode_number = Some(2);
    b.catalog_key = Some(iris_model::CatalogKey::new(iris_model::CatalogProvider::Tmdb, iris_model::CatalogKind::Movie, "42").unwrap());
    let candidate = event(&b, store.begin_vod_attempt(&b).unwrap(), 102);
    assert!(!store.save_vod_checkpoint(&candidate).unwrap());
    assert!(!store.save_vod_checkpoint(&next(&old, 2, 900, 102)).unwrap());
    assert_eq!(
        store.list_watch_history_keyset(None, 10).unwrap()[0].episode_key,
        "ep1"
    );
    assert!(
        store
            .cancel_vod_attempt(&b.media_key, &candidate.load_token)
            .unwrap()
    );
    assert!(
        !store
            .commit_vod_started(&VodCommitStarted {
                checkpoint: candidate
            })
            .unwrap()
    );
    let confirmation = start(&store, &b, 104);
    assert!(
        !store
            .commit_vod_started(&VodCommitStarted {
                checkpoint: next(&confirmation, 2, 900, 105)
            })
            .unwrap()
    );
    store
        .connection
        .lock()
        .execute_batch(
            "CREATE TRIGGER fail_watch_update BEFORE UPDATE ON watch_history
        BEGIN SELECT RAISE(ABORT, 'deliberate failure after lease update'); END;",
        )
        .unwrap();
    let update = next(&confirmation, 2, 50, 105);
    assert!(store.save_vod_checkpoint(&update).is_err());
    assert_eq!(
        store.list_watch_history_keyset(None, 10).unwrap()[0].position_ms,
        100
    );
    store
        .connection
        .lock()
        .execute_batch("DROP TRIGGER fail_watch_update")
        .unwrap();
    assert!(store.save_vod_checkpoint(&update).unwrap());
    assert!(!store.save_vod_checkpoint(&update).unwrap());
    assert!(!store.save_vod_checkpoint(&confirmation).unwrap());
    let record = &store.list_watch_history_keyset(None, 10).unwrap()[0];
    assert_eq!(record.episode_key, "ep2");
    assert_eq!(record.position_ms, 50);
    assert_eq!(record.history_scope, HistoryScope::Anime);
    let json = serde_json::to_value(record).unwrap();
    assert_eq!(json["fileId"], "f2");
    assert_eq!(json["fileName"], "second.mp4");
    assert_eq!(json["seasonNumber"], 1);
    assert_eq!(json["episodeNumber"], 2);
    assert_eq!(json["siteName"], "site");
    assert_eq!(json["packName"], "Pack");
    assert_eq!(json["catalogKey"], serde_json::json!({"provider":"tmdb","kind":"movie","id":"42"}));
    store.connection.lock().execute("UPDATE watch_history SET catalog_kind=NULL", []).unwrap();
    assert!(store.get_watch_history(&b.media_key).unwrap().unwrap().catalog_key.is_none());
}

#[test]
fn vod_checkpoint_preserves_thumbnail_until_episode_changes() {
    let store = IrisStore::open_in_memory().unwrap();
    let first_episode = target("pack:one", "site", "42", "ep1");
    let first_frame = start(&store, &first_episode, 100);
    assert!(
        store
            .bind_history_thumb_cas(&first_frame, "main", "ep1", "ep1.png", 120)
            .unwrap()
    );

    let progress = next(&first_frame, 2, 700, 101);
    assert!(store.save_vod_checkpoint(&progress).unwrap());
    let row = &store.list_watch_history_keyset(None, 1).unwrap()[0];
    assert_eq!(row.position_ms, 700);
    assert_eq!(row.thumb_ref.as_deref(), Some("ep1.png"));
    assert_eq!(row.thumb_position_ms, Some(120));

    let second_episode = target("pack:one", "site", "42", "ep2");
    start(&store, &second_episode, 102);
    let row = &store.list_watch_history_keyset(None, 1).unwrap()[0];
    assert_eq!(row.episode_key, "ep2");
    assert_eq!(row.thumb_ref, None);
    assert_eq!(row.thumb_position_ms, None);
}

fn target(config: &str, site: &str, item: &str, episode: &str) -> VodAttemptTarget {
    VodAttemptTarget {
        file_id: None,
        file_name: None,
        season_number: None,
        episode_number: None,
        catalog_key: None,
        media_key: MediaKey {
            config_id: config.into(),
            site_key: site.into(),
            item_id: item.into(),
        },
        title: "Same title".into(),
        poster_url: None,
        site_name: Some(site.into()),
        pack_name: None,
        line_key: "main".into(),
        line_name: "Main".into(),
        episode_key: episode.into(),
        episode_name: "First".into(),
        history_scope: Some(HistoryScope::Anime),
    }
}

fn event(target: &VodAttemptTarget, load_token: String, time: i64) -> VodCheckpoint {
    VodCheckpoint {
        media_key: target.media_key.clone(),
        load_token,
        seq: 1,
        position_ms: 100,
        duration_ms: Some(1_000),
        checkpoint_id: format!("start-{time}"),
        updated_at_ms: time,
    }
}

fn start(store: &IrisStore, target: &VodAttemptTarget, time: i64) -> VodCheckpoint {
    let checkpoint = event(target, store.begin_vod_attempt(target).unwrap(), time);
    assert!(
        store
            .commit_vod_started(&VodCommitStarted {
                checkpoint: checkpoint.clone()
            })
            .unwrap()
    );
    checkpoint
}

fn next(base: &VodCheckpoint, seq: u64, position_ms: u64, updated_at_ms: i64) -> VodCheckpoint {
    VodCheckpoint {
        seq,
        position_ms,
        updated_at_ms,
        duration_ms: None,
        checkpoint_id: format!("progress-{seq}"),
        ..base.clone()
    }
}
