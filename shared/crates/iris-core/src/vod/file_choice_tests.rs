use iris_model::HttpFetcher;
use iris_net::ReqwestHttpFetcher;

use super::*;

async fn call(core: &IrisCore, method: &str, params: Value) -> Value {
    let reply: Value =
        serde_json::from_str(&core.call_json(method, &params.to_string()).await).unwrap();
    assert_eq!(reply["ok"], true, "{method}: {reply}");
    reply["data"].clone()
}

#[tokio::test]
async fn pan_selected_file_survives_authorization_and_keeps_original_episode() {
    let core = IrisCore::open_preview(std::env::temp_dir()).unwrap();
    let pack = call(&core, "source_pack.status", json!({})).await;
    let media_key = json!({"config_id":pack["configId"],"site_key":"pan","item_id":"series-7"});
    let detail = call(
        &core,
        "source_pack.site_detail",
        json!({"mediaKey":media_key}),
    )
    .await;
    let line = &detail["detail"]["lines"][0];
    let episode = &line["episodes"][0];
    assert_eq!(episode["token"], "E01");
    let target = json!({
        "mediaKey":media_key,"lineKey":line["key"],"lineName":line["name"],
        "episodeKey":episode["key"],"episodeName":episode["name"],"episodeToken":episode["token"],
        "title":"Fixture","startPositionMs":2500
    });
    let original: VodTarget = serde_json::from_value(target.clone()).unwrap();
    assert!(original.file_id.is_none());
    let choices = core
        .pan_play_outcome(
            json!({"kind":"files","items":[{"fileId":"E02"}]}),
            &original,
            0,
        )
        .await
        .unwrap();
    assert_eq!(choices["outcome"], "fileChoices");
    let mut selected = target;
    selected["fileId"] = choices["files"][0]["fileId"].clone();
    let pending = call(&core, "playback.select", json!({"target":selected})).await;
    assert_eq!(pending["outcome"], "needsAuth");
    let open = call(
        &core,
        "pan.open_auth",
        json!({"entry":"playback","requirementId":pending["authRequirement"]["requirementId"]}),
    )
    .await;
    let started = call(
        &core,
        "pan.start_auth",
        json!({"requestId":open["requestId"],"methodId":"manual"}),
    )
    .await;
    let resumed = call(&core, "pan.advance_auth", json!({"authAttemptId":started["authAttemptId"],"input":{"type":"manual","fields":{"cookie":"fixture-cookie"}}})).await;
    assert_eq!(resumed["continuationResult"], "resolved");
    assert_eq!(resumed["playRequest"]["episodeKey"], episode["key"]);
    assert_eq!(resumed["playRequest"]["startPositionMs"], 2500);

    let http = ReqwestHttpFetcher::new().unwrap();
    let playlist_uri = resumed["playRequest"]["engineUri"].as_str().unwrap();
    let playlist = http.send(HttpRequest::get(playlist_uri)).await.unwrap();
    let playlist = std::str::from_utf8(&playlist.body).unwrap();
    let segment = playlist
        .lines()
        .find(|line| !line.starts_with('#') && !line.is_empty())
        .unwrap();
    let uri = url::Url::parse(playlist_uri)
        .unwrap()
        .join(segment)
        .unwrap();
    let media = http.send(HttpRequest::get(uri.as_str())).await.unwrap();
    assert_eq!(media.body.as_ref(), b"iris-fixture:E02\n");
}
