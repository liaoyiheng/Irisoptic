use serde::{Deserialize, Serialize};

use crate::MediaCard;

/// User-configured TMDB connection and localization preferences.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct TmdbConfig {
    pub api_key: String,
    pub region: String,
    pub language: String,
    pub api_base_url: String,
    pub image_base_url: String,
}

impl Default for TmdbConfig {
    fn default() -> Self {
        Self {
            api_key: String::new(),
            region: "CN".to_string(),
            language: "zh-CN".to_string(),
            api_base_url: String::new(),
            image_base_url: String::new(),
        }
    }
}

/// Connectivity test outcome for TMDB `/configuration`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct TmdbTestResult {
    pub ok: bool,
    pub message: String,
    pub latency_ms: u64,
}

/// Multi-section TMDB home feed payload.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct TmdbHomeFeed {
    pub hero: Vec<MediaCard>,
    pub trending: Vec<MediaCard>,
    pub now_playing: Vec<MediaCard>,
    pub on_the_air: Vec<MediaCard>,
    pub top_rated: Vec<MediaCard>,
    pub upcoming: Vec<MediaCard>,
}

/// TV network or production company badge.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct TmdbBrandBadge {
    pub name: String,
    #[serde(default)]
    pub logo_url: Option<String>,
}

/// Regional streaming/rental/purchase watch provider entry.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct TmdbWatchProvider {
    pub name: String,
    #[serde(default)]
    pub logo_url: Option<String>,
    pub kind: String,
}

/// Cast or crew credit item.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct TmdbPersonCredit {
    pub id: u64,
    pub name: String,
    #[serde(default)]
    pub role: String,
    #[serde(default)]
    pub department: String,
    #[serde(default)]
    pub profile_url: Option<String>,
    #[serde(default)]
    pub episode_count: Option<u32>,
}

/// Summary of a TV series season shown on the detail page.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct TmdbSeasonSummary {
    pub season_number: u32,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub overview: String,
    #[serde(default)]
    pub air_date: Option<String>,
    #[serde(default)]
    pub episode_count: u32,
    #[serde(default)]
    pub poster_url: Option<String>,
    #[serde(default)]
    pub vote_average: f64,
}

/// Backdrop or still image asset with thumbnail and full URLs.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct TmdbImageAsset {
    pub thumb_url: String,
    pub full_url: String,
    pub width: u32,
    pub height: u32,
}

/// Trailer / teaser / featurette video asset.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct TmdbVideoAsset {
    pub name: String,
    pub site: String,
    pub key: String,
    pub video_type: String,
    pub official: bool,
    pub url: String,
    #[serde(default)]
    pub thumb_url: Option<String>,
}

/// Full TMDB movie or TV series metadata detail.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct TmdbDetail {
    pub media_type: String,
    pub tmdb_id: u64,
    pub item_id: String,
    pub title: String,
    pub original_title: String,
    pub tagline: Option<String>,
    pub overview: String,
    pub poster_url: Option<String>,
    pub backdrop_url: Option<String>,
    pub logo_url: Option<String>,
    pub vote_average: f64,
    pub vote_count: u64,
    pub certification: Option<String>,
    pub release_date: Option<String>,
    pub last_air_date: Option<String>,
    pub year: Option<String>,
    pub runtime_minutes: Option<u32>,
    pub status: String,
    pub genres: Vec<String>,
    pub origin_countries: Vec<String>,
    pub production_countries: Vec<String>,
    pub original_language: String,
    pub spoken_languages: Vec<String>,
    pub budget: u64,
    pub revenue: u64,
    pub imdb_id: Option<String>,
    pub number_of_seasons: u32,
    pub number_of_episodes: u32,
    pub series_type: Option<String>,
    pub next_episode_air_date: Option<String>,
    pub next_episode_label: Option<String>,
    pub created_by: Vec<String>,
    pub directors: Vec<String>,
    pub writers: Vec<String>,
    pub networks: Vec<TmdbBrandBadge>,
    pub production_companies: Vec<TmdbBrandBadge>,
    pub watch_providers: Vec<TmdbWatchProvider>,
    pub cast: Vec<TmdbPersonCredit>,
    pub crew: Vec<TmdbPersonCredit>,
    pub seasons: Vec<TmdbSeasonSummary>,
    pub collection_id: Option<u64>,
    pub collection_name: Option<String>,
    pub collection_backdrop_url: Option<String>,
    pub backdrops: Vec<TmdbImageAsset>,
    pub videos: Vec<TmdbVideoAsset>,
    pub recommendations: Vec<MediaCard>,
}

