use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};
use thiserror::Error;

mod source_pack;
pub use source_pack::*;
mod tmdb;
pub use tmdb::*;

/// Uniquely identifies a media item across configurations and sites.
#[derive(Debug, Clone, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub struct MediaKey {
    pub config_id: String,
    pub site_key: String,
    pub item_id: String,
}

/// Single HTTP header key-value entry passed to playback engines or network requests.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct HeaderEntry {
    pub name: String,
    pub value: String,
}

/// External subtitle track metadata attached to a resolved play request.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SubtitleTrack {
    pub url: String,
    pub title: Option<String>,
    pub language: Option<String>,
    pub format: Option<String>,
}

/// Resolved playback instruction handed from Rust core to platform players.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PlayRequest {
    pub media_key: MediaKey,
    pub episode_key: String,
    pub line_key: String,
    pub url: String,
    pub headers: Vec<HeaderEntry>,
    pub subtitles: Vec<SubtitleTrack>,
    pub start_position_ms: u64,
    pub format_hint: Option<String>,
    pub request_generation: u64,
    #[serde(default)]
    pub danmaku_url: Option<String>,
    #[serde(default)]
    pub format_hint_override: Option<String>,
}

/// Normalized playback error category reported by platform players.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum PlayerErrorKind {
    Network,
    Http { status_code: u16 },
    Format,
    Decode,
    Drm,
    Unauthorized,
    Unknown,
}

/// Normalized playback lifecycle event emitted by platform players.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum PlayerEvent {
    Preparing,
    Buffering { percent: u8 },
    Playing {
        position_ms: u64,
        duration_ms: Option<u64>,
    },
    Ended,
    Error {
        kind: PlayerErrorKind,
        detail: String,
    },
}

/// Classification of upstream source protocols supported or recognized by Irisoptic.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum SourceProtocol {
    CmsXml,
    CmsJson,
    Type4Http,
    IptvM3u,
    TvboxTxt,
    SpiderJs,
    SpiderJar,
    SpiderPython,
    IrisNative,
    Unsupported,
}

/// High-level document format recognized during configuration import.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum ConfigDocumentKind {
    SubscriptionIndex,
    TvboxConfig,
    IptvM3u,
    TvboxTxt,
    Unsupported,
}

/// Subscription repository entry inside a multi-repo index (`urls[]`).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct RepoEntry {
    pub name: String,
    pub url: String,
}

/// Normalized VOD site descriptor extracted from a configuration.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SiteDescriptor {
    pub key: String,
    pub name: String,
    pub raw_type: i32,
    pub protocol: SourceProtocol,
    pub api: String,
    pub play_url: Option<String>,
    pub ext: Option<String>,
    pub searchable: bool,
    pub quick_search: bool,
    pub filterable: bool,
    pub changeable: bool,
    pub enabled: bool,
    pub support_reason: Option<String>,
    #[serde(default)]
    pub jar: Option<String>,
    #[serde(default)]
    pub player_type: Option<i32>,
    #[serde(default)]
    pub timeout_sec: Option<u32>,
    #[serde(default)]
    pub click: Option<String>,
}

/// Normalized parser entry (`parses[]`).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ParseEntry {
    pub name: String,
    pub raw_type: i32,
    pub url: String,
    #[serde(default)]
    pub ext_flags: Vec<String>,
    #[serde(default)]
    pub ext_headers: Vec<HeaderEntry>,
}

/// Normalized live list entry (`lives[]`).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct LiveListEntry {
    pub name: String,
    pub url: String,
    pub epg: Option<String>,
}

/// Parsed configuration candidate produced before activation.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ConfigCandidate {
    pub source_url: String,
    pub kind: ConfigDocumentKind,
    pub repos: Vec<RepoEntry>,
    pub sites: Vec<SiteDescriptor>,
    pub parses: Vec<ParseEntry>,
    pub lives: Vec<LiveListEntry>,
    pub spider: Option<String>,
    pub wallpaper: Option<String>,
    pub warnings: Vec<String>,
    #[serde(default)]
    pub flags: Vec<String>,
}

