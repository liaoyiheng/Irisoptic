use std::sync::Mutex;

use iris_model::{HeaderEntry, IrisError, TmdbConfig};
use iris_net::{BoxFuture, HttpFetcher};
use tokio_util::sync::CancellationToken;

use super::*;

struct MockDetailFetcher {
    handler: Box<dyn Fn(&str) -> Result<String, IrisError> + Send + Sync>,
    urls: Mutex<Vec<String>>,
}

impl MockDetailFetcher {
    fn new<F>(handler: F) -> Self
    where
        F: Fn(&str) -> Result<String, IrisError> + Send + Sync + 'static,
    {
        Self {
            handler: Box::new(handler),
            urls: Mutex::new(Vec::new()),
        }
    }
}

impl HttpFetcher for MockDetailFetcher {
    fn get_text<'a>(
        &'a self,
        url: &'a str,
        _headers: &'a [HeaderEntry],
        _cancel: CancellationToken,
    ) -> BoxFuture<'a, Result<String, IrisError>> {
        let owned = url.to_string();
        self.urls.lock().unwrap().push(owned.clone());
        let res = (self.handler)(&owned);
        Box::pin(async move { res })
    }
}

fn cfg() -> TmdbConfig {
    TmdbConfig {
        api_key: "key123".to_string(),
        region: "CN".to_string(),
        ..Default::default()
    }
}

#[tokio::test]
async fn fetch_movie_detail_parses_logo_cert_providers_credits_videos_and_recs() {
    let fetcher = MockDetailFetcher::new(|url| {
        assert!(url.contains("/movie/550?"));
        assert!(url.contains("append_to_response=credits%2Cimages%2Cvideos%2Crecommendations%2Csimilar%2Crelease_dates%2Cexternal_ids%2Cwatch%2Fproviders"));
        Ok(r#"{
            "id": 550, "title": "搏击俱乐部", "original_title": "Fight Club",
            "tagline": "规则第一条", "overview": "失眠患者", "poster_path": "/p.jpg",
            "backdrop_path": "/b.jpg", "vote_average": 8.4, "vote_count": 29000,
            "release_date": "1999-10-15", "runtime": 139, "status": "Released",
            "genres": [{"name": "剧情"}], "origin_country": ["US"],
            "production_countries": [{"iso_3166_1": "US", "name": "United States"}],
            "original_language": "en", "spoken_languages": [{"name": "English"}],
            "budget": 63000000, "revenue": 100853753,
            "belongs_to_collection": {"id": 10, "name": "系列", "backdrop_path": "/col.jpg"},
            "external_ids": {"imdb_id": "tt0137523"},
            "release_dates": {"results": [{"iso_3166_1": "US", "release_dates": [{"certification": "R"}]}]},
            "watch/providers": {"results": {"US": {"flatrate": [{"provider_name": "Hulu", "logo_path": "/h.png"}], "rent": [{"provider_name": "Hulu", "logo_path": "/h.png"}, {"provider_name": "Apple TV", "logo_path": "/a.png"}]}}},
            "images": {
                "logos": [
                    {"file_path": "/logo_en.png", "iso_639_1": "en", "width": 500, "vote_average": 9.0},
                    {"file_path": "/logo_zh.png", "iso_639_1": "zh", "width": 400, "vote_average": 5.0}
                ],
                "backdrops": [{"file_path": "/bd1.jpg", "width": 1920, "height": 1080}]
            },
            "credits": {
                "cast": [{"id": 819, "name": "Edward Norton", "character": "The Narrator", "order": 0, "profile_path": "/ed.jpg"}],
                "crew": [
                    {"id": 7467, "name": "David Fincher", "job": "Director", "department": "Directing"},
                    {"id": 7468, "name": "Jim Uhls", "job": "Screenplay", "department": "Writing"}
                ]
            },
            "videos": {"results": [
                {"name": "Clip", "site": "YouTube", "key": "k1", "type": "Clip", "official": false},
                {"name": "Trailer", "site": "YouTube", "key": "k2", "type": "Trailer", "official": true}
            ]},
            "recommendations": {"results": [{"id": 807, "title": "七宗罪", "genre_ids": [80]}]},
            "similar": {"results": [{"id": 807, "title": "七宗罪"}, {"id": 680, "title": "低俗小说"}]}
        }"#.to_string())
    });

    let detail = fetch_tmdb_detail(&fetcher, &cfg(), "movie", 550, CancellationToken::new())
        .await
        .unwrap();
    assert_eq!(detail.item_id, "movie:550");
    assert_eq!(detail.status, "已上映");
    assert_eq!(detail.year.as_deref(), Some("1999"));
    assert_eq!(detail.certification.as_deref(), Some("R"));
    assert_eq!(
        detail.logo_url.as_deref(),
        Some("https://image.tmdb.org/t/p/w500/logo_zh.png")
    );
    assert_eq!(detail.watch_providers.len(), 2);
    assert_eq!(detail.watch_providers[0].kind, "flatrate");
    assert_eq!(detail.directors, vec!["David Fincher"]);
    assert_eq!(detail.writers, vec!["Jim Uhls"]);
    assert_eq!(detail.videos[0].key, "k2");
    assert_eq!(
        detail.videos[0].thumb_url.as_deref(),
        Some("https://img.youtube.com/vi/k2/hqdefault.jpg")
    );
    assert_eq!(detail.recommendations.len(), 2);
    assert_eq!(detail.collection_id, Some(10));
}

