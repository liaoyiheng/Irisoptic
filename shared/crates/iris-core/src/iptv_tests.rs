use std::sync::Arc;

use iris_model::{HttpResponse, MemorySecureStore};
use iris_net::{MockHttpFetcher, MockRoute};
use serde_json::{Value, json};

use super::IrisCore;

async fn call(core: &IrisCore, method: &str, params: Value) -> Value {
    serde_json::from_str(&core.call_json(method, &params.to_string()).await).unwrap()
}

#[tokio::test]
async fn local_playlist_import_persists_channels_and_rejects_single_hls() {
    let directory = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(directory.path().to_owned()).unwrap();
    let imported = call(
        &core,
        "iptv.import_local",
        json!({
            "name":"Local stations",
            "content":"#EXTM3U\n#EXTINF:-1 tvg-id=\"news\" group-title=\"News\",Channel One\nhttps://stream.example.invalid/live.m3u8\n"
        }),
    )
    .await;
    assert_eq!(imported["ok"], true, "{imported}");
    assert_eq!(imported["data"]["imported"], true);
    assert_eq!(imported["data"]["snapshot"]["channels"].as_array().unwrap().len(), 1);
    let playlist_path = directory.path().join("channels.m3u");
    std::fs::write(&playlist_path, "News,#genre#\nPath Channel,https://stream.example.invalid/path.m3u8\n").unwrap();
    let from_path = call(&core, "iptv.import_local", json!({"name":"Path stations","path":playlist_path})).await;
    assert_eq!(from_path["ok"], true, "{from_path}");
    assert_eq!(from_path["data"]["snapshot"]["channels"][0]["name"], "Path Channel");

    let hls = call(
        &core,
        "iptv.import_local",
        json!({"name":"Not a channel list","content":"#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6,\nhttps://stream.example.invalid/seg.ts\n"}),
    )
    .await;
    assert_eq!(hls["ok"], false);
    assert!(hls["error"]["message"].as_str().unwrap().contains("单路 HLS"));
}

