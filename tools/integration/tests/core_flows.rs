use std::{path::Path, sync::Arc, time::Duration};

use iris_core::IrisCore;
use iris_integration::{FIXTURE, bridge_capture, check_fixture};
use iris_model::{HttpFetcher, HttpRequest, HttpResponse, IrisError, MemorySecureStore};
use iris_source_pack::fixture_pack::{FixturePack, SUBSCRIPTION};
use serde_json::{Value, json};

#[test]
fn both_bridges_match_the_reducer_fixture() {
    let cache = tempfile::tempdir().unwrap();
    check_fixture(&bridge_capture(cache.path(), FIXTURE).unwrap(), FIXTURE).unwrap();
}

#[tokio::test]
async fn cold_start_and_catalog_credentials() {
    let cache = tempfile::tempdir().unwrap();
    let secure = Arc::new(MemorySecureStore::default());
    let core = open(cache.path(), secure.clone());
    let status = call(&core, "core.status", json!({})).await;
    assert_eq!(status["dbMode"], "file");
    assert_eq!(status["activePackInstalled"], false);
    assert_eq!(status["autoNextEnabled"], true);
    assert_eq!(
        rpc(&core, "catalog.tmdb_home", json!({})).await["error"]["code"],
        "NOT_CONFIGURED"
    );
    assert_eq!(
        call(&core, "catalog.bangumi_calendar", json!({})).await["days"]
            .as_array()
            .unwrap()
            .len(),
        7
    );
    assert_eq!(
        call(
            &core,
            "catalog.bangumi_search",
            json!({"keyword":"星夜", "offset":0,"limit":20})
        )
        .await["items"]
            .as_array()
            .unwrap()
            .len(),
        1
    );
    let key = "sensitive-fixture-tmdb-key";
    assert_eq!(
        call(&core, "catalog.set_tmdb_config", json!({"apiKey":key})).await["configured"],
        true
    );
    assert_eq!(
        call(&core, "catalog.tmdb_home", json!({})).await["items"][0]["title"],
        "Star Journey"
    );
    for method in ["catalog.get_tmdb_config", "core.status", "backup.export"] {
        assert!(
            !rpc(&core, method, json!({}))
                .await
                .to_string()
                .contains(key)
        );
    }
    let error = iris_core::sanitize_error_message(&format!(
        "upstream rejected https://fixture.invalid/watch?api_key={key}"
    ));
    assert!(!error.contains(key));
}

#[tokio::test]
async fn installing_a_pack_resumes_the_original_search_once() {
    let cache = tempfile::tempdir().unwrap();
    let core = open(cache.path(), Arc::new(MemorySecureStore::default()));
    let mut events = core.subscribe_events();
    assert_eq!(
        rpc(
            &core,
            "source_pack.search_sync",
            json!({"query":"样本剧","siteKeys":["sample"]})
        )
        .await["error"]["code"],
        "NOT_CONFIGURED"
    );
    let install = call(&core, "source_pack.install_fixture", json!({})).await;
    let request = &install["pendingContinuation"]["requestId"];
    let site = event(&mut events).await;
    assert_eq!(site["kind"], "search_site_finished");
    assert_eq!(&site["requestId"], request);
    assert_eq!(site["event"]["items"][0]["title"], "样本剧");
    assert_eq!(
        event(&mut events).await,
        json!({"kind":"search_finished","requestId":request,"outcome":"completed"})
    );
    let again = call(&core, "source_pack.install_fixture", json!({})).await;
    assert!(again.get("pendingContinuation").is_none());
    assert_eq!(install["status"]["configId"], again["status"]["configId"]);
}