/// Stored configuration record metadata.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ConfigRecord {
    pub id: String,
    pub name: String,
    pub source_url: String,
    pub kind: ConfigDocumentKind,
    pub active: bool,
    pub updated_at_ms: i64,
    pub last_error: Option<String>,
}

/// Category entry returned by a site's home endpoint.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct CategoryItem {
    pub id: String,
    pub name: String,
}

/// Single selectable filter option (display label + raw upstream value).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct FilterOption {
    pub label: String,
    pub value: String,
}

/// Named filter group belonging to a category.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct FilterGroup {
    pub key: String,
    pub name: String,
    pub options: Vec<FilterOption>,
}

/// Compact media card shown in home recommendations, category grids, and search results.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct MediaCard {
    pub media_key: MediaKey,
    pub title: String,
    pub poster_url: Option<String>,
    pub remarks: Option<String>,
    pub year: Option<String>,
    pub is_folder: bool,
    #[serde(default)]
    pub backdrop_url: Option<String>,
    #[serde(default)]
    pub synopsis: Option<String>,
}

/// Site home payload.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SiteHomeData {
    pub categories: Vec<CategoryItem>,
    pub filters: BTreeMap<String, Vec<FilterGroup>>,
    pub recommendations: Vec<MediaCard>,
}

/// Paginated media list response.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct MediaPage {
    pub page: u32,
    pub page_count: Option<u32>,
    pub items: Vec<MediaCard>,
}

/// Single episode inside a playback line.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct EpisodeItem {
    pub key: String,
    pub name: String,
    pub token: String,
}

/// Playback line containing ordered episodes.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PlayLine {
    pub key: String,
    pub name: String,
    pub episodes: Vec<EpisodeItem>,
}

/// Full VOD detail payload.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct MediaDetail {
    pub media_key: MediaKey,
    pub title: String,
    pub poster_url: Option<String>,
    pub remarks: Option<String>,
    pub year: Option<String>,
    pub area: Option<String>,
    pub actors: Option<String>,
    pub director: Option<String>,
    pub description: Option<String>,
    pub lines: Vec<PlayLine>,
    #[serde(default)]
    pub backdrop_url: Option<String>,
}

/// Outcome of resolving a single episode token before playback.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum ResolveOutcome {
    Direct(PlayRequest),
    NeedsParser {
        raw_url: String,
        headers: Vec<HeaderEntry>,
    },
    Unsupported {
        reason: String,
    },
}

/// Per-site search status emitted during multi-site search.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum SiteSearchStatus {
    Searching,
    Results(MediaPage),
    Empty,
    Failed(String),
    Cancelled,
}

/// Favorite entry persisted in SQLite.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct FavoriteRecord {
    pub media_key: MediaKey,
    pub title: String,
    pub poster_url: Option<String>,
    pub remarks: Option<String>,
    pub added_at_ms: i64,
}

/// Watch history / resume entry persisted in SQLite (never stores temporary URLs).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct WatchHistoryRecord {
    pub media_key: MediaKey,
    pub title: String,
    pub poster_url: Option<String>,
    pub line_key: String,
    pub episode_key: String,
    pub episode_name: String,
    pub position_ms: u64,
    pub duration_ms: Option<u64>,
    pub updated_at_ms: i64,
}

/// Normalized IPTV channel stream candidate.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct LiveStreamCandidate {
    pub url: String,
    pub headers: Vec<HeaderEntry>,
}

/// Normalized IPTV channel inside a group.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct LiveChannel {
    pub name: String,
    pub tvg_id: Option<String>,
    pub logo_url: Option<String>,
    pub streams: Vec<LiveStreamCandidate>,
}

/// Normalized IPTV channel group.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct LiveGroup {
    pub name: String,
    pub channels: Vec<LiveChannel>,
}

