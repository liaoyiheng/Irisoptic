use std::{
    sync::{
        Arc,
        atomic::{AtomicUsize, Ordering::SeqCst},
    },
    time::Duration,
};

use iris_model::{Clock, HttpFetcher, HttpRequest, HttpResponse};
use iris_store::CatalogCacheLookup;
use tokio::{sync::Notify, time::timeout};

use super::{
    tests::{call, mock_core},
    *,
};

#[derive(Default)]
struct Provider {
    calls: AtomicUsize,
    started: Notify,
    release: Notify,
}

#[async_trait::async_trait]
impl HttpFetcher for Provider {
    async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
        let n = self.calls.fetch_add(1, SeqCst);
        let body = match request.resolved_url()?.path() {
            "/3/movie/16" => json!({"id":16,"title":"Film"}),
            "/3/trending/all/week" => {
                if n > 0 {
                    self.started.notify_one();
                    self.release.notified().await;
                }
                json!({"page":1,"total_pages":1,"results":[
                    {"id":16,"media_type":"movie","title":format!("Film {n}")}
                ]})
            }
            _ => json!({"page":1,"total_pages":1,"results":[{"id":16,"title":"Film"}]}),
        };
        Ok(HttpResponse::new(200, body.to_string()))
    }
}

#[tokio::test]
async fn catalog_cache_fresh_shelves_and_core_survive_memory_reset() {
    let http = Arc::new(Provider::default());
    let core = mock_core(http.clone(), true);
    let key = CatalogKey::new(CatalogProvider::Tmdb, CatalogKind::Movie, "16".to_owned()).unwrap();
    for (method, params, request, soft, hard) in [
        (
            "catalog.tmdb_movie_shelves",
            json!({}),
            Request::Movies(1),
            300_000,
            43_200_000,
        ),
        (
            "catalog.tmdb_detail_core",
            json!({"key":key}),
            Request::Detail { key, core: true },
            1_800_000,
            86_400_000,
        ),
    ] {
        let before = http.calls.load(SeqCst);
        let first = call(&core, method, params.clone()).await;
        let count = http.calls.load(SeqCst);
        assert!(count > before);
        let cache_key = request.cache_key(&core.tmdb.config());
        let CatalogCacheLookup::Fresh(entry) = core
            .store
            .get_catalog_cache(&cache_key, core.clock.now_ms())
            .unwrap()
        else {
            panic!("missing {method}")
        };
        assert_eq!((entry.soft_ttl_ms, entry.hard_ttl_ms), (soft, hard));
        core.tmdb.clear_memory_cache();
        let started = std::time::Instant::now();
        assert_eq!(call(&core, method, params).await, first);
        eprintln!("{method} fresh RPC took {:?}", started.elapsed());
        assert_eq!(http.calls.load(SeqCst), count);
    }
}

const HOME: &str = "catalog.tmdb_home";

async fn stale_home(core: &IrisCore) -> (String, Value) {
    let first = call(core, HOME, json!({})).await;
    let key = Request::Home(1).cache_key(&core.tmdb.config());
    let now = core.clock.now_ms();
    let CatalogCacheLookup::Fresh(entry) = core.store.get_catalog_cache(&key, now).unwrap() else {
        panic!("missing home")
    };
    assert!(!entry.payload_json.contains("continueWatching"));
    core.store
        .put_catalog_cache(
            &key,
            &entry.payload_json,
            now - entry.soft_ttl_ms - 1,
            entry.soft_ttl_ms,
            entry.hard_ttl_ms,
        )
        .unwrap();
    (key, first)
}

