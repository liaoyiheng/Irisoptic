use serde::{Deserialize, Serialize};

use crate::{MediaDetail, ResolveOutcome};

/// Maximum number of quality options retained for a single playback item.
pub const MAX_QUALITY_OPTIONS: usize = 8;

fn default_true() -> bool {
    true
}

fn default_text_field() -> String {
    "text".to_string()
}

/// Structured cloud-drive and site error codes returned by source packs.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum PanErrorCode {
    PanAuthRequired,
    PanAuthExpired,
    PanQuotaFull,
    SiteUnavailable,
}

impl PanErrorCode {
    /// Maps a wire error code string to `PanErrorCode`, defaulting unknown values to `SiteUnavailable`.
    pub fn from_wire(code: &str) -> Self {
        match code.trim() {
            "PAN_AUTH_REQUIRED" => Self::PanAuthRequired,
            "PAN_AUTH_EXPIRED" => Self::PanAuthExpired,
            "PAN_QUOTA_FULL" => Self::PanQuotaFull,
            "SITE_UNAVAILABLE" => Self::SiteUnavailable,
            _ => Self::SiteUnavailable,
        }
    }

    /// Returns the wire representation for this error code.
    pub fn as_str(&self) -> &'static str {
        match self {
            Self::PanAuthRequired => "PAN_AUTH_REQUIRED",
            Self::PanAuthExpired => "PAN_AUTH_EXPIRED",
            Self::PanQuotaFull => "PAN_QUOTA_FULL",
            Self::SiteUnavailable => "SITE_UNAVAILABLE",
        }
    }
}

/// User-facing structured notice describing a cloud-drive or site condition.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PanNotice {
    pub error_code: PanErrorCode,
    pub pan: Option<String>,
    pub message: String,
}

/// Selectable stream quality option for a resolved playback item.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct QualityOption {
    #[serde(default)]
    pub quality: String,
    pub label: String,
    pub url: String,
    #[serde(default)]
    pub format: Option<String>,
    #[serde(default)]
    pub adaptive: bool,
}

/// Downloadable JS bundle asset entry in a v1 source-pack manifest.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SourcePackBundleAsset {
    pub url: String,
    pub sha256: String,
    pub size: u64,
}

/// Downloadable sites configuration asset entry in a v1 source-pack manifest.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SourcePackSitesAsset {
    pub url: String,
    pub sha256: String,
    #[serde(default)]
    pub version: String,
}

/// Source-pack v1 manifest describing bundle, sites config, and host requirements.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SourcePackManifest {
    #[serde(rename = "schemaVersion")]
    pub schema_version: u32,
    #[serde(rename = "packId")]
    pub pack_id: String,
    #[serde(default)]
    pub name: String,
    pub version: String,
    #[serde(default, rename = "minHostVersion")]
    pub min_host_version: String,
    #[serde(rename = "hostApiVersion")]
    pub host_api_version: u32,
    #[serde(default, rename = "publishedAt")]
    pub published_at: String,
    #[serde(default, rename = "releaseNotes")]
    pub release_notes: String,
    pub bundle: SourcePackBundleAsset,
    #[serde(rename = "sitesConfig")]
    pub sites_config: SourcePackSitesAsset,
    #[serde(default)]
    pub pans: Vec<String>,
    #[serde(default)]
    pub signature: Option<String>,
}

/// Installed source-pack runtime status exposed to hosts and UI.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SourcePackStatus {
    pub installed: bool,
    pub manifest_url: String,
    pub pack_id: String,
    pub name: String,
    pub version: String,
    pub sites_version: String,
    pub enabled_site_count: u32,
    pub host_api_version: u32,
    pub min_host_version: String,
    pub host_version_warning: Option<String>,
    pub updated_at_ms: i64,
    pub last_error: Option<String>,
}

