use iris_catalog::bangumi::{
    BangumiDetail, BangumiDetailSection, BangumiEntityDetail, BangumiSubjectRelation, BrowseFilter,
    CoreOutcome, RelationError, RelationSection,
};
use iris_catalog::tmdb::{ArtStatus, BangumiArtSubject, BangumiTmdbArtMatch};
use iris_model::{
    CancellationToken, CatalogItem, CatalogKey, CatalogKind, CatalogProvider, IrisError,
};
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use std::{collections::BTreeMap, sync::Mutex};

use super::{filters::parse_bangumi_filter, missing_preview_detail};
use crate::{IrisCore, encode, error_value, field, unknown_method};

impl IrisCore {
    pub(super) async fn bangumi_browse_call(
        &self,
        method: &str,
        params: &Value,
    ) -> Result<Value, IrisError> {
        let fixture = self.preview.as_ref();
        match method {
            "catalog.bangumi_calendar" => {
                let force_refresh = field::<Option<bool>>(params, "forceRefresh")?.unwrap_or(false);
                match fixture {
                    Some(fixture) => {
                        let days: Vec<_> = (1..=7).map(|day| json!({"weekday":day,"items":if day == 1 {fixture.bangumi_success.items.as_slice()} else {&[]}})).collect();
                        Ok(json!({"todayWeekday":1,"days":days}))
                    }
                    None => encode(self.bangumi.calendar_with_options(force_refresh).await?),
                }
            }
            "catalog.bangumi_browse" => {
                let filter = BrowseFilter {
                    tag: field(params, "tag")?,
                    year: field(params, "year")?,
                    sort: field(params, "sort")?,
                    season: field(params, "season")?,
                };
                let offset: u32 = field(params, "offset")?;
                let limit: u32 = field(params, "limit")?;
                let force_refresh = field::<Option<bool>>(params, "forceRefresh")?.unwrap_or(false);
                match fixture {
                    Some(fixture) => {
                        let mut page = fixture.bangumi_success.clone();
                        page.items.retain(|item| filter.matches_season(item));
                        page.total = page.items.len() as u32;
                        page.offset = offset;
                        page.limit = limit.clamp(1, 50);
                        page.items = page
                            .items
                            .into_iter()
                            .skip(offset as usize)
                            .take(page.limit as usize)
                            .collect();
                        encode(page)
                    }
                    None => encode(
                        self.bangumi
                            .browse_subjects_with_options(&filter, offset, limit, force_refresh)
                            .await?,
                    ),
                }
            }
            "catalog.bangumi_filter" => {
                let filter = parse_bangumi_filter(params)?;
                let page = field::<Option<u32>>(params, "page")?.unwrap_or(1);
                let limit = field::<Option<u32>>(params, "limit")?
                    .unwrap_or(20)
                    .clamp(1, 50);
                let offset = match field::<Option<u32>>(params, "offset")? {
                    Some(offset) => offset,
                    None => page
                        .checked_sub(1)
                        .and_then(|page| page.checked_mul(limit))
                        .ok_or_else(|| IrisError::invalid_input("Invalid Bangumi page"))?,
                };
                match fixture {
                    Some(fixture) => encode(fixture.bangumi_success.clone()),
                    None => encode(
                        self.bangumi
                            .filter_anime(&filter, offset, limit, CancellationToken::new())
                            .await?,
                    ),
                }
            }
            _ => Err(unknown_method()),
        }
    }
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
        let include_stills =
            field::<Option<bool>>(params, "includeEpisodeStills")?.unwrap_or(false);
        if !include_stills {
            return self.subject_with_cached_art(data);
        }
        let art = self.bangumi_tmdb_art(&data, true).await;
        let mut result = encode_subject(data)?;
        write_art(&mut result, art);
        Ok(result)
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

    fn cached_art(&self, subject: &BangumiArtSubject, stills: bool) -> Option<BangumiTmdbArtMatch> {
        self.cached_art_by_id(subject.subject_id, stills)
            .filter(|result| result.evidence == *subject)
    }

    fn cached_art_by_id(&self, id: u64, stills: bool) -> Option<BangumiTmdbArtMatch> {
        let key = format!("bangumi.art.{id}");
        let raw = self.store.get_setting(&key).ok()??;
        let cached: CachedArt = serde_json::from_str(&raw).ok()?;
        (cached.result.subject_id == id
            && cached.result.evidence.subject_id == id
            && cached.config == self.tmdb.config()
            && (!stills || cached.include_stills))
            .then_some(cached.result)
    }

    fn subject_with_cached_art(&self, data: BangumiDetail) -> Result<Value, IrisError> {
        self.sync_tmdb_preferences()?;
        let art = BangumiArtSubject::from_detail(&data)
            .and_then(|subject| self.cached_art(&subject, false));
        let mut result = encode_subject(data)?;
        write_art(&mut result, encode(art)?);
        Ok(result)
    }

    pub(super) async fn subject_art(&self, id: &str, stills: bool) -> Result<Value, IrisError> {
        if let Some(fixture) = &self.preview {
            if fixture.partial_detail.detail.item.key.id != id {
                return Err(missing_preview_detail());
            }
            return Ok(Value::Null);
        }
        match self.bangumi.subject_detail_core(id, false).await? {
            CoreOutcome::Core(data) | CoreOutcome::Cached(data) => {
                Ok(self.bangumi_tmdb_art(&data, stills).await)
            }
            CoreOutcome::CacheMiss => Ok(Value::Null),
        }
    }

