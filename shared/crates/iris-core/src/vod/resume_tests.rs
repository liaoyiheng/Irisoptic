use super::*;
#[path = "resume_pan_tests.rs"]
mod pan;
use iris_model::{CatalogKey, CatalogKind, CatalogProvider, VodCommitStarted};

fn seed(core: &IrisCore, target: &VodAttemptTarget) {
    let load_token = core.store.begin_vod_attempt(target).unwrap();
    assert!(
        core.store
            .commit_vod_started(&VodCommitStarted {
                checkpoint: VodCheckpoint {
                    media_key: target.media_key.clone(),
                    load_token,
                    seq: 0,
                    position_ms: 120000,
                    duration_ms: Some(240000),
                    checkpoint_id: "point".into(),
                    updated_at_ms: 1,
                },
            })
            .unwrap()
    );
}

async fn rpc(core: &IrisCore, key: &MediaKey) -> Value {
    let params =
        json!({"mediaKey":{"configId":key.config_id,"siteKey":key.site_key,"itemId":key.item_id}});
    serde_json::from_str(
        &core
            .call_json("playback.resume_history", &params.to_string())
            .await,
    )
    .unwrap()
}

async fn history(core: &IrisCore, site: &str) -> VodAttemptTarget {
    let status = core
        .dispatch("source_pack.status", &json!({}))
        .await
        .unwrap();
    let key = MediaKey {
        config_id: status["configId"].as_str().unwrap().into(),
        site_key: site.into(),
        item_id: "series-7".into(),
    };
    let (_, detail, _) = core
        .vod_detail(&key, None, CancellationToken::new())
        .await
        .unwrap();
    let line = &detail.lines[0];
    let ep = &line.episodes[0];
    VodAttemptTarget {
        media_key: key,
        title: "Title".into(),
        poster_url: None,
        site_name: None,
        pack_name: None,
        line_key: line.key.clone(),
        line_name: line.name.clone(),
        episode_key: ep.key.clone(),
        episode_name: ep.name.clone(),
        file_id: None,
        file_name: None,
        season_number: Some(3),
        episode_number: Some(1),
        catalog_key: Some(CatalogKey::new(CatalogProvider::Tmdb, CatalogKind::Tv, "42").unwrap()),
        history_scope: Some(HistoryScope::Drama),
    }
}

#[tokio::test]
async fn resume_matches_in_priority_order_and_never_guesses_between_lines() {
    let dir = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(dir.path().into()).unwrap();
    let mut row = history(&core, "sample").await;
    for tier in [
        "exact",
        "line_episode_name",
        "line_name_episode_name",
        "cross_line_candidates",
    ] {
        seed(&core, &row);
        let reply = rpc(&core, &row.media_key).await;
        assert_eq!(reply["ok"], true, "{reply}");
        let data = &reply["data"];
        assert_eq!(data["matchTier"], tier);
        if tier == "cross_line_candidates" {
            assert_eq!(data["outcome"], "episodeChoices");
            assert_eq!(data["candidates"].as_array().unwrap().len(), 2);
            assert_eq!(data["candidates"][1]["episodeToken"], "b1");
            assert!(data.get("playback").is_none());
            assert!(data["detail"]["lines"].is_array());
        } else {
            assert_eq!(data["outcome"], "media");
            assert_eq!(data["playback"]["playRequest"]["startPositionMs"], 120000);
            assert_eq!(data["matchedTarget"]["mediaKey"]["siteKey"], "sample");
            assert_eq!(data["matchedTarget"]["nextEpisode"]["episodeToken"], "ep2");
        }
        match tier {
            "exact" => row.episode_key = "old".into(),
            "line_episode_name" => row.line_key = "old".into(),
            _ => row.line_name.clear(),
        }
    }
}

#[tokio::test]
async fn unique_cross_line_resumes_original_file_and_commits_metadata_only_at_first_frame() {
    let dir = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(dir.path().into()).unwrap();
    let mut row = history(&core, "pan").await;
    row.line_key = "old".into();
    row.line_name.clear();
    row.file_id = Some("E02".into());
    row.file_name = Some("second.mp4".into());
    core.pan
        .engine
        .credentials()
        .merge_non_empty(
            iris_model::PanId::Quark,
            &[("cookie".into(), "fixture".into())].into(),
        )
        .unwrap();
    seed(&core, &row);
    let reply = rpc(&core, &row.media_key).await;
    assert_eq!(reply["ok"], true, "{reply}");
    let data = &reply["data"];
    assert_eq!(data["matchTier"], "cross_line_candidates");
    assert_eq!(data["outcome"], "media");
    assert_eq!(data["matchedTarget"]["fileId"], "E02");
    assert_eq!(data["matchedTarget"]["fileName"], "second.mp4");
    assert!(data["matchedTarget"]["nextEpisode"]["fileId"].is_null());
    assert_eq!(
        core.store
            .get_watch_history(&row.media_key)
            .unwrap()
            .unwrap()
            .line_key,
        "old"
    );
    let playback = &data["playback"];
    for kind in ["resolved", "firstFrame"] {
        core.dispatch(
            "playback.engine_event",
            &json!({"type":kind,"requestId":playback["state"]["requestId"],
            "loadToken":playback["loadToken"],"positionMs":120001}),
        )
        .await
        .unwrap();
    }
    let saved = core
        .store
        .get_watch_history(&row.media_key)
        .unwrap()
        .unwrap();
    assert_eq!(saved.position_ms, 120001);
    assert_eq!(saved.site_name.as_deref(), Some("网盘样本站"));
    assert_eq!(saved.pack_name.as_deref(), Some("联调样本"));
    assert_eq!(saved.catalog_key, row.catalog_key);
    assert_eq!(saved.file_id, row.file_id);
    assert_eq!(saved.file_name, row.file_name);
    assert_eq!(saved.season_number, row.season_number);
    assert_eq!(saved.episode_number, row.episode_number);
}

#[tokio::test]
async fn missing_history_site_detail_and_episode_return_distinct_codes() {
    let dir = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(dir.path().into()).unwrap();
    let mut row = history(&core, "sample").await;
    assert_eq!(
        rpc(&core, &row.media_key).await["error"]["code"],
        "HISTORY_NOT_FOUND"
    );
    row.episode_name = "missing".into();
    row.episode_key = "missing".into();
    for (site, item, code) in [
        ("sample", "series-7", "EPISODE_UNAVAILABLE"),
        ("sample", "missing", "DETAIL_UNAVAILABLE"),
        ("f", "series-7", "SITE_UNAVAILABLE"),
    ] {
        row.media_key.site_key = site.into();
        row.media_key.item_id = item.into();
        seed(&core, &row);
        let reply = rpc(&core, &row.media_key).await;
        assert_eq!(reply["ok"], false);
        assert_eq!(reply["error"]["code"], code);
        assert!(
            core.store
                .get_watch_history(&row.media_key)
                .unwrap()
                .is_some()
        );
    }
}
