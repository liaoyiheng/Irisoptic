use std::future::Future;
use std::pin::Pin;
use std::sync::atomic::{AtomicUsize, Ordering};

use iris_model::{HttpFetcher, HttpRequest};
use tokio::sync::Barrier;

use super::*;

#[tokio::test]
async fn bangumi_search_distinguishes_empty_failure_and_cancellation() {
    let (http, secrets, _, bangumi) = fixture();
    secrets.set("bangumi", "access_token", "bangumi-token").unwrap();
    let path = "/v0/search/subjects";
    route(
        &http,
        HttpMethod::Post,
        path,
        json!({"total":55,"offset":10,"limit":15,"data":[{"id":1,"type":2,"nsfw":false,"name":"Anime"}]}),
    );
    let result = bangumi
        .search_anime(" 星空 ", 8, 20, CancellationToken::new())
        .await
        .unwrap();
    assert_eq!(
        (result.total, result.offset, result.limit, result.next_offset()),
        (55, 10, 15, Some(25))
    );
    assert_eq!(result.items[0].title, "Anime");
    let req = &http.requests()[0];
    assert_eq!(req.headers["Authorization"], "Bearer bangumi-token");
    assert_eq!(
        params(&req.url),
        BTreeMap::from([("limit".into(), "20".into()), ("offset".into(), "8".into())])
    );
    assert_eq!(
        serde_json::from_slice::<Value>(req.body.as_ref().unwrap()).unwrap(),
        json!({"keyword":"星空","sort":"match","filter":{"type":[2],"nsfw":false}})
    );
    route(
        &http,
        HttpMethod::Post,
        path,
        json!({"total":0,"offset":0,"limit":20,"data":[]}),
    );
    let search = || bangumi.search_anime("星空", 0, 20, CancellationToken::new());
    assert!(search().await.unwrap().items.is_empty());
    route(&http, HttpMethod::Post, path, json!({"total":0}));
    assert_eq!(search().await.unwrap_err().code, ErrorCode::Protocol);
    http.add_route(MockRoute::new(HttpMethod::Post, path, HttpResponse::new(503, "error")));
    assert_eq!(search().await.unwrap_err().code, ErrorCode::UpstreamRejected);
    let mut slow = MockRoute::new(HttpMethod::Post, path, HttpResponse::new(200, "null"));
    slow.delay = Duration::from_secs(60);
    http.add_route(slow);
    let cancel = CancellationToken::new();
    let (result, ()) = tokio::join!(bangumi.search_anime("星空", 0, 20, cancel.clone()), async {
        tokio::task::yield_now().await;
        cancel.cancel();
    });
    assert_eq!(result.unwrap_err().code, ErrorCode::Cancelled);
}