#[tokio::test]
async fn catalog_cache_stale_returns_before_single_refresh_completes() {
    let http = Arc::new(Provider::default());
    let core = mock_core(http.clone(), true);
    let (key, first) = stale_home(&core).await;
    timeout(Duration::from_secs(3), async {
        assert_eq!(call(&core, HOME, json!({})).await, first);
        http.started.notified().await;
        assert_eq!(call(&core, HOME, json!({})).await, first);
        tokio::task::yield_now().await;
        assert_eq!(http.calls.load(SeqCst), 2);
        http.release.notify_one();
        while !matches!(
            core.store
                .get_catalog_cache(&key, core.clock.now_ms())
                .unwrap(),
            CatalogCacheLookup::Fresh(_)
        ) {
            tokio::task::yield_now().await;
        }
        assert_eq!(
            call(&core, HOME, json!({})).await["items"][0]["title"],
            "Film 1"
        );
        assert_eq!(http.calls.load(SeqCst), 2);
    })
    .await
    .unwrap();
}

#[tokio::test]
async fn catalog_cache_config_change_fences_late_refresh_and_preserves_other_prefixes() {
    let http = Arc::new(Provider::default());
    let core = mock_core(http.clone(), true);
    let (key, first) = stale_home(&core).await;
    core.store
        .put_catalog_cache("other:key", "{}", 0, 1, 2)
        .unwrap();
    assert_eq!(call(&core, HOME, json!({})).await, first);
    timeout(Duration::from_secs(3), http.started.notified())
        .await
        .unwrap();
    call(
        &core,
        "catalog.set_tmdb_config",
        json!({"apiKey":"replacement"}),
    )
    .await;
    http.release.notify_one();
    tokio::task::yield_now().await;
    assert_eq!(
        core.store.get_catalog_cache(&key, 0).unwrap(),
        CatalogCacheLookup::Miss
    );
    assert!(matches!(
        core.store.get_catalog_cache("other:key", 0).unwrap(),
        CatalogCacheLookup::Fresh(_)
    ));
    core.store.put_catalog_cache(&key, "{}", 0, 1, 2).unwrap();
    call(
        &core,
        "catalog.set_preferences",
        json!({"language":"fr-FR","region":"FR","includeAdult":false,"certification":""}),
    )
    .await;
    assert_eq!(
        core.store.get_catalog_cache(&key, 0).unwrap(),
        CatalogCacheLookup::Miss
    );
    assert_eq!(core.tmdb.config().language, "fr-FR");
}

#[derive(Default)]
struct ArtProvider {
    active: AtomicUsize,
    peak_subjects: AtomicUsize,
    peak_search: AtomicUsize,
    calls: AtomicUsize,
    subjects: AtomicUsize,
}

#[async_trait::async_trait]
impl HttpFetcher for ArtProvider {
    async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
        self.calls.fetch_add(1, SeqCst);
        let url = request.resolved_url()?;
        let path = url.path();
        let active = self.active.fetch_add(1, SeqCst) + 1;
        if path.starts_with("/v0/subjects/") {
            self.peak_subjects.fetch_max(active, SeqCst);
        } else if path == "/3/search/tv" {
            self.peak_search.fetch_max(active, SeqCst);
        }
        tokio::task::yield_now().await;
        self.active.fetch_sub(1, SeqCst);
        let body = match path {
            path if path.starts_with("/v0/subjects/") => {
                self.subjects.fetch_add(1, SeqCst);
                let id = path.rsplit('/').next().unwrap().parse::<u64>().unwrap();
                if id == 202 {
                    return Err(IrisError::invalid_input("fixture subject unavailable"));
                }
                json!({"id":id,"type":2,"name":"Sky Journey","date":"2026-10-03","platform":"TV","eps":12})
            }
            "/3/search/tv" => {
                json!({"page":1,"total_pages":1,"results":[{"id":73,"original_name":"Sky Journey","genre_ids":[16]}]})
            }
            "/3/tv/73" => {
                json!({"id":73,"original_name":"Sky Journey","first_air_date":"2026-10-03","seasons":[{"season_number":1,"episode_count":12,"air_date":"2026-10-03"}]})
            }
            "/3/tv/73/images" => json!({"backdrops":[{"file_path":"/sky.jpg"}]}),
            _ => panic!("unexpected route {path}"),
        };
        Ok(HttpResponse::new(200, body.to_string()))
    }
}

