use super::*;

#[tokio::test]
async fn preferences_apply_to_discovery_and_search_with_explicit_overrides() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    let default: TmdbConfig = serde_json::from_value(json!({})).unwrap();
    assert_eq!(default.language, "zh-CN");
    assert_eq!(default.region, "CN");
    assert!(default.certification.is_empty() && !default.include_adult);
    tmdb.set_config(serde_json::from_value(json!({
        "language":"en-US", "region":"US", "includeAdult":true, "certification":"PG-13"
    })).unwrap()).unwrap();
    for path in ["/3/discover/movie", "/3/discover/tv", "/3/search/tv"] {
        route(&http, HttpMethod::Get, path, page(1, 1, json!([])));
    }
    let mut filter = TmdbDiscoverFilter::default();
    tmdb.discover_movies(&filter, 1).await.unwrap();
    tmdb.discover_tv(&filter, 1).await.unwrap();
    tmdb.search("series", SearchScope::Tv, 1, CancellationToken::new()).await.unwrap();
    filter.region = Some("GB".into());
    filter.extra.insert("certification.lte".into(), "12A".into());
    filter.extra.insert("include_adult".into(), "false".into());
    tmdb.discover_movies(&filter, 1).await.unwrap();
    tmdb.discover_tv(&filter, 1).await.unwrap();
    let requests = http.requests();
    for request in &requests[..3] {
        let query = params(&request.url);
        assert_eq!(query["language"], "en-US");
        assert_eq!(query["include_adult"], "true");
        if request.path.contains("discover") {
            assert_eq!(query["watch_region"], "US");
        }
        if request.path.ends_with("movie") {
            assert_eq!(query["certification.lte"], "PG-13");
            assert_eq!(query["certification_country"], "US");
        } else {
            assert!(!query.contains_key("certification.lte"));
        }
    }
    assert_eq!(params(&requests[0].url)["region"], "US");
    assert_eq!(params(&requests[2].url)["region"], "US");
    let movie = params(&requests[3].url);
    assert_eq!(movie["certification.lte"], "12A");
    assert_eq!(movie["certification_country"], "GB");
    assert_eq!(movie["include_adult"], "false");
    assert_eq!(params(&requests[4].url)["watch_region"], "GB");
}

#[tokio::test]
async fn discover_sends_all_documented_fields_on_the_correct_endpoint() {
    let (http, secrets, tmdb, _) = fixture();
    secrets.set("tmdb", "read_access_token", "token").unwrap();
    let shared = [
        ("language", "ja-JP"),
        ("page", "2"),
        ("sort_by", "popularity.desc"),
        ("include_adult", "true"),
        ("with_genres", "16|35"),
        ("without_genres", "99"),
        ("with_keywords", "3"),
        ("without_keywords", "5"),
        ("with_original_language", "en"),
        ("with_origin_country", "US"),
        ("vote_average.gte", "3.5"),
        ("vote_average.lte", "8"),
        ("vote_count.gte", "15"),
        ("vote_count.lte", "600"),
        ("with_runtime.gte", "20"),
        ("with_runtime.lte", "90"),
        ("with_companies", "2"),
        ("without_companies", "7"),
        ("watch_region", "JP"),
        ("with_watch_providers", "8"),
        ("without_watch_providers", "10"),
        ("with_watch_monetization_types", "ads|free"),
    ];
    let movies = [
        ("include_video", "true"),
        ("region", "GB"),
        ("year", "2026"),
        ("primary_release_year", "2025"),
        ("primary_release_date.gte", "2025-01-01"),
        ("primary_release_date.lte", "2025-12-31"),
        ("release_date.gte", "2026-01-01"),
        ("release_date.lte", "2026-12-31"),
        ("with_release_type", "2|3"),
        ("certification", "PG"),
        ("certification.gte", "G"),
        ("certification.lte", "PG"),
        ("certification_country", "US"),
        ("with_cast", "4"),
        ("with_crew", "9"),
        ("with_people", "10"),
    ];
    let tv = [
        ("include_null_first_air_dates", "true"),
        ("with_type", "0,1|2,3|4,5|6"),
        ("timezone", "Asia/Tokyo"),
        ("first_air_date_year", "2026"),
        ("first_air_date.gte", "2026-01-01"),
        ("first_air_date.lte", "2026-01-31"),
        ("air_date.gte", "2026-03-01"),
        ("air_date.lte", "2026-04-01"),
        ("with_networks", "4"),
        ("with_status", "0,1|2,3|4,5"),
        ("screened_theatrically", "false"),
    ];
    let mut filter = TmdbDiscoverFilter::default();
    for (k, v) in shared.into_iter().chain(movies).chain(tv) {
        filter.extra.insert(k.into(), v.into());
    }
    filter.extra.insert("unexpected".into(), "ignored".into());
    for path in ["/3/discover/movie", "/3/discover/tv"] {
        route(&http, HttpMethod::Get, path, page(2, 2, json!([])));
    }
    tmdb.discover_movies(&filter, 2).await.unwrap();
    tmdb.discover_tv(&filter, 2).await.unwrap();
    filter.extra.insert(
        "with_status".into(),
        "returning,planned|in_production,ended|canceled,pilot".into(),
    );
    filter.extra.insert(
        "with_type".into(),
        "documentary,news|miniseries,reality|scripted,talk_show|video".into(),
    );
    tmdb.discover_tv(&filter, 2).await.unwrap();
    let requests = http.requests();
    for (index, fields, count) in [(0, &movies[..], 38), (1, &tv[..], 33), (2, &tv[..], 33)] {
        let query = params(&requests[index].url);
        assert_eq!(query.len(), count);
        for &(k, v) in shared.iter().chain(fields) {
            assert_eq!(query[k], v, "{k}");
        }
    }
    for (key, invalid) in [
        ("with_status", "6"),
        ("with_type", "7"),
        ("with_type", "0||2"),
    ] {
        filter.extra.insert(key.into(), invalid.into());
        assert!(tmdb.discover_tv(&filter, 2).await.is_err());
        filter.extra.remove(key);
    }
    assert_eq!(http.requests().len(), 3);
}
