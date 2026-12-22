use super::*;
use iris_catalog::bangumi::{
    ArtMediaType, ArtStatus, BangumiAnimeFilter, BangumiArtSubject, BangumiTmdbArtMatch,
};

fn subject() -> BangumiArtSubject {
    BangumiArtSubject {
        subject_id: 554779,
        original_name: "生徒会にも穴はある！".into(),
        media_type: ArtMediaType::Tv,
        air_date: "2026-10-03".into(),
        episode_count: Some(12),
        season_number: None,
    }
}
fn search(http: &MockHttpFetcher, ids: &[u64]) {
    let results = ids
        .iter()
        .map(|id| json!({"id":id,"original_name":"生徒会 にも穴はある","genre_ids":[16]}))
        .collect::<Vec<_>>();
    route(
        http,
        HttpMethod::Get,
        "/3/search/tv",
        page(1, 1, json!(results)),
    );
    for &id in ids {
        route(
            http,
            HttpMethod::Get,
            &format!("/3/tv/{id}"),
            json!({"id":id,"original_name":"生徒会にも穴はある!","first_air_date":"2026-10-04","seasons":[{"season_number":1,"episode_count":12,"air_date":"2026-10-04"},{"season_number":2,"episode_count":10,"air_date":"2027-05-03"}]}),
        );
    }
}

#[tokio::test]
async fn unique_animation_prefers_textless_images_and_rechecks_changed_subject() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    search(&http, &[283938]);
    route(
        &http,
        HttpMethod::Get,
        "/3/tv/283938/images",
        json!({
            "backdrops":[{"file_path":"/cn.jpg","iso_639_1":"zh","vote_average":9},{"file_path":"/empty.jpg","iso_639_1":null,"width":3600}],
            "posters":[{"file_path":"/a.jpg","iso_639_1":"ja"},{"file_path":"/b.jpg","iso_639_1":"zh"}],
            "logos":[{"file_path":"/logo.jpg","iso_639_1":"zh"},{"file_path":"/word.png","iso_639_1":"ja"}]
        }),
    );
    let mut input = subject();
    let outcome = tmdb
        .bangumi_art(&input, false, CancellationToken::new())
        .await
        .unwrap();
    assert_eq!(outcome.status, ArtStatus::Matched);
    assert_eq!(outcome.tmdb_id, Some(283938));
    assert!(
        outcome
            .backdrop_url
            .as_ref()
            .unwrap()
            .ends_with("/w1280/empty.jpg")
    );
    assert!(outcome.poster_url.as_ref().unwrap().ends_with("/b.jpg"));
    assert!(outcome.logo_url.as_ref().unwrap().ends_with("/word.png"));
    let wire: BangumiTmdbArtMatch = serde_json::from_value(json!(outcome)).unwrap();
    assert_eq!(
        wire,
        tmdb.bangumi_art(&input, false, CancellationToken::new())
            .await
            .unwrap()
    );
    assert_eq!(http.requests().len(), 3);
    assert_eq!(
        params(&http.requests()[2].url)["include_image_language"],
        "null,zh,ja,en"
    );
    input.episode_count = Some(28);
    let mismatch = tmdb
        .bangumi_art(&input, false, CancellationToken::new())
        .await
        .unwrap();
    assert_eq!(mismatch.status, ArtStatus::Rejected);
    assert_eq!(mismatch.reason, "episodeCountConflict");
    assert_eq!(http.requests().len(), 5);
}

#[tokio::test]
async fn dates_ambiguity_and_missing_evidence_reject_before_image_fetch() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    search(&http, &[1, 2]);
    for (input, reason) in [
        (
            BangumiArtSubject {
                air_date: "2026-10-02".into(),
                ..subject()
            },
            "dateConflict",
        ),
        (subject(), "ambiguous"),
        (
            BangumiArtSubject {
                episode_count: None,
                ..subject()
            },
            "missingEpisodeCount",
        ),
        (
            BangumiArtSubject {
                original_name: "生徒会にも穴はある 外传 Part 2".into(),
                ..subject()
            },
            "noCandidate",
        ),
        (
            BangumiArtSubject {
                original_name: "生徒会にも穴はある Season 2".into(),
                season_number: Some(1),
                ..subject()
            },
            "seasonConflict",
        ),
    ] {
        let outcome = tmdb
            .bangumi_art(&input, false, CancellationToken::new())
            .await
            .unwrap();
        assert_eq!(outcome.status, ArtStatus::Rejected);
        assert_eq!(outcome.reason, reason);
        assert!(outcome.tmdb_id.is_none());
    }
    assert!(
        http.requests()
            .iter()
            .all(|req| !req.url.contains("images"))
    );
}