/// Display mode of a danmaku comment.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum DanmakuMode {
    Scroll,
    Top,
    Bottom,
}

/// Normalized single danmaku comment item.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct DanmakuItem {
    pub time_ms: u64,
    pub mode: DanmakuMode,
    pub color_rgb: u32,
    pub text: String,
}

/// Per-media intro/outro skip configuration in milliseconds.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SkipIntroOutro {
    pub intro_ms: u64,
    pub outro_ms: u64,
}

/// Recovery decision returned by playback coordinator when a stream fails.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum PlaybackRecoveryAction {
    RetryCurrent,
    SwitchLine {
        line_key: String,
        episode: EpisodeItem,
    },
    PromptSelectEpisode {
        line_key: String,
        reason: String,
    },
    ManualIntervention {
        reason: String,
    },
}

/// Home screen recommendation source mode persisted in settings.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum HomeRecommendMode {
    #[default]
    Tmdb,
    Off,
}

impl HomeRecommendMode {
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Tmdb => "tmdb",
            Self::Off => "off",
        }
    }

    pub fn parse(raw: &str) -> Result<Self, IrisError> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "tmdb" | "douban" | "site" => Ok(Self::Tmdb),
            "off" => Ok(Self::Off),
            other => Err(IrisError::InvalidInput(format!(
                "invalid home_recommend_mode '{other}', expected one of: tmdb, off"
            ))),
        }
    }
}

/// Shared domain error returned by core APIs.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Error)]
pub enum IrisError {
    #[error("invalid input: {0}")]
    InvalidInput(String),
    #[error("not supported: {0}")]
    NotSupported(String),
    #[error("network error: {0}")]
    Network(String),
    #[error("parse error: {0}")]
    Parse(String),
    #[error("storage error: {0}")]
    Storage(String),
    #[error("operation cancelled")]
    Cancelled,
    #[error("internal error: {0}")]
    Internal(String),
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn play_request_serde_roundtrip() {
        let request = PlayRequest {
            media_key: MediaKey {
                config_id: "cfg-1".to_string(),
                site_key: "site-a".to_string(),
                item_id: "item-42".to_string(),
            },
            episode_key: "ep-1".to_string(),
            line_key: "line-main".to_string(),
            url: "https://stream.example.invalid/video/index.m3u8".to_string(),
            headers: vec![HeaderEntry {
                name: "User-Agent".to_string(),
                value: "Irisoptic/0.1.0".to_string(),
            }],
            subtitles: vec![SubtitleTrack {
                url: "https://stream.example.invalid/sub/zh.vtt".to_string(),
                title: Some("Chinese".to_string()),
                language: Some("zh".to_string()),
                format: Some("vtt".to_string()),
            }],
            start_position_ms: 12_500,
            format_hint: Some("hls".to_string()),
            request_generation: 3,
            danmaku_url: Some("https://dm.example.invalid/1.xml".to_string()),
            format_hint_override: Some("mp4".to_string()),
        };

        let json = serde_json::to_string(&request).expect("serialize play request");
        let decoded: PlayRequest = serde_json::from_str(&json).expect("deserialize play request");
        assert_eq!(decoded, request);
    }

    #[test]
    fn wave1_added_fields_deserialize_with_defaults_from_legacy_json() {
        let legacy_card = r#"{
            "media_key":{"config_id":"c","site_key":"s","item_id":"1"},
            "title":"Demo","poster_url":null,"remarks":null,"year":null,"is_folder":false
        }"#;
        let card: MediaCard = serde_json::from_str(legacy_card).expect("legacy MediaCard");
        assert_eq!(card.backdrop_url, None);
        assert_eq!(card.synopsis, None);

