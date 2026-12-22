use std::collections::BTreeMap;
use std::fmt;
use std::time::{SystemTime, UNIX_EPOCH};

use base64::Engine;
use base64::engine::general_purpose::{URL_SAFE, URL_SAFE_NO_PAD};
use iris_model::{ErrorCode, HttpFetcher, HttpMethod, HttpRequest};

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HeaderEntry {
    pub name: String,
    pub value: String,
}
use serde::{Deserialize, Serialize};
use tokio_util::sync::CancellationToken;

use crate::detect::parse_share_url;

/// Canonical cloud-drive IDs in display order.
pub const ALL_PAN_IDS: &[&str] = &[
    "quark", "uc", "aliyun", "baidu", "p115", "p189", "p123", "p139", "xunlei", "guangya",
];

/// Temp folder name created/managed inside user's cloud drive during playback save.
pub const TEMP_DIR_NAME: &str = "IrisopticTemp";

/// Prefix for native iris-pan episode tokens stored in `EpisodeItem.key` / `play_url`.
pub const PAN_TOKEN_PREFIX: &str = "iris-pan:";

const DEFAULT_HTTP_TIMEOUT_MS: u64 = 20_000;

/// Structured error returned by cloud-drive drivers and `PanEngine`.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum PanError {
    AuthRequired { pan: String, message: String },
    AuthExpired { pan: String, message: String },
    QuotaFull { pan: String, message: String },
    SharePasswordRequired { pan: String, message: String },
    ShareInvalid { pan: String, message: String },
    PermissionDenied { pan: String, message: String },
    Network { pan: String, message: String },
    Unsupported { pan: String, message: String },
    Cancelled,
}

impl PanError {
    /// Maps this error into the model-level `ErrorCode`.
    pub fn error_code(&self) -> ErrorCode {
        match self {
            Self::AuthRequired { .. } => ErrorCode::PanAuthRequired,
            Self::AuthExpired { .. } => ErrorCode::PanAuthExpired,
            Self::QuotaFull { .. } => ErrorCode::PanQuotaFull,
            Self::SharePasswordRequired { .. } => ErrorCode::SharePasswordRequired,
            Self::ShareInvalid { .. } => ErrorCode::ShareInvalid,
            Self::PermissionDenied { .. } => ErrorCode::PanPermissionDenied,
            Self::Network { .. } => ErrorCode::Network,
            Self::Unsupported { .. } => ErrorCode::SiteUnavailable,
            Self::Cancelled => ErrorCode::Cancelled,
        }
    }

    /// Returns the associated cloud-drive ID, if any.
    pub fn pan(&self) -> Option<&str> {
        match self {
            Self::AuthRequired { pan, .. }
            | Self::AuthExpired { pan, .. }
            | Self::QuotaFull { pan, .. }
            | Self::SharePasswordRequired { pan, .. }
            | Self::ShareInvalid { pan, .. }
            | Self::PermissionDenied { pan, .. }
            | Self::Network { pan, .. }
            | Self::Unsupported { pan, .. } => Some(pan.as_str()),
            Self::Cancelled => None,
        }
    }

    /// Returns the human-readable error message.
    pub fn message(&self) -> &str {
        match self {
            Self::AuthRequired { message, .. }
            | Self::AuthExpired { message, .. }
            | Self::QuotaFull { message, .. }
            | Self::SharePasswordRequired { message, .. }
            | Self::ShareInvalid { message, .. }
            | Self::PermissionDenied { message, .. }
            | Self::Network { message, .. }
            | Self::Unsupported { message, .. } => message.as_str(),
            Self::Cancelled => "请求已取消",
        }
    }
}

impl fmt::Display for PanError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self.pan() {
            Some(pan) => write!(f, "[{pan}] {}", self.message()),
            None => write!(f, "{}", self.message()),
        }
    }
}

impl std::error::Error for PanError {}

/// Parsed reference to a cloud-drive share link.
#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PanShareRef {
    pub pan: String,
    pub share_id: String,
    #[serde(default)]
    pub pwd: Option<String>,
    #[serde(default)]
    pub raw_url: String,
}

