use std::{sync::Arc, time::Duration};
use iris_model::{
    HttpFetcher, HttpMethod, HttpRequest, HttpResponse, MemorySecureStore, SecureStore,
};
use iris_net::{MockHttpFetcher, MockRoute};
use tokio::sync::Barrier;
use super::*;

#[path = "wave2_tests.rs"]
mod wave2_tests;

#[tokio::test]
async fn tmdb_core_omits_appended_sections() {
    let http = Arc::new(MockHttpFetcher::new());
    let core = mock_core(http.clone(), true);
    add(&http, HttpMethod::Get, "/3/movie/16", json!({"id":16,"title":"Film"}));
    let key = json!({"provider":"tmdb","kind":"movie","id":"16"});
    for params in [json!({"key":key}), key] {
        let data = call(&core, "catalog.tmdb_detail_core", params).await;
        assert_eq!(data["item"]["title"], "Film");
    }
    assert!(http.requests().iter().all(|r| r.path == "/3/movie/16" && !r.url.contains("append_to_response")));
}

#[tokio::test]
async fn tmdb_discover_applies_catalog_preferences_without_reopening() {
    let http = Arc::new(MockHttpFetcher::new());
    let core = mock_core(http.clone(), true);
    add(&http, HttpMethod::Get, "/3/discover/movie", json!({"page":1,"total_pages":1,"results":[]}));
    let params = json!({"kind":"movie","filter":{"originalLanguage":"ja","extra":{"with_keywords":"42"}}});
    call(&core, "catalog.tmdb_discover", params.clone()).await;
    let prefs = json!({"language":"fr-FR","region":"US","certification":"PG-13","includeAdult":true});
    call(&core, "settings.set", json!({"key":"catalogPreferences","value":prefs.to_string()})).await;
    call(&core, "catalog.tmdb_discover", params).await;
    let url = url::Url::parse(&http.requests()[1].url).unwrap();
    let query: std::collections::BTreeMap<_, _> = url.query_pairs().collect();
    for (key, value) in [("language", "fr-FR"), ("region", "US"), ("watch_region", "US"),
        ("certification.lte", "PG-13"), ("certification_country", "US"), ("include_adult", "true"),
        ("with_original_language", "ja"), ("with_keywords", "42")] {
        assert_eq!(query.get(key).map(|actual| actual.as_ref()), Some(value), "{key}");
    }
}

#[tokio::test]
async fn bangumi_core_only_reads_art_and_section_populates_it() {
    let http = Arc::new(MockHttpFetcher::new());
    let core = mock_core(http.clone(), true);
    let params = json!({"id":"42","section":"tmdbArt"});
    add(&http, HttpMethod::Get, "/v0/subjects/42", json!({"id":42,"type":2,"name":"星の旅","date":"2026-10-03","platform":"TV","eps":12}));
    let first = call(&core, "catalog.bangumi_detail_core", params.clone()).await;
    assert_eq!(first.get("tmdbArt"), Some(&Value::Null));
    assert_eq!(http.requests().len(), 1);
    let section = "catalog.bangumi_detail_section";
    assert_eq!(call(&core, section, params.clone()).await, json!({"tmdbArt":null}));
    add(&http, HttpMethod::Get, "/3/search/tv", json!({"page":1,"total_pages":1,"results":[{"id":73,"original_name":"星の旅","genre_ids":[16]}]}));
    add(&http, HttpMethod::Get, "/3/tv/73", json!({"id":73,"original_name":"星の旅","first_air_date":"2026-10-03","seasons":[{"season_number":1,"episode_count":12,"air_date":"2026-10-03"}]}));
    add(&http, HttpMethod::Get, "/3/tv/73/images", json!({"backdrops":[{"file_path":"/sky.jpg"}]}));
    let art = call(&core, section, params.clone()).await;
    assert_eq!(art["tmdbArt"]["status"], "matched", "{art}");
    assert_eq!(call(&core, "catalog.bangumi_detail_core", params.clone()).await["tmdbArt"], art["tmdbArt"]);
    let mut cached: Value = serde_json::from_str(&core.store.get_setting("bangumi.art.42").unwrap().unwrap()).unwrap();
    for status in ["rejected", "noImages"] {
        cached["result"]["status"] = json!(status);
        core.store.set_setting("bangumi.art.42", &cached.to_string()).unwrap();
        let detail = call(&core, "catalog.bangumi_detail_core", params.clone()).await;
        assert_eq!(detail.get("tmdbArt"), Some(&Value::Null));
        assert_eq!(detail["tmdbArtChecked"], true);
    }
    http.assert_requested(HttpMethod::Get, "/3/tv/73/images", 1);
}