    async fn bangumi_tmdb_art(&self, data: &BangumiDetail, include_stills: bool) -> Value {
        let Some(subject) = BangumiArtSubject::from_detail(data) else {
            return Value::Null;
        };
        if self.sync_tmdb_preferences().is_err() {
            return Value::Null;
        }
        if let Some(art) = self.cached_art(&subject, include_stills) {
            return json!(art);
        }
        if self.preview.is_some() || !self.tmdb_configured().unwrap_or(false) {
            return Value::Null;
        }
        let config = self.tmdb.config();
        let cancel = CancellationToken::new();
        let _cancel_on_drop = cancel.clone().drop_guard();
        let Ok(result) = self
            .tmdb
            .bangumi_art(&subject, include_stills, cancel)
            .await
        else {
            return Value::Null;
        };
        let cached = CachedArt {
            result,
            config,
            include_stills,
        };
        self.save_art(&cached);
        json!(cached.result)
    }

    fn save_art(&self, cached: &CachedArt) {
        let key = format!("bangumi.art.{}", cached.result.subject_id);
        if let Ok(raw) = serde_json::to_string(&cached) {
            let _ = self.store.set_setting(&key, &raw);
        }
    }

    pub(super) async fn subject_art_batch(&self, params: &Value) -> Result<Value, IrisError> {
        let ids: Vec<u64> = field(params, "subjectIds")?;
        let stills = field::<Option<bool>>(params, "includeEpisodeStills")?.unwrap_or(false);
        let mut items: BTreeMap<_, _> = ids.into_iter().map(|id| (id, Value::Null)).collect();
        if items.is_empty() || self.preview.is_some() {
            return Ok(json!({"items": items}));
        }
        self.sync_tmdb_preferences()?;
        let config = self.tmdb.config();
        let mut missing = Vec::new();
        for (&id, item) in &mut items {
            if let Some(art) = self.cached_art_by_id(id, stills) {
                if art.status == ArtStatus::Matched {
                    *item = json!(art);
                }
            } else if id != 0 {
                missing.push(id);
            }
        }
        if missing.is_empty() || !self.tmdb_configured().unwrap_or(false) {
            return Ok(json!({"items": items}));
        }
        let subjects = self.resolve_art_subjects(missing).await;
        let cancel = CancellationToken::new();
        let _cancel_on_drop = cancel.clone().drop_guard();
        let results = self
            .tmdb
            .bangumi_art_batch(&subjects, stills, 4, cancel)
            .await;
        for (id, result) in results {
            let Ok(result) = result else { continue };
            if result.status == ArtStatus::Matched {
                items.insert(id, json!(result));
            }
            self.save_art(&CachedArt {
                result,
                config: config.clone(),
                include_stills: stills,
            });
        }
        Ok(json!({"items": items}))
    }

    async fn resolve_art_subjects(&self, ids: Vec<u64>) -> Vec<BangumiArtSubject> {
        let queue = Mutex::new(ids.into_iter());
        let worker = || async {
            let mut subjects = Vec::new();
            loop {
                let Some(id) = queue.lock().unwrap().next() else {
                    break;
                };
                let key = id.to_string();
                let data = match self.bangumi.subject_detail_core(&key, true).await {
                    Ok(CoreOutcome::CacheMiss) => {
                        self.bangumi.subject_detail_core(&key, false).await
                    }
                    cached => cached,
                };
                if let Ok(CoreOutcome::Core(data) | CoreOutcome::Cached(data)) = data
                    && let Some(subject) = BangumiArtSubject::from_detail(&data)
                    && subject.subject_id == id
                {
                    subjects.push(subject);
                }
            }
            subjects
        };
        let [a, b, c, d] = std::array::from_fn(|_| Box::pin(worker()));
        let (a, b, c, d) = tokio::join!(a, b, c, d);
        [a, b, c, d].into_iter().flatten().collect()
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
                |data| self.subject_with_cached_art(data),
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
        if params["section"] == "tmdbArt" {
            if key.kind != CatalogKind::Subject {
                return Err(IrisError::invalid_input(
                    "tmdbArt requires a Bangumi subject",
                ));
            }
            let stills = field::<Option<bool>>(params, "includeEpisodeStills")?.unwrap_or(false);
            let art = self
                .subject_art(&key.id, stills)
                .await
                .unwrap_or(Value::Null);
            let mut result = json!({});
            write_art(&mut result, art);
            return Ok(result);
        }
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

fn write_art(result: &mut Value, art: Value) {
    if !art.is_null() {
        result["tmdbArtChecked"] = json!(true);
    }
    result["tmdbArt"] = match art["status"].as_str() {
        Some("rejected" | "noImages") => Value::Null,
        _ => art,
    };
}

#[derive(Deserialize, Serialize)]
struct CachedArt {
    result: BangumiTmdbArtMatch,
    config: iris_catalog::tmdb::TmdbConfig,
    include_stills: bool,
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
#[path = "catalog/bangumi_tests.rs"]
mod tests;