/// Entry inside a cloud-drive share directory.
#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PanShareFile {
    pub fid: String,
    pub name: String,
    pub is_dir: bool,
    #[serde(default)]
    pub size: u64,
    #[serde(default)]
    pub fid_token: Option<String>,
    #[serde(default)]
    pub pdir_fid: Option<String>,
    /// Driver-specific opaque metadata (e.g., share_id_num, extra tokens).
    #[serde(default)]
    pub extra: BTreeMap<String, String>,
}

/// Payload encoded inside `iris-pan:<base64url>` episode tokens.
#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PanEpisodeToken {
    pub pan: String,
    #[serde(alias = "shareId")]
    pub share_id: String,
    #[serde(default)]
    pub pwd: Option<String>,
    #[serde(default)]
    pub fid: Option<String>,
    #[serde(default)]
    pub name: Option<String>,
    #[serde(default)]
    pub size: u64,
    #[serde(default, alias = "fidToken")]
    pub fid_token: Option<String>,
    #[serde(default, alias = "pdirFid")]
    pub pdir_fid: Option<String>,
    #[serde(default)]
    pub extra: BTreeMap<String, String>,
}

/// A single resolved stream candidate (original or transcoded HLS/MP4).
#[derive(Clone, PartialEq, Eq)]
pub struct PanResolvedStream {
    /// Canonical quality key: `"original"`, `"4k"`, `"1080p"`, `"720p"`, `"480p"`, `"360p"`.
    pub quality: String,
    /// User-facing label: `"原画"`, `"4K"`, `"超清 1080P"`, `"高清 720P"`, `"流畅 480P"`.
    pub label: String,
    pub url: String,
    pub headers: Vec<HeaderEntry>,
    /// `"mp4"`, `"mkv"`, `"hls"`, etc.
    pub format: Option<String>,
    pub adaptive: bool,
    /// Whether this stream should be routed through `StreamProxyServer`.
    pub needs_proxy: bool,
    pub ttl_seconds: u64,
}

/// Result returned by a driver's `resolve_play`.
#[derive(Clone, PartialEq, Eq)]
pub struct PanPlayResolved {
    pub pan: String,
    pub streams: Vec<PanResolvedStream>,
    pub updated_creds: Option<BTreeMap<String, String>>,
}

/// Result returned by a driver's `verify`.
#[derive(Clone, PartialEq, Eq)]
pub struct PanVerifyOutcome {
    pub nickname: Option<String>,
    pub updated_creds: Option<BTreeMap<String, String>>,
}

/// Result returned by a driver's `list_share`.
#[derive(Clone, PartialEq, Eq)]
pub struct PanShareListOutcome {
    pub files: Vec<PanShareFile>,
    pub next_cursor: Option<String>,
    pub updated_creds: Option<BTreeMap<String, String>>,
}

/// Runtime context passed into every `PanDriver` method.
pub struct PanContext<'a> {
    pub fetcher: &'a dyn HttpFetcher,
    pub creds: &'a BTreeMap<String, String>,
    pub cancel: CancellationToken,
    pub(crate) transfer: Option<crate::cleanup::Transfer<'a>>,
}

