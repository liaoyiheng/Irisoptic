use iris_model::{
    ConfigCandidate, ConfigDocumentKind, ConfigRecord, LiveListEntry, ParseEntry, RepoEntry,
    SiteDescriptor,
};

use crate::types::{FfiHeaderEntry, FfiSourceProtocol};

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiConfigDocumentKind {
    SubscriptionIndex,
    TvboxConfig,
    IptvM3u,
    TvboxTxt,
    Unsupported,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiRepoEntry {
    pub name: String,
    pub url: String,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiSiteDescriptor {
    pub key: String,
    pub name: String,
    pub raw_type: i32,
    pub protocol: FfiSourceProtocol,
    pub api: String,
    pub play_url: Option<String>,
    pub ext: Option<String>,
    pub searchable: bool,
    pub quick_search: bool,
    pub filterable: bool,
    pub changeable: bool,
    pub enabled: bool,
    pub support_reason: Option<String>,
    pub jar: Option<String>,
    pub player_type: Option<i32>,
    pub timeout_sec: Option<u32>,
    pub click: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiParseEntry {
    pub name: String,
    pub raw_type: i32,
    pub url: String,
    pub ext_flags: Vec<String>,
    pub ext_headers: Vec<FfiHeaderEntry>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiLiveListEntry {
    pub name: String,
    pub url: String,
    pub epg: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiConfigCandidate {
    pub source_url: String,
    pub kind: FfiConfigDocumentKind,
    pub repos: Vec<FfiRepoEntry>,
    pub sites: Vec<FfiSiteDescriptor>,
    pub parses: Vec<FfiParseEntry>,
    pub lives: Vec<FfiLiveListEntry>,
    pub spider: Option<String>,
    pub wallpaper: Option<String>,
    pub warnings: Vec<String>,
    pub flags: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiConfigRecord {
    pub id: String,
    pub name: String,
    pub source_url: String,
    pub kind: FfiConfigDocumentKind,
    pub active: bool,
    pub updated_at_ms: i64,
    pub last_error: Option<String>,
}

impl From<ConfigDocumentKind> for FfiConfigDocumentKind {
    fn from(value: ConfigDocumentKind) -> Self {
        match value {
            ConfigDocumentKind::SubscriptionIndex => Self::SubscriptionIndex,
            ConfigDocumentKind::TvboxConfig => Self::TvboxConfig,
            ConfigDocumentKind::IptvM3u => Self::IptvM3u,
            ConfigDocumentKind::TvboxTxt => Self::TvboxTxt,
            ConfigDocumentKind::Unsupported => Self::Unsupported,
        }
    }
}

impl From<FfiConfigDocumentKind> for ConfigDocumentKind {
    fn from(value: FfiConfigDocumentKind) -> Self {
        match value {
            FfiConfigDocumentKind::SubscriptionIndex => Self::SubscriptionIndex,
            FfiConfigDocumentKind::TvboxConfig => Self::TvboxConfig,
            FfiConfigDocumentKind::IptvM3u => Self::IptvM3u,
            FfiConfigDocumentKind::TvboxTxt => Self::TvboxTxt,
            FfiConfigDocumentKind::Unsupported => Self::Unsupported,
        }
    }
}

impl From<RepoEntry> for FfiRepoEntry {
    fn from(value: RepoEntry) -> Self {
        Self {
            name: value.name,
            url: value.url,
        }
    }
}

impl From<FfiRepoEntry> for RepoEntry {
    fn from(value: FfiRepoEntry) -> Self {
        Self {
            name: value.name,
            url: value.url,
        }
    }
}

impl From<SiteDescriptor> for FfiSiteDescriptor {
    fn from(value: SiteDescriptor) -> Self {
        Self {
            key: value.key,
            name: value.name,
            raw_type: value.raw_type,
            protocol: value.protocol.into(),
            api: value.api,
            play_url: value.play_url,
            ext: value.ext,
            searchable: value.searchable,
            quick_search: value.quick_search,
            filterable: value.filterable,
            changeable: value.changeable,
            enabled: value.enabled,
            support_reason: value.support_reason,
            jar: value.jar,
            player_type: value.player_type,
            timeout_sec: value.timeout_sec,
            click: value.click,
        }
    }
}

impl From<FfiSiteDescriptor> for SiteDescriptor {
    fn from(value: FfiSiteDescriptor) -> Self {
        Self {
            key: value.key,
            name: value.name,
            raw_type: value.raw_type,
            protocol: value.protocol.into(),
            api: value.api,
            play_url: value.play_url,
            ext: value.ext,
            searchable: value.searchable,
            quick_search: value.quick_search,
            filterable: value.filterable,
            changeable: value.changeable,
            enabled: value.enabled,
            support_reason: value.support_reason,
            jar: value.jar,
            player_type: value.player_type,
            timeout_sec: value.timeout_sec,
            click: value.click,
        }
    }
}

impl From<ParseEntry> for FfiParseEntry {
    fn from(value: ParseEntry) -> Self {
        Self {
            name: value.name,
            raw_type: value.raw_type,
            url: value.url,
            ext_flags: value.ext_flags,
            ext_headers: value.ext_headers.into_iter().map(Into::into).collect(),
        }
    }
}

impl From<FfiParseEntry> for ParseEntry {
    fn from(value: FfiParseEntry) -> Self {
        Self {
            name: value.name,
            raw_type: value.raw_type,
            url: value.url,
            ext_flags: value.ext_flags,
            ext_headers: value.ext_headers.into_iter().map(Into::into).collect(),
        }
    }
}

impl From<LiveListEntry> for FfiLiveListEntry {
    fn from(value: LiveListEntry) -> Self {
        Self {
            name: value.name,
            url: value.url,
            epg: value.epg,
        }
    }
}

impl From<FfiLiveListEntry> for LiveListEntry {
    fn from(value: FfiLiveListEntry) -> Self {
        Self {
            name: value.name,
            url: value.url,
            epg: value.epg,
        }
    }
}

impl From<ConfigCandidate> for FfiConfigCandidate {
    fn from(value: ConfigCandidate) -> Self {
        Self {
            source_url: value.source_url,
            kind: value.kind.into(),
            repos: value.repos.into_iter().map(Into::into).collect(),
            sites: value.sites.into_iter().map(Into::into).collect(),
            parses: value.parses.into_iter().map(Into::into).collect(),
            lives: value.lives.into_iter().map(Into::into).collect(),
            spider: value.spider,
            wallpaper: value.wallpaper,
            warnings: value.warnings,
            flags: value.flags,
        }
    }
}

impl From<FfiConfigCandidate> for ConfigCandidate {
    fn from(value: FfiConfigCandidate) -> Self {
        Self {
            source_url: value.source_url,
            kind: value.kind.into(),
            repos: value.repos.into_iter().map(Into::into).collect(),
            sites: value.sites.into_iter().map(Into::into).collect(),
            parses: value.parses.into_iter().map(Into::into).collect(),
            lives: value.lives.into_iter().map(Into::into).collect(),
            spider: value.spider,
            wallpaper: value.wallpaper,
            warnings: value.warnings,
            flags: value.flags,
        }
    }
}

impl From<ConfigRecord> for FfiConfigRecord {
    fn from(value: ConfigRecord) -> Self {
        Self {
            id: value.id,
            name: value.name,
            source_url: value.source_url,
            kind: value.kind.into(),
            active: value.active,
            updated_at_ms: value.updated_at_ms,
            last_error: value.last_error,
        }
    }
}
