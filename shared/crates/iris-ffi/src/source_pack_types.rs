use std::collections::BTreeMap;

use iris_core::{ImportConfigOrPackResult, PluginParams};
use iris_model::{
    PanAccountSummary, PanCapability, PanCleanupResult, PanFieldSchema, PanNotice, PanQrPollResult,
    PanQrSessionInfo, PanVerifyResult, QualityOption, SourcePackBenchmarkReport,
    SourcePackDetailOutcome, SourcePackPlayOutcome, SourcePackSiteTiming, SourcePackStatus,
};

use crate::config_types::{FfiConfigCandidate, FfiConfigRecord};
use crate::types::FfiError;
use crate::vod_types::{FfiMediaDetail, FfiResolveOutcome};

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiPanNotice {
    pub error_code: String,
    pub pan: Option<String>,
    pub message: String,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiQualityOption {
    pub quality: String,
    pub label: String,
    pub url: String,
    pub format: Option<String>,
    pub adaptive: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiSourcePackStatus {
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

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiPanFieldSchema {
    pub key: String,
    pub label: String,
    pub field_type: String,
    pub required: bool,
    pub placeholder: String,
    pub help_text: String,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiPanCapability {
    pub id: String,
    pub name: String,
    pub fields: Vec<FfiPanFieldSchema>,
    pub supports_cleanup: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiPanAccountSummary {
    pub pan_id: String,
    pub configured: bool,
    pub field_keys: Vec<String>,
    pub masked_hint: String,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiPanVerifyResult {
    pub valid: bool,
    pub nickname: Option<String>,
    pub is_vip: Option<bool>,
    pub vip_expire_at: Option<String>,
    pub used_bytes: Option<u64>,
    pub total_bytes: Option<u64>,
    pub error_code: Option<String>,
    pub message: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiPanCleanupResult {
    pub deleted_count: u64,
    pub freed_bytes: Option<u64>,
    pub error_code: Option<String>,
    pub message: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiSourcePackDetailOutcome {
    pub detail: FfiMediaDetail,
    pub pan_notice: Option<FfiPanNotice>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiSourcePackPlayOutcome {
    pub outcome: FfiResolveOutcome,
    pub quality_options: Vec<FfiQualityOption>,
    pub pan_notice: Option<FfiPanNotice>,
    pub pan: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiSourcePackSiteTiming {
    pub site_key: String,
    pub status: String,
    pub elapsed_ms: u64,
    pub result_count: u32,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiSourcePackBenchmarkReport {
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
    pub timings: Vec<FfiSourcePackSiteTiming>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiPanQrSession {
    pub session_id: String,
    pub pan_id: String,
    pub qr_url: String,
    pub qr_size: u32,
    pub qr_bits: String,
    pub expires_in_sec: u64,
    pub tip: String,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiPanQrPollResult {
    pub session_id: String,
    pub pan_id: String,
    pub state: String,
    pub nickname: Option<String>,
    pub message: Option<String>,
    pub account_summary: Option<FfiPanAccountSummary>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiImportUrlOutcome {
    pub is_source_pack: bool,
    pub config_record: Option<FfiConfigRecord>,
    pub config_candidate: Option<FfiConfigCandidate>,
    pub source_pack_status: Option<FfiSourcePackStatus>,
}

impl From<PanNotice> for FfiPanNotice {
    fn from(value: PanNotice) -> Self {
        Self {
            error_code: value.error_code.as_str().to_string(),
            pan: value.pan,
            message: value.message,
        }
    }
}

impl From<QualityOption> for FfiQualityOption {
    fn from(value: QualityOption) -> Self {
        Self {
            quality: value.quality,
            label: value.label,
            url: value.url,
            format: value.format,
            adaptive: value.adaptive,
        }
    }
}

impl From<SourcePackStatus> for FfiSourcePackStatus {
    fn from(value: SourcePackStatus) -> Self {
        Self {
            installed: value.installed,
            manifest_url: value.manifest_url,
            pack_id: value.pack_id,
            name: value.name,
            version: value.version,
            sites_version: value.sites_version,
            enabled_site_count: value.enabled_site_count,
            host_api_version: value.host_api_version,
            min_host_version: value.min_host_version,
            host_version_warning: value.host_version_warning,
            updated_at_ms: value.updated_at_ms,
            last_error: value.last_error,
        }
    }
}

impl From<PanFieldSchema> for FfiPanFieldSchema {
    fn from(value: PanFieldSchema) -> Self {
        Self {
            key: value.key,
            label: value.label,
            field_type: value.field_type,
            required: value.required,
            placeholder: value.placeholder,
            help_text: value.help_text,
        }
    }
}

impl From<PanCapability> for FfiPanCapability {
    fn from(value: PanCapability) -> Self {
        Self {
            id: value.id,
            name: value.name,
            fields: value.fields.into_iter().map(Into::into).collect(),
            supports_cleanup: value.supports_cleanup,
        }
    }
}

impl From<PanAccountSummary> for FfiPanAccountSummary {
    fn from(value: PanAccountSummary) -> Self {
        Self {
            pan_id: value.pan_id,
            configured: value.configured,
            field_keys: value.field_keys,
            masked_hint: value.masked_hint,
        }
    }
}

impl From<PanVerifyResult> for FfiPanVerifyResult {
    fn from(value: PanVerifyResult) -> Self {
        Self {
            valid: value.valid,
            nickname: value.nickname,
            is_vip: value.is_vip,
            vip_expire_at: value.vip_expire_at,
            used_bytes: value.used_bytes,
            total_bytes: value.total_bytes,
            error_code: value.error_code.map(|code| code.as_str().to_string()),
            message: value.message,
        }
    }
}

impl From<PanCleanupResult> for FfiPanCleanupResult {
    fn from(value: PanCleanupResult) -> Self {
        Self {
            deleted_count: value.deleted_count,
            freed_bytes: value.freed_bytes,
            error_code: value.error_code.map(|code| code.as_str().to_string()),
            message: value.message,
        }
    }
}

impl From<SourcePackDetailOutcome> for FfiSourcePackDetailOutcome {
    fn from(value: SourcePackDetailOutcome) -> Self {
        Self {
            detail: value.detail.into(),
            pan_notice: value.pan_notice.map(Into::into),
        }
    }
}

impl From<SourcePackPlayOutcome> for FfiSourcePackPlayOutcome {
    fn from(value: SourcePackPlayOutcome) -> Self {
        Self {
            outcome: value.outcome.into(),
            quality_options: value.quality_options.into_iter().map(Into::into).collect(),
            pan_notice: value.pan_notice.map(Into::into),
            pan: value.pan,
        }
    }
}

impl From<SourcePackSiteTiming> for FfiSourcePackSiteTiming {
    fn from(value: SourcePackSiteTiming) -> Self {
        Self {
            site_key: value.site_key,
            status: value.status,
            elapsed_ms: value.elapsed_ms,
            result_count: value.result_count,
        }
    }
}

impl From<SourcePackBenchmarkReport> for FfiSourcePackBenchmarkReport {
    fn from(value: SourcePackBenchmarkReport) -> Self {
        Self {
            keyword: value.keyword,
            total_sites: value.total_sites,
            completed_sites: value.completed_sites,
            succeeded_sites: value.succeeded_sites,
            failed_sites: value.failed_sites,
            cancelled_sites: value.cancelled_sites,
            total_elapsed_ms: value.total_elapsed_ms,
            cancel_latency_ms: value.cancel_latency_ms,
            peak_js_memory_bytes: value.peak_js_memory_bytes,
            current_js_memory_bytes: value.current_js_memory_bytes,
            timings: value.timings.into_iter().map(Into::into).collect(),
        }
    }
}

impl From<PanQrSessionInfo> for FfiPanQrSession {
    fn from(value: PanQrSessionInfo) -> Self {
        Self {
            session_id: value.session_id,
            pan_id: value.pan_id,
            qr_url: value.qr_url,
            qr_size: value.qr_size,
            qr_bits: value.qr_bits,
            expires_in_sec: value.expires_in_sec,
            tip: value.tip,
        }
    }
}

impl From<PanQrPollResult> for FfiPanQrPollResult {
    fn from(value: PanQrPollResult) -> Self {
        Self {
            session_id: value.session_id,
            pan_id: value.pan_id,
            state: value.state.as_str().to_string(),
            nickname: value.nickname,
            message: value.message,
            account_summary: value.account_summary.map(Into::into),
        }
    }
}

impl From<ImportConfigOrPackResult> for FfiImportUrlOutcome {
    fn from(value: ImportConfigOrPackResult) -> Self {
        match value {
            ImportConfigOrPackResult::TvboxConfig { record, candidate } => Self {
                is_source_pack: false,
                config_record: Some(record.into()),
                config_candidate: Some(candidate.into()),
                source_pack_status: None,
            },
            ImportConfigOrPackResult::SourcePack { status } => Self {
                is_source_pack: true,
                config_record: None,
                config_candidate: None,
                source_pack_status: Some(status.into()),
            },
        }
    }
}

pub(crate) fn parse_pan_creds_json(raw_json: &str) -> Result<BTreeMap<String, String>, FfiError> {
    let trimmed = raw_json.trim();
    if trimmed.is_empty() {
        return Err(FfiError::InvalidInput {
            detail: "creds_json cannot be empty".to_string(),
        });
    }
    let parsed: PluginParams = trimmed.parse().map_err(|err| FfiError::InvalidInput {
        detail: format!("invalid creds_json: {err}"),
    })?;
    let Some(obj) = parsed.as_object() else {
        return Err(FfiError::InvalidInput {
            detail: "creds_json must be a JSON object".to_string(),
        });
    };
    let mut creds = BTreeMap::new();
    for (key, value) in obj {
        let Some(text) = value.as_str() else {
            return Err(FfiError::InvalidInput {
                detail: format!("credential field '{key}' must be a string"),
            });
        };
        creds.insert(key.clone(), text.to_string());
    }
    Ok(creds)
}
