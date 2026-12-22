use std::collections::{BTreeMap, HashMap};
use std::sync::Arc;
use std::time::{Duration, Instant};

use iris_model::{
    CancellationToken, CatalogKey, CatalogKind, CatalogProvider, ErrorCode, HttpFetcher,
    HttpRequest, IrisError, SecureStore, TmdbDiscoverFilter,
};
use parking_lot::Mutex;
use serde::{Deserialize, Serialize, de::DeserializeOwned};
use sha2::{Digest, Sha256};

use crate::{http, tmdb_parse};

#[path = "bangumi_tmdb_art.rs"]
mod art;
pub use art::{ArtMediaType, ArtStatus, BangumiArtSubject, BangumiTmdbArtMatch};
mod detail;
mod discover;
mod memory;
use memory::{Memory, RequestKey};
mod entities;
mod shelf;
pub use crate::tmdb_parse::{
    TmdbCollectionDetail, TmdbDetail, TmdbEpisode, TmdbGenre, TmdbImage, TmdbImages, TmdbPage,
    TmdbPersonDetail, TmdbReview, TmdbSeason, TmdbWorkCredit,
};
pub use iris_model::TmdbDiscoverFilter as DiscoverFilter;
pub use shelf::{TmdbShelf, TmdbShelfKind};

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct TmdbConfig {
    pub api_base: String,
    pub image_base: String,
    pub language: String,
    pub region: String,
    /// Empty follows the effective discovery region.
    pub watch_region: String,
    pub certification: String,
    pub include_adult: bool,
}

impl Default for TmdbConfig {
    fn default() -> Self {
        Self {
            api_base: "https://api.themoviedb.org/3".into(),
            image_base: "https://image.tmdb.org/t/p".into(),
            language: "zh-CN".into(),
            region: "CN".into(),
            watch_region: String::new(),
            certification: String::new(),
            include_adult: false,
        }
    }
}

