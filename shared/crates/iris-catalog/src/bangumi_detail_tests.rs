use std::sync::Arc;

use iris_model::{HttpMethod, HttpResponse, MemorySecureStore};
use iris_net::{MockHttpFetcher, MockRoute};
use serde_json::{Value, json};
use url::Url;

use super::*;

fn client(http: Arc<MockHttpFetcher>) -> BangumiClient {
    BangumiClient::new(
        http,
        Arc::new(MemorySecureStore::default()),
        Default::default(),
    )
    .unwrap()
}

fn route(http: &MockHttpFetcher, path: &str, body: Value) {
    http.add_route(MockRoute::new(
        HttpMethod::Get,
        path,
        HttpResponse::new(200, body.to_string()),
    ));
}

fn paths(http: &MockHttpFetcher) -> Vec<String> {
    http.requests()
        .iter()
        .map(|request| Url::parse(&request.url).unwrap().path().to_owned())
        .collect()
}

#[tokio::test]
async fn subject_sections_publish_complete_detail_to_memory_and_disk() {
    let http = Arc::new(MockHttpFetcher::new());
    let client = client(http.clone());
    let dir = tempfile::tempdir().unwrap();
    client.set_cache_dir(dir.path().to_owned());
    let id = "42";
    let root = "/v0/subjects/42";
    route(&http, root, json!({"id":42,"name":"Subject","type":2}));
    assert!(matches!(
        client.subject_detail_core(id, true).await.unwrap(),
        SubjectCoreOutcome::CacheMiss
    ));
    assert!(paths(&http).is_empty());
    let SubjectCoreOutcome::Core(core) = client.subject_detail_core(id, false).await.unwrap()
    else {
        panic!("expected core-only subject");
    };
    assert_eq!(core.detail.item.title, "Subject");
    assert!(
        core.detail.episodes.is_empty() && core.characters.is_empty() && core.persons.is_empty()
    );
    assert!(core.related_subjects.is_empty() && core.relation_errors.is_empty());
    let mut expected = vec![root];
    assert_eq!(paths(&http), expected);
    let sections = [
        (
            RelationSection::Episodes,
            "/v0/episodes",
            json!({"total":1,"data":[{"id":5,"sort":1,"type":0}]}),
        ),
        (
            RelationSection::Characters,
            "/v0/subjects/42/characters",
            json!([{"id":5,"name":"Hero","actors":[{"id":6,"name":"Actor"}]}]),
        ),
        (
            RelationSection::Related,
            "/v0/subjects/42/subjects",
            json!([{"id":43,"name":"Related"}]),
        ),
        (
            RelationSection::Persons,
            "/v0/subjects/42/persons",
            json!([]),
        ),
    ];
    for (index, (section, path, body)) in sections.into_iter().enumerate() {
        route(&http, path, body);
        client.subject_detail_section(id, section).await.unwrap();
        expected.push(path);
        assert_eq!(paths(&http), expected);
        if index < 3 {
            assert!(matches!(
                client.subject_detail_core(id, true).await.unwrap(),
                SubjectCoreOutcome::CacheMiss
            ));
        }
    }
    let SubjectCoreOutcome::Cached(full) = client.subject_detail_core(id, true).await.unwrap()
    else {
        panic!("expected complete cached subject");
    };
    assert_eq!(full.detail.episodes[0].id, "5");
    assert_eq!(full.detail.credits[0].person.name, "Actor");
    assert_eq!(full.detail.related[0], full.related_subjects[0].item);
    assert_eq!(client.subject_detail(id).await.unwrap(), full);
    assert!(
        matches!(client.subject_detail_section(id, RelationSection::Episodes).await.unwrap(), BangumiDetailSection::Episodes(items) if items == full.detail.episodes)
    );
    assert_eq!(paths(&http), expected);
    let restarted = self::client(http.clone());
    restarted.set_cache_dir(dir.path().to_owned());
    assert!(
        matches!(restarted.subject_detail_core(id, true).await.unwrap(), SubjectCoreOutcome::Cached(detail) if detail == full)
    );
    assert_eq!(paths(&http), expected);
}

#[tokio::test]
async fn entity_sections_may_arrive_before_core_and_publish_by_kind() {
    let http = Arc::new(MockHttpFetcher::new());
    let client = client(http.clone());
    for (kind, path, other_path, other_kind) in [
        (
            CatalogKind::Character,
            "characters",
            "persons",
            CatalogKind::Person,
        ),
        (
            CatalogKind::Person,
            "persons",
            "characters",
            CatalogKind::Character,
        ),
    ] {
        let key = CatalogKey::new(CatalogProvider::Bangumi, kind, "42").unwrap();
        let root = format!("/v0/{path}/42");
        let subjects = format!("{root}/subjects");
        let counterparts = format!("{root}/{other_path}");
        let before = paths(&http).len();
        assert!(matches!(
            client.entity_detail_core(&key, true).await.unwrap(),
            EntityCoreOutcome::CacheMiss
        ));
        assert_eq!(paths(&http).len(), before);
        route(&http, &subjects, json!([{"id":51,"name":"Appearance"}]));
        route(&http, &root, json!({"id":42,"name":"Entity"}));
        route(
            &http,
            &counterparts,
            json!([{"id":52,"name":"Counterpart"}]),
        );
        let (one, two) = tokio::join!(
            client.entity_detail_section(&key, RelationSection::Subjects),
            client.entity_detail_section(&key, RelationSection::Counterparts),
        );
        assert!(
            matches!(one.unwrap(), BangumiDetailSection::Subjects(items) if items[0].item.title == "Appearance")
        );
        assert!(
            matches!(two.unwrap(), BangumiDetailSection::Counterparts(items) if items[0].person.key.kind == other_kind)
        );
        assert!(
            matches!(client.entity_detail_core(&key, false).await.unwrap(), EntityCoreOutcome::Core(detail) if detail.person.key == key && detail.subjects.is_empty())
        );
        let EntityCoreOutcome::Cached(full) = client.entity_detail_core(&key, true).await.unwrap()
        else {
            panic!("expected complete cached entity");
        };
        assert_eq!(full.subjects[0].item.title, "Appearance");
        assert_eq!(full.counterparts[0].person.key.kind, other_kind);
        assert_eq!(client.entity_detail(&key).await.unwrap(), full);
        assert_eq!(&paths(&http)[before..], &[subjects, counterparts, root]);
    }
}

#[tokio::test]
async fn resetting_config_drops_previously_fetched_sections() {
    let http = Arc::new(MockHttpFetcher::new());
    let client = client(http.clone());
    let key = CatalogKey::new(CatalogProvider::Bangumi, CatalogKind::Person, "42").unwrap();
    route(&http, "/v0/persons/42/subjects", json!([]));
    route(&http, "/v0/persons/42/characters", json!([]));
    route(&http, "/v0/persons/42", json!({"id":42,"name":"Person"}));
    client
        .entity_detail_section(&key, RelationSection::Subjects)
        .await
        .unwrap();
    client.set_config(client.config()).unwrap();
    client.entity_detail_core(&key, false).await.unwrap();
    client
        .entity_detail_section(&key, RelationSection::Counterparts)
        .await
        .unwrap();
    assert!(matches!(
        client.entity_detail_core(&key, true).await.unwrap(),
        EntityCoreOutcome::CacheMiss
    ));
}
