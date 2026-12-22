use iris_model::{CatalogCredit, CatalogEpisode, IrisError};
use serde::{Deserialize, Serialize};

use super::{RawCredit, RawCredits, TmdbConfig, image};

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TmdbEpisode {
    pub id: u64,
    pub season_number: u32,
    pub episode_number: u32,
    pub name: String,
    pub overview: Option<String>,
    pub still_path: Option<String>,
    pub still_url: Option<String>,
    /// Duration in minutes, as reported by TMDB.
    pub runtime: Option<u64>,
    pub air_date: Option<String>,
    pub vote_average: Option<f64>,
    pub vote_count: Option<u64>,
    pub crew: Vec<CatalogCredit>,
    pub guest_stars: Vec<CatalogCredit>,
    pub production_code: Option<String>,
}

impl From<&TmdbEpisode> for CatalogEpisode {
    fn from(episode: &TmdbEpisode) -> Self {
        let number = f64::from(episode.episode_number);
        Self {
            id: episode.id.to_string(),
            sort: number,
            ep: Some(number),
            ep_type: u8::from(episode.season_number == 0),
            name: episode.name.clone(),
            name_cn: None,
            air_date: episode.air_date.clone(),
            duration: episode.runtime.map(|minutes| format!("{minutes}:00")),
        }
    }
}

#[derive(Deserialize)]
pub(crate) struct RawEpisode {
    id: u64,
    season_number: u32,
    episode_number: u32,
    name: Option<String>,
    overview: Option<String>,
    still_path: Option<String>,
    runtime: Option<u64>,
    air_date: Option<String>,
    vote_average: Option<f64>,
    vote_count: Option<u64>,
    #[serde(default)]
    crew: Vec<RawCredit>,
    #[serde(default)]
    guest_stars: Vec<RawCredit>,
    production_code: Option<String>,
}

impl RawEpisode {
    pub(crate) fn parse(self, config: &TmdbConfig) -> Result<TmdbEpisode, IrisError> {
        let crew = RawCredits {
            crew: self.crew,
            ..Default::default()
        }
        .into_credits(config)?;
        let guest_stars = RawCredits {
            cast: self.guest_stars,
            ..Default::default()
        }
        .into_credits(config)?;
        Ok(TmdbEpisode {
            id: self.id,
            season_number: self.season_number,
            episode_number: self.episode_number,
            name: self.name.unwrap_or_default(),
            overview: self.overview,
            still_url: self
                .still_path
                .as_deref()
                .and_then(|path| image(config, "w780", path)),
            still_path: self.still_path,
            runtime: self.runtime,
            air_date: self.air_date,
            vote_average: self.vote_average,
            vote_count: self.vote_count,
            crew,
            guest_stars,
            production_code: self.production_code,
        })
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TmdbReview {
    pub id: String,
    pub author: String,
    pub username: Option<String>,
    pub avatar_url: Option<String>,
    pub rating: Option<f64>,
    pub content: String,
    pub created_at: Option<String>,
    pub updated_at: Option<String>,
    pub url: Option<String>,
}

#[derive(Deserialize)]
pub(crate) struct Reviews {
    #[serde(default)]
    results: Vec<RawReview>,
}

#[derive(Deserialize)]
struct RawReview {
    id: String,
    author: String,
    author_details: Option<Author>,
    content: String,
    created_at: Option<String>,
    updated_at: Option<String>,
    url: Option<String>,
}

#[derive(Default, Deserialize)]
struct Author {
    username: Option<String>,
    avatar_path: Option<String>,
    rating: Option<f64>,
}

impl Reviews {
    pub(crate) fn parse(self, config: &TmdbConfig) -> Vec<TmdbReview> {
        self.results
            .into_iter()
            .map(|raw| {
                let author = raw.author_details.unwrap_or_default();
                let avatar_url = author.avatar_path.as_deref().and_then(|path| {
                    let path = path.trim_start_matches('/');
                    if path.starts_with("https://") || path.starts_with("http://") {
                        let mut url = url::Url::parse(path).ok()?;
                        url.set_scheme("https").ok()?;
                        return Some(url.into());
                    }
                    image(config, "w185", path)
                });
                TmdbReview {
                    id: raw.id,
                    author: raw.author,
                    username: author.username,
                    avatar_url,
                    rating: author.rating,
                    content: raw.content,
                    created_at: raw.created_at,
                    updated_at: raw.updated_at,
                    url: raw.url,
                }
            })
            .collect()
    }
}
