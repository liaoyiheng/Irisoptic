use std::collections::HashSet;

use iris_catalog::{
    BangumiClient, TmdbClient,
    tmdb::{SearchScope, TmdbConfig, TmdbShelf, TmdbShelfKind},
};
use iris_model::{
    CancellationToken, CatalogItem, CatalogKey, CatalogKind, CatalogProvider, ErrorCode,
    HistoryScope, IrisError,
};
use serde_json::{Value, json};

use crate::{IrisCore, encode, error_value, field, load_setting, unknown_method};

#[path = "catalog_bangumi.rs"]
mod bangumi_detail;

mod config;
mod preview;
mod swr;
use preview::*;
use swr::Request;
mod filters;
#[cfg(test)]
mod perf_tests;
use filters::parse_discover_filter;

#[cfg(test)]
mod tests;

impl IrisCore {
    pub(crate) fn tmdb_configured(&self) -> Result<bool, IrisError> {
        Ok(self.has_secret("tmdb", "api_key")? || self.has_secret("tmdb", "read_access_token")?)
    }

    fn has_secret(&self, scope: &str, key: &str) -> Result<bool, IrisError> {
        Ok(self
            .secrets
            .get(scope, key)
            .map_err(|error| IrisError::new(error.code, "Cannot read catalog credentials"))?
            .is_some_and(|value| !value.trim().is_empty()))
    }

    pub(crate) async fn catalog(&self, method: &str, params: &Value) -> Result<Value, IrisError> {
        match method {
            "catalog.get_tmdb_config" => {
                self.sync_tmdb_preferences()?;
                let mut result = encode(self.tmdb.config())?;
                result["configured"] = json!(self.tmdb_configured()?);
                Ok(result)
            }
            "catalog.set_tmdb_config" | "catalog.save_tmdb_config" => self.save_tmdb_config(params),
            "catalog.clear_tmdb_credentials" => self.clear_tmdb_credentials(),
            "catalog.set_preferences" => self.set_catalog_preferences(params),
            "catalog.get_bangumi_config" => {
                let mut result = encode(self.bangumi.config())?;
                result["hasToken"] = json!(self.has_secret("bangumi", "access_token")?);
                Ok(result)
            }
            "catalog.set_bangumi_config" => {
                let config =
                    merge_config(self.bangumi.config(), params, &["apiBase", "imageBase"])?;
                BangumiClient::new(self.http.clone(), self.secrets.clone(), config.clone())?;
                self.write_credentials(params, "bangumi", &[("accessToken", "access_token")])?;
                self.bangumi.set_config(config)?;
                self.store.set_setting(
                    "bangumi.config",
                    &encode(self.bangumi.config())?.to_string(),
                )?;
                Ok(json!({"saved":true}))
            }
            "catalog.suggest_titles" => {
                let prefix: String = field(params, "prefix")?;
                let result = self.titles.suggest(
                    field(params, "mode")?,
                    &prefix,
                    field::<Option<usize>>(params, "limit")?
                        .unwrap_or(10)
                        .min(100),
                )?;
                Ok(json!({"rawQuery":result.raw_query,"suggestions":result.items}))
            }
            "catalog.unified_search" => Box::pin(self.unified_search(params)).await,
            method if method.starts_with("catalog.tmdb_") || method == "catalog.test_tmdb" => {
                Box::pin(self.tmdb_call(method, params)).await
            }
            method if method.starts_with("catalog.bangumi_") => {
                Box::pin(self.bangumi_call(method, params)).await
            }
            _ => Err(unknown_method()),
        }
    }

