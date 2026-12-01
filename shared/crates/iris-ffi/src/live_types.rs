use iris_core::{EpgChannel, EpgGuide, EpgProgram, RestoreSummary};
use iris_model::{LiveChannel, LiveGroup, LiveStreamCandidate};

use crate::types::FfiHeaderEntry;

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiLiveStreamCandidate {
    pub url: String,
    pub headers: Vec<FfiHeaderEntry>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiLiveChannel {
    pub name: String,
    pub tvg_id: Option<String>,
    pub logo_url: Option<String>,
    pub streams: Vec<FfiLiveStreamCandidate>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiLiveGroup {
    pub name: String,
    pub channels: Vec<FfiLiveChannel>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiEpgChannel {
    pub id: String,
    pub display_names: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiEpgProgram {
    pub channel_id: String,
    pub title: String,
    pub description: Option<String>,
    pub start_ms: i64,
    pub end_ms: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiEpgGuide {
    pub channels: Vec<FfiEpgChannel>,
    pub programs: Vec<FfiEpgProgram>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiRestoreSummary {
    pub favorites_restored: u64,
    pub history_restored: u64,
    pub search_history_restored: u64,
}

impl From<LiveStreamCandidate> for FfiLiveStreamCandidate {
    fn from(value: LiveStreamCandidate) -> Self {
        Self {
            url: value.url,
            headers: value.headers.into_iter().map(Into::into).collect(),
        }
    }
}

impl From<LiveChannel> for FfiLiveChannel {
    fn from(value: LiveChannel) -> Self {
        Self {
            name: value.name,
            tvg_id: value.tvg_id,
            logo_url: value.logo_url,
            streams: value.streams.into_iter().map(Into::into).collect(),
        }
    }
}

impl From<LiveGroup> for FfiLiveGroup {
    fn from(value: LiveGroup) -> Self {
        Self {
            name: value.name,
            channels: value.channels.into_iter().map(Into::into).collect(),
        }
    }
}

impl From<EpgChannel> for FfiEpgChannel {
    fn from(value: EpgChannel) -> Self {
        Self {
            id: value.id,
            display_names: value.display_names,
        }
    }
}

impl From<EpgProgram> for FfiEpgProgram {
    fn from(value: EpgProgram) -> Self {
        Self {
            channel_id: value.channel_id,
            title: value.title,
            description: value.description,
            start_ms: value.start_ms,
            end_ms: value.end_ms,
        }
    }
}

impl From<EpgGuide> for FfiEpgGuide {
    fn from(value: EpgGuide) -> Self {
        Self {
            channels: value.channels.into_iter().map(Into::into).collect(),
            programs: value.programs.into_iter().map(Into::into).collect(),
        }
    }
}

impl From<RestoreSummary> for FfiRestoreSummary {
    fn from(value: RestoreSummary) -> Self {
        Self {
            favorites_restored: value.favorites_restored as u64,
            history_restored: value.history_restored as u64,
            search_history_restored: value.search_history_restored as u64,
        }
    }
}
