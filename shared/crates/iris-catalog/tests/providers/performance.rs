use super::*;
use iris_catalog::{ArtMediaType, BangumiArtSubject, TmdbShelfKind};

fn delayed(http: &MockHttpFetcher, path: &str, status: u16, value: Value) {
    let response = HttpResponse::new(status, value.to_string());
    let mut route = MockRoute::new(HttpMethod::Get, path, response);
    route.delay = Duration::from_millis(25);
    http.add_route(route);
}

fn movie(id: &str) -> CatalogKey {
    CatalogKey::new(CatalogProvider::Tmdb, CatalogKind::Movie, id).unwrap()
}

#[tokio::test]
async fn overlapping_shelves_share_each_route_and_reuse_individual_pages() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    for path in [
        "/3/movie/popular",
        "/3/movie/now_playing",
        "/3/movie/upcoming",
        "/3/movie/top_rated",
        "/3/trending/movie/week",
    ] {
        delayed(
            &http,
            path,
            200,
            page(1, 1, json!([{"id":1,"title":"Film"}])),
        );
    }
    let get = || tmdb.movie_shelves(1);
    let (a, b, c, d) = tokio::join!(get(), get(), get(), get());
    let shelves = a.unwrap();
    assert_eq!(shelves.len(), 5);
    for result in [b, c, d] {
        assert_eq!(result.unwrap(), shelves);
    }
    assert_eq!(
        tmdb.shelf(TmdbShelfKind::MoviePopular, 1).await.unwrap(),
        shelves[0]
    );
    assert_eq!(http.requests().len(), 5);
}

#[tokio::test]
async fn four_core_requests_share_success_and_failure_then_retry() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    let key = movie("7");
    let path = "/3/movie/7";
    let get = || tmdb.detail_core(&key);
    delayed(&http, path, 503, json!(null));
    let (a, b, c, d) = tokio::join!(get(), get(), get(), get());
    for result in [a, b, c, d] {
        assert_eq!(result.unwrap_err().code, ErrorCode::UpstreamRejected);
    }
    http.assert_requested(HttpMethod::Get, path, 1);
    delayed(&http, path, 200, json!({"id":7,"title":"Film"}));
    let (a, b, c, d) = tokio::join!(get(), get(), get(), get());
    let detail = a.unwrap();
    for result in [b, c, d] {
        assert_eq!(result.unwrap(), detail);
    }
    http.assert_requested(HttpMethod::Get, path, 2);
}

#[tokio::test]
async fn abandoned_leader_wakes_followers_and_releases_the_key() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    let key = movie("7");
    delayed(&http, "/3/movie/7", 200, json!({"id":7,"title":"Film"}));
    let mut leader = Box::pin(tmdb.detail_core(&key));
    let mut follower = Box::pin(tmdb.detail_core(&key));
    tokio::select! {
        biased;
        _ = &mut leader => panic!(),
        _ = &mut follower => panic!(),
        _ = std::future::ready(()) => {}
    }
    drop(leader);
    assert_eq!(
        tokio::time::timeout(Duration::from_secs(1), follower)
            .await
            .unwrap()
            .unwrap_err()
            .code,
        ErrorCode::Cancelled
    );
    tmdb.detail_core(&key).await.unwrap();
    assert_eq!(http.requests().len(), 2);
}

#[tokio::test]
async fn full_detail_satisfies_core_and_coalesces_fallback_reviews() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    let key = movie("9");
    route(
        &http,
        HttpMethod::Get,
        "/3/movie/9",
        json!({"id":9,"title":"Film"}),
    );
    delayed(&http, "/3/movie/9/reviews", 200, json!({"results":[]}));
    let mut full_request = Box::pin(tmdb.detail(&key));
    tokio::select! {
        biased;
        _ = &mut full_request => panic!(),
        _ = std::future::ready(()) => assert_eq!(http.requests().len(), 2),
    }
    tokio::select! {
        biased;
        core = tmdb.detail_core(&key) => assert_eq!(core.unwrap().detail.item.title, "Film"),
        _ = std::future::ready(()) => panic!("core waited on reviews"),
    }
    let (a, b) = tokio::join!(full_request, tmdb.detail(&key));
    let full = a.unwrap();
    assert_eq!(b.unwrap(), full);
    assert_eq!(tmdb.detail_core(&key).await.unwrap(), full);
    assert_eq!(http.requests().len(), 2);
}

