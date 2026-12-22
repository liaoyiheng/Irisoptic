use super::*;
use iris_model::{CatalogDetail, CatalogEpisode, CatalogItem, CatalogTrailer};

#[test]
fn catalog_payloads_deserialize_without_new_optional_fields() {
    let item = json!({"key":{"provider":"tmdb","kind":"movie","id":"1"},"title":"Film"});
    let decoded: CatalogItem = serde_json::from_value(item.clone()).unwrap();
    assert_eq!(
        (decoded.backdrop_url, decoded.air_date, decoded.rank),
        (None, None, None)
    );
    let detail: CatalogDetail =
        serde_json::from_value(json!({"item":item,"genres":[],"credits":[],"related":[]})).unwrap();
    assert_eq!(
        (detail.backdrop_url, detail.air_date, detail.rank),
        (None, None, None)
    );
    assert!(detail.stills.is_empty() && detail.trailers.is_empty());
    assert!(detail.episodes.is_empty() && detail.rating_counts.is_empty());
    let episode: CatalogEpisode =
        serde_json::from_value(json!({"id":"1","sort":1,"epType":0,"name":"EP"})).unwrap();
    assert_eq!(
        (
            episode.ep,
            episode.name_cn,
            episode.air_date,
            episode.duration
        ),
        (None, None, None, None)
    );
    let trailer: CatalogTrailer = serde_json::from_value(json!({"id":"1","name":"Trailer","site":"YouTube","key":"abc","url":"https://www.youtube.com/watch?v=abc"})).unwrap();
    assert_eq!(trailer.kind, None);
    let filter: BrowseFilter = serde_json::from_value(json!({"year":2026})).unwrap();
    assert_eq!(filter.season, None);
}

#[tokio::test]
async fn tmdb_media_uses_safe_ordered_capped_urls_and_date_fallbacks() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    route(&http, HttpMethod::Get, "/3/movie/1", tmdb_movie_media());
    route(
        &http,
        HttpMethod::Get,
        "/3/tv/2",
        json!({"id":2,"name":"Series","backdrop_path":"/fallback.jpg","air_date":"2026-10-02"}),
    );
    route(
        &http,
        HttpMethod::Get,
        "/3/person/3",
        json!({"id":3,"name":"Actor","biography":"Bio","images":{"profiles":[{"file_path":"/profile.jpg"}]}}),
    );
    let key = |kind, id| CatalogKey::new(CatalogProvider::Tmdb, kind, id).unwrap();
    let film = tmdb
        .detail(&key(CatalogKind::Movie, "1"))
        .await
        .unwrap()
        .detail;
    assert_eq!(
        film.backdrop_url.as_deref(),
        Some("https://image.tmdb.org/t/p/w1280/back.jpg")
    );
    assert_eq!(film.item.backdrop_url, film.backdrop_url);
    assert_eq!(film.air_date.as_deref(), Some("2026-04-18"));
    assert_eq!(film.item.air_date, film.air_date);
    assert_eq!(film.stills.len(), 24);
    assert!(film.stills[0].ends_with("/w1280/still.jpg"));
    assert!(film.stills[1].ends_with("/w1280/1.jpg"));
    assert_eq!(film.trailers.len(), 12);
    assert_eq!(film.trailers[0].id, "t3");
    assert_eq!(
        film.trailers[0].url,
        "https://www.youtube.com/watch?v=abc_-"
    );
    assert_eq!(film.trailers[1].url, "https://vimeo.com/22");
    assert!(
        film.trailers[2..]
            .iter()
            .all(|video| video.kind.as_deref() == Some("Clip"))
    );
    let series = tmdb
        .detail(&key(CatalogKind::Tv, "2"))
        .await
        .unwrap()
        .detail;
    assert_eq!(series.stills, vec![series.backdrop_url.unwrap()]);
    assert_eq!(series.air_date.as_deref(), Some("2026-10-02"));
    let actor = tmdb.detail(&key(CatalogKind::Person, "3")).await.unwrap();
    assert_eq!(actor.person.unwrap().biography.as_deref(), Some("Bio"));
    assert!(actor.detail.stills.is_empty());
    assert!(actor.images.profiles[0].url.ends_with("/h632/profile.jpg"));
    let requests = http.requests();
    let detail_requests = [
        (
            "/3/movie/1",
            "credits,recommendations,similar,images,videos,reviews",
        ),
        (
            "/3/tv/2",
            "aggregate_credits,recommendations,similar,images,videos,reviews",
        ),
        ("/3/person/3", "combined_credits,images"),
    ];
    for (path, append) in detail_requests {
        let request = requests.iter().find(|request| request.path == path).unwrap();
        let query = params(&request.url);
        assert_eq!(query["include_image_language"], "zh,en,null");
        assert_eq!(query["append_to_response"], append);
    }
}