impl Default for TmdbDetail {
    fn default() -> Self {
        Self {
            media_type: String::new(),
            tmdb_id: 0,
            item_id: String::new(),
            title: String::new(),
            original_title: String::new(),
            tagline: None,
            overview: String::new(),
            poster_url: None,
            backdrop_url: None,
            logo_url: None,
            vote_average: 0.0,
            vote_count: 0,
            certification: None,
            release_date: None,
            last_air_date: None,
            year: None,
            runtime_minutes: None,
            status: String::new(),
            genres: Vec::new(),
            origin_countries: Vec::new(),
            production_countries: Vec::new(),
            original_language: String::new(),
            spoken_languages: Vec::new(),
            budget: 0,
            revenue: 0,
            imdb_id: None,
            number_of_seasons: 0,
            number_of_episodes: 0,
            series_type: None,
            next_episode_air_date: None,
            next_episode_label: None,
            created_by: Vec::new(),
            directors: Vec::new(),
            writers: Vec::new(),
            networks: Vec::new(),
            production_companies: Vec::new(),
            watch_providers: Vec::new(),
            cast: Vec::new(),
            crew: Vec::new(),
            seasons: Vec::new(),
            collection_id: None,
            collection_name: None,
            collection_backdrop_url: None,
            backdrops: Vec::new(),
            videos: Vec::new(),
            recommendations: Vec::new(),
        }
    }
}

/// Single episode entry within a `TmdbSeasonDetail`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct TmdbEpisodeItem {
    pub episode_number: u32,
    pub season_number: u32,
    pub name: String,
    pub overview: String,
    pub air_date: Option<String>,
    pub runtime_minutes: Option<u32>,
    pub still_url: Option<String>,
    pub vote_average: f64,
    pub episode_type: String,
    pub directors: Vec<String>,
    pub guest_stars: Vec<String>,
}

impl Default for TmdbEpisodeItem {
    fn default() -> Self {
        Self {
            episode_number: 0,
            season_number: 0,
            name: String::new(),
            overview: String::new(),
            air_date: None,
            runtime_minutes: None,
            still_url: None,
            vote_average: 0.0,
            episode_type: String::new(),
            directors: Vec::new(),
            guest_stars: Vec::new(),
        }
    }
}

/// Full TV season detail including all episodes.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct TmdbSeasonDetail {
    pub series_id: u64,
    pub season_number: u32,
    pub name: String,
    pub overview: String,
    pub air_date: Option<String>,
    pub poster_url: Option<String>,
    pub vote_average: f64,
    pub episodes: Vec<TmdbEpisodeItem>,
}

impl Default for TmdbSeasonDetail {
    fn default() -> Self {
        Self {
            series_id: 0,
            season_number: 0,
            name: String::new(),
            overview: String::new(),
            air_date: None,
            poster_url: None,
            vote_average: 0.0,
            episodes: Vec::new(),
        }
    }
}

/// Movie collection (franchise/series) detail.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct TmdbCollectionDetail {
    pub id: u64,
    pub name: String,
    pub overview: String,
    pub poster_url: Option<String>,
    pub backdrop_url: Option<String>,
    pub parts: Vec<MediaCard>,
}
