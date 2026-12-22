use std::sync::{Arc, atomic::AtomicU8};

use chrono::{DateTime, Datelike, FixedOffset, Utc};
use iris_model::{
    BangumiCalendarDay, CancellationToken, CatalogDetail, CatalogItem, CatalogKey, CatalogKind,
    CatalogPerson, CatalogProvider, HttpFetcher, HttpMethod, HttpRequest, IrisError, SecureStore,
};
use parking_lot::{Mutex, RwLock};
use serde::{Deserialize, Serialize, de::DeserializeOwned};
use serde_json::json;

use crate::http;

pub const USER_AGENT: &str = "liaoyiheng/Irisoptic/0.1.0 (https://github.com/liaoyiheng/Irisoptic)";

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct BangumiConfig {
    pub api_base: String,
    pub image_base: Option<String>,
}

impl Default for BangumiConfig {
    fn default() -> Self {
        Self {
            api_base: "https://api.bgm.tv".into(),
            image_base: None,
        }
    }
}

impl From<iris_model::BangumiConfig> for BangumiConfig {
    fn from(config: iris_model::BangumiConfig) -> Self {
        Self {
            api_base: config.api_base_url,
            image_base: None,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BangumiPage {
    pub total: u32,
    pub offset: u32,
    pub limit: u32,
    pub items: Vec<CatalogItem>,
}

impl BangumiPage {
    pub fn next_offset(&self) -> Option<u32> {
        let offset = self.offset.checked_add(self.limit)?;
        (self.limit > 0 && offset < self.total).then_some(offset)
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BangumiCalendar {
    pub days: Vec<BangumiCalendarDay>,
    pub today_weekday: u8,
}

pub fn calendar_weekday(at: DateTime<Utc>) -> u8 {
    at.with_timezone(&FixedOffset::east_opt(8 * 3600).expect("valid UTC+8 offset"))
        .weekday()
        .number_from_monday() as u8
}

#[derive(Debug, Clone, Default, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BrowseFilter {
    pub tag: Option<String>,
    pub year: Option<u16>,
    pub sort: Option<String>,
    #[serde(default)]
    pub season: Option<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum RelationSection {
    Characters,
    Persons,
    Subjects,
    Episodes,
    Related,
    Counterparts,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct RelationError {
    pub section: RelationSection,
    pub error: IrisError,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BangumiEntity {
    pub person: CatalogPerson,
    pub relation: Option<String>,
    pub subject: Option<CatalogKey>,
    pub actors: Vec<CatalogPerson>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BangumiSubjectRelation {
    pub item: CatalogItem,
    pub subject_type: Option<u8>,
    pub relation: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BangumiDetail {
    pub detail: CatalogDetail,
    pub subject_type: Option<u8>,
    #[serde(default)]
    pub platform: Option<String>,
    #[serde(default)]
    pub main_episode_count: Option<u32>,
    pub characters: Vec<BangumiEntity>,
    pub persons: Vec<BangumiEntity>,
    pub related_subjects: Vec<BangumiSubjectRelation>,
    pub relation_errors: Vec<RelationError>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BangumiEntityDetail {
    pub person: CatalogPerson,
    pub subjects: Vec<BangumiSubjectRelation>,
    pub counterparts: Vec<BangumiEntity>,
    pub relation_errors: Vec<RelationError>,
}

struct ConfigVersion {
    config: BangumiConfig,
    cancel: CancellationToken,
    bundle_support: Arc<AtomicU8>,
}

#[derive(Clone)]
struct RequestVersion {
    config: BangumiConfig,
    cancel: CancellationToken,
    bundle_support: Arc<AtomicU8>,
    http: Arc<dyn HttpFetcher>,
    access_token: Option<Arc<str>>,
}

pub struct BangumiClient {
    http: Arc<dyn HttpFetcher>,
    secrets: Arc<dyn SecureStore>,
    version: RwLock<ConfigVersion>,
    cache: Arc<Mutex<BangumiCache>>,
    partial_details: Mutex<detail::PartialDetailStore>,
}

impl BangumiClient {
    pub fn new(
        http: Arc<dyn HttpFetcher>,
        secrets: Arc<dyn SecureStore>,
        config: BangumiConfig,
    ) -> Result<Self, IrisError> {
        Ok(Self {
            http,
            secrets,
            version: RwLock::new(ConfigVersion {
                config: validate(config)?,
                cancel: CancellationToken::new(),
                bundle_support: Arc::default(),
            }),
            cache: Arc::default(),
            partial_details: Mutex::default(),
        })
    }

    pub fn config(&self) -> BangumiConfig {
        self.version.read().config.clone()
    }

    pub fn set_config(&self, config: BangumiConfig) -> Result<(), IrisError> {
        let config = validate(config)?;
        let (dir, changed) = {
            let mut version = self.version.write();
            let mut cache = self.cache.lock();
            let changed = version.config != config;
            version.cancel.cancel();
            let dir = cache.clear_memory();
            self.partial_details.lock().clear();
            *version = ConfigVersion {
                config: config.clone(),
                cancel: CancellationToken::new(),
                bundle_support: Arc::default(),
            };
            (dir, changed)
        };
        if let Some(dir) = dir {
            let keep_hash = changed.then(|| {
                let token = self.secrets.get("bangumi", "access_token").ok().flatten();
                cache::config_hash_for(&config, token.as_deref())
            });
            cache::remove_disk_cache(&dir, keep_hash);
        }
        Ok(())
    }

    fn request_version(&self) -> Result<RequestVersion, IrisError> {
        let version = self.version.read();
        let config = version.config.clone();
        let cancel = version.cancel.clone();
        let bundle_support = version.bundle_support.clone();
        drop(version);
        let access_token = self
            .secrets
            .get("bangumi", "access_token")
            .map_err(|error| IrisError::new(error.code, "Unable to read Bangumi credentials"))?
            .map(Arc::from);
        Ok(RequestVersion {
            config,
            cancel,
            http: self.http.clone(),
            bundle_support,
            access_token,
        })
    }

    async fn get<T: DeserializeOwned>(
        &self,
        version: &RequestVersion,
        path: &str,
    ) -> Result<T, IrisError> {
        version
            .request(HttpRequest::get(format!(
                "{}{path}",
                version.config.api_base
            )))
            .await
    }

    pub async fn calendar(&self) -> Result<BangumiCalendar, IrisError> {
        self.calendar_with_options(false).await
    }

    pub async fn search_anime(
        &self,
        keyword: &str,
        offset: u32,
        limit: u32,
        cancel: CancellationToken,
    ) -> Result<BangumiPage, IrisError> {
        http::check_cancel(&cancel)?;
        let keyword = keyword.trim();
        if keyword.is_empty() {
            return Err(IrisError::invalid_input("Bangumi search requires a title"));
        }
        let version = self.request_version()?;
        let key = (
            version.token_hash(),
            keyword.to_owned(),
            offset,
            limit.clamp(1, 50),
        );
        if let Some(page) = self.with_cache(&version, |cache| cache.search.get(&key))? {
            http::check_cancel(&cancel)?;
            return Ok(page);
        }
        let mut request = page_request(
            &version.config,
            HttpMethod::Post,
            "/v0/search/subjects",
            offset,
            limit,
        );
        request
            .headers
            .insert("Content-Type".into(), "application/json".into());
        request.body = Some(
            json!({"keyword": keyword, "sort": "match", "filter": {"type": [2], "nsfw": false}})
                .to_string()
                .into(),
        );
        request.cancel = cancel;
        let payload: RawPage = version.request(request).await?;
        let page = payload.into_page(&version.config, None)?;
        if !page.items.is_empty() {
            self.with_cache(&version, |cache| cache.search.insert(key, &page))?;
        }
        Ok(page)
    }

    pub async fn browse_subjects(
        &self,
        filter: &BrowseFilter,
        offset: u32,
        limit: u32,
    ) -> Result<BangumiPage, IrisError> {
        self.browse_subjects_with_options(filter, offset, limit, false)
            .await
    }

    pub async fn subject_detail(&self, id: &str) -> Result<BangumiDetail, IrisError> {
        let key = CatalogKey::new(CatalogProvider::Bangumi, CatalogKind::Subject, id)?;
        let version = self.request_version()?;
        if let Some(detail) = self.cached_subject(&version, &key.id).await? {
            return Ok(detail);
        }
        let detail = match self.bundle_subject(&version, &key).await? {
            Some(detail) => detail,
            None => self.standard_subject_detail(&version, &key).await?,
        };
        self.cache_subject(&version, &key.id, &detail).await?;
        Ok(detail)
    }

    async fn standard_subject_detail(
        &self,
        version: &RequestVersion,
        key: &CatalogKey,
    ) -> Result<BangumiDetail, IrisError> {
        let id = &key.id;
        let path = format!("/v0/subjects/{id}");
        let characters_path = format!("{path}/characters");
        let persons_path = format!("{path}/persons");
        let subjects_path = format!("{path}/subjects");
        let (raw, characters, persons, related, episodes) = tokio::join!(
            self.get::<RawSubject>(version, &path),
            self.entities(version, &characters_path, CatalogKind::Character, true),
            self.entities(version, &persons_path, CatalogKind::Person, true),
            self.subjects(version, &subjects_path),
            self.episodes(version, id),
        );
        http::check_cancel(&version.cancel)?;
        SubjectRelations {
            characters,
            persons,
            related,
            episodes,
        }
        .into_detail(raw?, key, &version.config)
    }

    pub async fn entity_detail(&self, key: &CatalogKey) -> Result<BangumiEntityDetail, IrisError> {
        key.validate()?;
        let (kind_path, other_path, other_kind, other_section) = match (key.provider, key.kind) {
            (CatalogProvider::Bangumi, CatalogKind::Character) => (
                "characters",
                "persons",
                CatalogKind::Person,
                RelationSection::Persons,
            ),
            (CatalogProvider::Bangumi, CatalogKind::Person) => (
                "persons",
                "characters",
                CatalogKind::Character,
                RelationSection::Characters,
            ),
            _ => {
                return Err(IrisError::invalid_input(
                    "Expected a Bangumi person or character",
                ));
            }
        };
        let version = self.request_version()?;
        let cache_key = (version.token_hash(), key.kind, key.id.clone());
        if let Some(detail) = self.with_cache(&version, |cache| cache.entities.get(&cache_key))? {
            return Ok(detail);
        }
        let path = format!("/v0/{kind_path}/{}", key.id);
        let subjects = format!("{path}/subjects");
        let counterparts = format!("{path}/{other_path}");
        let (raw, subjects, counterparts) = tokio::join!(
            self.get::<RawEntity>(&version, &path),
            self.subjects(&version, &subjects),
            self.entities(&version, &counterparts, other_kind, false)
        );
        let person = raw?.into_entity(&version.config, key.kind, false)?.person;
        if &person.key != key {
            return Err(http::protocol("Bangumi detail returned a different entity"));
        }
        http::check_cancel(&version.cancel)?;
        let mut relation_errors = Vec::new();
        let subjects = section(subjects, RelationSection::Subjects, &mut relation_errors);
        let counterparts = section(counterparts, other_section, &mut relation_errors);
        let detail = BangumiEntityDetail {
            person,
            subjects,
            counterparts,
            relation_errors,
        };
        if detail.relation_errors.is_empty() {
            self.with_cache(&version, |cache| cache.entities.insert(cache_key, &detail))?;
        }
        Ok(detail)
    }

    async fn entities(
        &self,
        version: &RequestVersion,
        path: &str,
        kind: CatalogKind,
        prefer_small_avatar: bool,
    ) -> Result<Vec<BangumiEntity>, IrisError> {
        self.get::<Vec<RawEntity>>(version, path)
            .await?
            .into_iter()
            .map(|raw| raw.into_entity(&version.config, kind, prefer_small_avatar))
            .collect()
    }

    async fn subjects(
        &self,
        version: &RequestVersion,
        path: &str,
    ) -> Result<Vec<BangumiSubjectRelation>, IrisError> {
        self.get::<Vec<RawSubject>>(version, path)
            .await?
            .into_iter()
            .map(|raw| raw.into_relation(&version.config))
            .collect()
    }
}

fn validate(mut config: BangumiConfig) -> Result<BangumiConfig, IrisError> {
    config.api_base = http::base_url(&config.api_base)?;
    config.image_base = config
        .image_base
        .as_deref()
        .map(str::trim)
        .filter(|base| !base.is_empty())
        .map(http::image_base)
        .transpose()?;
    Ok(config)
}

impl RequestVersion {
    async fn request<T: DeserializeOwned>(&self, mut req: HttpRequest) -> Result<T, IrisError> {
        self.prepare_request(&mut req)?;
        tokio::select! {
            biased;
            _ = self.cancel.cancelled() => Err(http::cancelled()),
            result = http::send(self.http.as_ref(), req) => result,
        }
    }

    fn prepare_request(&self, req: &mut HttpRequest) -> Result<(), IrisError> {
        http::check_cancel(&req.cancel)?;
        http::check_cancel(&self.cancel)?;
        req.headers.insert("User-Agent".into(), USER_AGENT.into());
        if let Some(token) = self
            .access_token
            .as_deref()
            .map(str::trim)
            .filter(|token| !token.is_empty())
        {
            req.headers
                .insert("Authorization".into(), format!("Bearer {token}"));
        }
        Ok(())
    }
}

#[path = "bangumi_filter.rs"]
mod filter;
pub use crate::tmdb::{ArtMediaType, ArtStatus, BangumiArtSubject, BangumiTmdbArtMatch};
pub use filter::BangumiAnimeFilter;
#[path = "bangumi_bundle.rs"]
mod bundle;
#[path = "bangumi_cache.rs"]
mod cache;
#[path = "bangumi_detail.rs"]
mod detail;
#[path = "bangumi_episodes.rs"]
mod episodes;
#[path = "bangumi_parse.rs"]
mod parse;
use cache::BangumiCache;
pub use detail::{BangumiDetailSection, CoreOutcome, EntityCoreOutcome, SubjectCoreOutcome};
use parse::{RawEntity, RawPage, RawSubject, SubjectRelations, page_request, section};
