use std::{future::poll_fn, task::Poll};

use super::*;

async fn call(core: &IrisCore, method: &str, params: Value) -> Value {
    core.dispatch(method, &params).await.unwrap()
}

async fn vod_target(core: &IrisCore) -> VodTarget {
    let pack = call(core, "source_pack.status", json!({})).await;
    let media_key = json!({"config_id":pack["configId"],"site_key":"sample","item_id":"series-7"});
    let detail = call(
        core,
        "source_pack.site_detail",
        json!({"mediaKey":media_key}),
    )
    .await;
    let line = &detail["detail"]["lines"][0];
    let episode = &line["episodes"][0];
    serde_json::from_value(json!({
        "mediaKey":media_key,"lineKey":line["key"],"lineName":line["name"],
        "episodeKey":episode["key"],"episodeName":episode["name"],"episodeToken":episode["token"],
        "title":"Fixture"
    }))
    .unwrap()
}

async fn iptv_params(core: &IrisCore) -> Value {
    let snapshot = call(core, "iptv.get_snapshot", json!({"sourceId":"metro"})).await;
    let key = &snapshot["snapshot"]["channels"][0]["key"];
    json!({"sourceId":"metro","groupName":key["group_name"],"channelId":key["channel_id"],"lineIndex":0})
}

async fn select_iptv(core: &IrisCore) -> (PlayRequest, Value) {
    let mut params = iptv_params(core).await;
    let result = call(core, "iptv.select_channel", params.clone()).await;
    let play = play_request(result);
    params["requestId"] = json!(play.request_id);
    (play, params)
}

fn play_request(mut value: Value) -> PlayRequest {
    serde_json::from_value(value["playRequest"].take()).unwrap()
}

async fn assert_proxy(core: &IrisCore, request: &PlayRequest, active: bool) {
    let task = request.proxy_task_id.as_deref().unwrap();
    assert_eq!(core.proxy.get_stream_stats(task).await.is_ok(), active);
}

#[tokio::test]
async fn stale_vod_stop_leaves_iptv_and_new_vod_playing() {
    let core = IrisCore::open_preview(std::env::temp_dir()).unwrap();
    let target = vod_target(&core).await;
    let old = play_request(core.resolve_episode(target.clone()).await.unwrap());
    let stop = json!({"scene":"VoD","requestId":old.request_id});

    let (iptv, _) = select_iptv(&core).await;
    call(&core, "playback.stop", stop.clone()).await;
    assert_proxy(&core, &iptv, true).await;

    let current = play_request(core.resolve_episode(target).await.unwrap());
    assert_ne!(old.request_id, current.request_id);
    call(&core, "playback.stop", stop).await;
    assert_eq!(core.vod_epoch().await, current.request_id);
    assert_proxy(&core, &current, true).await;
}

#[tokio::test]
async fn iptv_stop_releases_only_the_matching_attempt() {
    let core = IrisCore::open_preview(std::env::temp_dir()).unwrap();
    let (old, _) = select_iptv(&core).await;
    let (current, confirmation) = select_iptv(&core).await;
    call(
        &core,
        "playback.stop",
        json!({"scene":"IPTV","requestId":old.request_id}),
    )
    .await;
    assert_proxy(&core, &current, true).await;

    call(
        &core,
        "playback.stop",
        json!({"scene":"iptv","requestId":current.request_id}),
    )
    .await;
    assert_proxy(&core, &current, false).await;
    assert_eq!(
        call(&core, "iptv.confirm_first_frame", confirmation).await["committed"],
        false
    );
}

