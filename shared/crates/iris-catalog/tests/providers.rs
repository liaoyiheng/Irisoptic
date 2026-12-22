use std::collections::BTreeMap;
use std::sync::Arc;
use std::time::Duration;

use iris_catalog::bangumi::{
    BangumiClient, BangumiConfig, BrowseFilter, RelationSection, USER_AGENT,
};
use iris_catalog::tmdb::{SearchScope, TmdbClient, TmdbConfig};
use iris_model::{
    CancellationToken, CatalogKey, CatalogKind, CatalogProvider, ErrorCode, HttpMethod,
    HttpResponse, IrisError, MemorySecureStore, SecureStore, TmdbDiscoverFilter,
};
use iris_net::{MockHttpFetcher, MockRoute};
use serde_json::{Value, json};
use url::Url;

fn route(http: &MockHttpFetcher, method: HttpMethod, path: &str, value: Value) {
    http.add_route(MockRoute::new(
        method,
        path,
        HttpResponse::new(200, value.to_string()),
    ));
}

fn page(page: u32, total_pages: u32, results: Value) -> Value {
    json!({"page": page, "total_pages": total_pages, "results": results})
}

fn fixture() -> (
    Arc<MockHttpFetcher>,
    Arc<MemorySecureStore>,
    TmdbClient,
    BangumiClient,
) {
    let http = Arc::new(MockHttpFetcher::new());
    let secrets = Arc::new(MemorySecureStore::default());
    let tmdb = TmdbClient::new(http.clone(), secrets.clone(), TmdbConfig::default()).unwrap();
    let bangumi =
        BangumiClient::new(http.clone(), secrets.clone(), BangumiConfig::default()).unwrap();
    (http, secrets, tmdb, bangumi)
}

fn credentials(secrets: &MemorySecureStore) {
    secrets.set("tmdb", "api_key", "secret+/%value").unwrap();
}

fn params(url: &str) -> BTreeMap<String, String> {
    Url::parse(url)
        .unwrap()
        .query_pairs()
        .into_owned()
        .collect()
}

#[tokio::test]
async fn missing_tmdb_credentials_do_not_affect_anonymous_bangumi() {
    let (http, _, tmdb, bangumi) = fixture();
    route(
        &http,
        HttpMethod::Get,
        "/calendar",
        json!([
            {"weekday":{"id":7},"items":[{"id":42,"type":2,"name":"空","name_cn":"星空","air_date":"2026-04-01"},{"id":42,"name":"空"}]},
            {"weekday":{"id":1},"items":[]}
        ]),
    );
    assert_eq!(
        tmdb.test_connection().await.unwrap_err().code,
        ErrorCode::NotConfigured
    );
    let calendar = bangumi.calendar().await.unwrap();
    assert_eq!(
        calendar
            .days
            .iter()
            .map(|day| day.weekday)
            .collect::<Vec<_>>(),
        vec![1, 2, 3, 4, 5, 6, 7]
    );
    assert_eq!(calendar.days[6].items.len(), 1);
    assert_eq!(calendar.days[6].items[0].title, "星空");
    assert!((1..=7).contains(&calendar.today_weekday));
    let requests = http.requests();
    assert_eq!(requests.len(), 1);
    assert_eq!(requests[0].headers["User-Agent"], USER_AGENT);
    assert!(!requests[0].headers.contains_key("Authorization"));
}

#[tokio::test]
async fn typed_detail_routes_handle_same_ids_and_season_navigation() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    route(
        &http,
        HttpMethod::Get,
        "/3/movie/42",
        json!({"id":42,"title":"Movie","poster_path":"/movie.jpg","credits":{"cast":[{"id":42,"name":"Person","character":"Hero"}]},"recommendations":{"results":[{"id":99,"title":"Next"}]},"similar":{"results":[{"id":100,"title":"Similar"}]},"belongs_to_collection":{"id":41,"name":"Collection"}}),
    );
    route(
        &http,
        HttpMethod::Get,
        "/3/tv/42",
        json!({"id":42,"name":"Series","seasons":[{"id":42,"name":"Pilot","season_number":0}]}),
    );
    route(
        &http,
        HttpMethod::Get,
        "/3/person/42",
        json!({"id":42,"name":"Person","combined_credits":{"cast":[{"id":42,"title":"Movie","media_type":"movie"},{"id":42,"name":"Series","media_type":"tv"}]}}),
    );
    route(
        &http,
        HttpMethod::Get,
        "/3/tv/42/season/0",
        json!({"id":42,"name":"Pilot"}),
    );
    route(
        &http,
        HttpMethod::Get,
        "/3/collection/41",
        json!({"id":41,"name":"Collection","parts":[{"id":42,"title":"Movie"}]}),
    );
    let key = |kind, id| CatalogKey::new(CatalogProvider::Tmdb, kind, id).unwrap();
    let movie_key = key(CatalogKind::Movie, "42");
    let tv_key = key(CatalogKind::Tv, "42");
    let person_key = key(CatalogKind::Person, "42");
    let season_key = key(CatalogKind::Season, "42");
    let movie = tmdb.detail(&movie_key).await.unwrap();
    assert_eq!(movie.detail.item.key, movie_key);
    assert_eq!(movie.detail.credits[0].person.key, person_key);
    assert_eq!(movie.recommendations[0].title, "Next");
    assert_eq!(movie.similar[0].title, "Similar");
    assert_eq!(
        movie.detail.item.poster_url.as_deref(),
        Some("https://image.tmdb.org/t/p/w500/movie.jpg")
    );
    let series = tmdb.detail(&tv_key).await.unwrap();
    assert_eq!(series.detail.item.key, tv_key);
    assert_eq!(series.seasons[0].key, season_key);
    assert_eq!(
        tmdb.detail(&season_key).await.unwrap().detail.item.title,
        "Pilot"
    );
    let person = tmdb.detail(&person_key).await.unwrap();
    assert_eq!(person.person.unwrap().key, person_key);
    assert_eq!(
        person
            .appearances
            .into_iter()
            .map(|item| item.key)
            .collect::<Vec<_>>(),
        vec![movie_key.clone(), tv_key]
    );
    let collection = tmdb.detail(&movie.collections[0].key).await.unwrap();
    assert_eq!(collection.detail.related[0].key, movie_key);
}

