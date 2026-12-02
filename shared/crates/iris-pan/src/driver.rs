use std::collections::BTreeMap;
use std::fmt;
use std::time::{SystemTime, UNIX_EPOCH};

use base64::Engine;
use base64::engine::general_purpose::{URL_SAFE, URL_SAFE_NO_PAD};
use iris_model::{HeaderEntry, IrisError, PanCapability, PanErrorCode, PanVerifyResult};
use iris_net::{HttpFetcher, HttpRequest};
use serde::{Deserialize, Serialize};
use tokio_util::sync::CancellationToken;

use crate::detect::parse_share_url;

/// Canonical 9 mainstream cloud-drive IDs in display order.
pub const ALL_PAN_IDS: &[&str] = &[
    "quark", "uc", "aliyun", "baidu", "p115", "p189", "p123", "p139", "xunlei",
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
    ShareInvalid { pan: String, message: String },
    Network { pan: String, message: String },
    Unsupported { pan: String, message: String },
    Cancelled,
}

impl PanError {
    /// Maps this error into the model-level `PanErrorCode`.
    pub fn error_code(&self) -> PanErrorCode {
        match self {
            Self::AuthRequired { .. } => PanErrorCode::PanAuthRequired,
            Self::AuthExpired { .. } => PanErrorCode::PanAuthExpired,
            Self::QuotaFull { .. } => PanErrorCode::PanQuotaFull,
            Self::ShareInvalid { .. }
            | Self::Network { .. }
            | Self::Unsupported { .. }
            | Self::Cancelled => PanErrorCode::SiteUnavailable,
        }
    }

    /// Returns the associated cloud-drive ID, if any.
    pub fn pan(&self) -> Option<&str> {
        match self {
            Self::AuthRequired { pan, .. }
            | Self::AuthExpired { pan, .. }
            | Self::QuotaFull { pan, .. }
            | Self::ShareInvalid { pan, .. }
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
            | Self::ShareInvalid { message, .. }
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
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PanShareRef {
    pub pan: String,
    pub share_id: String,
    #[serde(default)]
    pub pwd: Option<String>,
    #[serde(default)]
    pub raw_url: String,
}

/// Entry inside a cloud-drive share directory.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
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
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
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
#[derive(Debug, Clone, PartialEq, Eq)]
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
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PanPlayResolved {
    pub pan: String,
    pub streams: Vec<PanResolvedStream>,
    pub updated_creds: Option<BTreeMap<String, String>>,
}

/// Result returned by a driver's `verify`.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PanVerifyOutcome {
    pub result: PanVerifyResult,
    pub updated_creds: Option<BTreeMap<String, String>>,
}

/// Result returned by a driver's `list_share`.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PanShareListOutcome {
    pub files: Vec<PanShareFile>,
    pub updated_creds: Option<BTreeMap<String, String>>,
}

/// Runtime context passed into every `PanDriver` method.
pub struct PanContext<'a> {
    pub fetcher: &'a dyn HttpFetcher,
    pub creds: &'a BTreeMap<String, String>,
    pub cancel: CancellationToken,
}

