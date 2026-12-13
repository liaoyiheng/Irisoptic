use iris_catalog::bangumi::{
    BangumiDetail, BangumiDetailSection, BangumiEntityDetail, BangumiSubjectRelation, CoreOutcome,
    RelationError, RelationSection,
};
use iris_model::{CatalogItem, CatalogKey, CatalogKind, CatalogProvider, IrisError};
use serde_json::{Value, json};

use super::missing_preview_detail;
use crate::{IrisCore, encode, error_value, field};

impl IrisCore {
    pub(super) async fn bangumi_detail(&self, params: &Value) -> Result<Value, IrisError> {
        let key = detail_key(params)?;
        if key.kind != CatalogKind::Subject {
            return self.bangumi_entity_detail(&key).await;
        }
        let data = match &self.preview {
            Some(fixture) if fixture.partial_detail.detail.item.key == key => {
                fixture.partial_detail.clone()
            }
            Some(_) => return Err(missing_preview_detail()),
            None => self.bangumi.subject_detail(&key.id).await?,
        };
        encode_subject(data)
    }

    async fn bangumi_entity_detail(&self, key: &CatalogKey) -> Result<Value, IrisError> {
        let data = match &self.preview {
            Some(fixture) => fixture
                .bangumi_entities
                .iter()
                .find(|data| &data.person.key == key)
                .cloned()
                .ok_or_else(missing_preview_detail)?,
            None => self.bangumi.entity_detail(key).await?,
        };
        encode_entity(data)
    }

    pub(super) async fn bangumi_detail_core(&self, params: &Value) -> Result<Value, IrisError> {
        let key = detail_key(params)?;
        let cache_only = field::<Option<bool>>(params, "cacheOnly")?.unwrap_or(false);
        if self.preview.is_some() {
            return Ok(with_cache_status(self.bangumi_detail(params).await?, true));
        }
        if key.kind == CatalogKind::Subject {
            encode_core(
                self.bangumi
                    .subject_detail_core(&key.id, cache_only)
                    .await?,
                encode_subject,
            )
        } else {
            encode_core(
                self.bangumi.entity_detail_core(&key, cache_only).await?,
                encode_entity,
            )
        }
    }

    pub(super) async fn bangumi_detail_section(&self, params: &Value) -> Result<Value, IrisError> {
        let key = detail_key(params)?;
        let section: RelationSection = field(params, "section")?;
        section.validate_for(key.kind)?;
        if self.preview.is_some() {
            return Ok(preview_section(self.bangumi_detail(params).await?, section));
        }
        let data = if key.kind == CatalogKind::Subject {
            self.bangumi
                .subject_detail_section(&key.id, section)
                .await?
        } else {
            self.bangumi.entity_detail_section(&key, section).await?
        };
        Ok(encode_section(data))
    }
}

fn detail_key(params: &Value) -> Result<CatalogKey, IrisError> {
    CatalogKey::new(
        CatalogProvider::Bangumi,
        field::<Option<CatalogKind>>(params, "kind")?.unwrap_or(CatalogKind::Subject),
        field::<String>(params, "id")?,
    )
}

fn encode_core<T>(
    outcome: CoreOutcome<T>,
    encode_detail: impl FnOnce(T) -> Result<Value, IrisError>,
) -> Result<Value, IrisError> {
    Ok(match outcome {
        CoreOutcome::Cached(detail) => with_cache_status(encode_detail(detail)?, true),
        CoreOutcome::CacheMiss => json!({"cached":false,"complete":false}),
        CoreOutcome::Core(detail) => with_cache_status(encode_detail(detail)?, false),
    })
}

fn with_cache_status(mut result: Value, cached: bool) -> Value {
    result["cached"] = json!(cached);
    result["complete"] = json!(cached);
    result
}

fn encode_subject(data: BangumiDetail) -> Result<Value, IrisError> {
    let mut result = encode(data.detail)?;
    result["characters"] = encode(data.characters)?;
    result["persons"] = encode(data.persons)?;
    result["relatedSubjects"] = encode(data.related_subjects)?;
    result["partialErrors"] = relation_errors(data.relation_errors);
    Ok(result)
}

fn encode_entity(data: BangumiEntityDetail) -> Result<Value, IrisError> {
    let person = data.person;
    let item = CatalogItem {
        key: person.key.clone(),
        title: person.name.clone(),
        poster_url: person.image_url.clone(),
        original_title: None,
        year: None,
        rating: None,
        backdrop_url: None,
        air_date: None,
        rank: None,
    };
    let related = related_items(&data.subjects);
    Ok(json!({
        "person": person, "item": item, "overview": person.biography,
        "related": related, "appearances": related, "subjects": data.subjects,
        "counterparts": data.counterparts, "partialErrors": relation_errors(data.relation_errors),
    }))
}

fn related_items(subjects: &[BangumiSubjectRelation]) -> Vec<&CatalogItem> {
    subjects.iter().map(|subject| &subject.item).collect()
}

fn relation_errors(errors: Vec<RelationError>) -> Value {
    Value::Array(
        errors
            .into_iter()
            .map(|entry| json!({"section":entry.section,"error":error_value(entry.error)}))
            .collect(),
    )
}

fn encode_section(data: BangumiDetailSection) -> Value {
    match data {
        BangumiDetailSection::Episodes(items) => json!({"section":"episodes","episodes":items}),
        BangumiDetailSection::Characters(items) => {
            json!({"section":"characters","characters":items})
        }
        BangumiDetailSection::Persons(items) => json!({"section":"persons","persons":items}),
        BangumiDetailSection::Related(items) => {
            json!({"section":"related","relatedSubjects":items,"related":related_items(&items)})
        }
        BangumiDetailSection::Subjects(items) => {
            let related = related_items(&items);
            json!({"section":"subjects","subjects":items,"related":related,"appearances":related})
        }
        BangumiDetailSection::Counterparts(items) => {
            json!({"section":"counterparts","counterparts":items})
        }
    }
}

fn preview_section(mut detail: Value, section: RelationSection) -> Value {
    let keys: &[&str] = match section {
        RelationSection::Episodes => &["episodes"],
        RelationSection::Characters => &["characters"],
        RelationSection::Persons => &["persons"],
        RelationSection::Related => &["relatedSubjects", "related"],
        RelationSection::Subjects => &["subjects", "related", "appearances"],
        RelationSection::Counterparts => &["counterparts"],
    };
    let mut result = json!({"section":section});
    for &key in keys {
        result[key] = detail[key].take();
    }
    result
}

#[cfg(test)]
mod tests {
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
}
