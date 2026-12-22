use super::*;
use iris_catalog::tmdb::{TmdbShelf, TmdbShelfKind};

#[tokio::test]
async fn movie_and_tv_shelves_use_independent_v3_endpoints_and_keep_media_types() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    tmdb.set_config(TmdbConfig {
        language: "fr-FR".into(), region: "FR".into(), include_adult: true,
        ..Default::default()
    }).unwrap();
    let routes = [
        ("/3/movie/popular", "title", "Movie Popular"),
        ("/3/movie/now_playing", "title", "Now Playing"),
        ("/3/movie/upcoming", "title", "Upcoming"),
        ("/3/movie/top_rated", "title", "Movie Rated"),
        ("/3/trending/movie/week", "title", "Movie Trend"),
        ("/3/tv/popular", "name", "TV Popular"),
        ("/3/tv/airing_today", "name", "Airing Today"),
        ("/3/tv/on_the_air", "name", "On The Air"),
        ("/3/tv/top_rated", "name", "TV Rated"),
        ("/3/trending/tv/week", "name", "TV Trend"),
    ];
    for (path, title_field, title) in routes {
        let mut item = json!({"id": 7, "poster_path": "/poster.jpg"});
        item[title_field] = json!(title);
        route(&http, HttpMethod::Get, path, page(2, 4, json!([item])));
    }

    let movies = tmdb.movie_shelves(2).await.unwrap();
    let tv = tmdb.tv_shelves(2).await.unwrap();
    assert_eq!(movies.len(), 5);
    assert_eq!(tv.len(), 5);
    for shelf in &movies {
        assert_eq!(shelf.kind, CatalogKind::Movie);
        assert_eq!(shelf.items[0].key.kind, CatalogKind::Movie);
        assert_eq!(shelf.items[0].key.id, "7");
        assert_eq!(shelf.total_pages, 4);
    }
    for shelf in &tv {
        assert_eq!(shelf.kind, CatalogKind::Tv);
        assert_eq!(shelf.items[0].key.kind, CatalogKind::Tv);
        assert_eq!(shelf.items[0].key.id, "7");
        assert_eq!(shelf.total_pages, 4);
    }
    assert_eq!(movies[0].id, "movie.popular");
    assert_eq!(movies[4].id, "movie.trending");
    assert_eq!(tv[0].id, "tv.popular");
    assert_eq!(tv[4].id, "tv.trending");
    assert_eq!(movies[0].items[0].title, "Movie Popular");
    assert_eq!(tv[0].items[0].title, "TV Popular");

    let requests = http.requests();
    assert_eq!(requests.len(), 10);
    for request in &requests {
        let query = params(&request.url);
        assert_eq!(query["page"], "2");
        assert_eq!(query["language"], "fr-FR");
        assert_eq!(query["include_adult"], "true");
        assert_eq!(query["region"], "FR");
    }
}

#[tokio::test]
async fn shelves_start_together_and_keep_successes_in_order() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    for (path, status, delay) in [
        ("/3/movie/popular", 200, 50),
        ("/3/movie/now_playing", 200, 40),
        ("/3/movie/upcoming", 503, 30),
        ("/3/movie/top_rated", 200, 20),
        ("/3/trending/movie/week", 200, 10),
    ] {
        let response = HttpResponse::new(status, page(1, 1, json!([])).to_string());
        let mut route = MockRoute::new(HttpMethod::Get, path, response);
        route.delay = Duration::from_millis(delay);
        http.add_route(route);
    }
    let request = tmdb.movie_shelves(1);
    tokio::pin!(request);
    tokio::select! {
        biased;
        _ = &mut request => panic!("delayed shelves finished on first poll"),
        _ = std::future::ready(()) => assert_eq!(http.requests().len(), 5),
    }
    let shelves = request.await.unwrap();
    assert_eq!(
        shelves.iter().map(|s| s.id.as_str()).collect::<Vec<_>>(),
        [
            "movie.popular",
            "movie.now_playing",
            "movie.top_rated",
            "movie.trending"
        ]
    );
    assert!(tmdb.tv_shelves(1).await.is_err());
}

#[tokio::test]
async fn individual_shelf_dispatches_kind_and_rejects_page_zero() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    route(
        &http,
        HttpMethod::Get,
        "/3/trending/tv/week",
        page(1, 1, json!([{"id":8,"name":"Series"}])),
    );
    let shelf: TmdbShelf = tmdb.shelf(TmdbShelfKind::TvTrending, 1).await.unwrap();
    assert_eq!(shelf.kind, CatalogKind::Tv);
    assert_eq!(shelf.items[0].title, "Series");
    assert_eq!(shelf.id, "tv.trending");
    assert!(tmdb.shelf(TmdbShelfKind::MoviePopular, 0).await.is_err());
    assert_eq!(http.requests().len(), 1);
}