/// Cover orientation/resolution hint declared in `irisMeta.coverHint`.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct SourcePackCoverHint {
    #[serde(default)]
    pub portrait: String,
    #[serde(default)]
    pub landscape: String,
    #[serde(default)]
    pub hd: bool,
}

/// Measured playback capability declared by `capabilities.play` in `sites.json`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum SitePlayCapability {
    M3u8,
    Pan,
    Parse,
    None,
}

impl SitePlayCapability {
    /// Parses a wire string (`m3u8` | `pan` | `parse` | `none`) case-insensitively.
    pub fn from_wire(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "m3u8" => Some(Self::M3u8),
            "pan" => Some(Self::Pan),
            "parse" => Some(Self::Parse),
            "none" => Some(Self::None),
            _ => None,
        }
    }

    /// Returns the canonical lowercase wire value.
    pub fn as_str(&self) -> &'static str {
        match self {
            Self::M3u8 => "m3u8",
            Self::Pan => "pan",
            Self::Parse => "parse",
            Self::None => "none",
        }
    }

    /// Search aggregation priority rank (`m3u8 < pan < parse < none`).
    pub fn sort_rank(&self) -> u8 {
        match self {
            Self::M3u8 => 0,
            Self::Pan => 1,
            Self::Parse => 2,
            Self::None => 3,
        }
    }
}

fn deserialize_play_capability<'de, D>(
    deserializer: D,
) -> Result<Option<SitePlayCapability>, D::Error>
where
    D: serde::Deserializer<'de>,
{
    let raw = Option::<String>::deserialize(deserializer)?;
    Ok(raw.as_deref().and_then(SitePlayCapability::from_wire))
}

/// Site capabilities audited by the source pack (`capabilities` in `sites.json`).
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct SourcePackSiteCapabilities {
    #[serde(default)]
    pub search: Option<bool>,
    #[serde(default)]
    pub detail: Option<bool>,
    #[serde(default, deserialize_with = "deserialize_play_capability")]
    pub play: Option<SitePlayCapability>,
}

/// Irisoptic-specific site metadata inside a source-pack site descriptor.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SourcePackSiteMeta {
    #[serde(default, rename = "requiredPans")]
    pub required_pans: Vec<String>,
    #[serde(default)]
    pub group: Option<String>,
    #[serde(default = "default_true")]
    pub enabled: bool,
    #[serde(default, rename = "panPassthrough")]
    pub pan_passthrough: bool,
    #[serde(default, rename = "coverHint")]
    pub cover_hint: Option<SourcePackCoverHint>,
    #[serde(default, rename = "picReferer", skip_serializing_if = "Option::is_none")]
    pub pic_referer: Option<String>,
    #[serde(
        default,
        rename = "playCapability",
        deserialize_with = "deserialize_play_capability",
        skip_serializing_if = "Option::is_none"
    )]
    pub play_capability: Option<SitePlayCapability>,
}

impl Default for SourcePackSiteMeta {
    fn default() -> Self {
        Self {
            required_pans: Vec::new(),
            group: None,
            enabled: true,
            pan_passthrough: false,
            cover_hint: None,
            pic_referer: None,
            play_capability: None,
        }
    }
}

/// Site entry declared in a source-pack sites configuration.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SourcePackSiteDescriptor {
    pub key: String,
    pub name: String,
    #[serde(default)]
    pub searchable: bool,
    #[serde(default, rename = "quickSearch")]
    pub quick_search: bool,
    #[serde(default)]
    pub filterable: bool,
    #[serde(default)]
    pub capabilities: Option<SourcePackSiteCapabilities>,
    #[serde(default, rename = "irisMeta")]
    pub iris_meta: SourcePackSiteMeta,
}

/// Credential input field schema declared by a cloud-drive provider.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PanFieldSchema {
    pub key: String,
    pub label: String,
    #[serde(default = "default_text_field", rename = "type")]
    pub field_type: String,
    #[serde(default)]
    pub required: bool,
    #[serde(default)]
    pub placeholder: String,
    #[serde(default, rename = "helpText")]
    pub help_text: String,
}