#[tokio::test]
async fn movie_and_tv_discover_use_independent_parameters() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    for path in ["/3/discover/movie", "/3/discover/tv"] {
        route(&http, HttpMethod::Get, path, page(1, 1, json!([])));
    }
    let filter = TmdbDiscoverFilter {
        year: Some(2024),
        language: Some("ja-JP".into()),
        with_genres: Some("16,35".into()),
        sort_by: Some("popularity.desc".into()),
        extra: BTreeMap::from([
            ("with_origin_country".into(), "KR".into()),
            ("with_original_language".into(), "ko".into()),
            ("with_release_type".into(), "2|3".into()),
            ("with_networks".into(), "49".into()),
        ]),
        ..Default::default()
    };
    tmdb.discover_movies(&filter, 1).await.unwrap();
    tmdb.discover_tv(&filter, 1).await.unwrap();
    let requests = http.requests();
    let movie = params(&requests[0].url);
    let tv = params(&requests[1].url);
    assert_eq!(movie["region"], "CN");
    assert_eq!(movie["primary_release_year"], "2024");
    assert_eq!(movie["with_release_type"], "2|3");
    assert!(!movie.contains_key("with_networks"));
    assert_eq!(tv["first_air_date_year"], "2024");
    assert_eq!(tv["with_networks"], "49");
    for key in ["region", "primary_release_year", "with_release_type"] {
        assert!(!tv.contains_key(key));
    }
    for request in [movie, tv] {
        assert_eq!(request["with_origin_country"], "KR");
        assert_eq!(request["with_original_language"], "ko");
        assert_eq!(request["with_genres"], "16,35");
        assert_eq!(request["sort_by"], "popularity.desc");
        assert_eq!(request["include_adult"], "false");
        assert_eq!(request["language"], "ja-JP");
    }
}

#[tokio::test]
async fn multi_search_preserves_service_pagination_and_typed_order() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    let path = "/3/search/multi";
    route(
        &http,
        HttpMethod::Get,
        path,
        page(1, 2, json!([{"id":42,"media_type":"person","name":"P"}])),
    );
    let first = tmdb
        .search("星空", SearchScope::Multi, 1, CancellationToken::new())
        .await
        .unwrap();
    assert!(first.items.is_empty());
    assert_eq!(
        (first.page, first.total_pages, first.next_page()),
        (1, 2, Some(2))
    );
    route(
        &http,
        HttpMethod::Get,
        path,
        page(
            2,
            2,
            json!([
                {"id":42,"media_type":"tv","name":"T"}, {"id":42,"media_type":"movie","title":"M"},
                {"id":42,"media_type":"tv","name":"Duplicate"}, {"id":43,"media_type":"person","name":"Q"}
            ]),
        ),
    );
    let second = tmdb
        .search(
            "星空",
            SearchScope::Multi,
            first.next_page().unwrap(),
            CancellationToken::new(),
        )
        .await
        .unwrap();
    assert_eq!(
        second
            .items
            .iter()
            .map(|item| (item.key.kind, item.title.as_str()))
            .collect::<Vec<_>>(),
        vec![(CatalogKind::Tv, "T"), (CatalogKind::Movie, "M")]
    );
    assert_eq!(second.next_page(), None);
}