#[tokio::test]
async fn sequel_uses_only_validated_season_and_its_own_stills() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    search(&http, &[7]);
    route(
        &http,
        HttpMethod::Get,
        "/3/tv/7/season/2/images",
        json!({"posters":[{"file_path":"/season.jpg"}]}),
    );
    route(
        &http,
        HttpMethod::Get,
        "/3/tv/7/season/2",
        json!({"season_number":2,"episodes":[{"episode_number":2,"season_number":2,"still_path":"/still.jpg"},{"episode_number":1,"season_number":1,"still_path":"/wrong.jpg"}]}),
    );
    route(
        &http,
        HttpMethod::Get,
        "/3/tv/7/images",
        json!({"backdrops":[{"file_path":"/series.jpg"}],"logos":[{"file_path":"/show.png"}],"posters":[{"file_path":"/wrong.jpg","width":1000}]}),
    );
    for suffix in ["第二季", "第２期", "Season 2", "2nd Season"] {
        let input = BangumiArtSubject {
            original_name: format!("生徒会にも穴はある {suffix}"),
            air_date: "2027-05-03".into(),
            episode_count: Some(10),
            ..subject()
        };
        let outcome = tmdb
            .bangumi_art(&input, true, CancellationToken::new())
            .await
            .unwrap();
        assert_eq!(outcome.season_number, Some(2), "{suffix}");
        assert_eq!(outcome.episode_stills.len(), 1);
        assert!(outcome.episode_stills[&2].ends_with("/still.jpg"));
        assert!(outcome.poster_url.unwrap().ends_with("/w780/season.jpg"));
        assert!(outcome.backdrop_url.unwrap().ends_with("/w1280/series.jpg"));
        assert!(outcome.logo_url.unwrap().ends_with("/original/show.png"));
    }
    http.assert_requested(HttpMethod::Get, "/3/tv/7/images", 4);
}

#[tokio::test]
async fn movie_match_requires_original_title_animation_and_movie_kind() {
    let (http, secrets, tmdb, _) = fixture();
    credentials(&secrets);
    route(
        &http,
        HttpMethod::Get,
        "/3/search/movie",
        page(
            1,
            3,
            json!([
                {"id":1,"original_title":"ＡＢＣ","genre_ids":[16]},
                {"id":2,"original_title":"劇場版 ABC","genre_ids":[18]},
                {"id":3,"original_title":"劇場版 ABC","genre_ids":[16],"media_type":"tv"},
                {"id":4,"original_title":"劇場版 ABC","genre_ids":[16]}
            ]),
        ),
    );
    route(
        &http,
        HttpMethod::Get,
        "/3/movie/4",
        json!({"id":4,"release_date":"2026-10-02"}),
    );
    route(
        &http,
        HttpMethod::Get,
        "/3/movie/4/images",
        json!({
            "posters":[
                {"file_path":"/text.jpg","width":1200,"height":1800,"iso_639_1":"zh","vote_average":10,"vote_count":500},
                {"file_path":"/small.jpg","width":599,"height":900,"vote_average":10,"vote_count":500},
                {"file_path":"/wide.jpg","width":800,"height":1000,"vote_average":8,"vote_count":10},
                {"file_path":"/movie.jpg","width":630,"height":1000,"vote_average":8,"vote_count":10},
                {"file_path":"/few.jpg","width":630,"height":1000,"vote_average":10,"vote_count":1}
            ],
            "backdrops":[
                {"file_path":"/bg.jpg","width":600,"aspect_ratio":1.5},
                {"file_path":"/portrait.jpg","width":900,"aspect_ratio":0.7},
                {"file_path":"/tiny.jpg","width":599,"aspect_ratio":1.6,"vote_average":10,"vote_count":500},
                {"file_path":"/text.jpg","width":1200,"aspect_ratio":1.6,"iso_639_1":"ja"}
            ],
            "logos":[{"file_path":"/a.png","iso_639_1":"zh"},{"file_path":"/a.svg","iso_639_1":"zh"},{"file_path":"/a.webp","iso_639_1":"zh"}]
        }),
    );
    let input = BangumiArtSubject {
        original_name: "劇場版 ａＢｃ".into(),
        media_type: ArtMediaType::Movie,
        episode_count: None,
        ..subject()
    };
    let outcome = tmdb
        .bangumi_art(&input, false, CancellationToken::new())
        .await
        .unwrap();
    assert_eq!(outcome.tmdb_id, Some(4));
    assert!(outcome.poster_url.unwrap().ends_with("/w780/movie.jpg"));
    assert!(outcome.backdrop_url.unwrap().ends_with("/w1280/bg.jpg"));
    assert!(outcome.logo_url.unwrap().ends_with("/original/a.png"));
    assert_eq!(outcome.tmdb_media_type, Some(ArtMediaType::Movie));
}