/// Native cloud-drive driver abstraction.
#[async_trait::async_trait]
pub trait PanDriver: Send + Sync {
    fn id(&self) -> &'static str;
    fn display_name(&self) -> &'static str;
    fn capability(&self) -> PanCapability;
    fn requires_auth_for_list(&self) -> bool {
        true
    }
    async fn verify(&self, ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError>;
    async fn list_share(
        &self,
        ctx: &PanContext<'_>,
        share: &PanShareRef,
        dir_fid: Option<&str>,
    ) -> Result<PanShareListOutcome, PanError>;
    async fn resolve_play(
        &self,
        ctx: &PanContext<'_>,
        token: &PanEpisodeToken,
    ) -> Result<PanPlayResolved, PanError>;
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
    let req = HttpRequest {
        method: method.to_string(),
        url: url.to_string(),
        headers,
        body,
        follow_redirects: true,
        timeout_ms: Some(DEFAULT_HTTP_TIMEOUT_MS),
    };
    let resp = ctx
        .fetcher
        .send_request(req, ctx.cancel.clone())
        .await
        .map_err(|err| match err {
            IrisError::Cancelled => PanError::Cancelled,
            other => PanError::Network {
                pan: pan.to_string(),
                message: other.to_string(),
            },
        })?;
    let text = String::from_utf8_lossy(&resp.body).into_owned();
    Ok((resp.status, resp.headers, text))
}

/// Merges `Set-Cookie` response headers into `existing_cookie`, returning `Some(merged)` if changed.
pub fn merge_set_cookies(existing_cookie: &str, response_headers: &[HeaderEntry]) -> Option<String> {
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

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn token_roundtrip_and_compat_decoding() {
        let token = PanEpisodeToken {
            pan: "quark".to_string(),
            share_id: "share123".to_string(),
            pwd: Some("8888".to_string()),
            fid: Some("fid001".to_string()),
            name: Some("E01.mp4".to_string()),
            size: 1024,
            fid_token: Some("tok99".to_string()),
            pdir_fid: Some("root0".to_string()),
            extra: BTreeMap::from([("k".to_string(), "v".to_string())]),
        };

        let encoded = encode_pan_token(&token);
        assert!(encoded.starts_with(PAN_TOKEN_PREFIX));
        assert_eq!(decode_pan_token(&encoded), Some(token));

        let from_url = decode_pan_token("https://pan.quark.cn/s/abc999?pwd=1234").unwrap();
        assert_eq!(from_url.pan, "quark");
        assert_eq!(from_url.share_id, "abc999");
        assert_eq!(from_url.pwd.as_deref(), Some("1234"));
        assert_eq!(from_url.fid, None);

        let batch12_json = r#"{"pan":"baidu","shareId":"1bdShare","pwd":"xy12","fid":"987","fidToken":"ftok","pdirFid":"0","name":"Ep1.mkv"}"#;
        let batch12_b64 = URL_SAFE_NO_PAD.encode(batch12_json.as_bytes());
        assert!(batch12_b64.starts_with("eyJ"));
        let decoded_b12 = decode_pan_token(&batch12_b64).unwrap();
        assert_eq!(decoded_b12.pan, "baidu");
        assert_eq!(decoded_b12.share_id, "1bdShare");
        assert_eq!(decoded_b12.fid.as_deref(), Some("987"));
        assert_eq!(decoded_b12.fid_token.as_deref(), Some("ftok"));
        assert_eq!(decoded_b12.pdir_fid.as_deref(), Some("0"));

        let wrapped = format!("Q({batch12_b64})");
        assert_eq!(decode_pan_token(&wrapped), Some(decoded_b12));
    }

    #[test]
    fn cookie_helpers_and_cred_lookup() {
        let mut creds = BTreeMap::new();
        creds.insert("cookie".to_string(), "  ".to_string());
        creds.insert("token".to_string(), " tok-123 ".to_string());
        assert_eq!(cred_str(&creds, &["cookie", "token"]), Some("tok-123"));

        let headers = vec![
            HeaderEntry {
                name: "Set-Cookie".to_string(),
                value: "SID=new_sid; Path=/; HttpOnly".to_string(),
            },
            HeaderEntry {
                name: "set-cookie".to_string(),
                value: "NEWK=val2; Max-Age=3600".to_string(),
            },
        ];
        let merged = merge_set_cookies("UID=u1; SID=old_sid", &headers).unwrap();
        assert_eq!(merged, "UID=u1; SID=new_sid; NEWK=val2");
        assert_eq!(extract_cookie_value(&merged, "SID").as_deref(), Some("new_sid"));
        assert_eq!(extract_cookie_value(&merged, "MISSING"), None);
    }
}