#[tokio::test]
async fn vod_history_and_loopback_proxy() {
    let cache = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(cache.path().into()).unwrap();
    let config = call(&core, "source_pack.status", json!({})).await["configId"].clone();
    let key_a = json!({"config_id":config,"site_key":"sample","item_id":"series-7"});
    let key_b = json!({"config_id":config,"site_key":"a","item_id":"series-7"});
    let target = target(&core, &key_a, 0, "ep2").await;
    let initial = call(&core, "source_pack.resolve_episode", target.clone()).await;
    assert_eq!(initial["outcome"], "media");
    let uri = initial["playRequest"]["engineUri"].as_str().unwrap();
    let playlist = reqwest::get(uri)
        .await
        .unwrap()
        .error_for_status()
        .unwrap()
        .text()
        .await
        .unwrap();
    let segment = playlist
        .lines()
        .find(|line| !line.starts_with('#'))
        .unwrap();
    let segment = reqwest::Url::parse(uri).unwrap().join(segment).unwrap();
    let bytes = reqwest::get(segment.clone())
        .await
        .unwrap()
        .error_for_status()
        .unwrap()
        .bytes()
        .await
        .unwrap();
    assert_eq!(bytes.as_ref(), b"iris-fixture:ep2\n");
    let id = &initial["playRequest"]["requestId"];
    assert_eq!(watch(&core).await.as_array().unwrap().len(), 0);
    call(
        &core,
        "playback.engine_event",
        json!({"type":"firstFrame","requestId":id}),
    )
    .await;
    assert_eq!(watch(&core).await.as_array().unwrap().len(), 0);
    start(&core, &initial).await;
    call(
        &core,
        "playback.engine_event",
        json!({"type":"progress","requestId":id,"positionMs":300000,"durationMs":1440000}),
    )
    .await;
    assert_eq!(watch(&core).await[0]["position_ms"], 300000);
    call(&core, "playback.stop", json!({})).await;
    assert!(!reqwest::get(segment).await.unwrap().status().is_success());
    let resume = call(&core, "playback.select", json!({"target":target})).await;
    assert_eq!(resume["playRequest"]["startPositionMs"], 300000);
    let detail = call(&core, "source_pack.site_detail", json!({"mediaKey":key_a})).await;
    let line = &detail["detail"]["lines"][1];
    let episodes: Vec<_> = line["episodes"]
        .as_array()
        .unwrap()
        .iter()
        .map(|item| json!({"episodeKey":item["key"],"name":item["name"]}))
        .collect();
    let mut switch = json!({"targetLineKey":line["key"],"targetLineName":line["name"],"targetEpisodes":episodes,"currentPositionMs":300000,"seekWindow":{"startMs":0,"endMs":1440000}});
    let backup = call(&core, "playback.line_switch", switch.clone()).await;
    assert_eq!(backup["canSeek"], true);
    assert_eq!(backup["seekTargetMs"], 300000);
    assert_eq!(backup["playRequest"]["startPositionMs"], 300000);
    let back = call(&core, "playback.select", json!({"target":target})).await;
    assert_eq!(back["playRequest"]["startPositionMs"], 300000);
    switch["seekWindow"] = Value::Null;
    let backup = call(&core, "playback.line_switch", switch).await;
    assert_eq!(backup["canSeek"], false);
    assert_eq!(backup["playRequest"]["startPositionMs"], 0);
    let b = call(
        &core,
        "source_pack.resolve_episode",
        self::target(&core, &key_b, 0, "ep2").await,
    )
    .await;
    start(&core, &b).await;
    for key in [&key_a, &key_b] {
        call(
            &core,
            "library.set_source_favorite",
            json!({"mediaKey":key,"desired":true,"title":"同名剧"}),
        )
        .await;
    }
    call(&core,"library.set_catalog_favorite",json!({"key":{"provider":"tmdb","kind":"movie","id":"101"},"desired":true,"title":"同名剧"})).await;
    call(
        &core,
        "library.remove_watch_history",
        json!({"mediaKey":key_a}),
    )
    .await;
    let history = watch(&core).await;
    assert_eq!(history.as_array().unwrap().len(), 1);
    assert_eq!(history[0]["media_key"], key_b);
    call(&core, "library.clear_watch_history", json!({})).await;
    assert_eq!(watch(&core).await, json!([]));
    assert_eq!(
        call(&core, "library.list_source_favorites", json!({})).await["items"]
            .as_array()
            .unwrap()
            .len(),
        2
    );
    assert_eq!(
        call(&core, "library.list_catalog_favorites", json!({})).await["items"]
            .as_array()
            .unwrap()
            .len(),
        1
    );
}