#[tokio::test]
async fn fetch_tv_detail_puts_specials_last_and_maps_aggregate_credits() {
    let fetcher = MockDetailFetcher::new(|url| {
        assert!(url.contains("aggregate_credits"));
        assert!(url.contains("content_ratings"));
        Ok(r#"{
            "id": 1399, "name": "权力的游戏", "original_name": "Game of Thrones",
            "first_air_date": "2011-04-17", "last_air_date": "2019-05-19",
            "status": "Ended", "number_of_seasons": 8, "number_of_episodes": 73,
            "episode_run_time": [60], "created_by": [{"name": "David Benioff"}],
            "next_episode_to_air": {"season_number": 9, "episode_number": 1, "name": "Pilot", "air_date": "2026-10-01"},
            "content_ratings": {"results": [{"iso_3166_1": "US", "rating": "TV-MA"}]},
            "seasons": [
                {"season_number": 0, "name": "特别篇", "episode_count": 10},
                {"season_number": 2, "name": "第2季", "episode_count": 10},
                {"season_number": 1, "name": "第1季", "episode_count": 10}
            ],
            "aggregate_credits": {
                "cast": [{"id": 1, "name": "Emilia Clarke", "roles": [{"character": "Daenerys"}], "total_episode_count": 62, "order": 0}],
                "crew": [{"id": 2, "name": "Ramin Djawadi", "jobs": [{"job": "Original Music Composer"}], "total_episode_count": 73}]
            }
        }"#.to_string())
    });

    let detail = fetch_tmdb_detail(&fetcher, &cfg(), "tv", 1399, CancellationToken::new())
        .await
        .unwrap();
    assert_eq!(detail.status, "已完结");
    assert_eq!(detail.certification.as_deref(), Some("TV-MA"));
    assert_eq!(detail.next_episode_label.as_deref(), Some("S09E01 · Pilot"));
    assert_eq!(detail.seasons.iter().map(|s| s.season_number).collect::<Vec<_>>(), vec![1, 2, 0]);
    assert_eq!(detail.cast[0].role, "Daenerys");
    assert_eq!(detail.cast[0].episode_count, Some(62));
    assert_eq!(detail.crew[0].role, "Original Music Composer");
}

#[tokio::test]
async fn fetch_season_and_collection_details() {
    let fetcher = MockDetailFetcher::new(|url| {
        if url.contains("/tv/1399/season/1") {
            Ok(r#"{
                "season_number": 1, "name": "第 1 季", "overview": "凛冬将至",
                "episodes": [{
                    "episode_number": 1, "season_number": 1, "name": "凛冬将至",
                    "runtime": 62, "still_path": "/s1e1.jpg", "vote_average": 8.0,
                    "episode_type": "standard",
                    "crew": [{"name": "Tim Van Patten", "job": "Director"}],
                    "guest_stars": [
                        {"name": "G2", "order": 2}, {"name": "G1", "order": 1},
                        {"name": "G3", "order": 3}, {"name": "G4", "order": 4},
                        {"name": "G5", "order": 5}, {"name": "G6", "order": 6}
                    ]
                }]
            }"#.to_string())
        } else {
            Ok(r#"{
                "id": 10, "name": "星球大战合集", "overview": "合集简介",
                "parts": [
                    {"id": 1891, "title": "帝国反击战", "release_date": "1980-05-20"},
                    {"id": 11, "title": "新希望", "release_date": "1977-05-25"}
                ]
            }"#.to_string())
        }
    });

    let season = fetch_tmdb_season_detail(&fetcher, &cfg(), 1399, 1, CancellationToken::new())
        .await
        .unwrap();
    assert_eq!(season.episodes.len(), 1);
    assert_eq!(
        season.episodes[0].still_url.as_deref(),
        Some("https://image.tmdb.org/t/p/w300/s1e1.jpg")
    );
    assert_eq!(season.episodes[0].directors, vec!["Tim Van Patten"]);
    assert_eq!(season.episodes[0].guest_stars, vec!["G1", "G2", "G3", "G4", "G5"]);

    let col = fetch_tmdb_collection_detail(&fetcher, &cfg(), 10, CancellationToken::new())
        .await
        .unwrap();
    assert_eq!(col.parts.len(), 2);
    assert_eq!(col.parts[0].media_key.item_id, "movie:11");
    assert_eq!(col.parts[1].media_key.item_id, "movie:1891");
}