#[tokio::test]
async fn cached_search_observes_config_and_rotation_and_redacts_errors() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    let default_path = "/3/search/movie";
    route(
        &http,
        HttpMethod::Get,
        default_path,
        page(
            1,
            1,
            json!([{"id":42,"title":"Movie","poster_path":"/test.jpg"}]),
        ),
    );
    let query = || tmdb.search("movie", SearchScope::Movie, 1, CancellationToken::new());
    query().await.unwrap();
    query().await.unwrap();
    http.assert_requested(HttpMethod::Get, default_path, 1);
    secrets.set("tmdb", "api_key", "rotated").unwrap();
    query().await.unwrap();
    http.assert_requested(HttpMethod::Get, default_path, 2);
    secrets
        .set("tmdb", "read_access_token", "bearer-secret")
        .unwrap();
    let config = TmdbConfig {
        api_base: "https://tmdb.example.invalid/prefix/3///".into(),
        image_base: "https://images.example.invalid/cache/".into(),
        ..TmdbConfig::default()
    };
    tmdb.set_config(config).unwrap();
    let path = "/prefix/3/search/movie";
    route(
        &http,
        HttpMethod::Get,
        path,
        page(
            1,
            1,
            json!([{"id":43,"title":"New Movie","poster_path":"/test.jpg"}]),
        ),
    );
    let page = query().await.unwrap();
    assert_eq!(
        page.items[0].poster_url.as_deref(),
        Some("https://images.example.invalid/cache/w500/test.jpg")
    );
    assert_eq!(
        http.requests()[2].headers["Authorization"],
        "Bearer bearer-secret"
    );
    secrets.delete("tmdb", "read_access_token").unwrap();
    credentials(&secrets);
    let mut response = HttpResponse::new(429, "secret+/%value");
    response
        .headers
        .insert("retry-after", "17".parse().unwrap());
    http.add_route(MockRoute::new(HttpMethod::Get, path, response));
    let error = query().await.unwrap_err();
    assert_eq!(error.code, ErrorCode::RateLimited);
    let wire = serde_json::to_string(&error).unwrap();
    assert!(!wire.contains("secret"));
    assert_eq!(error.details.unwrap()["retryAfterSeconds"], 17);
    let mut leaked = MockRoute::new(HttpMethod::Get, path, HttpResponse::new(200, "null"));
    leaked.response = Err(IrisError::new(ErrorCode::Network, "bearer-secret"));
    http.add_route(leaked);
    secrets
        .set("tmdb", "read_access_token", "bearer-secret")
        .unwrap();
    let error = tmdb
        .search(
            "another movie",
            SearchScope::Movie,
            1,
            CancellationToken::new(),
        )
        .await
        .unwrap_err();
    assert_eq!(error.code, ErrorCode::Network);
    assert!(!error.message.contains("bearer-secret"));
}

#[tokio::test]
async fn tmdb_connection_genres_and_trending_use_configured_wire_parameters() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    route(
        &http,
        HttpMethod::Get,
        "/3/configuration",
        json!({"images": {}}),
    );
    for path in ["/3/genre/movie/list", "/3/genre/tv/list"] {
        route(
            &http,
            HttpMethod::Get,
            path,
            json!({"genres": [{"id":16,"name":"动画"}]}),
        );
    }
    route(
        &http,
        HttpMethod::Get,
        "/3/trending/all/week",
        page(1, 1, json!([])),
    );
    tmdb.test_connection().await.unwrap();
    assert_eq!(tmdb.genres(CatalogKind::Movie).await.unwrap()[0].id, 16);
    assert_eq!(tmdb.genres(CatalogKind::Tv).await.unwrap()[0].name, "动画");
    tmdb.home_recommendations().await.unwrap();
    let queries = params(&http.requests()[3].url);
    assert_eq!(queries["language"], "zh-CN");
    assert_eq!(queries["region"], "CN");
}

#[tokio::test]
async fn tmdb_switching_configuration_cancels_in_flight_search() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    let mut slow = MockRoute::new(
        HttpMethod::Get,
        "/3/search/tv",
        HttpResponse::new(200, page(1, 1, json!([])).to_string()),
    );
    slow.delay = Duration::from_secs(60);
    http.add_route(slow);
    let (result, ()) = tokio::join!(
        tmdb.search("tv", SearchScope::Tv, 1, CancellationToken::new()),
        async {
            tokio::task::yield_now().await;
            tmdb.set_config(TmdbConfig {
                language: "ja-JP".into(),
                ..TmdbConfig::default()
            })
            .unwrap();
        }
    );
    assert_eq!(result.unwrap_err().code, ErrorCode::Cancelled);
}

#[path = "providers/bangumi.rs"]
mod bangumi;
#[path = "providers/design_contract.rs"]
mod design_contract;
#[path = "providers/tmdb_details.rs"]
mod tmdb_details;
#[path = "providers/discover.rs"]
mod discover;
#[path = "providers/art.rs"]
mod art;
#[path = "providers/shelves.rs"]
mod shelves;
#[path = "providers/performance.rs"]
mod performance;