#[tokio::test]
async fn live_switch_and_iptv_confirmation() {
    let cache = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(cache.path().into()).unwrap();
    let mut events = core.subscribe_events();
    let a = call(
        &core,
        "live.enter_room",
        json!({"platform":"bilibili","roomId":"a"}),
    )
    .await;
    assert_eq!(
        event(&mut events).await["generation"],
        a["danmakuGeneration"]
    );
    let uri = a["playRequest"]["engineUri"].as_str().unwrap();
    let b = call(
        &core,
        "live.enter_room",
        json!({"platform":"bilibili","roomId":"b"}),
    )
    .await;
    assert_ne!(a["danmakuGeneration"], b["danmakuGeneration"]);
    assert_eq!(
        event(&mut events).await["generation"],
        b["danmakuGeneration"]
    );
    call(
        &core,
        "live.stop_room",
        json!({"generation":a["danmakuGeneration"]}),
    )
    .await;
    assert!(!reqwest::get(uri).await.unwrap().status().is_success());
    assert!(
        reqwest::get(b["playRequest"]["engineUri"].as_str().unwrap())
            .await
            .unwrap()
            .status()
            .is_success()
    );
    assert_eq!(
        rpc(&core, "cast.start", json!({"scene":"platform_live"})).await["error"]["code"],
        "PLAYBACK_UNSUPPORTED"
    );
    let snapshot = call(&core, "iptv.get_snapshot", json!({"sourceId":"regional"})).await;
    let refresh = call(&core, "iptv.refresh_source", json!({"sourceId":"regional"})).await;
    assert_eq!(refresh["refreshed"], false);
    assert_eq!(refresh["snapshot"], snapshot["snapshot"]);
    let channels = snapshot["snapshot"]["channels"].as_array().unwrap();
    let params = |index: usize| {
        let key = &channels[index]["key"];
        json!({"sourceId":"regional","groupName":key["group_name"],"channelId":key["channel_id"],"lineIndex":0})
    };
    let mut a_params = params(0);
    let a = call(&core, "iptv.select_channel", a_params.clone()).await;
    a_params["requestId"] = a["playRequest"]["requestId"].clone();
    assert_eq!(
        call(&core, "iptv.confirm_first_frame", a_params.clone()).await["committed"],
        true
    );
    let mut b_params = params(1);
    let b = call(&core, "iptv.select_channel", b_params.clone()).await;
    b_params["requestId"] = b["playRequest"]["requestId"].clone();
    call(
        &core,
        "playback.engine_event",
        json!({"type":"failed","requestId":b_params["requestId"],"errorCode":"DECODE_FAILED"}),
    )
    .await;
    assert_eq!(
        call(&core, "iptv.confirm_first_frame", b_params).await["committed"],
        false
    );
    assert_ne!(a["playRequest"]["requestId"], b["playRequest"]["requestId"]);
    assert_eq!(
        call(&core, "iptv.confirm_first_frame", a_params.clone()).await["committed"],
        false
    );
    let last = call(&core, "iptv.get_last_channel", json!({})).await;
    assert_eq!(last["record"]["key"]["channel_id"], a_params["channelId"]);
}

#[tokio::test]
async fn cancelled_pan_auth_does_not_play_and_confirmation_retries_once() {
    let cache = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(cache.path().into()).unwrap();
    let config = call(&core, "source_pack.status", json!({})).await["configId"].clone();
    let key = json!({"config_id":config,"site_key":"pan","item_id":"series-7"});
    let target = target(&core, &key, 0, "E02").await;
    let pending = call(&core, "source_pack.resolve_episode", target.clone()).await;
    assert_eq!(pending["outcome"], "needsAuth");
    let open = call(
        &core,
        "pan.open_auth",
        json!({"entry":"playback","requirementId":pending["authRequirement"]["requirementId"]}),
    )
    .await;
    let begin = call(
        &core,
        "pan.start_auth",
        json!({"requestId":open["requestId"],"methodId":"manual"}),
    )
    .await;
    call(
        &core,
        "pan.cancel_auth",
        json!({"authAttemptId":begin["authAttemptId"]}),
    )
    .await;
    assert_eq!(watch(&core).await, json!([]));
    assert_eq!(
        call(&core, "pan.accounts", json!({})).await["accounts"][0]["state"],
        "missing"
    );
    let open = call(
        &core,
        "pan.open_auth",
        json!({"entry":"playback","requirementId":pending["authRequirement"]["requirementId"]}),
    )
    .await;
    let begin = call(
        &core,
        "pan.start_auth",
        json!({"requestId":open["requestId"],"methodId":"manual"}),
    )
    .await;
    let input = json!({"authAttemptId":begin["authAttemptId"],"input":{"type":"manual","fields":{"cookie":"fixture-cookie"}}});
    let authorized = call(&core, "pan.advance_auth", input.clone()).await;
    assert_eq!(authorized["continuationResult"], "resolved");
    assert_eq!(
        authorized["playRequest"]["episodeKey"],
        target["episodeKey"]
    );
    let again = rpc(&core, "pan.advance_auth", input).await;
    assert!(again["ok"] == false || again["data"]["continuationResult"] != "resolved");
    assert_eq!(watch(&core).await, json!([]));
}

