use std::collections::HashMap;

use iris_model::{
    CategoryItem, FilterGroup, FilterOption, MediaCard, MediaDetail, MediaPage, ResolveOutcome,
    SiteHomeData,
};

use crate::playback_types::FfiPlayLine;
use crate::types::{FfiHeaderEntry, FfiMediaKey, FfiPlayRequest};

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiCategoryItem {
    pub id: String,
    pub name: String,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiFilterOption {
    pub label: String,
    pub value: String,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiFilterGroup {
    pub key: String,
    pub name: String,
    pub options: Vec<FfiFilterOption>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiMediaCard {
    pub media_key: FfiMediaKey,
    pub title: String,
    pub poster_url: Option<String>,
    pub remarks: Option<String>,
    pub year: Option<String>,
    pub is_folder: bool,
    pub backdrop_url: Option<String>,
    pub synopsis: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiSiteHomeData {
    pub categories: Vec<FfiCategoryItem>,
    pub filters: HashMap<String, Vec<FfiFilterGroup>>,
    pub recommendations: Vec<FfiMediaCard>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiMediaPage {
    pub page: u32,
    pub page_count: Option<u32>,
    pub items: Vec<FfiMediaCard>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiMediaDetail {
    pub media_key: FfiMediaKey,
    pub title: String,
    pub poster_url: Option<String>,
    pub remarks: Option<String>,
    pub year: Option<String>,
    pub area: Option<String>,
    pub actors: Option<String>,
    pub director: Option<String>,
    pub description: Option<String>,
    pub lines: Vec<FfiPlayLine>,
    #[uniffi(default = None)]
    pub backdrop_url: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum FfiResolveOutcome {
    Direct {
        request: FfiPlayRequest,
    },
    NeedsParser {
        raw_url: String,
        headers: Vec<FfiHeaderEntry>,
    },
    Unsupported {
        reason: String,
    },
}

impl From<CategoryItem> for FfiCategoryItem {
    fn from(value: CategoryItem) -> Self {
        Self {
            id: value.id,
            name: value.name,
        }
    }
}

impl From<FilterOption> for FfiFilterOption {
    fn from(value: FilterOption) -> Self {
        Self {
            label: value.label,
            value: value.value,
        }
    }
}

impl From<FilterGroup> for FfiFilterGroup {
    fn from(value: FilterGroup) -> Self {
        Self {
            key: value.key,
            name: value.name,
            options: value.options.into_iter().map(Into::into).collect(),
        }
    }
}

impl From<MediaCard> for FfiMediaCard {
    fn from(value: MediaCard) -> Self {
        Self {
            media_key: value.media_key.into(),
            title: value.title,
            poster_url: value.poster_url,
            remarks: value.remarks,
            year: value.year,
            is_folder: value.is_folder,
            backdrop_url: value.backdrop_url,
            synopsis: value.synopsis,
        }
    }
}

impl From<SiteHomeData> for FfiSiteHomeData {
    fn from(value: SiteHomeData) -> Self {
        Self {
            categories: value.categories.into_iter().map(Into::into).collect(),
            filters: value
                .filters
                .into_iter()
                .map(|(k, groups)| (k, groups.into_iter().map(Into::into).collect()))
                .collect(),
            recommendations: value.recommendations.into_iter().map(Into::into).collect(),
        }
    }
}

impl From<MediaPage> for FfiMediaPage {
    fn from(value: MediaPage) -> Self {
        Self {
            page: value.page,
            page_count: value.page_count,
            items: value.items.into_iter().map(Into::into).collect(),
        }
    }
}

impl From<MediaDetail> for FfiMediaDetail {
    fn from(value: MediaDetail) -> Self {
        Self {
            media_key: value.media_key.into(),
            title: value.title,
            poster_url: value.poster_url,
            remarks: value.remarks,
            year: value.year,
            area: value.area,
            actors: value.actors,
            director: value.director,
            description: value.description,
            lines: value.lines.into_iter().map(Into::into).collect(),
            backdrop_url: value.backdrop_url,
        }
    }
}

impl From<ResolveOutcome> for FfiResolveOutcome {
    fn from(value: ResolveOutcome) -> Self {
        match value {
            ResolveOutcome::Direct(request) => Self::Direct {
                request: request.into(),
            },
            ResolveOutcome::NeedsParser { raw_url, headers } => Self::NeedsParser {
                raw_url,
                headers: headers.into_iter().map(Into::into).collect(),
            },
            ResolveOutcome::Unsupported { reason } => Self::Unsupported { reason },
        }
    }
}