    async fn tmdb_call(&self, method: &str, params: &Value) -> Result<Value, IrisError> {
        self.sync_tmdb_preferences()?;
        if !self.tmdb_configured()? {
            return Err(IrisError::new(
                ErrorCode::NotConfigured,
                "TMDB credentials are not configured",
            ));
        }
        let page = field::<Option<u32>>(params, "page")?.unwrap_or(1);
        let fixture = self.preview.as_ref();
        match method {
            "catalog.test_tmdb" => {
                if fixture.is_none() {
                    Box::pin(self.tmdb.test_connection()).await?;
                }
                Ok(json!({"ok":true,"imageBase":self.tmdb.config().image_base}))
            }
            "catalog.tmdb_home" => Box::pin(self.tmdb_home(page)).await,
            "catalog.tmdb_discover" => {
                let kind = field::<CatalogKind>(params, "kind")?;
                if !matches!(kind, CatalogKind::Movie | CatalogKind::Tv) {
                    return Err(IrisError::invalid_input("Invalid TMDB discovery kind"));
                }
                let mut filter = parse_discover_filter(params.get("filter").unwrap_or(params))?;
                if let Some(language) = filter.extra.remove("originalLanguage") {
                    filter
                        .extra
                        .entry("with_original_language".into())
                        .or_insert(language);
                }
                match fixture {
                    Some(fixture) => encode(&fixture.tmdb_success),
                    None if kind == CatalogKind::Movie => {
                        encode(Box::pin(self.tmdb.discover_movies(&filter, page)).await?)
                    }
                    None => encode(Box::pin(self.tmdb.discover_tv(&filter, page)).await?),
                }
            }
            "catalog.tmdb_search" => {
                let query: String = field(params, "query")?;
                let scope = field(params, "scope")?;
                let result = match fixture {
                    Some(fixture)
                        if fixture
                            .tmdb_success
                            .items
                            .iter()
                            .any(|item| item.title.contains(&query)) =>
                    {
                        fixture.tmdb_success.clone()
                    }
                    Some(fixture) => fixture.tmdb_empty.clone(),
                    None => {
                        Box::pin(self.tmdb.search(&query, scope, page, CancellationToken::new()))
                            .await?
                    }
                };
                let empty = result.items.is_empty();
                let mut result = encode(result)?;
                result["rawQuery"] = json!(query);
                result["empty"] = json!(empty);
                Ok(result)
            }
            "catalog.tmdb_detail" => Box::pin(self.tmdb_detail(params, false)).await,
            "catalog.tmdb_detail_core" => Box::pin(self.tmdb_detail(params, true)).await,
            "catalog.tmdb_person" | "catalog.tmdb_collection" | "catalog.tmdb_episode" => {
                Box::pin(self.tmdb_entity(method, params)).await
            }
            "catalog.tmdb_movie_shelves" | "catalog.tmdb_tv_shelves" | "catalog.tmdb_shelf" => {
                Box::pin(self.tmdb_shelves(method, params, page)).await
            }
            _ => Err(unknown_method()),
        }
    }

    async fn tmdb_home(&self, page: u32) -> Result<Value, IrisError> {
        let fixture = self.preview.as_ref();
        let mut result = match fixture {
            Some(fixture) => encode(&fixture.tmdb_success)?,
            None => Box::pin(self.tmdb_cached(Request::Home(page))).await?,
        };
        result["continueWatching"] =
            encode(self.store.list_continue_watching(HistoryScope::Drama, 20)?)?;
        Ok(result)
    }

    async fn tmdb_entity(&self, method: &str, params: &Value) -> Result<Value, IrisError> {
        let id: u64 = field(params, "id")?;
        if id == 0 {
            return Err(IrisError::invalid_input("TMDB ID must be positive"));
        }
        let fixture = self.preview.as_ref();
        match method {
            "catalog.tmdb_person" => match fixture {
                Some(fixture) => preview_tmdb_person(fixture, id),
                None => encode(Box::pin(self.tmdb.person_detail(id)).await?),
            },
            "catalog.tmdb_collection" => match fixture {
                Some(fixture) => Ok(json!({
                    "id": id, "name": "星空旅行系列", "parts": fixture.tmdb_success.items,
                    "images": iris_catalog::tmdb::TmdbImages::default(),
                })),
                None => encode(Box::pin(self.tmdb.collection_detail(id)).await?),
            },
            "catalog.tmdb_episode" => {
                let season: u32 = field(params, "seasonNumber")?;
                let episode: u32 = field(params, "episodeNumber")?;
                match fixture {
                    Some(_) => Ok(json!({
                        "id": id, "seasonNumber": season, "episodeNumber": episode,
                        "name": format!("第 {episode} 集"), "runtime": 24, "crew": [], "guestStars": [],
                    })),
                    None => encode(Box::pin(self.tmdb.episode_detail(id, season, episode)).await?),
                }
            }
            _ => Err(unknown_method()),
        }
    }