#[tokio::test]
async fn invalid_source_pack_upgrade_preserves_last_good_pack_on_reopen() {
    let cache = tempfile::tempdir().unwrap();
    let secure = Arc::new(MemorySecureStore::default());
    let core = open(cache.path(), secure.clone());
    let installed = call(
        &core,
        "source_pack.install_or_update",
        json!({"subscriptionUrl":SUBSCRIPTION}),
    )
    .await;
    let bad = rpc(
        &core,
        "source_pack.install_or_update",
        json!({"subscriptionUrl":"https://bad.example.invalid/manifest.json"}),
    )
    .await;
    assert_eq!(bad["error"]["code"], "PACK_VERIFICATION_FAILED");
    assert_eq!(
        call(&core, "source_pack.status", json!({})).await,
        installed["status"]
    );
    drop(core);
    let core = open(cache.path(), secure);
    assert_eq!(
        call(&core, "source_pack.status", json!({})).await,
        installed["status"]
    );
}

fn open(directory: &Path, secure: Arc<MemorySecureStore>) -> IrisCore {
    IrisCore::open(
        &directory.join("core.sqlite"),
        directory.join("cache"),
        secure,
        Arc::new(CatalogHttp),
    )
    .unwrap()
}

struct CatalogHttp;

#[async_trait::async_trait]
impl HttpFetcher for CatalogHttp {
    async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
        let url = request.resolved_url()?;
        let body = match (url.host_str(), url.path()) {
            (Some("api.bgm.tv"), "/calendar") => json!([]),
            (Some("api.bgm.tv"), "/v0/search/subjects") => {
                json!({"total":1,"offset":0,"limit":20,"data":[{"id":202,"type":2,"name":"星夜の手紙","name_cn":"星夜回信","nsfw":false}]})
            }
            (Some("api.themoviedb.org"), "/3/trending/all/day" | "/3/trending/all/week") => {
                assert!(
                    url.query_pairs()
                        .any(|(key, value)| key == "api_key"
                            && value == "sensitive-fixture-tmdb-key")
                );
                json!({"page":1,"total_pages":1,"results":[{"id":101,"media_type":"movie","title":"Star Journey","original_title":"Star Journey"}]})
            }
            (Some("bad.example.invalid"), "/manifest.json") => {
                let fixture = FixturePack::default();
                let mut manifest = serde_json::to_value(fixture.manifest).unwrap();
                manifest["bundle"]["sha256"] = json!("0".repeat(64));
                manifest
            }
            (Some("bad.example.invalid"), "/2026.12.1/bundle.js") => {
                return Ok(HttpResponse::new(200, FixturePack::default().bundle));
            }
            (Some("bad.example.invalid"), "/2026.12.1/sites.json") => {
                return Ok(HttpResponse::new(200, FixturePack::default().sites));
            }
            _ => return Ok(HttpResponse::new(404, Vec::new())),
        };
        Ok(HttpResponse::new(200, body.to_string()))
    }
}

async fn rpc(core: &IrisCore, method: &str, params: Value) -> Value {
    serde_json::from_str(&core.call_json(method, &params.to_string()).await).unwrap()
}

async fn call(core: &IrisCore, method: &str, params: Value) -> Value {
    let response = rpc(core, method, params).await;
    assert_eq!(response["ok"], true, "{method}: {response}");
    response["data"].clone()
}

async fn event(receiver: &mut tokio::sync::broadcast::Receiver<String>) -> Value {
    serde_json::from_str(
        &tokio::time::timeout(Duration::from_secs(5), receiver.recv())
            .await
            .unwrap()
            .unwrap(),
    )
    .unwrap()
}

async fn watch(core: &IrisCore) -> Value {
    call(core, "library.watch_history", json!({})).await["items"].clone()
}

async fn start(core: &IrisCore, response: &Value) {
    let id = &response["playRequest"]["requestId"];
    call(
        core,
        "playback.engine_event",
        json!({"type":"resolved","requestId":id}),
    )
    .await;
    let frame = call(
        core,
        "playback.engine_event",
        json!({"type":"firstFrame","requestId":id}),
    )
    .await;
    assert_eq!(frame["commits"].as_array().unwrap().len(), 1);
}

async fn target(core: &IrisCore, key: &Value, line: usize, token: &str) -> Value {
    let detail = call(core, "source_pack.site_detail", json!({"mediaKey":key})).await;
    let line = &detail["detail"]["lines"][line];
    let episode = line["episodes"]
        .as_array()
        .unwrap()
        .iter()
        .find(|episode| episode["token"] == token)
        .unwrap();
    json!({"mediaKey":key,"lineKey":line["key"],"lineName":line["name"],"episodeKey":episode["key"],"episodeName":episode["name"],"episodeToken":episode["token"],"title":"同名剧"})
}
