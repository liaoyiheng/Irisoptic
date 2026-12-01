use iris_core::{LineProbeStatus, PlatformInfo, SecureStore};
use iris_model::{HeaderEntry, IrisError, MediaKey, PlayRequest, SourceProtocol, SubtitleTrack};

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiLineProbeStatus {
    pub line_key: String,
    pub line_name: String,
    pub status: String,
    pub latency_ms: Option<u64>,
    pub reason: Option<String>,
}

impl From<LineProbeStatus> for FfiLineProbeStatus {
    fn from(value: LineProbeStatus) -> Self {
        Self {
            line_key: value.line_key,
            line_name: value.line_name,
            status: value.status,
            latency_ms: value.latency_ms,
            reason: value.reason,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiMediaKey {
    pub config_id: String,
    pub site_key: String,
    pub item_id: String,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiHeaderEntry {
    pub name: String,
    pub value: String,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiSubtitleTrack {
    pub url: String,
    pub title: Option<String>,
    pub language: Option<String>,
    pub format: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiPlayRequest {
    pub media_key: FfiMediaKey,
    pub episode_key: String,
    pub line_key: String,
    pub url: String,
    pub headers: Vec<FfiHeaderEntry>,
    pub subtitles: Vec<FfiSubtitleTrack>,
    pub start_position_ms: u64,
    pub format_hint: Option<String>,
    pub request_generation: u64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiSourceProtocol {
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

#[derive(Debug, Clone, PartialEq, Eq, thiserror::Error, uniffi::Error)]
pub enum FfiError {
    #[error("invalid input: {detail}")]
    InvalidInput { detail: String },
    #[error("not supported: {detail}")]
    NotSupported { detail: String },
    #[error("network error: {detail}")]
    Network { detail: String },
    #[error("parse error: {detail}")]
    Parse { detail: String },
    #[error("storage error: {detail}")]
    Storage { detail: String },
    #[error("operation cancelled")]
    Cancelled,
    #[error("internal error: {detail}")]
    Internal { detail: String },
}

#[uniffi::export(callback_interface)]
pub trait FfiPlatformInfo: Send + Sync {
    fn platform_name(&self) -> String;
    fn supports_jar_spider(&self) -> bool;
}

#[uniffi::export(callback_interface)]
pub trait FfiSecureStore: Send + Sync {
    fn get(&self, key: String) -> Result<Option<String>, FfiError>;
    fn set(&self, key: String, value: String) -> Result<(), FfiError>;
    fn delete(&self, key: String) -> Result<(), FfiError>;
}

pub(crate) struct PlatformInfoAdapter(pub(crate) Box<dyn FfiPlatformInfo>);

impl PlatformInfo for PlatformInfoAdapter {
    fn platform_name(&self) -> String {
        self.0.platform_name()
    }

    fn supports_jar_spider(&self) -> bool {
        self.0.supports_jar_spider()
    }
}

pub(crate) struct SecureStoreAdapter(pub(crate) Box<dyn FfiSecureStore>);

impl SecureStore for SecureStoreAdapter {
    fn get(&self, key: &str) -> Result<Option<String>, IrisError> {
        self.0.get(key.to_string()).map_err(Into::into)
    }

    fn set(&self, key: &str, value: &str) -> Result<(), IrisError> {
        self.0
            .set(key.to_string(), value.to_string())
            .map_err(Into::into)
    }

    fn delete(&self, key: &str) -> Result<(), IrisError> {
        self.0.delete(key.to_string()).map_err(Into::into)
    }
}

impl From<FfiMediaKey> for MediaKey {
    fn from(value: FfiMediaKey) -> Self {
        Self {
            config_id: value.config_id,
            site_key: value.site_key,
            item_id: value.item_id,
        }
    }
}

impl From<MediaKey> for FfiMediaKey {
    fn from(value: MediaKey) -> Self {
        Self {
            config_id: value.config_id,
            site_key: value.site_key,
            item_id: value.item_id,
        }
    }
}

impl From<HeaderEntry> for FfiHeaderEntry {
    fn from(value: HeaderEntry) -> Self {
        Self {
            name: value.name,
            value: value.value,
        }
    }
}

impl From<SubtitleTrack> for FfiSubtitleTrack {
    fn from(value: SubtitleTrack) -> Self {
        Self {
            url: value.url,
            title: value.title,
            language: value.language,
            format: value.format,
        }
    }
}

impl From<PlayRequest> for FfiPlayRequest {
    fn from(value: PlayRequest) -> Self {
        Self {
            media_key: value.media_key.into(),
            episode_key: value.episode_key,
            line_key: value.line_key,
            url: value.url,
            headers: value.headers.into_iter().map(Into::into).collect(),
            subtitles: value.subtitles.into_iter().map(Into::into).collect(),
            start_position_ms: value.start_position_ms,
            format_hint: value.format_hint,
            request_generation: value.request_generation,
        }
    }
}

impl From<SourceProtocol> for FfiSourceProtocol {
    fn from(value: SourceProtocol) -> Self {
        match value {
            SourceProtocol::CmsXml => Self::CmsXml,
            SourceProtocol::CmsJson => Self::CmsJson,
            SourceProtocol::Type4Http => Self::Type4Http,
            SourceProtocol::IptvM3u => Self::IptvM3u,
            SourceProtocol::TvboxTxt => Self::TvboxTxt,
            SourceProtocol::SpiderJs => Self::SpiderJs,
            SourceProtocol::SpiderJar => Self::SpiderJar,
            SourceProtocol::SpiderPython => Self::SpiderPython,
            SourceProtocol::IrisNative => Self::IrisNative,
            SourceProtocol::Unsupported => Self::Unsupported,
        }
    }
}

impl From<FfiSourceProtocol> for SourceProtocol {
    fn from(value: FfiSourceProtocol) -> Self {
        match value {
            FfiSourceProtocol::CmsXml => Self::CmsXml,
            FfiSourceProtocol::CmsJson => Self::CmsJson,
            FfiSourceProtocol::Type4Http => Self::Type4Http,
            FfiSourceProtocol::IptvM3u => Self::IptvM3u,
            FfiSourceProtocol::TvboxTxt => Self::TvboxTxt,
            FfiSourceProtocol::SpiderJs => Self::SpiderJs,
            FfiSourceProtocol::SpiderJar => Self::SpiderJar,
            FfiSourceProtocol::SpiderPython => Self::SpiderPython,
            FfiSourceProtocol::IrisNative => Self::IrisNative,
            FfiSourceProtocol::Unsupported => Self::Unsupported,
        }
    }
}

impl From<IrisError> for FfiError {
    fn from(value: IrisError) -> Self {
        match value {
            IrisError::InvalidInput(detail) => Self::InvalidInput { detail },
            IrisError::NotSupported(detail) => Self::NotSupported { detail },
            IrisError::Network(detail) => Self::Network { detail },
            IrisError::Parse(detail) => Self::Parse { detail },
            IrisError::Storage(detail) => Self::Storage { detail },
            IrisError::Cancelled => Self::Cancelled,
            IrisError::Internal(detail) => Self::Internal { detail },
        }
    }
}

impl From<FfiError> for IrisError {
    fn from(value: FfiError) -> Self {
        match value {
            FfiError::InvalidInput { detail } => Self::InvalidInput(detail),
            FfiError::NotSupported { detail } => Self::NotSupported(detail),
            FfiError::Network { detail } => Self::Network(detail),
            FfiError::Parse { detail } => Self::Parse(detail),
            FfiError::Storage { detail } => Self::Storage(detail),
            FfiError::Cancelled => Self::Cancelled,
            FfiError::Internal { detail } => Self::Internal(detail),
        }
    }
}
