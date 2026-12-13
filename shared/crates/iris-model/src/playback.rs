use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};

use crate::MediaKey;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum PlaybackScene {
    Vod,
    PlatformLive,
    Iptv,
}

#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum PlaybackPhase {
    #[default]
    Idle,
    Resolving,
    Connecting,
    Buffering,
    WaitingFirstFrame,
    Playing,
    Paused,
    Ended,
    Failed,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SeekWindow {
    pub start_ms: u64,
    pub end_ms: u64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum DeliveryMode {
    Direct,
    LoopbackProxy,
    LanRelay,
    LocalFile,
}

#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum MediaFormatHint {
    #[default]
    Auto,
    Hls,
    Dash,
    Mp4,
    Flv,
    MpegTs,
    Mkv,
    Y4m,
    Audio,
}

#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum SpeedSource {
    #[default]
    Unknown,
    Engine,
    Proxy,
}

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SubtitleTrackSpec {
    pub uri: String,
    pub language: Option<String>,
    pub label: Option<String>,
    pub mime_type: Option<String>,
}

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MediaStreamOption {
    pub quality: String,
    pub label: String,
    pub url: String,
    #[serde(default)]
    pub format: MediaFormatHint,
    #[serde(default)]
    pub adaptive: bool,
}

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PlayRequest {
    pub request_id: u64,
    pub scene: PlaybackScene,
    pub target_key: String,
    pub media_key: Option<MediaKey>,
    pub line_key: Option<String>,
    pub episode_key: Option<String>,
    pub delivery: DeliveryMode,
    pub engine_uri: String,
    pub engine_headers: BTreeMap<String, String>,
    pub format_hint: MediaFormatHint,
    pub start_position_ms: u64,
    pub subtitles: Vec<SubtitleTrackSpec>,
    pub proxy_task_id: Option<String>,
}

#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PlaybackStats {
    pub video_width: Option<u32>,
    pub video_height: Option<u32>,
    pub video_codec: Option<String>,
    pub audio_codec: Option<String>,
    pub fps: Option<f64>,
    pub hw_decode: Option<bool>,
    pub buffered_duration_ms: Option<u64>,
    pub download_bytes_per_sec: Option<u64>,
    pub download_speed_source: SpeedSource,
    pub media_bitrate_bps: Option<u64>,
    pub is_local_file: bool,
}

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PlaybackCapabilities {
    pub seek_window: Option<SeekWindow>,
    pub can_pause: bool,
    pub can_change_speed: bool,
    pub can_select_subtitles: bool,
    pub can_cast: bool,
}

#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum CastState {
    #[default]
    Idle,
    Discovering,
    Connecting,
    Playing,
    Paused,
    Disconnected,
    Failed,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CastDeviceInfo {
    pub id: String,
    pub name: String,
    pub supports_seek: bool,
}