#[tokio::test]
async fn home_cache_is_scoped_to_credentials_and_config_and_can_be_cleared() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    let path = "/3/trending/all/week";
    route(&http, HttpMethod::Get, path, page(1, 1, json!([])));
    tmdb.home_recommendations().await.unwrap();
    tmdb.trending(1).await.unwrap();
    http.assert_requested(HttpMethod::Get, path, 1);
    tmdb.clear_memory_cache();
    tmdb.home_recommendations().await.unwrap();
    secrets.set("tmdb", "api_key", "changed").unwrap();
    tmdb.home_recommendations().await.unwrap();
    tmdb.set_config(TmdbConfig {
        language: "fr-FR".into(),
        ..tmdb.config()
    })
    .unwrap();
    tmdb.home_recommendations().await.unwrap();
    http.assert_requested(HttpMethod::Get, path, 4);
    assert_eq!(params(&http.requests()[3].url)["language"], "fr-FR");
}

#[tokio::test]
async fn bounded_cache_evicts_least_recently_used_and_honors_zero_ttl() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    let path = "/3/trending/all/week";
    route(&http, HttpMethod::Get, path, page(1, 3, json!([])));
    tmdb.set_memory_cache_limits(2, Duration::from_secs(60));
    for p in [1, 2, 1, 3, 1, 2] {
        tmdb.trending(p).await.unwrap();
    }
    http.assert_requested(HttpMethod::Get, path, 4);
    tmdb.set_memory_cache_limits(2, Duration::ZERO);
    tmdb.trending(1).await.unwrap();
    tmdb.trending(1).await.unwrap();
    http.assert_requested(HttpMethod::Get, path, 6);
}

fn subject(subject_id: u64) -> BangumiArtSubject {
    BangumiArtSubject {
        subject_id,
        original_name: format!("Anime {subject_id}"),
        media_type: ArtMediaType::Tv,
        air_date: "2025-01-01".into(),
        episode_count: Some(12),
        season_number: None,
    }
}

#[tokio::test]
async fn art_batch_deduplicates_and_reuses_success_despite_one_http_failure() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    delayed(&http, "/3/search/tv", 200, page(1, 1, json!([])));
    route(&http, HttpMethod::Get, "/3/search/movie", json!({}));
    let bad = BangumiArtSubject {
        media_type: ArtMediaType::Movie,
        episode_count: None,
        ..subject(4)
    };
    let subjects = [subject(1), subject(2), subject(1), subject(3), bad];
    let mut batch = Box::pin(tmdb.bangumi_art_batch(&subjects, false, 2, CancellationToken::new()));
    tokio::select! {
        biased;
        _ = &mut batch => panic!(),
        _ = std::future::ready(()) => assert_eq!(http.requests().len(),2),
    }
    let results = batch.await;
    assert_eq!(results.len(), 4);
    assert_eq!(results[&4].as_ref().unwrap_err().code, ErrorCode::Protocol);
    for id in 1..=3 {
        assert!(results[&id].is_ok());
    }
    let cached = tmdb
        .bangumi_art_batch(&subjects[..4], false, 4, CancellationToken::new())
        .await;
    assert_eq!(cached[&1], results[&1]);
    http.assert_requested(HttpMethod::Get, "/3/search/tv", 3);
}

#[tokio::test]
async fn batch_cancellation_stops_pending_subjects_and_clamps_worker_count() {
    for (limit, expected) in [(0, 1), (99, 8)] {
        let (http, secrets, tmdb, _) = fixture();
        credentials(&secrets);
        delayed(&http, "/3/search/tv", 200, page(1, 1, json!([])));
        let subjects: Vec<_> = (1..=10).map(subject).collect();
        let cancel = CancellationToken::new();
        let mut batch = Box::pin(tmdb.bangumi_art_batch(&subjects, false, limit, cancel.clone()));
        tokio::select! {
            biased;
            _ = &mut batch => panic!(),
            _ = std::future::ready(()) => cancel.cancel(),
        }
        let results = batch.await;
        assert_eq!(results.len(), 10);
        assert!(
            results
                .values()
                .all(|v| v.as_ref().unwrap_err().code == ErrorCode::Cancelled)
        );
        assert_eq!(http.requests().len(), expected);
    }
}

#[tokio::test]
async fn changing_config_cancels_leader_and_waiter_without_repopulating_memory() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    let key = movie("7");
    let path = "/3/movie/7";
    delayed(&http, path, 200, json!({"id":7,"title":"Old"}));
    let mut requests =
        Box::pin(async { tokio::join!(tmdb.detail_core(&key), tmdb.detail_core(&key)) });
    tokio::select! {
        biased;
        _ = &mut requests => panic!(),
        _ = std::future::ready(()) => tmdb.set_config(TmdbConfig {region:"GB".into(),..tmdb.config()}).unwrap(),
    }
    let (a, b) = requests.await;
    for result in [a, b] {
        assert_eq!(result.unwrap_err().code, ErrorCode::Cancelled);
    }
    route(&http, HttpMethod::Get, path, json!({"id":7, "title":"New"}));
    assert_eq!(
        tmdb.detail_core(&key).await.unwrap().detail.item.title,
        "New"
    );
    http.assert_requested(HttpMethod::Get, path, 2);
}
