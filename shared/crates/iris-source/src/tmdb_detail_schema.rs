//! Raw serde schemas for TMDB `/movie/{id}`, `/tv/{id}`, `/season/{n}`, and `/collection/{id}`.

use std::collections::BTreeMap;

use serde::Deserialize;

use crate::tmdb::{TmdbListItem, TmdbPagedResponse};

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawDetail {
    pub id: u64,
    pub title: Option<String>,
    pub name: Option<String>,
    pub original_title: Option<String>,
    pub original_name: Option<String>,
    pub tagline: Option<String>,
    pub overview: Option<String>,
    pub poster_path: Option<String>,
    pub backdrop_path: Option<String>,
    pub vote_average: f64,
    pub vote_count: u64,
    pub release_date: Option<String>,
    pub first_air_date: Option<String>,
    pub last_air_date: Option<String>,
    pub runtime: Option<u32>,
    pub episode_run_time: Vec<u32>,
    pub status: String,
    pub genres: Vec<RawName>,
    pub origin_country: Vec<String>,
    pub production_countries: Vec<RawCountry>,
    pub original_language: String,
    pub spoken_languages: Vec<RawLanguage>,
    pub budget: u64,
    pub revenue: u64,
    pub imdb_id: Option<String>,
    pub number_of_seasons: u32,
    pub number_of_episodes: u32,
    #[serde(rename = "type")]
    pub series_type: Option<String>,
    pub next_episode_to_air: Option<RawEpisodeRef>,
    pub last_episode_to_air: Option<RawEpisodeRef>,
    pub created_by: Vec<RawName>,
    pub networks: Vec<RawBrand>,
    pub production_companies: Vec<RawBrand>,
    pub seasons: Vec<RawSeasonSummary>,
    pub belongs_to_collection: Option<RawCollectionRef>,
    pub credits: Option<RawCredits>,
    pub aggregate_credits: Option<RawCredits>,
    pub images: Option<RawImages>,
    pub videos: Option<RawVideos>,
    pub recommendations: Option<TmdbPagedResponse>,
    pub similar: Option<TmdbPagedResponse>,
    pub release_dates: Option<RawReleaseDates>,
    pub content_ratings: Option<RawContentRatings>,
    pub external_ids: Option<RawExternalIds>,
    #[serde(rename = "watch/providers")]
    pub watch_providers: Option<RawWatchProviders>,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawName {
    pub name: String,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawCountry {
    pub iso_3166_1: String,
    pub name: String,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawLanguage {
    pub iso_639_1: String,
    pub english_name: String,
    pub name: String,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawBrand {
    pub name: String,
    pub logo_path: Option<String>,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawEpisodeRef {
    pub season_number: u32,
    pub episode_number: u32,
    pub name: String,
    pub air_date: Option<String>,
    pub runtime: Option<u32>,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawSeasonSummary {
    pub season_number: u32,
    pub name: String,
    pub overview: String,
    pub air_date: Option<String>,
    pub episode_count: u32,
    pub poster_path: Option<String>,
    pub vote_average: f64,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawCollectionRef {
    pub id: u64,
    pub name: String,
    pub backdrop_path: Option<String>,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawCredits {
    pub cast: Vec<RawCastMember>,
    pub crew: Vec<RawCrewMember>,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawCastMember {
    pub id: u64,
    pub name: String,
    pub character: Option<String>,
    pub roles: Vec<RawRole>,
    pub total_episode_count: Option<u32>,
    pub profile_path: Option<String>,
    pub order: u32,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawRole {
    pub character: String,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawCrewMember {
    pub id: u64,
    pub name: String,
    pub job: Option<String>,
    pub department: Option<String>,
    pub jobs: Vec<RawJob>,
    pub total_episode_count: Option<u32>,
    pub profile_path: Option<String>,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawJob {
    pub job: String,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawImages {
    pub backdrops: Vec<RawImage>,
    pub logos: Vec<RawImage>,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawImage {
    pub file_path: String,
    pub iso_639_1: Option<String>,
    pub width: u32,
    pub height: u32,
    pub vote_average: f64,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawVideos {
    pub results: Vec<RawVideo>,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawVideo {
    pub name: String,
    pub site: String,
    pub key: String,
    #[serde(rename = "type")]
    pub video_type: String,
    pub official: bool,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawReleaseDates {
    pub results: Vec<RawRegionReleaseDates>,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawRegionReleaseDates {
    pub iso_3166_1: String,
    pub release_dates: Vec<RawReleaseDateEntry>,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawReleaseDateEntry {
    pub certification: String,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawContentRatings {
    pub results: Vec<RawContentRating>,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawContentRating {
    pub iso_3166_1: String,
    pub rating: String,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawExternalIds {
    pub imdb_id: Option<String>,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawWatchProviders {
    pub results: BTreeMap<String, RawCountryProviders>,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawCountryProviders {
    pub flatrate: Vec<RawProvider>,
    pub free: Vec<RawProvider>,
    pub rent: Vec<RawProvider>,
    pub buy: Vec<RawProvider>,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawProvider {
    pub provider_name: String,
    pub logo_path: Option<String>,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawSeasonDetail {
    pub season_number: u32,
    pub name: String,
    pub overview: String,
    pub air_date: Option<String>,
    pub poster_path: Option<String>,
    pub vote_average: f64,
    pub episodes: Vec<RawEpisode>,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawEpisode {
    pub episode_number: u32,
    pub season_number: u32,
    pub name: String,
    pub overview: String,
    pub air_date: Option<String>,
    pub runtime: Option<u32>,
    pub still_path: Option<String>,
    pub vote_average: f64,
    pub episode_type: String,
    pub crew: Vec<RawCrewMember>,
    pub guest_stars: Vec<RawCastMember>,
}

#[derive(Debug, Deserialize, Default)]
#[serde(default)]
pub(crate) struct RawCollectionDetail {
    pub id: u64,
    pub name: String,
    pub overview: String,
    pub poster_path: Option<String>,
    pub backdrop_path: Option<String>,
    pub parts: Vec<TmdbListItem>,
}
