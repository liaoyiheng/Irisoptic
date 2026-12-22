use super::*;
use iris_model::{FakeClock, HttpMethod, MemorySecureStore};
use iris_net::{MockHttpFetcher, MockRoute};

const GUIDE_URL: &str = "https://epg.example.invalid/guide.xml";

#[test]
fn source_configs_include_sources_without_loaded_snapshots() {
    let store = Arc::new(IptvStore {
        clock: Arc::new(iris_model::SystemClock::default()),
        store: Arc::new(IrisStore::open_in_memory().unwrap()),
        epg_writes: Default::default(),
    });
    let mut fixtures = iris_iptv::fixtures::preview_sources().into_iter();
    let first = fixtures.next().unwrap();
    let second = fixtures.next().unwrap();
    let first_id = &first.config.source_id;
    let second_id = &second.config.source_id;
    store.store.upsert_iptv_source(&first.config).unwrap();
    store
        .store
        .import_iptv_source(&second.config, &second.snapshot)
        .unwrap();

    let configs = store.list_source_configs().unwrap();
    assert_eq!(configs.len(), 2);
    assert!(configs.contains(&first.config));
    assert!(configs.contains(&second.config));
    assert!(store.load_snapshot(first_id).unwrap().is_none());
    assert!(store.load_snapshot("unknown").unwrap().is_none());
    let saved = store.load_snapshot(second_id).unwrap().unwrap();
    assert!(saved.config == second.config);
    assert!(saved.snapshot == second.snapshot);

    let service = IptvService::new(
        Arc::new(MockHttpFetcher::new()),
        Arc::new(FakeClock::new(100, 0)),
        store.clone(),
    )
    .unwrap();
    // A snapshot written after startup is available on the first source selection.
    store
        .store
        .replace_iptv_source_snapshot(&first.snapshot, first.config.updated_at_ms)
        .unwrap();
    assert!(service.select_source(first_id).unwrap() == first.snapshot);
}

#[tokio::test]
async fn epg_sqlite_cache_observes_ttls_and_clears_only_the_removed_source() {
    let directory = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(directory.path().to_owned()).unwrap();
    let store = &core.iptv.persistence;
    let source_id = "metro";
    let other_id = "regional";
    let alternate_url = "https://epg.example.invalid/alternate.xml";
    let cache = PersistedEpgCache {
        epg_url: GUIDE_URL.into(),
        fetched_at_ms: 10_000,
        programmes: vec![EpgProgramme {
            channel_id: "news".into(),
            title: "News".into(),
            start_at_ms: 9_000,
            end_at_ms: 11_000,
            description: None,
        }],
    };
    let saved_at = cache.fetched_at_ms;
    let key = epg_cache_key(source_id, GUIDE_URL);
    let lookup = |now| store.load_epg_cache(source_id, GUIDE_URL, now).unwrap();
    assert!(lookup(saved_at).is_none());
    store.save_epg_cache(source_id, GUIDE_URL, &cache).unwrap();
    store.save_epg_cache(other_id, GUIDE_URL, &cache).unwrap();
    let other_guide = PersistedEpgCache {
        epg_url: alternate_url.into(),
        ..cache.clone()
    };
    store
        .save_epg_cache(source_id, alternate_url, &other_guide)
        .unwrap();
    let soft_end = saved_at + EPG_SOFT_TTL_MS;
    let hard_end = saved_at + EPG_HARD_TTL_MS;
    assert!(matches!(lookup(soft_end), Some(EpgCacheEntry::Fresh(hit))
        if hit.epg_url == cache.epg_url && hit.fetched_at_ms == saved_at && hit.programmes == cache.programmes));
    for now in [soft_end + 1, hard_end] {
        assert!(
            matches!(lookup(now), Some(EpgCacheEntry::Stale(hit)) if hit.programmes == cache.programmes)
        );
    }
    assert!(lookup(hard_end + 1).is_none());
    assert_eq!(
        core.store.get_catalog_cache(&key, hard_end + 1).unwrap(),
        CatalogCacheLookup::Expired
    );

    core.store
        .put_catalog_cache(&key, "{", saved_at, EPG_SOFT_TTL_MS, EPG_HARD_TTL_MS)
        .unwrap();
    assert!(lookup(saved_at).is_none());
    assert!(lookup(soft_end + 1).is_none());
    core.dispatch("iptv.remove_source", &json!({"sourceId":source_id}))
        .await
        .unwrap();
    store.save_epg_cache(source_id, GUIDE_URL, &cache).unwrap();
    for url in [GUIDE_URL, alternate_url] {
        assert_eq!(
            core.store
                .get_catalog_cache(&epg_cache_key(source_id, url), saved_at)
                .unwrap(),
            CatalogCacheLookup::Miss
        );
    }
    assert!(matches!(
        store.load_epg_cache(other_id, GUIDE_URL, saved_at).unwrap(),
        Some(EpgCacheEntry::Fresh(_))
    ));
}

