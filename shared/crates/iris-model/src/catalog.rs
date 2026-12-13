use serde::{Deserialize, Serialize};

use crate::CatalogKey;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TmdbConfig {
    pub api_base_url: String,
    pub image_base_url: String,
    pub language: String,
    pub region: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BangumiConfig {
    pub api_base_url: String,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CatalogItem {
    pub key: CatalogKey,
    pub title: String,
    pub original_title: Option<String>,
    pub poster_url: Option<String>,
    pub year: Option<u16>,
    pub rating: Option<f64>,
    #[serde(default)]
    pub backdrop_url: Option<String>,
    #[serde(default)]
    pub air_date: Option<String>,
    #[serde(default)]
    pub rank: Option<u32>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CatalogDetail {
    pub item: CatalogItem,
    pub overview: Option<String>,
    pub genres: Vec<String>,
    pub runtime_ms: Option<u64>,
    pub credits: Vec<CatalogCredit>,
    pub related: Vec<CatalogItem>,
    #[serde(default)]
    pub backdrop_url: Option<String>,
    #[serde(default)]
    pub stills: Vec<String>,
    #[serde(default)]
    pub trailers: Vec<CatalogTrailer>,
    #[serde(default)]
    pub air_date: Option<String>,
    #[serde(default)]
    pub rank: Option<u32>,
    #[serde(default)]
    pub rating_counts: std::collections::BTreeMap<String, u64>,
    #[serde(default)]
    pub episodes: Vec<CatalogEpisode>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CatalogTrailer {
    pub id: String,
    pub name: String,
    pub site: String,
    pub key: String,
    pub url: String,
    #[serde(default)]
    pub kind: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CatalogEpisode {
    pub id: String,
    pub sort: f64,
    #[serde(default)]
    pub ep: Option<f64>,
    pub ep_type: u8, // 0=EP, 1=SP, 2=OP, 3=ED
    pub name: String,
    #[serde(default)]
    pub name_cn: Option<String>,
    #[serde(default)]
    pub air_date: Option<String>,
    #[serde(default)]
    pub duration: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CatalogPerson {
    pub key: CatalogKey,
    pub name: String,
    pub image_url: Option<String>,
    pub biography: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CatalogCredit {
    pub person: CatalogPerson,
    pub role: String,
    pub character: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BangumiCalendarDay {
    pub weekday: u8,
    pub items: Vec<CatalogItem>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TitleSuggestion {
    pub key: CatalogKey,
    pub title: String,
    pub original_title: Option<String>,
    pub year: Option<u16>,
    pub matched_title: String,
}

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TmdbDiscoverFilter {
    pub region: Option<String>,
    pub language: Option<String>,
    pub year: Option<u16>,
    pub with_genres: Option<String>,
    pub without_genres: Option<String>,
    pub sort_by: Option<String>,
    pub extra: std::collections::BTreeMap<String, String>,
}