pub(super) async fn call(core: &IrisCore, method: &str, params: Value) -> Value {
    let reply: Value =
        serde_json::from_str(&core.call_json(method, &params.to_string()).await).unwrap();
    assert_eq!(reply["ok"], true, "{method}: {reply}");
    reply["data"].clone()
}

pub(super) fn add(http: &MockHttpFetcher, method: HttpMethod, path: &str, body: Value) {
    http.add_route(MockRoute::new(
        method,
        path,
        HttpResponse::new(200, body.to_string()),
    ));
}

pub(super) fn mock_core(http: Arc<dyn HttpFetcher>, configured: bool) -> IrisCore {
    let secrets = Arc::new(MemorySecureStore::default());
    if configured {
        secrets
            .set("tmdb", "api_key", "fixture-catalog-secret")
            .unwrap();
    }
    IrisCore::open_in_memory(std::env::temp_dir(), secrets, http).unwrap()
}

#[tokio::test]
async fn preview_catalog_details_and_unified_search_use_offline_fixtures() {
    let core = IrisCore::open_preview(std::env::temp_dir()).unwrap();
    let matches = call(&core, "catalog.unified_search", json!({"query":" 星 "})).await;
    assert_eq!(matches["rawQuery"], " 星 ");
    assert_eq!(matches["items"].as_array().unwrap().len(), 2);
    assert_eq!(matches["partialErrors"], json!([]));
    let original_title = call(
        &core,
        "catalog.unified_search",
        json!({"query":"STAR JOURNEY"}),
    )
    .await;
    assert_eq!(original_title["tmdb"][0]["key"]["id"], "101");
    assert_eq!(original_title["bangumi"], json!([]));
    call(
        &core,
        "catalog.set_tmdb_config",
        json!({"apiKey":"preview"}),
    )
    .await;
    let movie = call(
        &core,
        "catalog.tmdb_detail",
        json!({"kind":"movie","id":"101"}),
    )
    .await;
    assert!(movie["backdropUrl"].is_string());
    assert!(movie["stills"][0].is_string());
    assert_eq!(movie["trailers"][0]["site"], "YouTube");
    let actor = call(
        &core,
        "catalog.tmdb_detail",
        json!({"kind":"person","id":"103"}),
    )
    .await;
    assert!(actor["person"]["biography"].is_string());
    assert_eq!(actor["appearances"][0]["key"]["id"], "101");
    let subject = call(&core, "catalog.bangumi_detail", json!({"id":"202"})).await;
    assert_eq!(subject["ratingCounts"].as_object().unwrap().len(), 10);
    assert_eq!(subject["episodes"][0]["epType"], 0);
    assert_eq!(subject["episodes"][1]["epType"], 1);
    let character = call(
        &core,
        "catalog.bangumi_detail",
        json!({"kind":"character","id":"204"}),
    )
    .await;
    assert_eq!(character["item"]["title"], character["person"]["name"]);
    assert_eq!(character["related"], character["appearances"]);
    assert_eq!(
        character["counterparts"][0]["person"]["key"]["kind"],
        "person"
    );
}