        let legacy_site = r#"{
            "key":"k","name":"n","raw_type":1,"protocol":"CmsJson","api":"https://a.test",
            "play_url":null,"ext":null,"searchable":true,"quick_search":false,
            "filterable":true,"changeable":true,"enabled":true,"support_reason":null
        }"#;
        let site: SiteDescriptor = serde_json::from_str(legacy_site).expect("legacy SiteDescriptor");
        assert_eq!(site.jar, None);
        assert_eq!(site.player_type, None);
        assert_eq!(site.timeout_sec, None);
        assert_eq!(site.click, None);
    }

    #[test]
    fn player_event_and_error_serde_roundtrip() {
        let event = PlayerEvent::Error {
            kind: PlayerErrorKind::Http { status_code: 403 },
            detail: "forbidden".to_string(),
        };
        let json = serde_json::to_string(&event).expect("serialize player event");
        let decoded: PlayerEvent = serde_json::from_str(&json).expect("deserialize player event");
        assert_eq!(decoded, event);

        let err = IrisError::InvalidInput("empty url".to_string());
        let err_json = serde_json::to_string(&err).expect("serialize error");
        let err_decoded: IrisError = serde_json::from_str(&err_json).expect("deserialize error");
        assert_eq!(err_decoded, err);
    }

    #[test]
    fn danmaku_skip_and_recovery_serde_roundtrip() {
        let dm = DanmakuItem {
            time_ms: 2500,
            mode: DanmakuMode::Top,
            color_rgb: 0xFF00AA,
            text: "hello".to_string(),
        };
        let dm_json = serde_json::to_string(&dm).expect("serialize danmaku");
        let dm_decoded: DanmakuItem = serde_json::from_str(&dm_json).expect("deserialize danmaku");
        assert_eq!(dm_decoded, dm);

        let skip = SkipIntroOutro {
            intro_ms: 90_000,
            outro_ms: 120_000,
        };
        let skip_json = serde_json::to_string(&skip).expect("serialize skip");
        let skip_decoded: SkipIntroOutro =
            serde_json::from_str(&skip_json).expect("deserialize skip");
        assert_eq!(skip_decoded, skip);

        let action = PlaybackRecoveryAction::SwitchLine {
            line_key: "B".to_string(),
            episode: EpisodeItem {
                key: "B#1".to_string(),
                name: "第2集".to_string(),
                token: "b02".to_string(),
            },
        };
        let action_json = serde_json::to_string(&action).expect("serialize recovery action");
        let action_decoded: PlaybackRecoveryAction =
            serde_json::from_str(&action_json).expect("deserialize recovery action");
        assert_eq!(action_decoded, action);
    }

    #[test]
    fn home_recommend_mode_and_tmdb_models_roundtrip() {
        assert_eq!(HomeRecommendMode::default(), HomeRecommendMode::Tmdb);
        assert_eq!(HomeRecommendMode::Tmdb.as_str(), "tmdb");
        assert_eq!(HomeRecommendMode::Off.as_str(), "off");
        assert_eq!(HomeRecommendMode::parse("tmdb").unwrap(), HomeRecommendMode::Tmdb);
        assert_eq!(HomeRecommendMode::parse("douban").unwrap(), HomeRecommendMode::Tmdb);
        assert_eq!(HomeRecommendMode::parse("site").unwrap(), HomeRecommendMode::Tmdb);
        assert_eq!(HomeRecommendMode::parse("OFF").unwrap(), HomeRecommendMode::Off);
        assert!(HomeRecommendMode::parse("unknown").is_err());

        let cfg: TmdbConfig = serde_json::from_str(r#"{"api_key":"k1"}"#).unwrap();
        assert_eq!(cfg.api_key, "k1");
        assert_eq!(cfg.region, "CN");
        assert_eq!(cfg.language, "zh-CN");

        let detail = TmdbDetail {
            media_type: "movie".to_string(),
            tmdb_id: 550,
            item_id: "movie:550".to_string(),
            title: "搏击俱乐部".to_string(),
            vote_average: 8.4,
            ..Default::default()
        };
        let json = serde_json::to_string(&detail).unwrap();
        let decoded: TmdbDetail = serde_json::from_str(&json).unwrap();
        assert_eq!(decoded, detail);
    }
}
