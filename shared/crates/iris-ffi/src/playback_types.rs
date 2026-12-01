use iris_model::{
    DanmakuItem, DanmakuMode, EpisodeItem, FavoriteRecord, PlayLine, PlaybackRecoveryAction,
    PlayerErrorKind, SkipIntroOutro, WatchHistoryRecord,
};

use crate::types::FfiMediaKey;

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiFavoriteRecord {
    pub media_key: FfiMediaKey,
    pub title: String,
    pub poster_url: Option<String>,
    pub remarks: Option<String>,
    pub added_at_ms: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiWatchHistoryRecord {
    pub media_key: FfiMediaKey,
    pub title: String,
    pub poster_url: Option<String>,
    pub line_key: String,
    pub episode_key: String,
    pub episode_name: String,
    pub position_ms: u64,
    pub duration_ms: Option<u64>,
    pub updated_at_ms: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiEpisodeItem {
    pub key: String,
    pub name: String,
    pub token: String,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiPlayLine {
    pub key: String,
    pub name: String,
    pub episodes: Vec<FfiEpisodeItem>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum FfiPlayerErrorKind {
    Network,
    Http { status_code: u16 },
    Format,
    Decode,
    Drm,
    Unauthorized,
    Unknown,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum FfiPlaybackRecoveryAction {
    RetryCurrent,
    SwitchLine {
        line_key: String,
        episode: FfiEpisodeItem,
    },
    PromptSelectEpisode {
        line_key: String,
        reason: String,
    },
    ManualIntervention {
        reason: String,
    },
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiDanmakuMode {
    Scroll,
    Top,
    Bottom,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiDanmakuItem {
    pub time_ms: u64,
    pub mode: FfiDanmakuMode,
    pub color_rgb: u32,
    pub text: String,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiSkipIntroOutro {
    pub intro_ms: u64,
    pub outro_ms: u64,
}

impl From<FavoriteRecord> for FfiFavoriteRecord {
    fn from(value: FavoriteRecord) -> Self {
        Self {
            media_key: value.media_key.into(),
            title: value.title,
            poster_url: value.poster_url,
            remarks: value.remarks,
            added_at_ms: value.added_at_ms,
        }
    }
}

impl From<FfiFavoriteRecord> for FavoriteRecord {
    fn from(value: FfiFavoriteRecord) -> Self {
        Self {
            media_key: value.media_key.into(),
            title: value.title,
            poster_url: value.poster_url,
            remarks: value.remarks,
            added_at_ms: value.added_at_ms,
        }
    }
}

impl From<WatchHistoryRecord> for FfiWatchHistoryRecord {
    fn from(value: WatchHistoryRecord) -> Self {
        Self {
            media_key: value.media_key.into(),
            title: value.title,
            poster_url: value.poster_url,
            line_key: value.line_key,
            episode_key: value.episode_key,
            episode_name: value.episode_name,
            position_ms: value.position_ms,
            duration_ms: value.duration_ms,
            updated_at_ms: value.updated_at_ms,
        }
    }
}

impl From<FfiWatchHistoryRecord> for WatchHistoryRecord {
    fn from(value: FfiWatchHistoryRecord) -> Self {
        Self {
            media_key: value.media_key.into(),
            title: value.title,
            poster_url: value.poster_url,
            line_key: value.line_key,
            episode_key: value.episode_key,
            episode_name: value.episode_name,
            position_ms: value.position_ms,
            duration_ms: value.duration_ms,
            updated_at_ms: value.updated_at_ms,
        }
    }
}

impl From<EpisodeItem> for FfiEpisodeItem {
    fn from(value: EpisodeItem) -> Self {
        Self {
            key: value.key,
            name: value.name,
            token: value.token,
        }
    }
}

impl From<FfiEpisodeItem> for EpisodeItem {
    fn from(value: FfiEpisodeItem) -> Self {
        Self {
            key: value.key,
            name: value.name,
            token: value.token,
        }
    }
}

impl From<PlayLine> for FfiPlayLine {
    fn from(value: PlayLine) -> Self {
        Self {
            key: value.key,
            name: value.name,
            episodes: value.episodes.into_iter().map(Into::into).collect(),
        }
    }
}

impl From<FfiPlayLine> for PlayLine {
    fn from(value: FfiPlayLine) -> Self {
        Self {
            key: value.key,
            name: value.name,
            episodes: value.episodes.into_iter().map(Into::into).collect(),
        }
    }
}

impl From<FfiPlayerErrorKind> for PlayerErrorKind {
    fn from(value: FfiPlayerErrorKind) -> Self {
        match value {
            FfiPlayerErrorKind::Network => Self::Network,
            FfiPlayerErrorKind::Http { status_code } => Self::Http { status_code },
            FfiPlayerErrorKind::Format => Self::Format,
            FfiPlayerErrorKind::Decode => Self::Decode,
            FfiPlayerErrorKind::Drm => Self::Drm,
            FfiPlayerErrorKind::Unauthorized => Self::Unauthorized,
            FfiPlayerErrorKind::Unknown => Self::Unknown,
        }
    }
}

impl From<PlaybackRecoveryAction> for FfiPlaybackRecoveryAction {
    fn from(value: PlaybackRecoveryAction) -> Self {
        match value {
            PlaybackRecoveryAction::RetryCurrent => Self::RetryCurrent,
            PlaybackRecoveryAction::SwitchLine { line_key, episode } => Self::SwitchLine {
                line_key,
                episode: episode.into(),
            },
            PlaybackRecoveryAction::PromptSelectEpisode { line_key, reason } => {
                Self::PromptSelectEpisode { line_key, reason }
            }
            PlaybackRecoveryAction::ManualIntervention { reason } => {
                Self::ManualIntervention { reason }
            }
        }
    }
}

impl From<DanmakuMode> for FfiDanmakuMode {
    fn from(value: DanmakuMode) -> Self {
        match value {
            DanmakuMode::Scroll => Self::Scroll,
            DanmakuMode::Top => Self::Top,
            DanmakuMode::Bottom => Self::Bottom,
        }
    }
}

impl From<DanmakuItem> for FfiDanmakuItem {
    fn from(value: DanmakuItem) -> Self {
        Self {
            time_ms: value.time_ms,
            mode: value.mode.into(),
            color_rgb: value.color_rgb,
            text: value.text,
        }
    }
}

impl From<SkipIntroOutro> for FfiSkipIntroOutro {
    fn from(value: SkipIntroOutro) -> Self {
        Self {
            intro_ms: value.intro_ms,
            outro_ms: value.outro_ms,
        }
    }
}

impl From<FfiSkipIntroOutro> for SkipIntroOutro {
    fn from(value: FfiSkipIntroOutro) -> Self {
        Self {
            intro_ms: value.intro_ms,
            outro_ms: value.outro_ms,
        }
    }
}