/// Native cloud-drive driver abstraction.
#[async_trait::async_trait]
pub trait PanDriver: Send + Sync {
    fn id(&self) -> &'static str;
    fn requires_auth_for_list(&self) -> bool {
        true
    }
    async fn verify_creds(&self, ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError>;
    async fn expand_share(
        &self,
        ctx: &PanContext<'_>,
        share: &PanShareRef,
        dir_fid: Option<&str>,
    ) -> Result<PanShareListOutcome, PanError>;
    async fn resolve_file(
        &self,
        ctx: &PanContext<'_>,
        token: &PanEpisodeToken,
    ) -> Result<PanPlayResolved, PanError>;

    async fn delete_owned_file(
        &self,
        _ctx: &PanContext<'_>,
        _remote_file_id: &str,
    ) -> Result<(), PanError> {
        Err(PanError::QuotaFull {
            pan: self.id().into(),
            message: "按文件清理不可用".into(),
        })
    }
}

/// Encodes a `PanEpisodeToken` as `"iris-pan:<base64url>"`.
pub fn encode_pan_token(token: &PanEpisodeToken) -> String {
    let json = serde_json::to_vec(token).unwrap_or_default();
    format!("{PAN_TOKEN_PREFIX}{}", URL_SAFE_NO_PAD.encode(json))
}

/// Decodes `iris-pan:<b64url>`, raw share URLs / `pan://`, or legacy Batch 12 base64url JSON.
pub fn decode_pan_token(raw: &str) -> Option<PanEpisodeToken> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return None;
    }

    if let Some(encoded) = trimmed.strip_prefix(PAN_TOKEN_PREFIX) {
        let bytes = decode_b64url(encoded)?;
        return serde_json::from_slice::<PanEpisodeToken>(&bytes).ok();
    }

    if let Some(share) = parse_share_url(trimmed) {
        return Some(PanEpisodeToken {
            pan: share.pan,
            share_id: share.share_id,
            pwd: share.pwd,
            fid: None,
            name: None,
            size: 0,
            fid_token: None,
            pdir_fid: None,
            extra: BTreeMap::new(),
        });
    }

    decode_legacy_batch12_token(trimmed)
}

fn decode_legacy_batch12_token(raw: &str) -> Option<PanEpisodeToken> {
    let inner = raw
        .strip_prefix("Q(")
        .and_then(|s| s.strip_suffix(')'))
        .unwrap_or(raw);
    let bytes = decode_b64url(inner)?;
    let value: serde_json::Value = serde_json::from_slice(&bytes).ok()?;
    let obj = value.as_object()?;
    let has_pan = obj
        .get("pan")
        .and_then(|v| v.as_str())
        .is_some_and(|s| !s.is_empty());
    let has_share_id = obj
        .get("shareId")
        .or_else(|| obj.get("share_id"))
        .and_then(|v| v.as_str())
        .is_some_and(|s| !s.is_empty());
    if !has_pan || !has_share_id {
        return None;
    }
    serde_json::from_value::<PanEpisodeToken>(value).ok()
}

fn decode_b64url(input: &str) -> Option<Vec<u8>> {
    let trimmed = input.trim();
    URL_SAFE_NO_PAD
        .decode(trimmed)
        .or_else(|_| URL_SAFE.decode(trimmed))
        .ok()
}

/// Returns the first non-empty trimmed credential value matching any key in `keys`.
pub fn cred_str<'a>(creds: &'a BTreeMap<String, String>, keys: &[&str]) -> Option<&'a str> {
    for key in keys {
        if let Some(val) = creds.get(*key) {
            let trimmed = val.trim();
            if !trimmed.is_empty() {
                return Some(trimmed);
            }
        }
    }
    None
}

/// Performs an HTTP request through `ctx.fetcher` and parses the response body as JSON.
pub async fn http_json_request(
    ctx: &PanContext<'_>,
    method: &str,
    url: &str,
    headers: Vec<HeaderEntry>,
    body: Option<Vec<u8>>,
    pan: &str,
) -> Result<(u16, Vec<HeaderEntry>, serde_json::Value), PanError> {
    let (status, resp_headers, text) =
        http_text_request(ctx, method, url, headers, body, pan).await?;
    if text.trim().is_empty() {
        return Ok((status, resp_headers, serde_json::Value::Null));
    }
    let json = serde_json::from_str(&text).map_err(|err| PanError::Network {
        pan: pan.to_string(),
        message: format!("HTTP {status} JSON 解析失败: {err}"),
    })?;
    Ok((status, resp_headers, json))
}