#[tokio::test]
async fn bangumi_detail_keeps_successful_relationships_when_staff_fails() {
    let (http, _, _, bangumi) = fixture();
    bangumi
        .set_config(BangumiConfig {
            api_base: "https://bangumi.invalid/backend///".into(),
            image_base: Some("https://img.invalid/cache/".into()),
        })
        .unwrap();
    let path = "/backend/v0/subjects/42";
    route(
        &http,
        HttpMethod::Get,
        path,
        json!({"id":42,"type":2,"name":"星夜","name_cn":"星夜回信","images":{"large":"https://cdn.invalid/p/cover.jpg"}}),
    );
    route(
        &http,
        HttpMethod::Get,
        &format!("{path}/characters"),
        json!([{"id":50,"name":"Role","actors":[{"id":60,"name":"Actor"}]}]),
    );
    http.add_route(MockRoute::new(
        HttpMethod::Get,
        format!("{path}/persons"),
        HttpResponse::new(503, "error"),
    ));
    route(
        &http,
        HttpMethod::Get,
        &format!("{path}/subjects"),
        json!([{"id":43,"type":1,"name":"Novel","relation":"改编"}]),
    );
    route(
        &http,
        HttpMethod::Get,
        "/backend/v0/episodes",
        json!({"data":[],"total":0}),
    );
    let detail = bangumi.subject_detail("42").await.unwrap();
    assert_eq!(
        detail.detail.item.poster_url.as_deref(),
        Some("https://img.invalid/cache/p/cover.jpg")
    );
    assert_eq!(detail.characters[0].person.key.kind, CatalogKind::Character);
    assert_eq!(detail.detail.credits[0].person.key.kind, CatalogKind::Person);
    assert_eq!(detail.related_subjects[0].subject_type, Some(1));
    assert_eq!(detail.relation_errors[0].section, RelationSection::Persons);
    assert_eq!(detail.relation_errors.len(), 1);
    route(
        &http,
        HttpMethod::Get,
        "/backend/v0/persons/60",
        json!({"id":60,"name":"Actor"}),
    );
    route(
        &http,
        HttpMethod::Get,
        "/backend/v0/persons/60/subjects",
        json!([{"id":42,"type":2,"name":"星夜","staff":"配音","image":"https://cdn.invalid/p/cover.jpg"}]),
    );
    route(
        &http,
        HttpMethod::Get,
        "/backend/v0/persons/60/characters",
        json!([{"id":50,"subject_id":42,"name":"Role"}]),
    );
    let actor = bangumi
        .entity_detail(&detail.detail.credits[0].person.key)
        .await
        .unwrap();
    assert_eq!(actor.counterparts[0].subject.as_ref(), Some(&detail.detail.item.key));
    assert_eq!(actor.subjects[0].relation.as_deref(), Some("配音"));
    assert_eq!(
        actor.subjects[0].item.poster_url.as_deref(),
        Some("https://img.invalid/cache/p/cover.jpg")
    );
    route(
        &http,
        HttpMethod::Get,
        "/backend/v0/subjects",
        json!({"total":22,"offset":0,"limit":20,"data":[
            {"id":42,"type":2,"name":"星夜","tags":[{"name":"奇幻"}]},
            {"id":43,"type":2,"name":"Novel","tags":[{"name":"现实"}]}
        ]}),
    );
    let page = bangumi
        .browse_subjects(
            &BrowseFilter {
                tag: Some("奇幻".into()),
                year: Some(2026),
                sort: Some("date".into()),
                season: None,
            },
            0,
            20,
        )
        .await
        .unwrap();
    assert_eq!(page.items.len(), 1);
    assert_eq!(page.items[0].key.id, "42");
    assert_eq!(page.next_offset(), Some(20));
    let requests = http.requests();
    let query = params(&requests.last().unwrap().url);
    assert_eq!(
        (
            &query["type"][..],
            &query["tag"][..],
            &query["year"][..],
            &query["sort"][..]
        ),
        ("2", "奇幻", "2026", "date")
    );
}

fn route_subject_relations(http: &MockHttpFetcher) {
    for suffix in ["characters", "persons", "subjects"] {
        route(http, HttpMethod::Get, &format!("/v0/subjects/42/{suffix}"), json!([]));
    }
    route(http, HttpMethod::Get, "/v0/episodes", json!({"data":[],"total":0}));
}

#[tokio::test]
async fn bangumi_caches_complete_subjects_and_keeps_large_backdrops() {
    let (http, _, _, bangumi) = fixture();
    let path = "/v0/subjects/42";
    let staff_path = "/v0/subjects/42/persons";
    route_subject_relations(&http);
    route(
        &http,
        HttpMethod::Get,
        path,
        json!({"id":42,"name":"Anime","images":{
            "common":"https://img.invalid/common.jpg","large":"https://img.invalid/large.jpg"
        }}),
    );
    http.add_route(MockRoute::new(HttpMethod::Get, staff_path, HttpResponse::new(503, "")));
    let degraded = bangumi.subject_detail("42").await.unwrap();
    assert_eq!(degraded.relation_errors[0].section, RelationSection::Persons);
    route(&http, HttpMethod::Get, staff_path, json!([]));
    let complete = bangumi.subject_detail("42").await.unwrap();
    assert!(complete.relation_errors.is_empty());
    assert_eq!(
        complete.detail.item.poster_url.as_deref(),
        Some("https://img.invalid/large.jpg")
    );
    assert_eq!(
        complete.detail.backdrop_url.as_deref(),
        Some("https://img.invalid/large.jpg")
    );
    assert_eq!(bangumi.subject_detail("42").await.unwrap(), complete);
    http.assert_requested(HttpMethod::Get, path, 2);
    http.assert_requested(HttpMethod::Get, staff_path, 2);

    bangumi.set_config(bangumi.config()).unwrap();
    bangumi.subject_detail("42").await.unwrap();
    http.assert_requested(HttpMethod::Get, path, 3);
}

