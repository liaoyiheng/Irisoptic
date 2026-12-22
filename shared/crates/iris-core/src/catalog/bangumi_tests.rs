use std::sync::Arc;

use iris_model::{HttpMethod, HttpResponse, MemorySecureStore};
use iris_net::{MockHttpFetcher, MockRoute};

use super::*;

async fn call(core: &IrisCore, method: &str, params: &Value) -> Value {
    let reply: Value =
        serde_json::from_str(&core.call_json(method, &params.to_string()).await).unwrap();
    assert_eq!(reply["ok"], true, "{method}: {reply}");
    reply["data"].clone()
}

#[tokio::test]
async fn catalog_preview_progressive_detail_matches_legacy_fields() {
    let dir = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(dir.path().to_owned()).unwrap();
    let sections: &[(Value, &[(&str, &[&str])])] = &[
        (
            json!({"id":"202"}),
            &[
                ("episodes", &["episodes"]),
                ("characters", &["characters"]),
                ("persons", &["persons"]),
                ("related", &["relatedSubjects", "related"]),
            ],
        ),
        (
            json!({"id":"204","kind":"character"}),
            &[
                ("subjects", &["subjects", "related", "appearances"]),
                ("counterparts", &["counterparts"]),
            ],
        ),
    ];
    for (params, sections) in sections {
        let legacy = call(&core, "catalog.bangumi_detail", params).await;
        let mut cache_params = params.clone();
        cache_params["cacheOnly"] = json!(true);
        let mut expected_core = legacy.clone();
        expected_core["cached"] = json!(true);
        expected_core["complete"] = json!(true);
        assert_eq!(
            call(&core, "catalog.bangumi_detail_core", &cache_params).await,
            expected_core
        );
        for &(section, fields) in *sections {
            let mut section_params = params.clone();
            section_params["section"] = json!(section);
            let mut expected = json!({"section":section});
            for &field in fields {
                assert!(legacy[field].is_array());
                expected[field] = legacy[field].clone();
            }
            assert_eq!(
                call(&core, "catalog.bangumi_detail_section", &section_params).await,
                expected
            );
        }
    }
}

#[tokio::test]
async fn catalog_live_progressive_detail_reports_cache_status_and_sections() {
    let dir = tempfile::tempdir().unwrap();
    let http = Arc::new(MockHttpFetcher::new());
    let core = IrisCore::open_in_memory(
        dir.path().to_owned(),
        Arc::new(MemorySecureStore::default()),
        http.clone(),
    )
    .unwrap();
    let query = json!({"id":"42","kind":"person","cacheOnly":true});
    let miss = call(&core, "catalog.bangumi_detail_core", &query).await;
    assert_eq!(miss, json!({"cached":false,"complete":false}));
    assert!(http.requests().is_empty());
    for (path, body) in [
        ("/v0/persons/42", json!({"id":42,"name":"Actor"})),
        (
            "/v0/persons/42/subjects",
            json!([{"id":5,"name":"Appearance"}]),
        ),
        (
            "/v0/persons/42/characters",
            json!([{"id":6,"name":"Character"}]),
        ),
    ] {
        http.add_route(MockRoute::new(
            HttpMethod::Get,
            path,
            HttpResponse::new(200, body.to_string()),
        ));
    }
    let params = json!({"id":"42","kind":"person"});
    let detail = call(&core, "catalog.bangumi_detail_core", &params).await;
    assert_eq!(detail["cached"], false);
    assert_eq!(detail["complete"], false);
    assert_eq!(detail["item"]["title"], "Actor");
    assert_eq!(detail["subjects"], json!([]));
    let subjects = call(
        &core,
        "catalog.bangumi_detail_section",
        &json!({"id":"42","kind":"person","section":"subjects"}),
    )
    .await;
    assert_eq!(subjects["section"], "subjects");
    assert_eq!(
        subjects["related"],
        json!([subjects["subjects"][0]["item"]])
    );
    assert_eq!(subjects["appearances"], subjects["related"]);
    let counterparts = call(
        &core,
        "catalog.bangumi_detail_section",
        &json!({"id":"42","kind":"person","section":"counterparts"}),
    )
    .await;
    assert_eq!(counterparts["section"], "counterparts");
    assert_eq!(
        counterparts["counterparts"][0]["person"]["name"],
        "Character"
    );
    let mut expected = call(&core, "catalog.bangumi_detail", &query).await;
    expected["cached"] = json!(true);
    expected["complete"] = json!(true);
    assert_eq!(
        call(&core, "catalog.bangumi_detail_core", &query).await,
        expected
    );
    assert_eq!(http.requests().len(), 3);
}

#[tokio::test]
async fn bangumi_browse_rpc_filters_season_and_preserves_cursor() {
    use super::super::tests::{add, mock_core};

    let http = Arc::new(MockHttpFetcher::new());
    let core = mock_core(http.clone(), false);
    add(
        &http,
        HttpMethod::Get,
        "/v0/subjects",
        json!({
            "total":10,"offset":2,"limit":2,"data":[
                {"id":1,"name":"Winter","date":"2026-03-31"},
                {"id":2,"name":"Spring","date":"2026-04-01"}
            ]
        }),
    );
    let params = json!({"season":"spring","offset":2,"limit":2});
    let page = call(&core, "catalog.bangumi_browse", &params).await;
    assert_eq!(page["items"].as_array().unwrap().len(), 1);
    assert_eq!(page["items"][0]["title"], "Spring");
    assert_eq!(
        (page["offset"].as_u64(), page["total"].as_u64()),
        (Some(2), Some(10))
    );
}
#[tokio::test]
async fn catalog_detail_section_rejects_invalid_combinations() {
    let dir = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(dir.path().to_owned()).unwrap();
    for params in [
        json!({"id":"202","section":"subjects"}),
        json!({"id":"204","kind":"character","section":"episodes"}),
        json!({"id":"202","kind":"movie","section":"related"}),
    ] {
        let reply: Value = serde_json::from_str(
            &core
                .call_json("catalog.bangumi_detail_section", &params.to_string())
                .await,
        )
        .unwrap();
        assert_eq!(reply["ok"], false);
        assert_eq!(reply["error"]["code"], "INVALID_INPUT");
    }
}