/// Performs an HTTP request through `ctx.fetcher` and decodes the response body as UTF-8 text.
pub async fn http_text_request(
    ctx: &PanContext<'_>,
    method: &str,
    url: &str,
    headers: Vec<HeaderEntry>,
    body: Option<Vec<u8>>,
    pan: &str,
) -> Result<(u16, Vec<HeaderEntry>, String), PanError> {
    if ctx.cancel.is_cancelled() {
        return Err(PanError::Cancelled);
    }
    let method = match method {
        "GET" => HttpMethod::Get,
        "POST" => HttpMethod::Post,
        "HEAD" => HttpMethod::Head,
        "DELETE" => HttpMethod::Delete,
        _ => {
            return Err(PanError::Unsupported {
                pan: pan.into(),
                message: "不支持的 HTTP 方法".into(),
            });
        }
    };
    let mut req = HttpRequest::new(method, url);
    req.headers = headers
        .into_iter()
        .map(|entry| (entry.name, entry.value))
        .collect();
    req.body = body.map(Into::into);
    req.timeout = Some(std::time::Duration::from_millis(DEFAULT_HTTP_TIMEOUT_MS));
    req.cancel = ctx.cancel.clone();
    let resp = tokio::select! {
        biased;
        _ = ctx.cancel.cancelled() => return Err(PanError::Cancelled),
        result = ctx.fetcher.send(req) => result.map_err(|error| {
            if error.code == ErrorCode::Cancelled { PanError::Cancelled } else {
                PanError::Network { pan: pan.into(), message: "网盘请求暂时不可用".into() }
            }
        })?,
    };
    if resp.status == 429 || resp.status >= 500 {
        return Err(PanError::Network {
            pan: pan.into(),
            message: format!("网盘 HTTP {}", resp.status),
        });
    }
    let headers = resp
        .headers
        .iter()
        .filter_map(|(key, value)| {
            Some(HeaderEntry {
                name: key.as_str().into(),
                value: value.to_str().ok()?.into(),
            })
        })
        .collect();
    let text = String::from_utf8_lossy(&resp.body).into_owned();
    Ok((resp.status, headers, text))
}

/// Merges `Set-Cookie` response headers into `existing_cookie`, returning `Some(merged)` if changed.
pub fn merge_set_cookies(
    existing_cookie: &str,
    response_headers: &[HeaderEntry],
) -> Option<String> {
    let mut pairs = parse_cookie_pairs(existing_cookie);
    let mut saw_set_cookie = false;

    for header in response_headers {
        if !header.name.eq_ignore_ascii_case("set-cookie") {
            continue;
        }
        let cookie_part = header.value.split(';').next().unwrap_or("").trim();
        let Some((name, val)) = cookie_part.split_once('=') else {
            continue;
        };
        let name = name.trim();
        let val = val.trim();
        if name.is_empty() {
            continue;
        }
        saw_set_cookie = true;
        if let Some((_, existing_val)) = pairs.iter_mut().find(|(k, _)| k == name) {
            *existing_val = val.to_string();
        } else {
            pairs.push((name.to_string(), val.to_string()));
        }
    }

    if !saw_set_cookie {
        return None;
    }

    let merged = pairs
        .into_iter()
        .map(|(k, v)| format!("{k}={v}"))
        .collect::<Vec<_>>()
        .join("; ");
    if merged == existing_cookie.trim() {
        None
    } else {
        Some(merged)
    }
}

/// Extracts a named value from a `Cookie` header string.
pub fn extract_cookie_value(cookie: &str, name: &str) -> Option<String> {
    for part in cookie.split(';') {
        let Some((k, v)) = part.trim().split_once('=') else {
            continue;
        };
        if k.trim() == name {
            let val = v.trim();
            if !val.is_empty() {
                return Some(val.to_string());
            }
        }
    }
    None
}

/// Returns current UNIX timestamp in milliseconds.
pub fn now_millis() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_millis() as u64
}

fn parse_cookie_pairs(cookie: &str) -> Vec<(String, String)> {
    let mut pairs = Vec::new();
    for part in cookie.split(';') {
        let Some((k, v)) = part.trim().split_once('=') else {
            continue;
        };
        let key = k.trim();
        if key.is_empty() {
            continue;
        }
        let val = v.trim().to_string();
        if let Some((_, existing)) = pairs.iter_mut().find(|(ek, _)| ek == key) {
            *existing = val;
        } else {
            pairs.push((key.to_string(), val));
        }
    }
    pairs
}