#[tokio::test]
async fn bangumi_calendar_and_browse_cache_by_token_and_clear_on_config_change() {
    let (http, secrets, _, bangumi) = fixture();
    let entry = json!({"id":42,"name":"Anime","images":{"common":"https://img.invalid/common.jpg"}});
    route(
        &http,
        HttpMethod::Get,
        "/calendar",
        json!([{"weekday":{"id":1},"items":[entry]}]),
    );
    route(
        &http,
        HttpMethod::Get,
        "/v0/subjects",
        json!({"offset":0,"limit":20,"total":1,"data":[entry]}),
    );
    let filter = BrowseFilter::default();
    let calendar = bangumi.calendar().await.unwrap();
    let page = bangumi.browse_subjects(&filter, 0, 20).await.unwrap();
    for expected_count in 1..=3 {
        assert_eq!(bangumi.calendar().await.unwrap().days, calendar.days);
        assert_eq!(bangumi.browse_subjects(&filter, 0, 20).await.unwrap(), page);
        http.assert_requested(HttpMethod::Get, "/calendar", expected_count);
        http.assert_requested(HttpMethod::Get, "/v0/subjects", expected_count);
        match expected_count {
            1 => secrets.set("bangumi", "access_token", "another-token").unwrap(),
            2 => bangumi.set_config(bangumi.config()).unwrap(),
            _ => {}
        }
    }
    assert_eq!(
        page.items[0].backdrop_url.as_deref(),
        Some("https://img.invalid/common.jpg")
    );
}

struct ConcurrentEpisodes {
    first_batch: Barrier,
    completed: AtomicUsize,
}

impl HttpFetcher for ConcurrentEpisodes {
    fn send<'a, 'async_trait>(
        &'a self,
        request: HttpRequest,
    ) -> Pin<Box<dyn Future<Output = Result<HttpResponse, IrisError>> + Send + 'async_trait>>
    where
        'a: 'async_trait,
        Self: 'async_trait,
    {
        Box::pin(async move {
            let url = request.resolved_url()?;
            let body = match url.path() {
                "/v0/subjects/42" => json!({"id":42,"name":"Anime"}),
                "/v0/episodes" => self.episode_page(&params(url.as_str())).await,
                _ => json!([]),
            };
            Ok(HttpResponse::new(200, body.to_string()))
        })
    }
}

impl ConcurrentEpisodes {
    async fn episode_page(&self, query: &BTreeMap<String, String>) -> Value {
        assert_eq!(query["subject_id"], "42");
        assert_eq!(query["limit"], "100");
        let offset = query.get("offset").map_or(0, |value| value.parse::<usize>().unwrap());
        assert!([0, 100, 200, 300, 400, 500].contains(&offset));
        if (100..500).contains(&offset) {
            self.first_batch.wait().await;
            self.completed.fetch_add(1, Ordering::SeqCst);
        } else if offset == 500 {
            assert_eq!(self.completed.load(Ordering::SeqCst), 4);
        }
        let data = (offset..(offset + 100).min(501))
            .map(|index| {
                let id = if index == 500 { 1 } else { index + 1 };
                json!({"id":id,"sort":501-index,"type":u8::from(index == 0)})
            })
            .collect::<Vec<_>>();
        json!({"offset":offset,"total":501,"data":data})
    }
}

#[tokio::test]
async fn bangumi_fetches_episode_batches_concurrently_and_sorts_unique_results() {
    let http = Arc::new(ConcurrentEpisodes {
        first_batch: Barrier::new(4),
        completed: AtomicUsize::new(0),
    });
    let bangumi = BangumiClient::new(http, Arc::new(MemorySecureStore::default()), BangumiConfig::default()).unwrap();
    let detail = tokio::time::timeout(Duration::from_secs(3), bangumi.subject_detail("42"))
        .await
        .expect("episode pages in the same batch must be requested concurrently")
        .unwrap();
    assert!(detail.relation_errors.is_empty(), "{:?}", detail.relation_errors);
    let ids: Vec<_> = detail.detail.episodes.into_iter().map(|episode| episode.id).collect();
    let expected: Vec<_> = (2..=500).rev().chain([1]).map(|id| id.to_string()).collect();
    assert_eq!(ids, expected);
}

