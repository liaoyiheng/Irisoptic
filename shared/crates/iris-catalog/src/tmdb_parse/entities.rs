use std::cmp::Reverse;
use std::collections::BTreeMap;

use iris_model::{CatalogItem, CatalogKind, IrisError};
use serde::{Deserialize, Serialize};

use super::{RawImageSet, RawItem, TmdbConfig, TmdbImages, http, image, work_items};

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TmdbPersonDetail {
    pub id: u64,
    pub name: String,
    pub profile_url: Option<String>,
    pub profiles: Vec<String>,
    pub biography: Option<String>,
    pub birthday: Option<String>,
    pub deathday: Option<String>,
    pub place_of_birth: Option<String>,
    pub known_for_department: Option<String>,
    pub also_known_as: Vec<String>,
    pub homepage: Option<String>,
    pub imdb_id: Option<String>,
    pub popularity: Option<f64>,
    pub known_for: Vec<CatalogItem>,
    pub known_for_from_credits: bool,
    pub credits_by_role: BTreeMap<String, Vec<TmdbWorkCredit>>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TmdbWorkCredit {
    pub item: CatalogItem,
    pub department: Option<String>,
    pub job: Option<String>,
    pub character: Option<String>,
    pub episode_count: Option<u32>,
}

#[derive(Deserialize)]
pub(crate) struct RawPerson {
    id: u64,
    name: String,
    profile_path: Option<String>,
    images: Option<RawImageSet>,
    biography: Option<String>,
    birthday: Option<String>,
    deathday: Option<String>,
    place_of_birth: Option<String>,
    known_for_department: Option<String>,
    #[serde(default)]
    also_known_as: Vec<String>,
    homepage: Option<String>,
    imdb_id: Option<String>,
    popularity: Option<f64>,
    #[serde(default)]
    known_for: Vec<RawItem>,
    #[serde(default)]
    combined_credits: Combined,
}

#[derive(Default, Deserialize)]
#[serde(default)]
struct Combined {
    cast: Vec<Work>,
    crew: Vec<Work>,
}

#[derive(Deserialize)]
struct Work {
    #[serde(flatten)]
    item: RawItem,
    popularity: Option<f64>,
    department: Option<String>,
    job: Option<String>,
    character: Option<String>,
    episode_count: Option<u32>,
}

impl Work {
    fn role(&self) -> &'static str {
        match self.department.as_deref().or(self.job.as_deref()) {
            Some("Directing" | "Director") => "directing",
            Some("Writing" | "Writer" | "Screenplay" | "Story") => "writing",
            Some("Production" | "Producer" | "Executive Producer") => "production",
            _ => "other",
        }
    }
}

impl RawPerson {
    pub(crate) fn parse(self, config: &TmdbConfig, id: u64) -> Result<TmdbPersonDetail, IrisError> {
        if self.id != id {
            return Err(http::protocol("TMDB returned a different person"));
        }
        let mut groups: BTreeMap<String, Vec<TmdbWorkCredit>> = BTreeMap::new();
        let mut works = Vec::new();
        let cast = self
            .combined_credits
            .cast
            .iter()
            .map(|work| ("acting", work));
        let crew = self
            .combined_credits
            .crew
            .iter()
            .map(|work| (work.role(), work));
        for (role, work) in cast.chain(crew) {
            let kind = match work.item.media_type.as_deref() {
                Some("movie") => CatalogKind::Movie,
                Some("tv") => CatalogKind::Tv,
                _ => continue,
            };
            works.push(work);
            groups.entry(role.into()).or_default().push(TmdbWorkCredit {
                item: work.item.item(config, kind)?,
                department: work.department.clone(),
                job: work.job.clone(),
                character: work.character.clone(),
                episode_count: work.episode_count,
            });
        }
        for group in groups.values_mut() {
            group.sort_by(|a, b| b.item.air_date.cmp(&a.item.air_date));
        }
        let mut known_for = work_items(config, self.known_for.iter(), None)?;
        let known_for_from_credits = known_for.is_empty();
        if known_for_from_credits {
            works.sort_by(|a, b| {
                b.popularity
                    .partial_cmp(&a.popularity)
                    .unwrap_or(std::cmp::Ordering::Equal)
            });
            known_for = work_items(config, works.into_iter().map(|work| &work.item), None)?;
            known_for.truncate(8);
        }
        Ok(TmdbPersonDetail {
            id,
            name: self.name,
            profile_url: self
                .profile_path
                .as_deref()
                .and_then(|path| image(config, "h632", path)),
            profiles: self
                .images
                .unwrap_or_default()
                .parse(config)
                .profiles
                .into_iter()
                .map(|photo| photo.url)
                .collect(),
            biography: self.biography,
            birthday: self.birthday,
            deathday: self.deathday,
            place_of_birth: self.place_of_birth,
            known_for_department: self.known_for_department,
            also_known_as: self.also_known_as,
            homepage: self.homepage,
            imdb_id: self.imdb_id,
            popularity: self.popularity,
            known_for,
            known_for_from_credits,
            credits_by_role: groups,
        })
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TmdbCollectionDetail {
    pub id: u64,
    pub name: String,
    pub overview: Option<String>,
    pub poster_url: Option<String>,
    pub backdrop_url: Option<String>,
    pub parts: Vec<CatalogItem>,
    pub images: TmdbImages,
}

impl RawItem {
    pub(super) fn parts(&self, config: &TmdbConfig) -> Result<Vec<CatalogItem>, IrisError> {
        let mut parts = work_items(config, self.parts.iter(), Some(CatalogKind::Movie))?;
        parts.sort_by_key(|item| (Reverse(item.air_date.is_some()), item.air_date.clone()));
        Ok(parts)
    }

    pub(crate) fn collection(
        self,
        config: &TmdbConfig,
        id: u64,
    ) -> Result<TmdbCollectionDetail, IrisError> {
        if self.id != Some(id) {
            return Err(http::protocol("TMDB returned a different collection"));
        }
        let item = self.item(config, CatalogKind::Collection)?;
        Ok(TmdbCollectionDetail {
            id,
            name: item.title,
            parts: self.parts(config)?,
            overview: self.overview,
            poster_url: item.poster_url,
            backdrop_url: item.backdrop_url,
            images: self.images.unwrap_or_default().parse(config),
        })
    }
}