#[tokio::test]
async fn live_recommended_defaults_and_passes_requested_page_to_the_provider() {
    let directory = tempfile::tempdir().unwrap();
    let http = Arc::new(MockHttpFetcher::new());
    let path = "/room/v3/area/getRoomList";
    http.add_route(MockRoute::new(
        HttpMethod::Get,
        path,
        HttpResponse::new(200, r#"{"code":0,"data":{"list":[],"has_more":false}}"#),
    ));
    let core = IrisCore::open_in_memory(
        directory.path().to_owned(),
        Arc::new(MemorySecureStore::default()),
        http.clone(),
    )
    .unwrap();
    for params in [
        json!({"platform":"bilibili"}),
        json!({"platform":"bilibili","page":2}),
        json!({"platform":"bilibili","page":0}),
    ] {
        let response = core.dispatch("live.recommended", &params).await.unwrap();
        assert_eq!(response, json!({"rooms":[],"platformErrors":{}}));
    }
    let error = core
        .dispatch(
            "live.recommended",
            &json!({"platform":"bilibili","page":-1}),
        )
        .await
        .unwrap_err();
    assert_eq!(error.code, ErrorCode::InvalidInput);
    http.assert_requested(HttpMethod::Get, path, 3);
    let pages: Vec<_> = http
        .requests()
        .into_iter()
        .map(|request| {
            url::Url::parse(&request.url)
                .unwrap()
                .query_pairs()
                .find(|(key, _)| key == "page")
                .unwrap()
                .1
                .into_owned()
        })
        .collect();
    assert_eq!(pages, ["1", "2", "1"]);
}

#[tokio::test]
async fn epg_rpc_reads_a_fresh_persisted_guide_on_first_access() {
    let directory = tempfile::tempdir().unwrap();
    let database = directory.path().join("iris.sqlite");
    let mut demo = iris_iptv::fixtures::preview_sources().remove(0);
    demo.config.epg_url = Some(GUIDE_URL.into());
    let first_channel = &mut demo.snapshot.channels[0];
    first_channel.epg_channel_id = Some("news".into());
    let key = first_channel.key.clone();
    {
        let store = IrisStore::open(&database).unwrap();
        store
            .import_iptv_source(&demo.config, &demo.snapshot)
            .unwrap();
    }
    let http = Arc::new(MockHttpFetcher::new());
    let core = IrisCore::open(
        &database,
        directory.path().to_owned(),
        Arc::new(MemorySecureStore::default()),
        http.clone(),
    )
    .unwrap();
    let now = core.clock.now_ms();
    let cache = PersistedEpgCache {
        epg_url: GUIDE_URL.into(),
        fetched_at_ms: now,
        programmes: vec![EpgProgramme {
            channel_id: "news".into(),
            title: "Cached news".into(),
            start_at_ms: now - 1_000,
            end_at_ms: now + 1_000,
            description: None,
        }],
    };
    core.iptv
        .persistence
        .save_epg_cache(&key.source_id, GUIDE_URL, &cache)
        .unwrap();
    let params = json!({"sourceId":key.source_id,"groupName":key.group_name,
        "channelId":key.channel_id,"atMs":now,"startAtMs":now,"endAtMs":now + 1_000});
    let range = core.dispatch("iptv.epg_range", &params).await.unwrap();
    assert_eq!(range["now"]["title"], "Cached news");
    assert_eq!(range["programmes"][0]["title"], "Cached news");
    let existing = core.dispatch("iptv.get_epg", &params).await.unwrap();
    assert_eq!(existing, range);
    http.assert_requested(HttpMethod::Get, "/guide.xml", 0);
}

#[tokio::test]
async fn iptv_rejects_single_hls_before_persisting_sources() {
    use axum::{Router, routing::get};
    use iris_model::MemorySecureStore;
    use iris_net::ReqwestHttpFetcher;

    const MEDIA: &str = "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6,\nsegment.ts\n";
    const MASTER: &str = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1000000\nmedia.m3u8\n";
    let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
    let address = listener.local_addr().unwrap();
    let router = Router::new()
        .route("/media.m3u8", get(|| async { MEDIA }))
        .route("/master.m3u8", get(|| async { MASTER }));
    let server = tokio::spawn(async move { axum::serve(listener, router).await.unwrap() });
    let directory = tempfile::tempdir().unwrap();
    let core = IrisCore::open_in_memory(
        directory.path().to_owned(),
        Arc::new(MemorySecureStore::default()),
        Arc::new(ReqwestHttpFetcher::new().unwrap()),
    )
    .unwrap();
    for (path, content) in [("media.m3u8", MEDIA), ("master.m3u8", MASTER)] {
        for (method, params) in [
            (
                "iptv.add_source",
                json!({"name":path,"url":format!("http://{address}/{path}")}),
            ),
            ("iptv.import_local", json!({"name":path,"content":content})),
        ] {
            let response: Value =
                serde_json::from_str(&core.call_json(method, &params.to_string()).await).unwrap();
            assert_eq!(response["ok"], false, "{method} {path}: {response}");
            assert_eq!(response["error"]["code"], "INVALID_INPUT", "{response}");
            assert_eq!(
                response["error"]["message"],
                "检测到这是单路 HLS 媒体流而非频道清单，请直接播放或改填频道列表地址"
            );
        }
    }
    assert!(core.store.list_iptv_sources().unwrap().is_empty());
    server.abort();
}

#[tokio::test]
async fn epg_range_keeps_overlapping_programmes_and_excludes_the_end_boundary() {
    use iris_model::{HttpMethod, MemorySecureStore};
    use iris_net::{MockHttpFetcher, MockRoute};

    let directory = tempfile::tempdir().unwrap();
    let http = Arc::new(MockHttpFetcher::new());
    let guide = r#"<tv><channel id="news"><display-name>News</display-name></channel>
      <programme start="20231114200000 +0000" stop="20231114210000 +0000" channel="news"><title>Long</title></programme>
      <programme start="20231114201500 +0000" stop="20231114203000 +0000" channel="news"><title>Short</title></programme>
      <programme start="20231114204500 +0000" stop="20231114210000 +0000" channel="news"><title>Boundary</title></programme>
    </tv>"#;
    http.add_route(MockRoute::new(
        HttpMethod::Get,
        "/guide.xml",
        HttpResponse::new(200, guide),
    ));
    let core = IrisCore::open_in_memory(
        directory.path().to_owned(),
        Arc::new(MemorySecureStore::default()),
        http,
    )
    .unwrap();
    let imported = core.iptv_call("iptv.import_local", &json!({
        "name":"Test", "epgUrl":"https://epg.example.invalid/guide.xml",
        "content":"#EXTM3U\n#EXTINF:-1 tvg-id=\"news\",News\nhttps://tv.example.invalid/live.m3u8\n"
    })).await.unwrap();
    let key = &imported["snapshot"]["channels"][0]["key"];
    let result = core.iptv_call("iptv.get_epg", &json!({
        "sourceId":key["source_id"], "groupName":key["group_name"], "channelId":key["channel_id"],
        "startAtMs":1_699_993_200_000_i64, "endAtMs":1_699_994_700_000_i64, "atMs":1_699_995_000_000_i64
    })).await.unwrap();
    let titles: Vec<_> = result["programmes"]
        .as_array()
        .unwrap()
        .iter()
        .map(|programme| programme["title"].as_str().unwrap())
        .collect();
    assert_eq!(titles, ["Long", "Short"]);
    assert_eq!(result["current"]["title"], "Long");
    assert_eq!(result["now"]["title"], "Long");
    assert!(result["next"].is_null());
    assert_eq!(result["canCatchup"], false);
}