#[tokio::test]
async fn tmdb_detail_serializes_provider_sections_at_the_top_level() {
    let http = Arc::new(MockHttpFetcher::new());
    let core = mock_core(http.clone(), true);
    add(
        &http,
        HttpMethod::Get,
        "/3/tv/11",
        json!({"id":11,"name":"TV","first_air_date":"2026-01-12","backdrop_path":"/scene.jpg","reviews":{"results":[{"id":"review-1","author":"Critic","content":"Detailed review"}]},"episodes":[{"id":1101,"season_number":1,"episode_number":1,"name":"Pilot"}],"images":{"backdrops":[{"file_path":"/backdrop.jpg"}]},"recommendations":{"results":[{"id":12,"name":"Next"}]},"similar":{"results":[{"id":13,"name":"Similar"}]},"seasons":[{"id":14,"season_number":1,"name":"Season One"}]}),
    );
    add(
        &http,
        HttpMethod::Get,
        "/3/person/15",
        json!({"id":15,"name":"Artist","biography":"Artist biography","combined_credits":{"cast":[{"id":11,"name":"TV","media_type":"tv"}]}}),
    );
    add(
        &http,
        HttpMethod::Get,
        "/3/movie/16",
        json!({"id":16,"title":"Film","belongs_to_collection":{"id":17,"name":"Collection"}}),
    );
    let series = call(&core, "catalog.tmdb_detail", json!({"id":"11","kind":"tv"})).await;
    assert_eq!(series["item"]["airDate"], "2026-01-12");
    assert_eq!(series["stills"][0], "https://image.tmdb.org/t/p/w1280/backdrop.jpg");
    assert_eq!(series["recommendations"][0]["title"], "Next");
    assert_eq!(series["similar"][0]["title"], "Similar");
    assert_eq!(series["seasons"][0]["number"], 1);
    assert_eq!(series["reviews"][0]["id"], "review-1");
    assert_eq!(series["episodes"][0]["episodeNumber"], 1);
    assert!(series["images"]["backdrops"].is_array());
    assert_eq!(series["related"].as_array().unwrap().len(), 2);
    let actor = call(
        &core,
        "catalog.tmdb_detail",
        json!({"id":"15","kind":"person"}),
    )
    .await;
    assert_eq!(actor["person"]["biography"], "Artist biography");
    assert_eq!(actor["appearances"][0]["key"]["id"], "11");
    let movie = call(
        &core,
        "catalog.tmdb_detail",
        json!({"id":"16","kind":"movie"}),
    )
    .await;
    assert_eq!(movie["collections"][0]["key"]["id"], "17");
}

#[tokio::test]
async fn bangumi_detail_serializes_subject_episodes_ratings_relations_and_partial_failure() {
    let http = Arc::new(MockHttpFetcher::new());
    let core = mock_core(http.clone(), false);
    add(
        &http,
        HttpMethod::Get,
        "/v0/subjects/20",
        json!({"id":20,"name":"Anime","date":"","air_date":"2026-07-09","rank":12,"rating":{"score":8.4,"rank":10,"count":{"1":3,"10":21}},"images":{"large":"https://images.invalid/a.jpg"}}),
    );
    for (path, body) in [
        (
            "/v0/subjects/20/characters",
            json!([{"id":21,"name":"Hero"}]),
        ),
        (
            "/v0/subjects/20/persons",
            json!([{"id":22,"name":"Director"}]),
        ),
        (
            "/v0/subjects/20/subjects",
            json!([{"id":23,"name":"Related","rank":15}]),
        ),
    ] {
        add(&http, HttpMethod::Get, path, body);
    }
    let path = "/v0/episodes";
    add(
        &http,
        HttpMethod::Get,
        path,
        json!({"total":4,"offset":0,"data":[
            {"id":32,"sort":1,"type":1,"name":"SP"},{"id":31,"sort":2,"type":0,"name":"EP2"},
            {"id":30,"sort":1,"ep":1,"type":0,"name":"First","name_cn":"第一集","airdate":"2026-07-09","duration":"24:00"},
            {"id":0,"sort":1,"type":0,"name":"Invalid"}
        ]}),
    );
    let detail = call(&core, "catalog.bangumi_detail", json!({"id":"20"})).await;
    assert_eq!(detail["airDate"], "2026-07-09");
    assert_eq!(detail["item"]["posterUrl"], "https://images.invalid/a.jpg");
    assert_eq!(detail.get("backdropUrl"), Some(&Value::Null));
    assert_eq!(detail["rank"], 10);
    assert_eq!(detail["item"]["rank"], 10);
    assert_eq!(detail["ratingCounts"], json!({"1":3,"10":21}));
    let episodes = detail["episodes"].as_array().unwrap();
    assert_eq!(
        episodes
            .iter()
            .map(|episode| episode["id"].as_str().unwrap())
            .collect::<Vec<_>>(),
        ["30", "31", "32"]
    );
    assert_eq!(episodes[0]["ep"].as_f64(), Some(1.0));
    assert_eq!(episodes[0]["nameCn"], "第一集");
    assert_eq!(episodes[0]["airDate"], "2026-07-09");
    assert_eq!(episodes[0]["duration"], "24:00");
    assert_eq!(detail["characters"][0]["person"]["name"], "Hero");
    assert_eq!(detail["persons"][0]["person"]["name"], "Director");
    assert_eq!(detail["relatedSubjects"][0]["item"]["rank"], 15);
    assert_eq!(detail["partialErrors"], json!([]));
    assert_episode_request(&http, path);
    http.add_route(MockRoute::new(
        HttpMethod::Get,
        path,
        HttpResponse::new(503, ""),
    ));
    call(&core, "catalog.set_bangumi_config", json!({})).await;
    let degraded = call(
        &core,
        "catalog.bangumi_detail",
        json!({"kind":"subject","id":"20"}),
    )
    .await;
    assert_eq!(degraded["episodes"], json!([]));
    assert_eq!(degraded["partialErrors"][0]["section"], "episodes");
    assert_eq!(degraded["persons"], detail["persons"]);
}

