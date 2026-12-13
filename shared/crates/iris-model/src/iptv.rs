use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};

use crate::IptvChannelKey;

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct IptvSourceConfig {
    pub source_id: String,
    pub name: String,
    pub playlist_url: String,
    pub epg_url: Option<String>,
    pub enabled: bool,
    pub updated_at_ms: i64,
}

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct IptvChannel {
    pub key: IptvChannelKey,
    pub name: String,
    pub logo_url: Option<String>,
    pub epg_channel_id: Option<String>,
    pub lines: Vec<IptvChannelLine>,
}

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct IptvChannelLine {
    pub line_id: String,
    pub url: String,
    #[serde(default)]
    pub headers: BTreeMap<String, String>,
}

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct IptvSourceSnapshot {
    pub source_id: String,
    pub revision: u64,
    pub fetched_at_ms: i64,
    pub etag: Option<String>,
    pub channels: Vec<IptvChannel>,
    pub epg_urls: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct EpgChannel {
    pub id: String,
    pub display_names: Vec<String>,
    pub icon_url: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct EpgProgramme {
    pub channel_id: String,
    pub title: String,
    pub start_at_ms: i64,
    pub end_at_ms: i64,
    pub description: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct IptvLastChannelRecord {
    pub key: IptvChannelKey,
    pub line_id: String,
    pub snapshot_revision: u64,
    pub confirmed_at_ms: i64,
}