#[tokio::test]
async fn bangumi_art_batch_bounds_both_stages_deduplicates_and_reuses_cached_outcomes() {
    const BATCH: &str = "catalog.bangumi_art_batch";
    let http = Arc::new(ArtProvider::default());
    let core = mock_core(http.clone(), true);
    assert_eq!(
        call(&core, BATCH, json!({"subjectIds":[]})).await,
        json!({"items":{}})
    );
    let data = call(
        &core,
        BATCH,
        json!({"subjectIds":[101,101,102,103,104,105,202]}),
    )
    .await;
    assert_eq!(http.peak_subjects.load(SeqCst), 4);
    assert_eq!(http.peak_search.load(SeqCst), 4);
    assert_eq!(http.subjects.load(SeqCst), 6);
    assert_eq!(data["items"].as_object().unwrap().len(), 6);
    assert_eq!(data["items"]["101"]["status"], "matched", "{data}");
    assert_eq!(data["items"].get("202"), Some(&Value::Null));
    let count = http.calls.load(SeqCst);
    for (id, status) in [(102, "rejected"), (103, "noImages")] {
        let key = format!("bangumi.art.{id}");
        let mut cached: Value =
            serde_json::from_str(&core.store.get_setting(&key).unwrap().unwrap()).unwrap();
        cached["result"]["status"] = json!(status);
        core.store.set_setting(&key, &cached.to_string()).unwrap();
    }
    core.tmdb.clear_memory_cache();
    let cached = call(
        &core,
        BATCH,
        json!({"subjectIds":[101,102,103],"includeEpisodeStills":false}),
    )
    .await;
    assert_eq!(
        cached,
        json!({"items":{"101":data["items"]["101"],"102":null,"103":null}})
    );
    assert_eq!(http.calls.load(SeqCst), count);
}

#[tokio::test]
async fn expired_home_bypasses_warm_provider_and_unconfigured_does_not_read_it() {
    let http = Arc::new(Provider::default());
    let core = mock_core(http.clone(), true);
    let (key, _) = stale_home(&core).await;
    core.store.put_catalog_cache(&key, "{}", 0, 1, 2).unwrap();
    http.release.notify_one();
    let fresh = call(&core, HOME, json!({})).await;
    assert_eq!(fresh["items"][0]["title"], "Film 1");
    call(&core, "catalog.clear_tmdb_credentials", json!({})).await;
    assert_eq!(
        core.store.get_catalog_cache(&key, 0).unwrap(),
        CatalogCacheLookup::Miss
    );
    assert!(core.catalog(HOME, &json!({})).await.is_err());
    assert_eq!(http.calls.load(SeqCst), 2);
    let dir = tempfile::tempdir().unwrap();
    let preview = IrisCore::open_preview(dir.path().to_owned()).unwrap();
    call(&preview, HOME, json!({})).await;
    assert_eq!(
        preview.store.delete_catalog_cache_prefix("tmdb:").unwrap(),
        0
    );
}

#[test]
fn catalog_future_sizes() {
    let dir = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(dir.path().to_owned()).unwrap();
    let method = "catalog.tmdb_movie_shelves";
    let params = json!({});
    for (name, bytes) in [
        ("IrisCore::call_json", std::mem::size_of_val(&core.call_json(method, "{}"))),
        ("IrisCore::catalog", std::mem::size_of_val(&core.catalog(method, &params))),
        ("IrisCore::tmdb_cached", std::mem::size_of_val(&core.tmdb_cached(Request::Movies(1)))),
    ] {
        println!("{name}: {bytes} bytes");
        assert!(bytes < 16 * 1024, "{name} future is {bytes} bytes");
    }
}