fn tmdb_movie_media() -> Value {
    let mut images = vec![json!({"file_path":"/still.jpg"}); 2];
    images.extend((1..30).map(|id| json!({"file_path":format!("/{id}.jpg")})));
    let clip = |id: String, site: &str, key: String, kind: &str| json!({"id":id,"name":"Clip","site":site,"key":key,"type":kind});
    let mut videos = (1..15)
        .map(|i| clip(i.to_string(), "Vimeo", i.to_string(), "Clip"))
        .collect::<Vec<_>>();
    videos.extend([
        clip("t1".into(), "YouTube", "abc_-".into(), "Teaser"),
        clip("t2".into(), "YouTube", "bad&x".into(), "Trailer"),
        clip("t3".into(), "YouTube", "abc_-".into(), "Trailer"),
        clip("t4".into(), "Other", "valid".into(), "Trailer"),
        clip("t5".into(), "Vimeo", "22".into(), "Teaser"),
    ]);
    json!({"id":1,"title":"Film","release_date":" ","first_air_date":"2026-04-18","air_date":"2026-04-19","backdrop_path":"/back.jpg","images":{"backdrops":images},"videos":{"results":videos}})
}

#[tokio::test]
async fn bangumi_browse_filters_quarters_and_forwards_explicit_months() {
    let (http, _, _, bangumi) = fixture();
    route(
        &http,
        HttpMethod::Get,
        "/v0/subjects",
        json!({"total":12,"offset":0,"limit":10,"data":[
        {"id":1,"name":"Winter","date":"2026-03-31"},{"id":2,"name":"Spring","date":"","air_date":"2026-04-01"},
        {"id":3,"name":"Summer","date":"2026-09-30"},{"id":4,"name":"Autumn","date":"2026-10-01"},{"id":5,"name":"Unknown date"}]}),
    );
    for (season, id) in [
        ("1", "1"),
        ("winter", "1"),
        ("Q1", "1"),
        ("2", "2"),
        ("spring", "2"),
        ("Q2", "2"),
        ("3", "3"),
        ("summer", "3"),
        ("Q3", "3"),
        ("4", "4"),
        ("fall", "4"),
        ("autumn", "4"),
        ("Q4", "4"),
    ] {
        let filter = BrowseFilter {
            season: Some(season.into()),
            ..Default::default()
        };
        let page = bangumi.browse_subjects(&filter, 0, 10).await.unwrap();
        assert_eq!(page.items.len(), 1);
        assert_eq!(page.items[0].key.id, id);
        assert_eq!(page.next_offset(), Some(10));
    }
    let filter = BrowseFilter {
        season: Some("04".into()),
        ..Default::default()
    };
    bangumi.browse_subjects(&filter, 0, 10).await.unwrap();
    let requests = http.requests();
    let (explicit, quarters) = requests.split_last().unwrap();
    assert_eq!(params(&explicit.url)["month"], "04");
    assert!(
        quarters
            .iter()
            .all(|request| !params(&request.url).contains_key("month"))
    );
}
