use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};

use crate::{IrisError, PanId, SearchCard, VodPackIdentity};

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SourcePackManifest {
    pub pack_id: String,
    pub name: String,
    pub version: String,
    #[serde(default)]
    pub requires: Vec<String>,
    #[serde(default)]
    pub host_api_version: Option<u32>,
    #[serde(default)]
    pub published_at: Option<String>,
    #[serde(default)]
    pub release_notes: Option<String>,
    pub bundle: BundleArtifact,
    pub sites_config: SitesConfigArtifact,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct BundleArtifact {
    pub url: String,
    pub sha256: String,
    pub size: u64,
    #[serde(default)]
    pub md5: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SitesConfigArtifact {
    pub url: String,
    pub sha256: String,
    pub version: String,
    #[serde(default)]
    pub md5: Option<String>,
    #[serde(default)]
    pub size: Option<u64>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SourceSite {
    #[serde(default, deserialize_with = "site_tier")]
    pub tier: Option<u8>,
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
    #[serde(alias = "requiredPans")]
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

fn default_title_tier() -> u8 {
    4
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SiteSearchItem {
    #[serde(flatten)]
    pub card: SearchCard,
    #[serde(default = "default_title_tier", rename = "titleTier")]
    pub title_tier: u8,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(
    tag = "type",
    rename_all = "camelCase",
    rename_all_fields = "camelCase"
)]
pub enum SiteSearchEvent {
    SiteFinished {
        #[serde(default, deserialize_with = "site_tier")]
        tier: Option<u8>,
        request_id: u64,
        site_key: String,
        #[serde(default, rename = "siteGroup")]
        site_group: String,
        #[serde(default = "default_title_tier", rename = "bestTier")]
        best_tier: u8,
        arrival_seq: u64,
        status: SiteSearchStatus,
        elapsed_ms: Option<u64>,
        items: Vec<SiteSearchItem>,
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

fn site_tier<'de, D: serde::Deserializer<'de>>(d: D) -> Result<Option<u8>, D::Error> {
    Ok(Option::<u8>::deserialize(d)?.filter(|tier| (1..=4).contains(tier)))
}

/// Shared by source scripts, native pan playback and iris-net.
pub fn source_redirect_allowed_domains(url: &url::Url, preserve_on_redirect: bool) -> Vec<String> {
    let Some(host) = url.host_str() else {
        return Vec::new();
    };
    for domains in [
        &["quark.cn"][..],
        &["uc.cn"],
        &["baidu.com", "baidupcs.com"],
        &["alipan.com", "aliyundrive.com", "aliyundrive.net"],
        &["115.com", "115cdn.net", "115cdn.com", "115vod.com"],
        &["189.cn", "ctyunxs.cn"],
        &["123pan.com", "123pan.cn", "cjjd19.com"],
        &["139.com"],
        &["xunlei.com"],
        &["guangyapan.com"],
    ] {
        if domains.iter().any(|suffix| {
            host == *suffix
                || host
                    .strip_suffix(suffix)
                    .is_some_and(|prefix| prefix.ends_with('.'))
        }) {
            return domains.iter().map(|domain| format!("*.{domain}")).collect();
        }
    }
    if !preserve_on_redirect {
        return Vec::new();
    }
    let mut domains = vec![host.to_owned()];
    if let Some(url::Host::Domain(domain)) = url.host() {
        if let Some(root) = redirect_root(domain.trim_end_matches('.')) {
            domains.push(format!("*.{root}"));
        }
    }
    domains
}

fn redirect_root(domain: &str) -> Option<&str> {
    let mut labels = domain.rsplit('.');
    let tld = labels.next()?;
    let name = labels.next()?;
    let compound = tld.len() == 2
        && matches!(
            name,
            "ac" | "co"
                | "com"
                | "edu"
                | "go"
                | "gov"
                | "mil"
                | "ne"
                | "net"
                | "or"
                | "org"
                | "sch"
        );
    let mut len = tld.len() + 1 + name.len();
    if compound {
        len += 1 + labels.next()?.len();
    }
    Some(&domain[domain.len() - len..])
}

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SourcePlayResult {
    #[serde(default)]
    pub needs_proxy: bool,
    #[serde(default)]
    pub parse: u8,
    pub url: String,
    #[serde(default)]
    pub format: Option<String>,
    #[serde(default)]
    pub header: BTreeMap<String, String>,
    #[serde(default)]
    pub streams: Vec<SourcePlayStream>,
}

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SourcePlayStream {
    pub quality: String,
    pub label: String,
    pub url: String,
    #[serde(default)]
    pub format: Option<String>,
    #[serde(default)]
    pub needs_header: bool,
    #[serde(default)]
    pub adaptive: bool,
}

#[cfg(test)]
#[path = "v13_tests.rs"]
mod v13_tests;