#[tokio::test]
async fn bangumi_disk_cache_survives_restart_and_force_refresh() {
    let dir = tempfile::tempdir().unwrap();
    let (http, secrets, _, first) = fixture();
    first.set_cache_dir(dir.path().to_owned());
    let subject = json!({"id":42,"name":"Anime"});
    route_subject_relations(&http);
    route(&http, HttpMethod::Get, "/v0/subjects/42", subject.clone());
    route(&http, HttpMethod::Get, "/calendar", json!([]));
    let page = json!({"offset":0,"limit":20,"total":1,"data":[subject]});
    route(&http, HttpMethod::Get, "/v0/subjects", page.clone());
    let filter = BrowseFilter::default();
    let days = first.calendar().await.unwrap().days;
    let browse = first.browse_subjects(&filter, 0, 20).await.unwrap();
    let detail = first.subject_detail("42").await.unwrap();
    let restarted_http = Arc::new(MockHttpFetcher::new());
    let restarted = BangumiClient::new(restarted_http.clone(), secrets, first.config()).unwrap();
    restarted.set_cache_dir(dir.path().to_owned());
    assert_eq!(restarted.calendar().await.unwrap().days, days);
    assert_eq!(restarted.browse_subjects(&filter, 0, 20).await.unwrap(), browse);
    assert_eq!(restarted.subject_detail("42").await.unwrap(), detail);
    assert!(restarted_http.requests().is_empty());
    route(&restarted_http, HttpMethod::Get, "/calendar", json!([]));
    route(&restarted_http, HttpMethod::Get, "/v0/subjects", page);
    restarted.calendar_with_options(true).await.unwrap();
    restarted
        .browse_subjects_with_options(&filter, 0, 20, true)
        .await
        .unwrap();
    assert_eq!(restarted_http.requests().len(), 2);
    assert_eq!(std::fs::read_dir(dir.path()).unwrap().count(), 3);
    restarted.set_config(restarted.config()).unwrap();
    assert!(std::fs::read_dir(dir.path()).unwrap().next().is_none());
}

fn proxy(bangumi: &BangumiClient) {
    bangumi
        .set_config(BangumiConfig {
            api_base: "https://proxy.invalid".into(),
            ..BangumiConfig::default()
        })
        .unwrap();
}

fn bundle_route(http: &MockHttpFetcher, path: &str, status: u16, body: Value) {
    let mut response = HttpResponse::new(status, body.to_string());
    response.headers.insert("x-iris-bundle", "1".parse().unwrap());
    http.add_route(MockRoute::new(HttpMethod::Get, path, response));
}

#[tokio::test]
async fn bangumi_bundle_detail_uses_one_request_and_crisp_avatars() {
    let (http, _, _, bangumi) = fixture();
    proxy(&bangumi);
    let images =
        json!({"medium":"https://img.invalid/r/400/avatar.jpg","small":"https://img.invalid/r/100/avatar.jpg"});
    bundle_route(
        &http,
        "/iris/subject/42",
        200,
        json!({
            "subject":{"id":42,"name":"Anime"},
            "characters":[{"id":1,"name":"Role","images":images,"actors":[{"id":2,"name":"Actor","images":images}]}],
            "persons":[],"related":[],"episodes":{"total":0,"offset":0,"limit":100,"data":[]},
            "errors":{"characters":false,"persons":false,"related":false,"episodes":false}
        }),
    );
    let detail = bangumi.subject_detail("42").await.unwrap();
    assert!(detail.relation_errors.is_empty());
    let role = &detail.characters[0];
    for person in [&role.person, &role.actors[0]] {
        assert_eq!(
            person.image_url.as_deref(),
            Some("https://img.invalid/r/400/avatar.jpg")
        );
    }
    assert_eq!(http.requests().len(), 1);
}

