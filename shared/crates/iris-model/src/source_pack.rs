use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};

use crate::{IrisError, MediaFormatHint, MediaStreamOption, PanId, SearchCard, VodPackIdentity};

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SourcePackManifest {
    pub pack_id: String,
    pub name: String,
    pub version: String,
    #[serde(default)]
    pub requires: Vec<String>,
    pub bundle: BundleArtifact,
    pub sites_config: SitesConfigArtifact,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct BundleArtifact {
    pub url: String,
    pub sha256: String,
    pub size: u64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SitesConfigArtifact {
    pub url: String,
    pub sha256: String,
    pub version: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SourceSite {
    pub key: String,
    pub name: String,
    #[serde(default)]
    pub searchable: bool,
    #[serde(default)]
    pub quick_search: bool,
    #[serde(default)]
    pub filterable: bool,
    #[serde(default)]
    pub iris_meta: SourceSiteMeta,
    #[serde(default)]
    pub capabilities: SourceSiteCapabilities,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct SourceSiteMeta {
    pub group: Option<String>,
    pub enabled: bool,
    pub pan_dependencies: Vec<PanId>,
}

impl Default for SourceSiteMeta {
    fn default() -> Self {
        Self {
            group: None,
            enabled: true,
            pan_dependencies: Vec::new(),
        }
    }
}

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct SourceSiteCapabilities {
    pub search: Option<bool>,
    pub detail: Option<bool>,
    pub play: Option<bool>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "state", rename_all = "camelCase")]
pub enum SourcePackStatus {
    NotInstalled,
    Ready {
        identity: VodPackIdentity,
        version: String,
    },
    Failed {
        error: IrisError,
    },
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum SearchMode {
    Tmdb,
    Bangumi,
    Sources,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "status", rename_all = "camelCase")]
pub enum SiteSearchStatus {
    Ready,
    Empty,
    Failed { error: IrisError },
    TimedOut,
    Cancelled,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(
    tag = "type",
    rename_all = "camelCase",
    rename_all_fields = "camelCase"
)]
pub enum SiteSearchEvent {
    SiteFinished {
        request_id: u64,
        site_key: String,
        arrival_seq: u64,
        status: SiteSearchStatus,
        elapsed_ms: Option<u64>,
        items: Vec<SearchCard>,
        page_count: Option<u32>,
    },
    SearchFinished {
        request_id: u64,
        outcome: SearchOutcome,
    },
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum SearchOutcome {
    Ready,
    Empty,
    Partial,
    Failed,
    Cancelled,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RankedSearchHit {
    pub card: SearchCard,
    pub title_tier: u8,
    pub arrival_seq: u64,
    pub item_index: usize,
}

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SourcePlayResult {
    pub parse: u8,
    pub url: String,
    #[serde(default)]
    pub format: MediaFormatHint,
    #[serde(default)]
    pub header: BTreeMap<String, String>,
    #[serde(default)]
    pub streams: Vec<MediaStreamOption>,
}