#[tokio::test]
async fn stale_vod_epoch_preserves_current_iptv_attempt() {
    let core = IrisCore::open_preview(std::env::temp_dir()).unwrap();
    let target = vod_target(&core).await;
    let old = play_request(core.resolve_episode(target.clone()).await.unwrap());
    let (iptv, confirmation) = select_iptv(&core).await;
    let error = core
        .resolve_episode_at(target, Some(old.request_id))
        .await
        .unwrap_err();
    assert_eq!(error.code, ErrorCode::Cancelled);
    assert_proxy(&core, &iptv, true).await;
    assert_eq!(
        call(&core, "iptv.confirm_first_frame", confirmation).await["committed"],
        true
    );
}

#[tokio::test]
async fn unscoped_stop_still_stops_vod_live_and_iptv() {
    let core = IrisCore::open_preview(std::env::temp_dir()).unwrap();
    let vod = play_request(core.resolve_episode(vod_target(&core).await).await.unwrap());
    call(&core, "playback.stop", json!({})).await;
    assert_eq!(core.vod_epoch().await, 0);
    assert_proxy(&core, &vod, false).await;

    let room = json!({"platform":"bilibili","roomId":"scene-test"});
    let live = play_request(call(&core, "live.enter_room", room).await);
    call(&core, "playback.stop", json!({})).await;
    assert_proxy(&core, &live, false).await;

    let (iptv, confirmation) = select_iptv(&core).await;
    call(&core, "playback.stop", json!({})).await;
    assert_proxy(&core, &iptv, false).await;
    assert_eq!(
        call(&core, "iptv.confirm_first_frame", confirmation).await["committed"],
        false
    );
}

#[tokio::test]
async fn stop_by_request_id_cannot_stop_a_different_scene() {
    let core = IrisCore::open_preview(std::env::temp_dir()).unwrap();
    let vod = play_request(core.resolve_episode(vod_target(&core).await).await.unwrap());
    let room = json!({"platform":"bilibili","roomId":"scene-test"});
    let live = play_request(call(&core, "live.enter_room", room).await);
    call(&core, "playback.stop", json!({"requestId":vod.request_id})).await;
    assert_proxy(&core, &live, true).await;
    call(
        &core,
        "playback.stop",
        json!({"scene":"PLATFORM_LIVE","requestId":live.request_id}),
    )
    .await;
    assert_proxy(&core, &live, false).await;
}

#[tokio::test]
async fn older_live_selection_waiting_to_stop_vod_yields_to_iptv() {
    let core = IrisCore::open_preview(std::env::temp_dir()).unwrap();
    let room = json!({"platform":"bilibili","roomId":"scene-test"});
    let channel = iptv_params(&core).await;
    let vod = core.vod.lock().await;
    let mut live = std::pin::pin!(core.dispatch("live.enter_room", &room));
    let mut iptv = std::pin::pin!(core.dispatch("iptv.select_channel", &channel));
    poll_fn(|cx| {
        assert!(live.as_mut().poll(cx).is_pending());
        assert!(iptv.as_mut().poll(cx).is_pending());
        Poll::Ready(())
    })
    .await;
    drop(vod);

    let (live, iptv) = tokio::join!(live, iptv);
    assert_eq!(live.unwrap_err().code, ErrorCode::Cancelled);
    assert_proxy(&core, &play_request(iptv.unwrap()), true).await;
}

#[tokio::test]
async fn playback_select_reuses_detail_without_an_upstream_lookup() {
    let core = IrisCore::open_preview(std::env::temp_dir()).unwrap();
    let mut target = vod_target(&core).await;
    // Only the cached detail contains this selection. A fresh lookup cannot match it.
    {
        let mut state = core.vod.lock().await;
        let line = &mut state.detail_cache.front_mut().unwrap().detail.lines[0];
        let episode = &mut line.episodes[0];
        episode.key = "dynamic-key".into();
        episode.name = "Dynamic episode".into();
        episode.token = "dynamic-token".into();
        target.episode_key.clone_from(&episode.key);
        target.episode_name.clone_from(&episode.name);
        target.episode_token.clone_from(&episode.token);
    }
    let result = core.resolve_episode(target).await.unwrap();
    assert_eq!(result["outcome"], "media");
}
