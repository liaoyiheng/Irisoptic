use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};

use crate::{LivePlatform, LiveRoomKey, MediaFormatHint};

#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum PopularityKind {
    OnlineViewers,
    Heat,
    Popularity,
    #[default]
    Unknown,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LiveCategory {
    pub id: String,
    pub name: String,
    pub parent_id: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LiveRoomSummary {
    pub key: LiveRoomKey,
    pub title: String,
    pub anchor_name: String,
    #[serde(default)]
    pub anchor_avatar_url: Option<String>,
    pub cover_url: Option<String>,
    pub is_live: bool,
    pub viewer_count: Option<u64>,
    #[serde(default)]
    pub popularity_kind: PopularityKind,
    #[serde(default)]
    pub popularity_label: Option<String>,
    #[serde(default)]
    pub is_replay: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LiveRoomDetail {
    pub room: LiveRoomSummary,
    pub description: Option<String>,
    pub category: Option<LiveCategory>,
    pub qualities: Vec<LiveQualityOption>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LiveQualityOption {
    pub id: String,
    pub label: String,
    pub requires_auth: bool,
}

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LiveStreamCandidate {
    pub quality_id: String,
    pub url: String,
    pub format: MediaFormatHint,
    pub headers: BTreeMap<String, String>,
    pub expires_at_ms: Option<i64>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LiveDanmakuItem {
    pub text: String,
    pub sender: Option<String>,
    pub color_rgb: Option<u32>,
    pub received_at_ms: i64,
    #[serde(default)]
    pub super_chat: Option<LiveSuperChat>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LiveSuperChat {
    pub id: Option<u64>,
    pub uid: Option<u64>,
    pub user: Option<String>,
    pub avatar: Option<String>,
    pub price_cny: Option<f64>,
    pub message: String,
    pub message_jpn: Option<String>,
    pub duration_secs: Option<u64>,
    pub background_color: Option<String>,
    pub background_bottom_color: Option<String>,
    pub start_time_ms: Option<i64>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LiveAccountSummary {
    pub platform: LivePlatform,
    pub account_ref: String,
    pub display_name: String,
    pub authenticated: bool,
}

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LiveQrSession {
    pub platform: LivePlatform,
    pub session_id: String,
    pub qr_url: String,
    pub expires_at_ms: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LiveHistoryRecord {
    pub key: LiveRoomKey,
    pub title: String,
    pub anchor_name: String,
    pub cover_url: Option<String>,
    pub watched_at_ms: i64,
}
