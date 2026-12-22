use super::*;

#[tokio::test]
async fn tmdb_entity_shelves_and_discover_commands_route_and_forward_filter_extras() {
    let http = Arc::new(MockHttpFetcher::new());
    let core = mock_core(http.clone(), true);
    add(&http, HttpMethod::Get, "/3/person/501", json!({"id":501,"name":"Actor","combined_credits":{"cast":[],"crew":[]},"images":{"profiles":[]}}));
    add(&http, HttpMethod::Get, "/3/collection/502", json!({"id":502,"name":"Collection","parts":[{"id":1,"title":"Film"}],"images":{}}));
    add(&http, HttpMethod::Get, "/3/tv/503/season/2/episode/3", json!({"id":8003,"season_number":2,"episode_number":3,"name":"Episode"}));
    for path in ["/3/movie/popular", "/3/movie/now_playing", "/3/movie/upcoming", "/3/movie/top_rated", "/3/trending/movie/week", "/3/tv/popular", "/3/tv/airing_today", "/3/tv/on_the_air", "/3/tv/top_rated", "/3/trending/tv/week", "/3/discover/tv"] {
        add(&http, HttpMethod::Get, path, json!({"page":1,"total_pages":1,"total_results":0,"results":[]}));
    }
    let actor = call(&core, "catalog.tmdb_person", json!({"id":501})).await;
    assert_eq!(actor["name"], "Actor");
    let collection = call(&core, "catalog.tmdb_collection", json!({"id":502})).await;
    assert_eq!(collection["name"], "Collection");
    let episode = call(&core, "catalog.tmdb_episode", json!({"id":503,"seasonNumber":2,"episodeNumber":3})).await;
    assert_eq!(episode["episodeNumber"], 3);
    assert_eq!(call(&core, "catalog.tmdb_movie_shelves", json!({"page":1})).await.as_array().unwrap().len(), 5);
    assert_eq!(call(&core, "catalog.tmdb_tv_shelves", json!({"page":1})).await.as_array().unwrap().len(), 5);
    call(&core, "catalog.tmdb_shelf", json!({"kind":"tv_trending","page":1})).await;
    call(&core, "catalog.tmdb_discover", json!({"kind":"tv","page":1,"filter":{"with_status":"returning","with_type":"scripted","with_keywords":"12,34","vote_average.gte":"8.1"}})).await;
    let url = http.requests().into_iter().find(|request| request.path == "/3/discover/tv").unwrap().url;
    for query in ["with_status=0", "with_type=4", "with_keywords=12%2C34", "vote_average.gte=8.1"] {
        assert!(url.contains(query), "{query} missing from {url}");
    }
}

#[tokio::test]
async fn bangumi_filter_command_translates_quarter_and_cat_conditions() {
    let http = Arc::new(MockHttpFetcher::new());
    add(&http, HttpMethod::Post, "/v0/search/subjects", json!({"total":0,"offset":0,"limit":20,"data":[]}));
    let core = mock_core(http.clone(), false);
    let result = call(&core, "catalog.bangumi_filter", json!({"year":2024,"quarter":2,"cat":"TV","rank":[">=100"],"score":">=8","votes":">=500","offset":0,"limit":20})).await;
    assert_eq!(result["items"], json!([]));
    let body = String::from_utf8(http.requests()[0].body.clone().unwrap().to_vec()).unwrap();
    let body: Value = serde_json::from_str(&body).unwrap();
    assert_eq!(body["filter"]["meta_tags"], json!(["TV"]));
    assert_eq!(body["filter"]["rank"], json!([">=100"]));
    assert_eq!(body["filter"]["rating"], json!([">=8"]));
    assert_eq!(body["filter"]["rating_count"], json!([">=500"]));
    assert_eq!(body["filter"]["air_date"], json!([">=2024-04-01","<2024-07-01"]));
}

#[tokio::test]
async fn bangumi_art_uses_persisted_matching_evidence_after_reopen() {
    let temp = tempfile::tempdir().unwrap();
    let http = Arc::new(MockHttpFetcher::new());
    let secrets = Arc::new(MemorySecureStore::default());
    secrets.set("tmdb", "api_key", "fixture-art-key").unwrap();
    let open = || IrisCore::open(&temp.path().join("db.sqlite"), temp.path().join("cache"), secrets.clone(), http.clone()).unwrap();
    for (path, body) in [
        ("/v0/subjects/554779", json!({"id":554779,"type":2,"name":"生徒会にも穴はある！","date":"2026-10-03","platform":"TV","eps":12})),
        ("/v0/subjects/554779/characters", json!([])),
        ("/v0/subjects/554779/persons", json!([])),
        ("/v0/subjects/554779/subjects", json!([])),
        ("/v0/episodes", json!({"total":0,"offset":0,"limit":100,"data":[]})),
        ("/3/search/tv", json!({"page":1,"total_pages":1,"results":[{"id":283938,"original_name":"生徒会 にも穴はある","genre_ids":[16]}]})),
        ("/3/tv/283938", json!({"id":283938,"original_name":"生徒会にも穴はある!","first_air_date":"2026-10-04","seasons":[{"season_number":1,"episode_count":12,"air_date":"2026-10-04"}]})),
        ("/3/tv/283938/images", json!({"backdrops":[{"file_path":"/archive.jpg"}]})),
    ] {
        add(&http, HttpMethod::Get, path, body);
    }
    let core = open();
    let art = call(&core, "catalog.bangumi_art", json!({"subjectId":554779})).await;
    assert_eq!(art["status"], "matched", "{art}");
    assert!(art["backdropUrl"].as_str().unwrap().ends_with("/archive.jpg"));
    drop(core);
    let reopened = open();
    let detail = call(&reopened, "catalog.bangumi_detail", json!({"id":"554779"})).await;
    assert_eq!(detail["tmdbArt"], art);
    http.assert_requested(HttpMethod::Get, "/3/tv/283938/images", 1);
}

#[tokio::test]
async fn bangumi_detail_keeps_original_data_when_cross_catalog_art_lookup_fails() {
    let core = IrisCore::open_preview(std::env::temp_dir()).unwrap();
    let detail = call(&core, "catalog.bangumi_detail", json!({"id":"202","includeEpisodeStills":true})).await;
    assert_eq!(detail["item"]["key"]["id"], "202");
    assert!(detail["tmdbArt"].is_null());
    assert!(call(&core, "catalog.bangumi_art", json!({"subjectId":202})).await.is_null());
}
