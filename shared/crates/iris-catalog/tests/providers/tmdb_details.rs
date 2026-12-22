use super::*;

#[tokio::test]
async fn core_detail_only_requests_the_main_record() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    for (kind, path) in [
        (CatalogKind::Movie, "/3/movie/9"),
        (CatalogKind::Tv, "/3/tv/9"),
    ] {
        route(
            &http,
            HttpMethod::Get,
            path,
            json!({"id":9,"name":"TV","title":"Movie"}),
        );
        let key = CatalogKey::new(CatalogProvider::Tmdb, kind, "9").unwrap();
        let detail = tmdb.detail_core(&key).await.unwrap();
        assert!(detail.reviews.is_empty());
        http.assert_requested(HttpMethod::Get, path, 1);
    }
    assert_eq!(http.requests().len(), 2);
    for request in http.requests() {
        let query = params(&request.url);
        assert!(!query.contains_key("append_to_response"));
        assert!(!query.contains_key("include_image_language"));
    }
}

#[tokio::test]
async fn empty_localized_reviews_fall_back_to_unfiltered_movie_and_tv_reviews() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    for kind in [CatalogKind::Movie, CatalogKind::Tv] {
        let path = format!("/3/{}/9", kind.as_str());
        route(
            &http,
            HttpMethod::Get,
            &path,
            json!({"id":9,"name":"TV","title":"Movie","reviews":{"results":[]}}),
        );
        route(
            &http,
            HttpMethod::Get,
            &format!("{path}/reviews"),
            json!({"results":[{
                "id":"fallback","author":"Reviewer","content":"Review text",
                "author_details":{"username":"user","avatar_path":"/avatar.png","rating":8.5},
                "created_at":"yesterday","updated_at":"today","url":"https://example.org/review"
            }]}),
        );
        let key = CatalogKey::new(CatalogProvider::Tmdb, kind, "9").unwrap();
        let detail = tmdb.detail(&key).await.unwrap();
        assert_eq!(
            serde_json::to_value(&detail.reviews).unwrap(),
            json!([{
                "id":"fallback","author":"Reviewer","content":"Review text",
                "username":"user","avatarUrl":"https://image.tmdb.org/t/p/w185/avatar.png",
                "rating":8.5,"createdAt":"yesterday","updatedAt":"today",
                "url":"https://example.org/review"
            }]),
        );
    }
    let requests = http.requests();
    assert_eq!(requests.len(), 4);
    for (pair, route) in requests.chunks_exact(2).zip(["movie", "tv"]) {
        let path = format!("/3/{route}/9");
        assert_eq!(pair[0].path, path);
        assert_eq!(params(&pair[0].url)["language"], "zh-CN");
        assert_eq!(pair[1].path, format!("{path}/reviews"));
        assert_eq!(pair[1].method, HttpMethod::Get);
        let query = params(&pair[1].url);
        assert!(!query.contains_key("language"));
        assert_eq!(query["api_key"], "secret+/%value");
    }
}

#[tokio::test]
async fn empty_or_failed_reviews_fallback_keeps_main_detail() {
    for response in [
        HttpResponse::new(200, r#"{"results":[]}"#),
        HttpResponse::new(503, "unavailable"),
    ] {
        let (http, secrets, tmdb, _) = fixture();
        credentials(&secrets);
        route(
            &http,
            HttpMethod::Get,
            "/3/movie/9",
            json!({"id":9,"title":"Movie","reviews":{"results":[]}}),
        );
        http.add_route(MockRoute::new(HttpMethod::Get, "/3/movie/9/reviews", response));
        let key = CatalogKey::new(CatalogProvider::Tmdb, CatalogKind::Movie, "9").unwrap();
        let detail = tmdb.detail(&key).await.unwrap();
        assert_eq!(detail.detail.item.title, "Movie");
        assert!(detail.reviews.is_empty());
        http.assert_requested(HttpMethod::Get, "/3/movie/9/reviews", 1);
    }
}

#[test]
fn tmdb_image_proxies_keep_prefix_and_normalize_scheme() {
    let (_, _, tmdb, _) = fixture();
    for (base, expected) in [
        ("https://proxy.example.com", "https://proxy.example.com"),
        (
            "http://proxy.example.com/t/p/",
            "https://proxy.example.com/t/p",
        ),
        ("//proxy.example.com/t/p", "https://proxy.example.com/t/p"),
        ("http://10.0.2.2:8080/", "http://10.0.2.2:8080"),
    ] {
        tmdb.set_config(TmdbConfig {
            image_base: base.into(),
            ..Default::default()
        })
        .unwrap();
        assert_eq!(
            tmdb.image_url("w500", "/a.jpg").unwrap(),
            format!("{expected}/w500/a.jpg")
        );
    }
    for path in ["//cdn.example.org/a.jpg", "http://cdn.example.org/a.jpg"] {
        assert_eq!(
            tmdb.image_url("w500", path).unwrap(),
            "https://cdn.example.org/a.jpg"
        );
    }
}

#[tokio::test]
async fn external_review_avatars_use_https() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    let reviews = ["/http://cdn.example/a.png", "/https://cdn.example/a.png"].map(|path| {
        json!({"id":path,"author":"Author","author_details":{"avatar_path":path},"content":"Review"})
    });
    route(&http, HttpMethod::Get, "/3/movie/4", json!({"id":4,"title":"Film","reviews":{"results":reviews}}));
    let key = CatalogKey::new(CatalogProvider::Tmdb, CatalogKind::Movie, "4").unwrap();
    let detail = tmdb.detail(&key).await.unwrap();
    assert_eq!(detail.reviews.len(), 2);
    for review in detail.reviews {
        assert_eq!(review.avatar_url.as_deref(), Some("https://cdn.example/a.png"));
    }
}