#[tokio::test]
async fn bangumi_bundle_detail_distinguishes_legacy_and_protocol_404() {
    let (http, _, _, bangumi) = fixture();
    proxy(&bangumi);
    let bundle = "/iris/subject/42";
    let standard = "/v0/subjects/42";
    http.add_route(MockRoute::new(HttpMethod::Get, bundle, HttpResponse::new(404, "")));
    route_subject_relations(&http);
    route(&http, HttpMethod::Get, standard, json!({"id":42,"name":"Anime"}));
    assert!(bangumi.subject_detail("42").await.unwrap().relation_errors.is_empty());
    assert_eq!(http.requests().len(), 6);
    assert!(bangumi.subject_detail("43").await.is_err());
    http.assert_requested(HttpMethod::Get, "/iris/subject/43", 0);
    bangumi.set_config(bangumi.config()).unwrap();
    bundle_route(&http, bundle, 404, json!(null));
    let error = bangumi.subject_detail("42").await.unwrap_err();
    assert_eq!(error.code, ErrorCode::UpstreamRejected);
    assert_eq!(error.details.unwrap()["status"], 404);
    http.assert_requested(HttpMethod::Get, standard, 1);
}

#[tokio::test]
async fn bangumi_bundle_browse_forwards_query_and_falls_back_on_legacy() {
    let (http, _, _, bangumi) = fixture();
    proxy(&bangumi);
    let page = json!({"offset":0,"limit":20,"total":1,"data":[{"id":42,"name":"Anime","tags":[{"name":"Fantasy"}]}]});
    let bundle = "/iris/subjects";
    bundle_route(&http, bundle, 200, page.clone());
    let filter = BrowseFilter {
        tag: Some("Fantasy".into()),
        year: Some(2026),
        sort: Some("rank".into()),
        season: Some("04".into()),
    };
    assert_eq!(
        bangumi.browse_subjects(&filter, 0, 20).await.unwrap().items[0].key.id,
        "42"
    );
    assert_eq!(http.requests().len(), 1);
    http.add_route(MockRoute::new(HttpMethod::Get, bundle, HttpResponse::new(404, "")));
    route(&http, HttpMethod::Get, "/v0/subjects", page);
    bangumi
        .browse_subjects_with_options(&filter, 0, 20, true)
        .await
        .unwrap();
    let requests = http.requests();
    assert_eq!(requests.len(), 3);
    assert_eq!(params(&requests[0].url), params(&requests[2].url));
    assert_eq!(params(&requests[0].url)["type"], "2");
    assert_eq!(params(&requests[0].url)["month"], "04");
}

#[tokio::test]
async fn bangumi_serves_stale_calendar_and_refreshes_once() {
    let dir = tempfile::tempdir().unwrap();
    let (http, secrets, _, first) = fixture();
    first.set_cache_dir(dir.path().to_owned());
    route(&http, HttpMethod::Get, "/calendar", json!([]));
    first.calendar().await.unwrap();
    let path = dir.path().join("calendar.json");
    let mut disk: Value = serde_json::from_slice(&std::fs::read(&path).unwrap()).unwrap();
    disk["saved_at_unix_secs"] = json!(disk["saved_at_unix_secs"].as_u64().unwrap() - 301);
    std::fs::write(path, disk.to_string()).unwrap();

    let http = Arc::new(MockHttpFetcher::new());
    let restarted = BangumiClient::new(http.clone(), secrets, first.config()).unwrap();
    restarted.set_cache_dir(dir.path().to_owned());
    route(
        &http,
        HttpMethod::Get,
        "/calendar",
        json!([
            {"weekday":{"id":1},"items":[{"id":42,"name":"Fresh anime"}]}
        ]),
    );
    let (left, right) = tokio::join!(restarted.calendar(), restarted.calendar());
    for calendar in [left.unwrap(), right.unwrap()] {
        assert!(calendar.days[0].items.is_empty());
    }
    let refreshed = tokio::time::timeout(Duration::from_secs(1), async {
        loop {
            let calendar = restarted.calendar().await.unwrap();
            if !calendar.days[0].items.is_empty() {
                break calendar;
            }
            tokio::task::yield_now().await;
        }
    })
    .await
    .unwrap();
    assert_eq!(refreshed.days[0].items[0].key.id, "42");
    assert_eq!(http.requests().len(), 1);
}