    async fn tmdb_shelves(
        &self,
        method: &str,
        params: &Value,
        page: u32,
    ) -> Result<Value, IrisError> {
        if page == 0 {
            return Err(IrisError::invalid_input("TMDB page must be positive"));
        }
        let fixture = self.preview.as_ref();
        match method {
            "catalog.tmdb_movie_shelves" => match fixture {
                Some(fixture) => {
                    encode(MOVIE_SHELVES.map(|kind| preview_shelf(fixture, kind, page)))
                }
                None => Box::pin(self.tmdb_cached(Request::Movies(page))).await,
            },
            "catalog.tmdb_tv_shelves" => match fixture {
                Some(fixture) => encode(TV_SHELVES.map(|kind| preview_shelf(fixture, kind, page))),
                None => Box::pin(self.tmdb_cached(Request::Tv(page))).await,
            },
            "catalog.tmdb_shelf" => {
                let kind: String = field(params, "kind")?;
                let kind = serde_json::from_value::<TmdbShelfKind>(json!(kind.replace('.', "_")))
                    .map_err(|_| IrisError::invalid_input("Unknown TMDB shelf"))?;
                match fixture {
                    Some(fixture) => encode(preview_shelf(fixture, kind, page)),
                    None => encode(Box::pin(self.tmdb.shelf(kind, page)).await?),
                }
            }
            _ => Err(unknown_method()),
        }
    }

    async fn bangumi_call(&self, method: &str, params: &Value) -> Result<Value, IrisError> {
        let fixture = self.preview.as_ref();
        match method {
            "catalog.bangumi_calendar" | "catalog.bangumi_browse" | "catalog.bangumi_filter" => {
                self.bangumi_browse_call(method, params).await
            }
            "catalog.bangumi_art_batch" => self.subject_art_batch(params).await,
            "catalog.bangumi_art" => {
                let subject_id = field::<u64>(params, "subjectId")?;
                let stills =
                    field::<Option<bool>>(params, "includeEpisodeStills")?.unwrap_or(false);
                self.subject_art(&subject_id.to_string(), stills).await
            }
            "catalog.bangumi_search" => {
                let query: String = field(params, "keyword")?;
                let offset = field(params, "offset")?;
                let limit = field(params, "limit")?;
                let result = match fixture {
                    Some(fixture)
                        if fixture
                            .bangumi_success
                            .items
                            .iter()
                            .any(|item| item.title.contains(&query)) =>
                    {
                        fixture.bangumi_success.clone()
                    }
                    Some(fixture) => fixture.bangumi_empty.clone(),
                    None => {
                        self.bangumi
                            .search_anime(&query, offset, limit, CancellationToken::new())
                            .await?
                    }
                };
                let empty = result.items.is_empty();
                let mut result = encode(result)?;
                result["rawQuery"] = json!(query);
                result["empty"] = json!(empty);
                Ok(result)
            }
            "catalog.bangumi_detail" => self.bangumi_detail(params).await,
            "catalog.bangumi_detail_core" => self.bangumi_detail_core(params).await,
            "catalog.bangumi_detail_section" => self.bangumi_detail_section(params).await,
            _ => Err(unknown_method()),
        }
    }

    async fn tmdb_detail(&self, params: &Value, core: bool) -> Result<Value, IrisError> {
        let params = if core {
            params.get("key").unwrap_or(params)
        } else {
            params
        };
        if core
            && params.get("provider").is_some()
            && field::<CatalogProvider>(params, "provider")? != CatalogProvider::Tmdb
        {
            return Err(IrisError::invalid_input("Expected a TMDB key"));
        }
        let key = CatalogKey::new(
            CatalogProvider::Tmdb,
            field(params, "kind")?,
            field::<String>(params, "id")?,
        )?;
        let data = match &self.preview {
            Some(fixture) => fixture
                .tmdb_details
                .iter()
                .find(|data| data.detail.item.key == key)
                .cloned()
                .ok_or_else(missing_preview_detail)?,
            None => return Box::pin(self.tmdb_cached(Request::Detail { key, core })).await,
        };
        encode_detail(data)
    }

