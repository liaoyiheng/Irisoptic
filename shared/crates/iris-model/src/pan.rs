use serde::{Deserialize, Serialize};

use crate::{IrisError, SourcePlayResult};

#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum PanId {
    Quark,
    Uc,
    Aliyun,
    Baidu,
    #[serde(rename = "115")]
    P115,
    #[serde(rename = "189")]
    P189,
    #[serde(rename = "123")]
    P123,
    #[serde(rename = "139")]
    P139,
    Xunlei,
    Guangya,
}

impl PanId {
    pub const fn as_str(self) -> &'static str {
        match self {
            Self::Quark => "quark",
            Self::Uc => "uc",
            Self::Aliyun => "aliyun",
            Self::Baidu => "baidu",
            Self::P115 => "115",
            Self::P189 => "189",
            Self::P123 => "123",
            Self::P139 => "139",
            Self::Xunlei => "xunlei",
            Self::Guangya => "guangya",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum PanCapability {
    ListShareFiles,
    ResolveMedia,
    SaveTemporaryCopy,
    CleanTemporaryCopies,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PanFieldSchema {
    pub key: String,
    pub label: String,
    pub required: bool,
    pub secret: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum PanAuthMethodKind {
    Cookie,
    Token,
    Password,
    QrCode,
    OAuth,
    Sms,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PanAuthMethodDesc {
    pub kind: PanAuthMethodKind,
    pub label: String,
    pub fields: Vec<PanFieldSchema>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum PanAccountState {
    Missing,
    Verifying,
    Ready,
    Expired,
    Failed,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PanAccountSummary {
    pub pan: PanId,
    pub account_ref: String,
    pub label: String,
    pub state: PanAccountState,
    pub verified_at_ms: Option<i64>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PanVerifyResult {
    pub account: PanAccountSummary,
    pub notices: Vec<PanNotice>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PanNotice {
    pub pan: PanId,
    pub error: IrisError,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PanAuthRequirement {
    pub pan: PanId,
    pub account_ref: Option<String>,
    pub error: IrisError,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PanAuthSnapshot {
    pub pan: PanId,
    pub methods: Vec<PanAuthMethodDesc>,
    pub capabilities: Vec<PanCapability>,
    pub accounts: Vec<PanAccountSummary>,
}

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PanAuthChallenge {
    pub challenge_id: String,
    pub pan: PanId,
    pub kind: PanAuthMethodKind,
    pub verification_url: Option<String>,
    pub expires_at_ms: i64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum PanTempCopyState {
    Pending,
    Ready,
    Finished,
    Deleting,
}

impl PanTempCopyState {
    pub const fn as_str(self) -> &'static str {
        match self {
            Self::Pending => "pending",
            Self::Ready => "ready",
            Self::Finished => "finished",
            Self::Deleting => "deleting",
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PanTempCopyRecord {
    pub pan: PanId,
    pub account_ref: String,
    pub remote_file_id: String,
    pub request_id: String,
    pub share_file_id: String,
    pub remote_dir_id: String,
    pub state: PanTempCopyState,
    pub ownership_confirmed: bool,
    pub active_leases: u32,
    pub updated_at_ms: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ShareFileItem {
    pub file_id: String,
    pub name: String,
}

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "camelCase")]
pub enum ShareResolveOutcome {
    Files {
        items: Vec<ShareFileItem>,
        #[serde(rename = "nextCursor")]
        next_cursor: Option<String>,
    },
    Media {
        play: SourcePlayResult,
    },
    Error {
        error_code: crate::ErrorCode,
        pan: PanId,
        message: String,
    },
}
