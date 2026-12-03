use std::collections::BTreeMap;
use std::sync::Arc;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::time::Duration;

use iris_model::{
    ConfigCandidate, ConfigDocumentKind, HeaderEntry, IrisError, SiteDescriptor, SiteSearchStatus,
    SourceProtocol, TmdbConfig,
};
use iris_net::{BoxFuture, HttpFetcher};
use iris_store::IrisStore;
use tokio_util::sync::CancellationToken;

use crate::IrisCore;
use crate::tests::{MemorySecureStore, MockRouterFetcher, TestPlatform};

#[tokio::test]
async fn builtin_tmdb_site_home_and_site_list_work_without_active_config() {
    let hits = Arc::new(AtomicUsize::new(0));
    let hits_clone = Arc::clone(&hits);
    let fetcher = MockRouterFetcher::new(move |url| {
        hits_clone.fetch_add(1, Ordering::SeqCst);
        assert!(url.contains("/discover/movie"));
        assert!(url.contains("sort_by=vote_average.desc"));
        Ok(r#"{"page":1,"total_pages":3,"results":[{"id":550,"title":"搏击俱乐部","poster_path":"/pB8BM7pdSp6B6Ih7QZ4DrQ3PmJK.jpg","backdrop_path":"/fCayJrkfRaCRCTh8GqN30f8oyQF.jpg","release_date":"1999-10-15","vote_average":8.4,"genre_ids":[18]}]}"#.to_string())
    });
    let store = Arc::new(IrisStore::open_in_memory().expect("open store"));
    let core = IrisCore::with_dependencies(
        store,
        fetcher,
        TestPlatform::desktop(),
        Arc::new(MemorySecureStore::default()),
    );

    let home = core.site_home("tmdb").await.expect("tmdb site_home");
    assert_eq!(home.categories.len(), 5);
    assert_eq!(home.categories[0].id, "movie");
    assert_eq!(home.categories[4].id, "variety");
    assert!(home.recommendations.is_empty());
    assert_eq!(home.filters.get("movie").map(Vec::len), Some(4));

    let mut filters = BTreeMap::new();
    filters.insert("sort".to_string(), "vote_average.desc".to_string());

    let missing_err = core
        .site_list("tmdb", "movie", &filters, 1)
        .await
        .expect_err("missing TMDB key should fail");
    assert!(matches!(
        &missing_err,
        IrisError::InvalidInput(msg) if msg.starts_with(iris_source::TMDB_KEY_MISSING_PREFIX)
    ));
    assert_eq!(hits.load(Ordering::SeqCst), 0);

    core.set_tmdb_config(TmdbConfig {
        api_key: "test-tmdb-key".to_string(),
        ..Default::default()
    })
    .expect("set tmdb config");

    let page = core
        .site_list("tmdb", "movie", &filters, 1)
        .await
        .expect("tmdb site_list");
    assert_eq!(hits.load(Ordering::SeqCst), 1);
    assert_eq!(page.items.len(), 1);
    assert_eq!(page.items[0].media_key.config_id, "builtin-tmdb");
    assert_eq!(page.items[0].media_key.site_key, "tmdb");
    assert_eq!(page.items[0].media_key.item_id, "movie:550");
    assert_eq!(
        page.items[0].poster_url.as_deref(),
        Some("https://image.tmdb.org/t/p/w780/pB8BM7pdSp6B6Ih7QZ4DrQ3PmJK.jpg")
    );

    // Second call hits vod_cache; updating TMDB config clears vod_cache.
    let _ = core
        .site_list("tmdb", "movie", &filters, 1)
        .await
        .expect("tmdb site_list cached");
    assert_eq!(hits.load(Ordering::SeqCst), 1);

    core.set_tmdb_config(TmdbConfig {
        api_key: "test-tmdb-key-2".to_string(),
        image_base_url: "https://img-proxy.example/t/p".to_string(),
        ..Default::default()
    })
    .expect("update tmdb config");

    let refreshed = core
        .site_list("tmdb", "movie", &filters, 1)
        .await
        .expect("tmdb site_list refreshed");
    assert_eq!(hits.load(Ordering::SeqCst), 2);
    assert_eq!(
        refreshed.items[0].poster_url.as_deref(),
        Some("https://img-proxy.example/t/p/w780/pB8BM7pdSp6B6Ih7QZ4DrQ3PmJK.jpg")
    );
}

#[tokio::test]
async fn streaming_search_does_not_block_fast_site_behind_slow_adapter_init() {
    struct SlowJsFastCmsFetcher;

    impl HttpFetcher for SlowJsFastCmsFetcher {
        fn get_text<'a>(
            &'a self,
            url: &'a str,
            _headers: &'a [HeaderEntry],
            cancel: CancellationToken,
        ) -> BoxFuture<'a, Result<String, IrisError>> {
            Box::pin(async move {
                if url.contains("slow.js") {
                    tokio::select! {
                        _ = cancel.cancelled() => return Err(IrisError::Cancelled),
                        _ = tokio::time::sleep(Duration::from_millis(250)) => {}
                    }
                    return Ok(
                        r#"function search(wd) { return JSON.stringify({ list: [] }); }"#
                            .to_string(),
                    );
                }
                if url.contains("fast-cms.example.invalid") {
                    return Ok(
                        r#"{"list":[{"vod_id":"fast-1","vod_name":"极速命中"}]}"#.to_string(),
                    );
                }
                Err(IrisError::Network(format!("unexpected url: {url}")))
            })
        }
    }

    let store = Arc::new(IrisStore::open_in_memory().expect("open store"));
    let core = IrisCore::with_dependencies(
        store,
        Arc::new(SlowJsFastCmsFetcher),
        TestPlatform::desktop(),
        Arc::new(MemorySecureStore::default()),
    );
    let slow_site = SiteDescriptor {
        key: "slow_js".to_string(),
        name: "Slow JS".to_string(),
        raw_type: 3,
        protocol: SourceProtocol::SpiderJs,
        api: "https://cdn.example.invalid/slow.js".to_string(),
        play_url: None,
        ext: None,
        searchable: true,
        quick_search: true,
        filterable: false,
        changeable: true,
        enabled: true,
        support_reason: None,
        jar: None,
        player_type: None,
        timeout_sec: None,
        click: None,
    };
    let fast_site = SiteDescriptor {
        key: "fast_cms".to_string(),
        name: "Fast CMS".to_string(),
        raw_type: 1,
        protocol: SourceProtocol::CmsJson,
        api: "https://fast-cms.example.invalid/api.php/provide/vod".to_string(),
        play_url: None,
        ext: None,
        searchable: true,
        quick_search: true,
        filterable: false,
        changeable: true,
        enabled: true,
        support_reason: None,
        jar: None,
        player_type: None,
        timeout_sec: None,
        click: None,
    };
    let candidate = ConfigCandidate {
        source_url: "https://cfg.example.invalid/mixed.json".to_string(),
        kind: ConfigDocumentKind::TvboxConfig,
        repos: Vec::new(),
        sites: vec![slow_site, fast_site],
        parses: Vec::new(),
        lives: Vec::new(),
        spider: None,
        wallpaper: None,
        warnings: Vec::new(),
        flags: Vec::new(),
    };
    core.activate_config(
        "cfg-mixed".to_string(),
        "Mixed".to_string(),
        candidate,
        1_000,
    )
    .expect("activate mixed config");

    let mut arrival_order = Vec::new();
    let results = core
        .search_active_sites_streaming_with_options(
            "极速",
            2_000,
            4,
            Duration::from_secs(5),
            |site, status, _| {
                arrival_order.push((site.key, matches!(status, SiteSearchStatus::Results(_))));
            },
        )
        .await
        .expect("streaming search");

    assert_eq!(results.len(), 2);
    let slow_elapsed_ms = results
        .iter()
        .find(|(site, _, _)| site.key == "slow_js")
        .and_then(|(_, _, elapsed_ms)| *elapsed_ms)
        .expect("slow site timing");
    assert!(slow_elapsed_ms >= 250);
    assert_eq!(
        arrival_order.first().map(|(k, ok)| (k.as_str(), *ok)),
        Some(("fast_cms", true)),
        "fast CMS site should finish before slow JS spider adapter init"
    );
}
