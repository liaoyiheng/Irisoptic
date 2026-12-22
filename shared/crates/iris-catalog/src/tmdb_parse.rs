use std::collections::HashSet;

use iris_model::{
    CatalogCredit, CatalogDetail, CatalogItem, CatalogKey, CatalogKind, CatalogPerson,
    CatalogProvider, IrisError,
};
use serde::{Deserialize, Serialize};

use crate::{http, tmdb::TmdbConfig};

mod entities;
mod episodes;
mod media;
pub(crate) use entities::RawPerson;
pub use entities::{TmdbCollectionDetail, TmdbPersonDetail, TmdbWorkCredit};
pub(crate) use episodes::{RawEpisode, Reviews};
pub use episodes::{TmdbEpisode, TmdbReview};
pub(crate) use media::RawImageSet;
use media::RawVideos;
pub use media::{TmdbImage, TmdbImages};

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TmdbPage {
    pub page: u32,
    pub total_pages: u32,
    pub items: Vec<CatalogItem>,
}

impl TmdbPage {
    pub fn next_page(&self) -> Option<u32> {
        (self.page < self.total_pages).then(|| self.page + 1)
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct TmdbGenre {
    pub id: u64,
    pub name: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TmdbSeason {
    pub key: CatalogKey,
    pub series: CatalogKey,
    pub number: u32,
    pub name: Option<String>,
    #[serde(default)]
    pub air_date: Option<String>,
    #[serde(default)]
    pub episode_count: Option<u32>,
    #[serde(default)]
    pub poster_url: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TmdbDetail {
    pub detail: CatalogDetail,
    pub person: Option<CatalogPerson>,
    pub recommendations: Vec<CatalogItem>,
    pub similar: Vec<CatalogItem>,
    pub appearances: Vec<CatalogItem>,
    pub collections: Vec<CatalogItem>,
    pub seasons: Vec<TmdbSeason>,
    #[serde(default)]
    pub reviews: Vec<TmdbReview>,
    #[serde(default)]
    pub episodes: Vec<TmdbEpisode>,
    #[serde(default)]
    pub images: TmdbImages,
}

#[derive(Deserialize)]
pub(crate) struct GenreList {
    pub genres: Vec<TmdbGenre>,
}

#[derive(Deserialize)]
pub(crate) struct RawPage {
    page: u32,
    total_pages: u32,
    results: Vec<RawItem>,
}

impl RawPage {
    pub fn into_page(
        self,
        config: &TmdbConfig,
        kind: Option<CatalogKind>,
    ) -> Result<TmdbPage, IrisError> {
        if self.page == 0 {
            return Err(http::protocol("TMDB response omitted a valid page"));
        }
        Ok(TmdbPage {
            page: self.page,
            total_pages: self.total_pages,
            items: work_items(config, self.results.iter(), kind)?,
        })
    }
}

#[derive(Default, Deserialize)]
struct Results {
    results: Vec<RawItem>,
}

#[derive(Default, Deserialize)]
struct RawCredits {
    #[serde(default)]
    cast: Vec<RawCredit>,
    #[serde(default)]
    crew: Vec<RawCredit>,
}

#[derive(Deserialize)]
struct RawCredit {
    id: u64,
    name: Option<String>,
    profile_path: Option<String>,
    character: Option<String>,
    job: Option<String>,
    #[serde(default)]
    roles: Vec<RawRole>,
    #[serde(default)]
    jobs: Vec<RawJob>,
}

#[derive(Deserialize)]
struct RawRole {
    character: Option<String>,
}

#[derive(Deserialize)]
struct RawJob {
    job: String,
}

#[derive(Default, Deserialize)]
struct RawAppearances {
    #[serde(default)]
    cast: Vec<RawItem>,
    #[serde(default)]
    crew: Vec<RawItem>,
}

#[derive(Deserialize)]
struct RawSeason {
    id: u64,
    season_number: u32,
    name: Option<String>,
    episode_count: Option<u32>,
    air_date: Option<String>,
    poster_path: Option<String>,
}

#[derive(Deserialize)]
pub(crate) struct RawItem {
    id: Option<u64>,
    media_type: Option<String>,
    title: Option<String>,
    name: Option<String>,
    original_title: Option<String>,
    original_name: Option<String>,
    poster_path: Option<String>,
    backdrop_path: Option<String>,
    profile_path: Option<String>,
    reviews: Option<Reviews>,
    #[serde(default)]
    episodes: Vec<RawEpisode>,
    images: Option<RawImageSet>,
    videos: Option<RawVideos>,
    release_date: Option<String>,
    first_air_date: Option<String>,
    air_date: Option<String>,
    vote_average: Option<f64>,
    overview: Option<String>,
    biography: Option<String>,
    runtime: Option<u64>,
    #[serde(default)]
    episode_run_time: Vec<u64>,
    #[serde(default)]
    genres: Vec<TmdbGenre>,
    credits: Option<RawCredits>,
    aggregate_credits: Option<RawCredits>,
    recommendations: Option<Results>,
    similar: Option<Results>,
    combined_credits: Option<RawAppearances>,
    #[serde(default)]
    parts: Vec<RawItem>,
    belongs_to_collection: Option<Box<RawItem>>,
    #[serde(default)]
    seasons: Vec<RawSeason>,
}

impl RawItem {
    fn item(&self, config: &TmdbConfig, kind: CatalogKind) -> Result<CatalogItem, IrisError> {
        let key = make_key(
            kind,
            self.id
                .ok_or_else(|| http::protocol("TMDB item has no ID"))?,
        )?;
        let original_title = nonempty(self.original_title.as_ref())
            .or_else(|| nonempty(self.original_name.as_ref()));
        let title = nonempty(self.title.as_ref())
            .or_else(|| nonempty(self.name.as_ref()))
            .or_else(|| original_title.clone())
            .ok_or_else(|| http::protocol("TMDB item has no title"))?;
        let (size, path) = if kind == CatalogKind::Person {
            ("w185", &self.profile_path)
        } else {
            ("w500", &self.poster_path)
        };
        Ok(CatalogItem {
            key,
            title,
            original_title,
            poster_url: path.as_deref().and_then(|path| image(config, size, path)),
            year: [&self.release_date, &self.first_air_date, &self.air_date]
                .iter()
                .find_map(|date| date.as_deref().and_then(http::year)),
            rating: self.vote_average,
            backdrop_url: self
                .backdrop_path
                .as_deref()
                .and_then(|path| image(config, "w1280", path)),
            air_date: [&self.release_date, &self.first_air_date, &self.air_date]
                .into_iter()
                .find_map(|date| nonempty(date.as_ref())),
            rank: None,
        })
    }

    pub fn into_detail(
        mut self,
        config: &TmdbConfig,
        key: &CatalogKey,
    ) -> Result<TmdbDetail, IrisError> {
        let item = self.item(config, key.kind)?;
        if &item.key != key {
            return Err(http::protocol("TMDB detail returned a different item"));
        }
        let person = (key.kind == CatalogKind::Person).then(|| CatalogPerson {
            key: key.clone(),
            name: item.title.clone(),
            image_url: item.poster_url.clone(),
            biography: self.biography.clone(),
        });
        let seasons = self.seasons(key, config)?;
        let recommendations = work_items(
            config,
            self.recommendations.iter().flat_map(|page| &page.results),
            Some(key.kind),
        )?;
        let similar = work_items(
            config,
            self.similar.iter().flat_map(|page| &page.results),
            Some(key.kind),
        )?;
        let appearances = work_items(
            config,
            self.combined_credits
                .iter()
                .flat_map(|credits| credits.cast.iter().chain(&credits.crew)),
            None,
        )?;
        let parts = self.parts(config)?;
        let collections = self
            .belongs_to_collection
            .iter()
            .map(|raw| raw.item(config, CatalogKind::Collection))
            .collect::<Result<Vec<_>, _>>()?;
        let related = unique_items(
            recommendations
                .iter()
                .chain(&similar)
                .chain(&appearances)
                .chain(&parts)
                .chain(&collections),
        );
        let images = self.images.take().unwrap_or_default().parse(config);
        let episodes = std::mem::take(&mut self.episodes)
            .into_iter()
            .map(|ep| ep.parse(config))
            .collect::<Result<Vec<_>, _>>()?;
        let reviews = self
            .reviews
            .take()
            .map(|page| page.parse(config))
            .unwrap_or_default();
        let mut detail = self.detail_fields(config, item, related, &images)?;
        detail.episodes = episodes.iter().map(Into::into).collect();
        Ok(TmdbDetail {
            detail,
            reviews,
            episodes,
            images,
            person,
            recommendations,
            similar,
            appearances,
            collections,
            seasons,
        })
    }

    fn detail_fields(
        self,
        config: &TmdbConfig,
        item: CatalogItem,
        related: Vec<CatalogItem>,
        images: &TmdbImages,
    ) -> Result<CatalogDetail, IrisError> {
        let credits = self
            .aggregate_credits
            .or(self.credits)
            .map(|credits| credits.into_credits(config))
            .transpose()?
            .unwrap_or_default();
        let stills: Vec<_> = images
            .backdrops
            .iter()
            .take(24)
            .map(|photo| photo.url.clone())
            .collect();
        let stills = if stills.is_empty() {
            item.backdrop_url.iter().cloned().collect()
        } else {
            stills
        };
        Ok(CatalogDetail {
            backdrop_url: item.backdrop_url.clone(),
            air_date: item.air_date.clone(),
            stills,
            trailers: self.videos.map(RawVideos::trailers).unwrap_or_default(),
            rank: None,
            rating_counts: Default::default(),
            episodes: Vec::new(),
            item,
            overview: self.overview.or(self.biography),
            genres: self.genres.into_iter().map(|genre| genre.name).collect(),
            runtime_ms: self
                .runtime
                .or_else(|| self.episode_run_time.first().copied())
                .and_then(|minutes| minutes.checked_mul(60_000)),
            credits,
            related,
        })
    }

    fn seasons(&self, key: &CatalogKey, config: &TmdbConfig) -> Result<Vec<TmdbSeason>, IrisError> {
        self.seasons
            .iter()
            .map(|season| {
                Ok(TmdbSeason {
                    key: make_key(CatalogKind::Season, season.id)?,
                    series: key.clone(),
                    number: season.season_number,
                    name: season.name.clone(),
                    air_date: season.air_date.clone(),
                    episode_count: season.episode_count,
                    poster_url: season
                        .poster_path
                        .as_deref()
                        .and_then(|path| image(config, "w500", path)),
                })
            })
            .collect()
    }
}

impl RawCredits {
    fn into_credits(self, config: &TmdbConfig) -> Result<Vec<CatalogCredit>, IrisError> {
        let mut credits = Vec::new();
        for (cast, raw) in self
            .cast
            .into_iter()
            .map(|credit| (true, credit))
            .chain(self.crew.into_iter().map(|credit| (false, credit)))
        {
            let person = CatalogPerson {
                key: make_key(CatalogKind::Person, raw.id)?,
                name: raw
                    .name
                    .ok_or_else(|| http::protocol("TMDB credit has no name"))?,
                image_url: raw
                    .profile_path
                    .as_deref()
                    .and_then(|path| image(config, "w185", path)),
                biography: None,
            };
            if cast {
                let roles = if raw.roles.is_empty() {
                    vec![RawRole {
                        character: raw.character,
                    }]
                } else {
                    raw.roles
                };
                credits.extend(roles.into_iter().map(|role| CatalogCredit {
                    person: person.clone(),
                    role: "Actor".into(),
                    character: role.character,
                }));
            } else {
                let jobs = if raw.jobs.is_empty() {
                    vec![RawJob {
                        job: raw.job.unwrap_or_else(|| "Crew".into()),
                    }]
                } else {
                    raw.jobs
                };
                credits.extend(jobs.into_iter().map(|job| CatalogCredit {
                    person: person.clone(),
                    role: job.job,
                    character: None,
                }));
            }
        }
        Ok(credits)
    }
}

fn unique_items<'a>(items: impl Iterator<Item = &'a CatalogItem>) -> Vec<CatalogItem> {
    let mut seen = HashSet::new();
    items
        .filter(|item| seen.insert(item.key.clone()))
        .cloned()
        .collect()
}

fn work_items<'a>(
    config: &TmdbConfig,
    results: impl Iterator<Item = &'a RawItem>,
    fallback: Option<CatalogKind>,
) -> Result<Vec<CatalogItem>, IrisError> {
    let mut items = Vec::new();
    let mut seen = HashSet::new();
    for entry in results {
        let kind = match entry.media_type.as_deref() {
            Some("movie") => CatalogKind::Movie,
            Some("tv") => CatalogKind::Tv,
            None => match fallback {
                Some(kind) => kind,
                None => continue,
            },
            _ => continue,
        };
        if fallback.is_some_and(|expected| expected != kind) {
            continue;
        }
        let item = entry.item(config, kind)?;
        if seen.insert(item.key.clone()) {
            items.push(item);
        }
    }
    Ok(items)
}

pub(crate) fn check_work_kind(kind: CatalogKind) -> Result<(), IrisError> {
    if !matches!(kind, CatalogKind::Movie | CatalogKind::Tv) {
        return Err(IrisError::invalid_input(
            "Expected the TMDB movie or TV kind",
        ));
    }
    Ok(())
}

fn make_key(kind: CatalogKind, id: u64) -> Result<CatalogKey, IrisError> {
    CatalogKey::new(CatalogProvider::Tmdb, kind, id.to_string())
        .map_err(|_| http::protocol("Invalid TMDB item ID"))
}

fn nonempty(text: Option<&String>) -> Option<String> {
    text.filter(|text| !text.trim().is_empty()).cloned()
}

pub(crate) fn image(config: &TmdbConfig, size: &str, path: &str) -> Option<String> {
    if !matches!(
        size,
        "original" | "w92" | "w154" | "w185" | "w342" | "w500" | "w780" | "w1280" | "h632"
    ) {
        return None;
    }
    http::image_url(Some(&config.image_base), Some(size), path)
}