fn assert_episode_request(http: &MockHttpFetcher, path: &str) {
    let request = http
        .requests()
        .into_iter()
        .find(|request| request.path == path)
        .unwrap();
    let url = url::Url::parse(&request.url).unwrap();
    assert!(
        url.query_pairs()
            .any(|(key, value)| key == "subject_id" && value == "20")
    );
    assert!(
        url.query_pairs()
            .any(|(key, value)| key == "limit" && value == "100")
    );
}

#[tokio::test]
async fn bangumi_entity_detail_routes_people_and_characters_and_preserves_relations() {
    let http = Arc::new(MockHttpFetcher::new());
    let core = mock_core(http.clone(), false);
    for (kind, id, path, opposite, other_id) in [
        ("person", "22", "persons", "characters", 21),
        ("character", "21", "characters", "persons", 22),
    ] {
        let path = format!("/v0/{path}/{id}");
        add(
            &http,
            HttpMethod::Get,
            &path,
            json!({"id":id.parse::<u64>().unwrap(),"name":"Name","summary":"Biography","images":{"large":"https://images.invalid/person.jpg"}}),
        );
        add(
            &http,
            HttpMethod::Get,
            &format!("{path}/subjects"),
            json!([{"id":20,"name":"Related","relation":"Credit"}]),
        );
        add(
            &http,
            HttpMethod::Get,
            &format!("{path}/{opposite}"),
            json!([{"id":other_id,"name":"Counterpart"}]),
        );
        let detail = call(
            &core,
            "catalog.bangumi_detail",
            json!({"kind":kind,"id":id}),
        )
        .await;
        assert_eq!(detail["person"]["key"]["kind"], kind);
        assert_eq!(detail["item"]["posterUrl"], detail["person"]["imageUrl"]);
        assert_eq!(detail["overview"], "Biography");
        assert_eq!(detail["related"], detail["appearances"]);
        assert_eq!(detail["related"][0], detail["subjects"][0]["item"]);
        assert_eq!(detail["counterparts"][0]["person"]["name"], "Counterpart");
        assert_eq!(detail["partialErrors"], json!([]));
    }
}

struct PagedEpisodes;

#[async_trait::async_trait]
impl HttpFetcher for PagedEpisodes {
    async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
        let url = request.resolved_url()?;
        let body = match url.path() {
            "/v0/subjects/42" => json!({"id":42,"name":"Anime"}),
            "/v0/episodes" => {
                let query: std::collections::BTreeMap<_, _> = url.query_pairs().collect();
                assert_eq!(query["subject_id"], "42");
                assert_eq!(query["limit"], "100");
                let (offset, id, kind, sort) = match query.get("offset").map(|value| value.as_ref())
                {
                    None => (0, 2, 1, 1),
                    Some("1") => (1, 1, 0, 10),
                    other => panic!("Unexpected offset {other:?}"),
                };
                json!({"total":2,"offset":offset,"data":[{"id":id,"type":kind,"sort":sort}]})
            }
            _ => json!([]),
        };
        Ok(HttpResponse::new(200, body.to_string()))
    }
}

#[tokio::test]
async fn bangumi_episodes_follow_pages_and_sort_across_them() {
    let core = mock_core(Arc::new(PagedEpisodes), false);
    let result = call(&core, "catalog.bangumi_detail", json!({"id":"42"})).await;
    assert_eq!(result["partialErrors"], json!([]));
    let ids: Vec<_> = result["episodes"]
        .as_array()
        .unwrap()
        .iter()
        .map(|episode| episode["id"].as_str().unwrap())
        .collect();
    assert_eq!(ids, ["1", "2"]);
}