#[tokio::test]
async fn reviews_library_season_and_single_episode_are_available() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    route(
        &http,
        HttpMethod::Get,
        "/3/tv/3",
        json!({
            "id":3,"name":"Series","seasons":[{"id":7,"season_number":2,"episode_count":10,"air_date":"2025-09-09"}],
            "reviews":{"results":[{"id":"abc","author":"Review","author_details":{"username":"user","avatar_path":"/avatar.png","rating":8.5},"content":"text","created_at":"yesterday","updated_at":"today","url":"https://example.org/review"}]},
            "images":{"profiles":[{"file_path":"/portrait.jpg"}],"logos":[{"file_path":"/logo.png"}],"posters":[{"file_path":"/poster.jpg"}],"backdrops":[{"file_path":"/bg.jpg"}]}
        }),
    );
    let ep = json!({"id":20,"season_number":2,"episode_number":1,"name":"Episode","overview":"Story","runtime":23,"air_date":"2025-09-09","still_path":"/ep.jpg","production_code":"201","vote_count":7,"vote_average":9.5,"crew":[{"id":6,"job":"Director","name":"A"}],"guest_stars":[{"id":9,"name":"B","character":"Guest"}]});
    route(
        &http,
        HttpMethod::Get,
        "/3/tv/3/season/2",
        json!({"id":7,"name":"Second","episodes":[ep]}),
    );
    route(&http, HttpMethod::Get, "/3/tv/3/season/2/episode/1", ep);
    let series = tmdb
        .detail(&CatalogKey::new(CatalogProvider::Tmdb, CatalogKind::Tv, "3").unwrap())
        .await
        .unwrap();
    http.assert_requested(HttpMethod::Get, "/3/tv/3/reviews", 0);
    let review = &series.reviews[0];
    assert_eq!(review.rating, Some(8.5));
    assert_eq!(review.username.as_deref(), Some("user"));
    assert!(
        review
            .avatar_url
            .as_ref()
            .unwrap()
            .ends_with("/w185/avatar.png")
    );
    assert_eq!(review.content, "text");
    assert_eq!(series.images.logos[0].file_path, "/logo.png");
    assert!(series.images.posters[0].url.ends_with("/w780/poster.jpg"));
    assert_eq!(series.detail.stills, [series.images.backdrops[0].url.clone()]);
    assert_eq!(series.images.posters[0].file_path, "/poster.jpg");
    assert_eq!(series.images.backdrops[0].file_path, "/bg.jpg");
    assert_eq!(series.seasons[0].episode_count, Some(10));
    let season = tmdb.season_detail(&series.seasons[0]).await.unwrap();
    assert_eq!(season.detail.episodes[0].id, "20");
    let single = tmdb.episode_detail(3, 2, 1).await.unwrap();
    assert_eq!(single, season.episodes[0]);
    assert_eq!(single.crew[0].role, "Director");
    assert_eq!(single.guest_stars[0].character.as_deref(), Some("Guest"));
    assert!(single.still_url.unwrap().ends_with("/w780/ep.jpg"));
}

#[tokio::test]
async fn person_groups_credits_and_distinguishes_movie_and_tv_ids() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    route(
        &http,
        HttpMethod::Get,
        "/3/person/5",
        json!({
            "id":5,"name":"Actor","birthday":"1970-01-01","profile_path":"/portrait.jpg","images":{"profiles":[{"file_path":"/a.jpg"}]},
            "combined_credits":{"cast":[{"id":9,"title":"Film","media_type":"movie","release_date":"2010-03-01","popularity":9.0},{"id":9,"name":"Series","media_type":"tv","first_air_date":"2020-02-02","popularity":2.0}],
            "crew":[{"id":9,"title":"Film","media_type":"movie","department":"Directing","job":"Director"},{"id":9,"title":"Film","media_type":"movie","department":"Writing","job":"Writer"},{"id":7,"name":"Show","media_type":"tv","department":"Production"},{"id":8,"title":"Sound","media_type":"movie","department":"Sound"}]}
        }),
    );
    let p = tmdb.person_detail(5).await.unwrap();
    assert_eq!(
        params(&http.requests()[0].url)["append_to_response"],
        "combined_credits,images"
    );
    assert_eq!(p.profiles.len(), 1);
    assert_eq!(p.credits_by_role.len(), 5);
    assert_eq!(
        p.credits_by_role["directing"][0].job.as_deref(),
        Some("Director")
    );
    let acting = &p.credits_by_role["acting"];
    assert_eq!(acting[0].item.key.kind, CatalogKind::Tv);
    assert_eq!(acting[1].item.key.kind, CatalogKind::Movie);
    assert_eq!(p.known_for.len(), 4);
    assert!(p.known_for_from_credits);
    assert_eq!(p.known_for[0].title, "Film");
}

#[tokio::test]
async fn collection_sorts_by_release_with_unknown_dates_last() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    route(
        &http,
        HttpMethod::Get,
        "/3/collection/6",
        json!({"id":6,"name":"Saga","parts":[{"id":3,"title":"TBD"},{"id":2,"title":"Second","release_date":"2001-01-03"},{"id":1,"title":"First","release_date":"2001-01-01","poster_path":"/one.jpg","vote_average":7.5}]}),
    );
    let series = tmdb.collection_detail(6).await.unwrap();
    assert_eq!(
        series
            .parts
            .iter()
            .map(|item| item.title.as_str())
            .collect::<Vec<_>>(),
        ["First", "Second", "TBD"]
    );
    assert_eq!(series.parts[0].rating, Some(7.5));
    assert!(
        series.parts[0]
            .poster_url
            .as_ref()
            .unwrap()
            .ends_with("/one.jpg")
    );
}