/// Cloud-drive capability descriptor provided by a source pack.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PanCapability {
    pub id: String,
    pub name: String,
    #[serde(default)]
    pub fields: Vec<PanFieldSchema>,
    #[serde(default, rename = "supportsCleanup")]
    pub supports_cleanup: bool,
}

/// Result of verifying cloud-drive credentials.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PanVerifyResult {
    pub valid: bool,
    #[serde(default)]
    pub nickname: Option<String>,
    #[serde(default, rename = "isVip")]
    pub is_vip: Option<bool>,
    #[serde(default, rename = "vipExpireAt")]
    pub vip_expire_at: Option<String>,
    #[serde(default, rename = "usedBytes")]
    pub used_bytes: Option<u64>,
    #[serde(default, rename = "totalBytes")]
    pub total_bytes: Option<u64>,
    #[serde(default)]
    pub error_code: Option<PanErrorCode>,
    #[serde(default)]
    pub message: Option<String>,
}

/// Result of cleaning up temporary directories/files on a cloud drive.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PanCleanupResult {
    #[serde(default)]
    pub deleted_count: u64,
    #[serde(default)]
    pub freed_bytes: Option<u64>,
    #[serde(default)]
    pub error_code: Option<PanErrorCode>,
    #[serde(default)]
    pub message: Option<String>,
}

/// Masked summary of stored credentials for a cloud-drive account.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PanAccountSummary {
    pub pan_id: String,
    pub configured: bool,
    pub field_keys: Vec<String>,
    pub masked_hint: String,
}

/// Lifecycle state of a cloud-drive QR login session.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum PanQrLoginState {
    Waiting,
    Scanned,
    Confirmed,
    Expired,
    Cancelled,
    Failed,
}

impl PanQrLoginState {
    /// Returns the stable `snake_case` wire identifier for this state.
    pub fn as_str(&self) -> &'static str {
        match self {
            Self::Waiting => "waiting",
            Self::Scanned => "scanned",
            Self::Confirmed => "confirmed",
            Self::Expired => "expired",
            Self::Cancelled => "cancelled",
            Self::Failed => "failed",
        }
    }
}

/// Initialized cloud-drive QR login session returned to UI clients.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PanQrSessionInfo {
    pub session_id: String,
    pub pan_id: String,
    pub qr_url: String,
    pub qr_size: u32,
    pub qr_bits: String,
    pub expires_in_sec: u64,
    pub tip: String,
}

/// Public QR poll result returned to UI clients without exposing raw credentials.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PanQrPollResult {
    pub session_id: String,
    pub pan_id: String,
    pub state: PanQrLoginState,
    pub nickname: Option<String>,
    pub message: Option<String>,
    pub account_summary: Option<PanAccountSummary>,
}

/// Composite detail outcome pairing `MediaDetail` with an optional cloud-drive notice.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SourcePackDetailOutcome {
    pub detail: MediaDetail,
    pub pan_notice: Option<PanNotice>,
}

/// Composite play outcome pairing `ResolveOutcome` with quality options and an optional notice.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SourcePackPlayOutcome {
    pub outcome: ResolveOutcome,
    pub quality_options: Vec<QualityOption>,
    pub pan_notice: Option<PanNotice>,
    #[serde(default)]
    pub pan: Option<String>,
}

/// Per-site timing entry in a multi-site concurrent search benchmark report.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SourcePackSiteTiming {
    pub site_key: String,
    pub status: String,
    pub elapsed_ms: u64,
    pub result_count: u32,
}