struct ConcurrentSearch {
    ready: Barrier,
}

#[async_trait::async_trait]
impl HttpFetcher for ConcurrentSearch {
    async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
        self.ready.wait().await;
        let url = request.resolved_url()?;
        let response = match url.path() {
            "/3/search/multi" => {
                let mut results = (1..=25)
                    .map(|id| json!({"media_type":"movie","id":id,"title":"Same title"}))
                    .collect::<Vec<_>>();
                results.insert(1, results[0].clone());
                json!({"page":1,"total_pages":1,"results":results})
            }
            "/v0/search/subjects" => {
                assert!(
                    url.query_pairs()
                        .any(|(key, value)| key == "limit" && value == "20")
                );
                json!({"total":1,"offset":0,"limit":20,"data":[{"id":1,"name":"Same title"}]})
            }
            path => panic!("Unexpected test path {path}"),
        };
        Ok(HttpResponse::new(200, response.to_string()))
    }
}

#[tokio::test]
async fn unified_search_runs_providers_concurrently_caps_hits_and_deduplicates_by_catalog_key() {
    let core = mock_core(
        Arc::new(ConcurrentSearch {
            ready: Barrier::new(2),
        }),
        true,
    );
    let data = tokio::time::timeout(
        Duration::from_secs(3),
        call(
            &core,
            "catalog.unified_search",
            json!({"query":" same ","limit":100}),
        ),
    )
    .await
    .unwrap();
    assert_eq!(data["rawQuery"], " same ");
    assert_eq!(data["partialErrors"], json!([]));
    let tmdb = data["tmdb"].as_array().unwrap();
    assert_eq!(tmdb.len(), 20);
    assert_eq!(tmdb[1]["key"]["id"], "2");
    assert_eq!(data["bangumi"].as_array().unwrap().len(), 1);
    assert_eq!(data["items"].as_array().unwrap().len(), 21);
}

#[tokio::test]
async fn unified_search_preserves_other_provider_results_on_configuration_and_network_errors() {
    let http = Arc::new(MockHttpFetcher::new());
    let core = mock_core(http.clone(), false);
    add(
        &http,
        HttpMethod::Post,
        "/v0/search/subjects",
        json!({"total":1,"offset":0,"limit":10,"data":[{"id":20,"name":"Anime"}]}),
    );
    let params = json!({"query":"Title"});
    let search = |params| call(&core, "catalog.unified_search", params);
    let missing = search(params.clone()).await;
    assert_eq!(missing["partialErrors"][0]["provider"], "tmdb");
    assert_eq!(
        missing["partialErrors"][0]["error"]["code"],
        "NOT_CONFIGURED"
    );
    assert_eq!(missing["items"], missing["bangumi"]);
    http.assert_requested(HttpMethod::Get, "/3/search/multi", 0);
    let requests = http.requests();
    assert!(
        url::Url::parse(&requests[0].url)
            .unwrap()
            .query_pairs()
            .any(|(key, value)| key == "limit" && value == "10")
    );
    call(
        &core,
        "catalog.set_tmdb_config",
        json!({"apiKey":"fixture-catalog-secret"}),
    )
    .await;
    let path = "/3/search/multi";
    http.add_route(MockRoute::new(
        HttpMethod::Get,
        path,
        HttpResponse::new(503, "fixture-catalog-secret"),
    ));
    let tmdb_failure = search(params.clone()).await;
    assert_eq!(tmdb_failure["partialErrors"][0]["provider"], "tmdb");
    assert_eq!(
        tmdb_failure["partialErrors"][0]["error"]["code"],
        "UPSTREAM_REJECTED"
    );
    assert!(!tmdb_failure.to_string().contains("fixture-catalog-secret"));
    assert_eq!(tmdb_failure["items"], missing["items"]);
    add(
        &http,
        HttpMethod::Get,
        path,
        json!({"page":1,"total_pages":1,"results":[{"media_type":"movie","id":1,"title":"Movie"}]}),
    );
    http.add_route(MockRoute::new(
        HttpMethod::Post,
        "/v0/search/subjects",
        HttpResponse::new(503, ""),
    ));
    call(&core, "catalog.set_bangumi_config", json!({})).await;
    let bangumi_failure = search(params).await;
    assert_eq!(bangumi_failure["partialErrors"][0]["provider"], "bangumi");
    assert_eq!(bangumi_failure["items"][0]["title"], "Movie");
}
