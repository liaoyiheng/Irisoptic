use serde::{Deserialize, Serialize};

use crate::{CatalogKey, IrisError, MediaKey, PanAuthRequirement};

#[derive(Debug, Clone, Copy, Default, Eq, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum HistoryScope {
    #[default]
    Drama,
    Anime,
}

impl HistoryScope {
    pub const fn as_str(self) -> &'static str {
        match self {
            Self::Drama => "drama",
            Self::Anime => "anime",
        }
    }
}

impl std::str::FromStr for HistoryScope {
    type Err = IrisError;
    fn from_str(value: &str) -> Result<Self, Self::Err> {
        match value {
            "drama" => Ok(Self::Drama),
            "anime" => Ok(Self::Anime),
            _ => Err(IrisError::invalid_input("Invalid history scope")),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SourceFavoriteRecord {
    pub media_key: MediaKey,
    pub title: String,
    pub poster_url: Option<String>,
    pub remarks: Option<String>,
    pub site_name: Option<String>,
    pub pack_name: Option<String>,
    pub added_at_ms: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct CatalogFavoriteRecord {
    pub key: CatalogKey,
    pub title: String,
    pub poster_url: Option<String>,
    pub added_at_ms: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct WatchHistoryRecord {
    pub file_id: Option<String>,
    pub file_name: Option<String>,
    pub season_number: Option<u32>,
    pub episode_number: Option<u32>,
    pub catalog_key: Option<crate::CatalogKey>,
    #[serde(serialize_with = "crate::serialize_media_key")]
    pub media_key: MediaKey,
    pub title: String,
    pub poster_url: Option<String>,
    pub site_name: Option<String>,
    pub pack_name: Option<String>,
    pub line_key: String,
    #[serde(default)]
    pub line_name: String,
    pub episode_key: String,
    pub episode_name: String,
    pub position_ms: u64,
    pub duration_ms: Option<u64>,
    #[serde(default)]
    pub history_scope: HistoryScope,
    pub thumb_ref: Option<String>,
    pub thumb_position_ms: Option<u64>,
    pub checkpoint_id: Option<String>,
    pub updated_at_ms: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct WatchHistoryCursor {
    pub updated_at_ms: i64,
    pub media_key: MediaKey,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct CatalogFavoriteCursor {
    pub added_at_ms: i64,
    pub key: CatalogKey,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SearchHistoryRecord {
    pub keyword: String,
    pub updated_at_ms: i64,
}

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct EpisodeItem {
    pub key: String,
    pub name: String,
    pub token: String,
    pub season_number: Option<u32>,
    pub episode_number: Option<u32>,
}

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PlayLine {
    pub key: String,
    pub name: String,
    pub episodes: Vec<EpisodeItem>,
    pub pan_auth: Option<PanAuthRequirement>,
}

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct MediaDetail {
    #[serde(default)]
    pub pan: Option<String>,
    #[serde(default)]
    pub truncated: Option<bool>,
    #[serde(default)]
    pub notes: Option<String>,
    pub card: SearchCard,
    pub overview: Option<String>,
    pub lines: Vec<PlayLine>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SearchCard {
    #[serde(default, rename = "vodPicLandscape", alias = "vod_pic_landscape")]
    pub vod_pic_landscape: Option<String>,
    #[serde(default, rename = "vodPicHd", alias = "vod_pic_hd")]
    pub vod_pic_hd: Option<String>,
    pub media_key: MediaKey,
    pub title: String,
    pub poster_url: Option<String>,
    pub remarks: Option<String>,
    pub year: Option<String>,
    pub site_name: Option<String>,
    pub pack_name: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PageResult<T> {
    pub items: Vec<T>,
    pub page: u32,
    pub page_count: Option<u32>,
    pub next_cursor: Option<String>,
}