/// Multi-site concurrent search benchmark report including cancellation and JS memory metrics.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SourcePackBenchmarkReport {
    pub keyword: String,
    pub total_sites: u32,
    pub completed_sites: u32,
    pub succeeded_sites: u32,
    pub failed_sites: u32,
    pub cancelled_sites: u32,
    pub total_elapsed_ms: u64,
    pub cancel_latency_ms: Option<u64>,
    pub peak_js_memory_bytes: u64,
    pub current_js_memory_bytes: u64,
    pub timings: Vec<SourcePackSiteTiming>,
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn manifest_v1_deserializes_with_camel_case_and_defaults() {
        let raw = r#"{
            "schemaVersion": 1,
            "packId": "irisoptic-official",
            "version": "2.1.0",
            "hostApiVersion": 2,
            "bundle": {
                "url": "https://example.com/bundle.js",
                "sha256": "deadbeef",
                "size": 102400
            },
            "sitesConfig": {
                "url": "https://example.com/sites.json",
                "sha256": "cafebabe"
            }
        }"#;
        let manifest: SourcePackManifest = serde_json::from_str(raw).unwrap();
        assert_eq!(manifest.schema_version, 1);
        assert_eq!(manifest.pack_id, "irisoptic-official");
        assert_eq!(manifest.name, "");
        assert_eq!(manifest.min_host_version, "");
        assert_eq!(manifest.host_api_version, 2);
        assert_eq!(manifest.sites_config.version, "");
        assert!(manifest.pans.is_empty());
        assert_eq!(manifest.signature, None);
    }

    #[test]
    fn pan_error_code_serde_and_unknown_wire_mapping() {
        let json = serde_json::to_string(&PanErrorCode::PanAuthRequired).unwrap();
        assert_eq!(json, "\"PAN_AUTH_REQUIRED\"");
        let parsed: PanErrorCode = serde_json::from_str("\"PAN_QUOTA_FULL\"").unwrap();
        assert_eq!(parsed, PanErrorCode::PanQuotaFull);

        assert_eq!(PanErrorCode::from_wire("PAN_AUTH_EXPIRED"), PanErrorCode::PanAuthExpired);
        assert_eq!(PanErrorCode::from_wire("UNKNOWN_CODE"), PanErrorCode::SiteUnavailable);
        assert_eq!(PanErrorCode::PanAuthRequired.as_str(), "PAN_AUTH_REQUIRED");
        assert_eq!(PanErrorCode::SiteUnavailable.as_str(), "SITE_UNAVAILABLE");
    }

    #[test]
    fn pan_capability_and_verify_result_camel_case_compat() {
        let cap_json = r#"{
            "id": "quark",
            "name": "Quark Pan",
            "supportsCleanup": true,
            "fields": [
                {
                    "key": "cookie",
                    "label": "Cookie",
                    "required": true,
                    "helpText": "Paste browser cookie"
                }
            ]
        }"#;
        let cap: PanCapability = serde_json::from_str(cap_json).unwrap();
        assert!(cap.supports_cleanup);
        assert_eq!(cap.fields.len(), 1);
        assert_eq!(cap.fields[0].field_type, "text");
        assert_eq!(cap.fields[0].help_text, "Paste browser cookie");

        let verify_json = r#"{
            "valid": true,
            "nickname": "alice",
            "isVip": true,
            "vipExpireAt": "2027-01-01",
            "usedBytes": 100,
            "totalBytes": 2000
        }"#;
        let verify: PanVerifyResult = serde_json::from_str(verify_json).unwrap();
        assert!(verify.valid);
        assert_eq!(verify.is_vip, Some(true));
        assert_eq!(verify.vip_expire_at.as_deref(), Some("2027-01-01"));
        assert_eq!(verify.used_bytes, Some(100));
        assert_eq!(verify.total_bytes, Some(2000));
        assert_eq!(verify.error_code, None);
    }

    #[test]
    fn site_descriptor_defaults_enabled_true() {
        let raw = r#"{"key": "demo", "name": "Demo Site"}"#;
        let site: SourcePackSiteDescriptor = serde_json::from_str(raw).unwrap();
        assert!(!site.searchable);
        assert!(!site.quick_search);
        assert!(site.iris_meta.enabled);
        assert!(site.iris_meta.required_pans.is_empty());
        assert!(!site.iris_meta.pan_passthrough);
        assert_eq!(site.iris_meta.cover_hint, None);
        assert_eq!(MAX_QUALITY_OPTIONS, 8);

        let with_meta = r#"{
            "key": "pan_site",
            "name": "Pan Site",
            "capabilities": {
                "search": true,
                "detail": true,
                "play": "m3u8"
            },
            "irisMeta": {
                "panPassthrough": true,
                "picReferer": "https://api.zuidapi.com/",
                "coverHint": {
                    "portrait": "vod_pic_hd",
                    "landscape": "vod_pic_landscape",
                    "hd": true
                }
            }
        }"#;
        let parsed: SourcePackSiteDescriptor = serde_json::from_str(with_meta).unwrap();
        assert!(parsed.iris_meta.pan_passthrough);
        assert_eq!(
            parsed.iris_meta.pic_referer.as_deref(),
            Some("https://api.zuidapi.com/")
        );
        assert_eq!(
            parsed.capabilities.as_ref().and_then(|c| c.play),
            Some(SitePlayCapability::M3u8)
        );
        assert_eq!(SitePlayCapability::M3u8.sort_rank(), 0);
        assert_eq!(SitePlayCapability::Pan.sort_rank(), 1);
        assert_eq!(SitePlayCapability::Parse.sort_rank(), 2);
        assert_eq!(SitePlayCapability::None.sort_rank(), 3);
        assert_eq!(
            parsed.iris_meta.cover_hint,
            Some(SourcePackCoverHint {
                portrait: "vod_pic_hd".to_string(),
                landscape: "vod_pic_landscape".to_string(),
                hd: true,
            })
        );
    }

    #[test]
    fn pan_qr_dtos_serde_roundtrip_and_state_as_str() {
        let states = [
            (PanQrLoginState::Waiting, "waiting"),
            (PanQrLoginState::Scanned, "scanned"),
            (PanQrLoginState::Confirmed, "confirmed"),
            (PanQrLoginState::Expired, "expired"),
            (PanQrLoginState::Cancelled, "cancelled"),
            (PanQrLoginState::Failed, "failed"),
        ];
        for (state, expected) in states {
            assert_eq!(state.as_str(), expected);
            let json = serde_json::to_string(&state).unwrap();
            assert_eq!(json, format!("\"{expected}\""));
            let decoded: PanQrLoginState = serde_json::from_str(&json).unwrap();
            assert_eq!(decoded, state);
        }

        let session = PanQrSessionInfo {
            session_id: "qr-quark-1".to_string(),
            pan_id: "quark".to_string(),
            qr_url: "https://su.quark.cn/4_eMHBJ?token=abc".to_string(),
            qr_size: 21,
            qr_bits: "10".repeat(220) + "1",
            expires_in_sec: 180,
            tip: "请使用夸克 App 扫描二维码".to_string(),
        };
        let session_json = serde_json::to_string(&session).unwrap();
        let decoded_session: PanQrSessionInfo = serde_json::from_str(&session_json).unwrap();
        assert_eq!(decoded_session, session);

        let poll = PanQrPollResult {
            session_id: "qr-quark-1".to_string(),
            pan_id: "quark".to_string(),
            state: PanQrLoginState::Confirmed,
            nickname: Some("tester".to_string()),
            message: None,
            account_summary: Some(PanAccountSummary {
                pan_id: "quark".to_string(),
                configured: true,
                field_keys: vec!["cookie".to_string()],
                masked_hint: "ab***yz".to_string(),
            }),
        };
        let poll_json = serde_json::to_string(&poll).unwrap();
        assert!(!poll_json.contains("creds"));
        let decoded_poll: PanQrPollResult = serde_json::from_str(&poll_json).unwrap();
        assert_eq!(decoded_poll, poll);
    }
}