impl From<iris_model::TmdbConfig> for TmdbConfig {
    fn from(config: iris_model::TmdbConfig) -> Self {
        Self {
            api_base: config.api_base_url,
            image_base: config.image_base_url,
            language: config.language,
            region: config.region,
            ..Self::default()
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum SearchScope {
    Multi,
    Movie,
    Tv,
}

impl SearchScope {
    fn endpoint(self) -> (&'static str, Option<CatalogKind>) {
        match self {
            Self::Multi => ("/search/multi", None),
            Self::Movie => ("/search/movie", Some(CatalogKind::Movie)),
            Self::Tv => ("/search/tv", Some(CatalogKind::Tv)),
        }
    }
}

#[derive(Clone)]
struct ConfigVersion {
    memory: Arc<Memory>,
    config: TmdbConfig,
    cancel: CancellationToken,
}

#[derive(PartialEq, Eq, Hash)]
struct SearchKey {
    credential_hash: [u8; 32],
    scope: SearchScope,
    query: String,
    page: u32,
}

struct State {
    config: ConfigVersion,
    search: HashMap<SearchKey, (Instant, TmdbPage)>,
    seasons: HashMap<String, TmdbSeason>,
    art: art::ArtCache,
}

pub struct TmdbClient {
    http: Arc<dyn HttpFetcher>,
    secrets: Arc<dyn SecureStore>,
    state: Mutex<State>,
}

impl TmdbClient {
    pub fn new(
        http: Arc<dyn HttpFetcher>,
        secrets: Arc<dyn SecureStore>,
        config: TmdbConfig,
    ) -> Result<Self, IrisError> {
        Ok(Self {
            http,
            secrets,
            state: Mutex::new(State {
                config: ConfigVersion {
                    config: validate(config)?,
                    memory: Arc::default(),
                    cancel: CancellationToken::new(),
                },
                search: HashMap::new(),
                seasons: HashMap::new(),
                art: Default::default(),
            }),
        })
    }

    pub fn set_config(&self, config: TmdbConfig) -> Result<(), IrisError> {
        let config = validate(config)?;
        self.state.lock().reset(Some(config), None);
        Ok(())
    }

    pub fn config(&self) -> TmdbConfig {
        self.version().config
    }

    pub fn image_url(&self, size: &str, path: &str) -> Option<String> {
        tmdb_parse::image(&self.config(), size, path)
    }

    fn version(&self) -> ConfigVersion {
        self.state.lock().config.clone()
    }

    fn credential(&self) -> Result<(&'static str, String), IrisError> {
        for key in ["read_access_token", "api_key"] {
            let value = self
                .secrets
                .get("tmdb", key)
                .map_err(|error| IrisError::new(error.code, "Unable to read TMDB credentials"))?;
            if let Some(value) = value.filter(|secret| !secret.trim().is_empty()) {
                return Ok((key, value.trim().to_owned()));
            }
        }
        Err(IrisError::new(
            ErrorCode::NotConfigured,
            "TMDB credentials are not configured",
        ))
    }

    async fn get<T: DeserializeOwned>(
        &self,
        version: &ConfigVersion,
        path: &str,
        mut query: BTreeMap<String, String>,
        credential: (&str, String),
        cancel: CancellationToken,
    ) -> Result<T, IrisError> {
        query
            .entry("language".into())
            .or_insert_with(|| version.config.language.clone());
        query
            .entry("include_adult".into())
            .or_insert_with(|| version.config.include_adult.to_string());
        if !path.starts_with("/discover/") {
            add_region(&mut query, "region", &version.config.region);
        }
        self.get_with_query(version, path, query, credential, cancel)
            .await
    }

    async fn get_with_query<T: DeserializeOwned>(
        &self,
        version: &ConfigVersion,
        path: &str,
        mut query: BTreeMap<String, String>,
        credential: (&str, String),
        cancel: CancellationToken,
    ) -> Result<T, IrisError> {
        http::check_cancel(&version.cancel)?;
        let mut request = HttpRequest::get(format!("{}{path}", version.config.api_base));
        if credential.0 == "api_key" {
            query.insert("api_key".into(), credential.1);
        } else {
            request
                .headers
                .insert("Authorization".into(), format!("Bearer {}", credential.1));
        }
        request.query = query.into_iter().collect();
        request.cancel = cancel;
        tokio::select! {
            biased;
            _ = version.cancel.cancelled() => Err(http::cancelled()),
            result = http::send(self.http.as_ref(), request) => result,
        }
    }

    pub async fn test_connection(&self) -> Result<(), IrisError> {
        let _: BTreeMap<String, serde_json::Value> = self
            .get(
                &self.version(),
                "/configuration",
                BTreeMap::new(),
                self.credential()?,
                CancellationToken::new(),
            )
            .await?;
        Ok(())
    }

    pub async fn genres(&self, kind: CatalogKind) -> Result<Vec<TmdbGenre>, IrisError> {
        tmdb_parse::check_work_kind(kind)?;
        let path = format!("/genre/{}/list", kind.as_str());
        let payload: tmdb_parse::GenreList = self
            .get(
                &self.version(),
                &path,
                BTreeMap::new(),
                self.credential()?,
                CancellationToken::new(),
            )
            .await?;
        Ok(payload.genres)
    }

    pub async fn home_recommendations(&self) -> Result<TmdbPage, IrisError> {
        self.trending(1).await
    }

    pub async fn trending(&self, page: u32) -> Result<TmdbPage, IrisError> {
        let version = self.version();
        let query = page_query(page)?;
        self.fetch_page(&version, "/trending/all/week", query, None)
            .await
    }

    pub async fn discover_movies(
        &self,
        filter: &TmdbDiscoverFilter,
        page: u32,
    ) -> Result<TmdbPage, IrisError> {
        self.discover(CatalogKind::Movie, filter, page).await
    }

    pub async fn discover_tv(
        &self,
        filter: &TmdbDiscoverFilter,
        page: u32,
    ) -> Result<TmdbPage, IrisError> {
        self.discover(CatalogKind::Tv, filter, page).await
    }

    async fn discover(
        &self,
        kind: CatalogKind,
        filter: &TmdbDiscoverFilter,
        page: u32,
    ) -> Result<TmdbPage, IrisError> {
        let version = self.version();
        let query = discover::query(&version.config, kind, filter, page)?;
        self.fetch_page(
            &version,
            &format!("/discover/{}", kind.as_str()),
            query,
            Some(kind),
        )
        .await
    }

    async fn fetch_page(
        &self,
        version: &ConfigVersion,
        path: &str,
        query: BTreeMap<String, String>,
        kind: Option<CatalogKind>,
    ) -> Result<TmdbPage, IrisError> {
        let credential = self.credential()?;
        let key = RequestKey::new(path, &query, &credential);
        let fetch = async {
            let payload: tmdb_parse::RawPage = self
                .get(version, path, query, credential, CancellationToken::new())
                .await?;
            payload.into_page(&version.config, kind)
        };
        // Discover is a fresh filter submission, including equivalent wire parameters.
        let result = if path.starts_with("/discover/") {
            fetch.await
        } else {
            version.memory.run(key, fetch).await
        };
        http::check_cancel(&version.cancel)?;
        result
    }

    pub async fn search(
        &self,
        query: &str,
        scope: SearchScope,
        page: u32,
        cancel: CancellationToken,
    ) -> Result<TmdbPage, IrisError> {
        http::check_cancel(&cancel)?;
        let query = query.trim();
        if query.is_empty() {
            return Err(IrisError::invalid_input("TMDB search requires a title"));
        }
        let mut params = page_query(page)?;
        let credential = self.credential()?;
        let mut hash = Sha256::new();
        hash.update(credential.0.as_bytes());
        hash.update(credential.1.as_bytes());
        let key = SearchKey {
            credential_hash: hash.finalize().into(),
            scope,
            query: query.into(),
            page,
        };
        let version = {
            let state = self.state.lock();
            if let Some((cached_at, cached)) = state.search.get(&key) {
                if cached_at.elapsed() < CACHE_TTL {
                    return Ok(cached.clone());
                }
            }
            state.config.clone()
        };
        params.insert("query".into(), query.into());
        let (path, kind) = scope.endpoint();
        let payload: tmdb_parse::RawPage = self
            .get(&version, path, params, credential, cancel.clone())
            .await?;
        let page = payload.into_page(&version.config, kind)?;
        let mut state = self.state.lock();
        http::check_cancel(&version.cancel)?;
        http::check_cancel(&cancel)?;
        if state.search.len() >= 128 {
            state.search.clear();
        }
        state.search.insert(key, (Instant::now(), page.clone()));
        Ok(page)
    }
}

const CACHE_TTL: Duration = Duration::from_secs(300);

fn validate(mut config: TmdbConfig) -> Result<TmdbConfig, IrisError> {
    config.api_base = http::base_url(&config.api_base)?;
    config.image_base = http::image_base(&config.image_base)?;
    Ok(config)
}

fn page_query(page: u32) -> Result<BTreeMap<String, String>, IrisError> {
    if page == 0 {
        return Err(IrisError::invalid_input("TMDB page must be positive"));
    }
    Ok(BTreeMap::from([("page".into(), page.to_string())]))
}

fn add_region(query: &mut BTreeMap<String, String>, field: &str, region: &str) {
    if !region.is_empty() && !region.eq_ignore_ascii_case("ALL") {
        query.insert(field.into(), region.into());
    }
}
