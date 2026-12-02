use std::sync::Arc;
use std::time::Duration;

use iris_core::{
    CancellationToken, DlnaDeviceInfo, LineProbeStatus, PlatformInfo, PluginInvoker, PluginOp,
    PluginParams, ProbeRecord, ProbeStage, SecureStore,
};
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
pub struct FfiDlnaDevice {
    pub friendly_name: String,
    pub device_type: String,
    pub location: String,
    pub udn: Option<String>,
    pub av_transport_service_id: String,
}

impl From<DlnaDeviceInfo> for FfiDlnaDevice {
    fn from(value: DlnaDeviceInfo) -> Self {
        Self {
            friendly_name: value.friendly_name,
            device_type: value.device_type,
            location: value.location,
            udn: value.udn,
            av_transport_service_id: value.av_transport_service_id,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiPlaybackHealth {
    pub candidate_id: String,
    pub playback_ok: bool,
    pub latency_ms: Option<u32>,
    pub last_checked_ms: i64,
    pub highest_stage: Option<String>,
}

impl From<ProbeRecord> for FfiPlaybackHealth {
    fn from(value: ProbeRecord) -> Self {
        let highest_stage = value.highest_stage().map(|stage| match stage {
            ProbeStage::PlaybackVerified => "playback_verified",
            ProbeStage::ManifestProbeOk => "manifest_probe_ok",
            ProbeStage::ResolveSucceeded => "resolve_succeeded",
            ProbeStage::CatalogReadable => "catalog_readable",
        });
        Self {
            candidate_id: value.candidate_id,
            playback_ok: value.playback_ok,
            latency_ms: value.latency_ms,
            last_checked_ms: value.last_checked_ms,
            highest_stage: highest_stage.map(str::to_owned),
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
    pub danmaku_url: Option<String>,
    pub format_hint_override: Option<String>,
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

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiJarSpiderRequest {
    pub action: String,
    pub plugin_path: String,
    pub class_name: String,
    pub ext: String,
    pub params_json: String,
    pub timeout_ms: u64,
    pub site_key: String,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiJarSpiderResponse {
    pub ok: bool,
    pub payload_json: Option<String>,
    pub error: Option<String>,
}

#[uniffi::export(callback_interface)]
pub trait FfiJarSpiderHost: Send + Sync {
    fn execute(&self, request: FfiJarSpiderRequest) -> FfiJarSpiderResponse;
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

const DEFAULT_JAR_SPIDER_TIMEOUT_MS: u64 = 15_000;

pub(crate) struct FfiJarPluginInvoker {
    pub(crate) host: Arc<dyn FfiJarSpiderHost>,
}

#[iris_core::async_trait]
impl PluginInvoker for FfiJarPluginInvoker {
    async fn call_data(
        &self,
        op: PluginOp,
        plugin_path: Option<&str>,
        class_name: Option<&str>,
        ext: Option<&str>,
        params: PluginParams,
        timeout: Option<Duration>,
        cancel: CancellationToken,
    ) -> Result<String, IrisError> {
        if cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }

        let action = match op {
            PluginOp::Ping => return Ok("pong".to_string()),
            PluginOp::Home => "home",
            PluginOp::List => "list",
            PluginOp::Search => "search",
            PluginOp::Detail => "detail",
            PluginOp::Play => "play",
            other => {
                return Err(IrisError::NotSupported(format!(
                    "unsupported jar spider op '{other}'"
                )));
            }
        };

        let effective_timeout =
            timeout.unwrap_or_else(|| Duration::from_millis(DEFAULT_JAR_SPIDER_TIMEOUT_MS));
        let timeout_ms = u64::try_from(effective_timeout.as_millis())
            .unwrap_or(u64::MAX)
            .max(1);

        let site_key = params
            .get("site_key")
            .or_else(|| params.get("siteKey"))
            .and_then(|v| v.as_str())
            .unwrap_or_default()
            .to_string();

        let request = FfiJarSpiderRequest {
            action: action.to_string(),
            plugin_path: plugin_path.unwrap_or_default().to_string(),
            class_name: class_name.unwrap_or_default().to_string(),
            ext: ext.unwrap_or_default().to_string(),
            params_json: params.to_string(),
            timeout_ms,
            site_key,
        };

        let host = Arc::clone(&self.host);
        let mut join_handle = tokio::task::spawn_blocking(move || host.execute(request));

        let response = tokio::select! {
            biased;
            _ = cancel.cancelled() => {
                join_handle.abort();
                return Err(IrisError::Cancelled);
            }
            _ = tokio::time::sleep(effective_timeout) => {
                join_handle.abort();
                return Err(IrisError::Network(format!(
                    "jar spider '{action}' timed out after {timeout_ms}ms"
                )));
            }
            res = &mut join_handle => {
                res.map_err(|err| {
                    IrisError::Internal(format!("jar spider '{action}' task failed: {err}"))
                })?
            }
        };

        if response.ok {
            Ok(response.payload_json.unwrap_or_default())
        } else {
            let detail = response
                .error
                .filter(|msg| !msg.trim().is_empty())
                .unwrap_or_else(|| format!("jar spider '{action}' failed"));
            Err(IrisError::Internal(detail))
        }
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

impl From<FfiHeaderEntry> for HeaderEntry {
    fn from(value: FfiHeaderEntry) -> Self {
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
            danmaku_url: value.danmaku_url,
            format_hint_override: value.format_hint_override,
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