    async fn unified_search(&self, params: &Value) -> Result<Value, IrisError> {
        let raw_query: String = field(params, "query")?;
        let query = raw_query.trim();
        if query.is_empty() {
            return Err(IrisError::invalid_input("Catalog search requires a title"));
        }
        let limit = field::<Option<usize>>(params, "limit")?
            .unwrap_or(10)
            .min(20);
        let mut errors = Vec::new();
        let (mut tmdb, mut bangumi) = if let Some(fixture) = &self.preview {
            let query = query.to_lowercase();
            (
                matching_titles(&fixture.tmdb_success.items, &query),
                matching_titles(&fixture.bangumi_success.items, &query),
            )
        } else {
            let cancel = CancellationToken::new();
            let _cancel_on_drop = cancel.clone().drop_guard();
            let tmdb_search = async {
                self.sync_tmdb_preferences()?;
                if !self.tmdb_configured()? {
                    return Err(IrisError::new(
                        ErrorCode::NotConfigured,
                        "TMDB credentials are not configured",
                    ));
                }
                self.tmdb
                    .search(query, SearchScope::Multi, 1, cancel.clone())
                    .await
                    .map(|page| page.items)
            };
            let bangumi_search = self
                .bangumi
                .search_anime(query, 0, limit as u32, cancel.clone());
            let (tmdb, bangumi) = tokio::join!(tmdb_search, bangumi_search);
            (
                search_section(tmdb, CatalogProvider::Tmdb, &mut errors),
                search_section(
                    bangumi.map(|page| page.items),
                    CatalogProvider::Bangumi,
                    &mut errors,
                ),
            )
        };
        tmdb.truncate(limit);
        bangumi.truncate(limit);
        let mut seen = HashSet::new();
        let items: Vec<_> = tmdb
            .iter()
            .chain(&bangumi)
            .filter(|item| seen.insert(&item.key))
            .collect();
        Ok(
            json!({"rawQuery":raw_query,"tmdb":tmdb,"bangumi":bangumi,"items":items,"partialErrors":errors}),
        )
    }

    fn write_credentials(
        &self,
        params: &Value,
        scope: &str,
        keys: &[(&str, &str)],
    ) -> Result<(), IrisError> {
        for &(param, key) in keys {
            if params.get(param).is_none() {
                continue;
            }
            let value: Option<String> = field(params, param)?;
            let result = match value
                .as_deref()
                .map(str::trim)
                .filter(|value| !value.is_empty())
            {
                Some(value) => self.secrets.set(scope, key, value),
                None => self.secrets.delete(scope, key),
            };
            result
                .map_err(|error| IrisError::new(error.code, "Cannot save catalog credentials"))?;
        }
        Ok(())
    }
}

pub(super) fn effective_tmdb_config(
    store: &iris_store::IrisStore,
    base: TmdbConfig,
) -> Result<TmdbConfig, IrisError> {
    let preferences: Option<Value> = load_setting(store, "catalogPreferences")?;
    match preferences {
        Some(preferences) => merge_config(
            base,
            &preferences,
            &[
                "language",
                "region",
                "watchRegion",
                "certification",
                "includeAdult",
            ],
        ),
        None => Ok(base),
    }
}

fn missing_preview_detail() -> IrisError {
    IrisError::invalid_input("Catalog detail is unavailable in preview")
}

fn matching_titles(items: &[CatalogItem], query: &str) -> Vec<CatalogItem> {
    items
        .iter()
        .filter(|item| {
            std::iter::once(item.title.as_str())
                .chain(item.original_title.as_deref())
                .any(|title| title.to_lowercase().contains(query))
        })
        .cloned()
        .collect()
}

fn search_section(
    result: Result<Vec<CatalogItem>, IrisError>,
    provider: CatalogProvider,
    errors: &mut Vec<Value>,
) -> Vec<CatalogItem> {
    result.unwrap_or_else(|error| {
        errors.push(json!({"provider":provider,"error":error_value(error)}));
        Vec::new()
    })
}

fn merge_config<T: serde::Serialize + serde::de::DeserializeOwned>(
    current: T,
    params: &Value,
    keys: &[&str],
) -> Result<T, IrisError> {
    let mut merged = encode(current)?;
    for key in keys {
        if let Some(value) = params.get(key) {
            merged[*key] = value.clone();
        }
    }
    serde_json::from_value(merged)
        .map_err(|_| IrisError::invalid_input("Invalid catalog configuration"))
}

fn encode_detail(data: iris_catalog::tmdb::TmdbDetail) -> Result<Value, IrisError> {
    let mut result = encode(data.detail)?;
    result["reviews"] = encode(data.reviews)?;
    result["episodes"] = encode(data.episodes)?;
    result["images"] = encode(data.images)?;
    result["person"] = encode(data.person)?;
    result["recommendations"] = encode(data.recommendations)?;
    result["similar"] = encode(data.similar)?;
    result["appearances"] = encode(data.appearances)?;
    result["collections"] = encode(data.collections)?;
    result["seasons"] = encode(data.seasons)?;
    Ok(result)
}