#[tokio::test]
async fn bangumi_images_and_quarter_filters_are_independent_of_api_host() {
    let (http, _, _, client) = fixture();
    route(
        &http,
        HttpMethod::Post,
        "/v0/search/subjects",
        json!({"total":6,"offset":0,"limit":10,"data":[
            {"id":1,"name":"A","images":{"large":"https://lain.bgm.tv/pic/a.jpg?size=3"}},
            {"id":2,"name":"B","image":"https://api.bgm.tv/v0/subjects/2/image"},
            {"id":3,"name":"C","image":"relative.jpg"},
            {"id":4,"name":"D","image":"/pic/a.jpg"},
            {"id":5,"name":"E","image":"http://lain.bgm.tv/pic/a.jpg"},
            {"id":6,"name":"F","image":"//lain.bgm.tv/pic/a.jpg"}
        ]}),
    );
    let mut filter = BangumiAnimeFilter::quarter(2026, 4).unwrap();
    filter.tags = vec!["奇幻".into()];
    for base in [
        "http://img.example.org/cache/",
        "https://img.example.org/cache",
        "  ",
    ] {
        client
            .set_config(BangumiConfig {
                image_base: Some(base.into()),
                ..Default::default()
            })
            .unwrap();
        let page = client
            .filter_anime(&filter, 0, 10, CancellationToken::new())
            .await
            .unwrap();
        let posters = page
            .items
            .iter()
            .map(|item| item.poster_url.as_deref().unwrap())
            .collect::<Vec<_>>();
        if base.trim().is_empty() {
            assert_eq!(posters[0], "https://lain.bgm.tv/pic/a.jpg?size=3");
            assert_eq!(posters[1], "https://api.bgm.tv/v0/subjects/2/image");
        } else {
            assert_eq!(posters[0], "https://img.example.org/cache/pic/a.jpg?size=3");
            assert_eq!(
                posters[1],
                "https://img.example.org/cache/v0/subjects/2/image"
            );
        }
        let prefix = if base.trim().is_empty() {
            "https://lain.bgm.tv"
        } else {
            "https://img.example.org/cache"
        };
        assert_eq!(posters[2], format!("{prefix}/relative.jpg"));
        for poster in &posters[3..6] {
            assert_eq!(*poster, format!("{prefix}/pic/a.jpg"));
        }
    }
    let body: Value = serde_json::from_slice(http.requests()[0].body.as_ref().unwrap()).unwrap();
    assert_eq!(body["filter"]["type"], json!([2]));
    assert_eq!(body["filter"]["tag"], json!(["奇幻"]));
    assert_eq!(
        body["filter"]["air_date"],
        json!([">=2026-10-01", "<2027-01-01"])
    );
}