#[tokio::test]
async fn epg_range_returns_multiple_programmes_with_catchup_urls() {
    let directory = tempfile::tempdir().unwrap();
    let http = Arc::new(MockHttpFetcher::new());
    http.add_route(MockRoute::new(
        iris_model::HttpMethod::Get,
        "/guide.xml",
        HttpResponse::new(200, r#"<tv><channel id="news"><display-name>News</display-name></channel><programme start="20231114200000 +0000" stop="20231114203000 +0000" channel="news"><title>First</title></programme><programme start="20231114203000 +0000" stop="20231114210000 +0000" channel="news"><title>Second</title></programme><programme start="20231114210000 +0000" stop="20231114213000 +0000" channel="news"><title>Third</title></programme></tv>"#),
    ));
    let core = IrisCore::open_in_memory(
        directory.path().to_owned(),
        Arc::new(MemorySecureStore::default()),
        http.clone(),
    ).unwrap();
    let imported = call(&core, "iptv.import_local", json!({
        "name":"Archive test",
        "epgUrl":"https://epg.example.invalid/guide.xml",
        "content":"#EXTM3U\n#EXTINF:-1 tvg-id=\"news\" catchup=\"default\" catchup-source=\"https://archive.example.invalid/${start}\" catchup-days=\"2000\",News\nhttps://tv.example.invalid/live.m3u8\n"
    })).await;
    assert_eq!(imported["ok"], true, "{imported}");
    let channel = &imported["data"]["snapshot"]["channels"][0]["key"];
    let result = call(&core, "iptv.get_epg", json!({
        "sourceId":channel["source_id"],"groupName":channel["group_name"],"channelId":channel["channel_id"],
        "atMs":1_699_994_000_000_i64,"startAtMs":1_699_992_000_000_i64,"endAtMs":1_700_000_000_000_i64
    })).await;
    assert_eq!(result["ok"], true, "{result}");
    let programmes = result["data"]["programmes"].as_array().unwrap();
    assert_eq!(programmes.len(), 3);
    assert!(programmes.iter().all(|programme| programme["canCatchup"] == true));
    assert!(programmes.iter().all(|programme| programme["catchupUrl"].is_string()));
    assert_eq!(result["data"]["now"]["title"], "Second");
    http.assert_requested(iris_model::HttpMethod::Get, "/guide.xml", 1);
}

#[tokio::test]
async fn epg_range_keeps_now_next_aliases_and_enriched_programmes() {
    let directory = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(directory.path().to_owned()).unwrap();
    let snapshot = call(&core, "iptv.get_snapshot", json!({"sourceId":"metro"})).await;
    assert_eq!(snapshot["ok"], true, "{snapshot}");
    let channel = &snapshot["data"]["snapshot"]["channels"][0]["key"];
    let result = call(
        &core,
        "iptv.get_epg",
        json!({
            "sourceId":channel["source_id"],
            "groupName":channel["group_name"],
            "channelId":channel["channel_id"],
            "atMs":1_700_000_000_000_i64,
            "days":5
        }),
    )
    .await;
    assert_eq!(result["ok"], true, "{result}");
    assert!(result["data"]["programmes"].is_array());
    assert!(result["data"]["now"].is_null() || result["data"]["now"].is_object());
    assert!(result["data"]["next"].is_null() || result["data"]["next"].is_object());
}

#[tokio::test]
async fn epg_rejects_incomplete_or_excessive_ranges() {
    let directory = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(directory.path().to_owned()).unwrap();
    let incomplete = call(&core, "iptv.get_epg", json!({"sourceId":"metro","groupName":"General","channelId":"missing","startAtMs":1})).await;
    assert_eq!(incomplete["ok"], false);
    let excessive = call(&core, "iptv.get_epg", json!({"sourceId":"metro","groupName":"General","channelId":"missing","startAtMs":0,"endAtMs":i64::MAX})).await;
    assert_eq!(excessive["ok"], false);
}

#[tokio::test]
async fn guide_settings_and_watch_region_survive_reopen() {
    let dir = tempfile::tempdir().unwrap();
    let secrets = Arc::new(MemorySecureStore::default());
    let open = || IrisCore::open(&dir.path().join("test.db"),dir.path().join("cache"),
        secrets.clone(),Arc::new(MockHttpFetcher::new())).unwrap();
    let core = open();
    let imported = call(&core,"iptv.import_local",json!({"name":"News",
        "content":"News,#genre#\nNews,https://tv.example.invalid/news.m3u8\n"})).await;
    let id = &imported["data"]["source"]["sourceId"];
    assert!(id.is_string(),"{imported}");
    let params = json!({"sourceId":id,"channelId":"news","epgChannelId":"guide","offsetHours":-3});
    let offset = call(&core,"iptv.set_epg_offset",params.clone()).await;
    assert_eq!(offset["data"]["epgOffsetHours"],-3,"{offset}");
    assert_eq!(call(&core,"iptv.set_epg_offset",json!({"sourceId":id,"offsetHours":13})).await["ok"],false);
    assert_eq!(call(&core,"iptv.set_channel_mapping",params.clone()).await["data"]["saved"],true);
    let prefs=json!({"language":"en-US","region":"US","watchRegion":"JP","certification":"","includeAdult":false});
    let result=call(&core,"catalog.set_preferences",prefs.clone()).await;
    assert_eq!(result["ok"],true,"{result}");
    assert_eq!(core.tmdb.config().watch_region,"JP");
    drop(core);
    let core=open();
    assert_eq!(core.tmdb.config().watch_region,"JP");
    let read=call(&core,"settings.get",json!({"key":"catalogPreferences"})).await;
    assert_eq!(serde_json::from_str::<Value>(read["data"]["value"].as_str().unwrap()).unwrap(),prefs);
    let sources=call(&core,"iptv.list_sources",json!({})).await;
    assert_eq!(sources["data"]["sources"][0]["epgOffsetHours"],-3);
    assert_eq!(call(&core,"iptv.get_snapshot",params.clone()).await["data"]["snapshot"]["epgOffsetHours"],-3);
    let list=call(&core,"iptv.list_channel_mappings",params.clone()).await;
    assert_eq!(list["data"]["mappings"][0]["epgChannelId"],"guide","{list}");
    for deleted in [true,false] {
        assert_eq!(call(&core,"iptv.delete_channel_mapping",params.clone()).await["data"]["deleted"],deleted);
    }
    assert_eq!(call(&core,"iptv.list_channel_mappings",params).await["data"]["mappings"],json!([]));
}
