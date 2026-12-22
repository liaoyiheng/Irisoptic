use serde::{Deserialize, Serialize};

macro_rules! error_codes {
    ($($variant:ident => $wire:literal),+ $(,)?) => {
        #[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
        pub enum ErrorCode {
            $(#[serde(rename = $wire)] $variant),+
        }

        impl ErrorCode {
            pub const fn as_wire_code(self) -> &'static str {
                match self { $(Self::$variant => $wire),+ }
            }
        }

        #[cfg(test)]
        #[test]
        fn error_codes_round_trip() {
            $(
                let code = ErrorCode::$variant;
                assert_eq!(code.as_wire_code(), $wire);
                let encoded = serde_json::to_string(&code).unwrap();
                assert_eq!(encoded, concat!("\"", $wire, "\""));
                assert_eq!(serde_json::from_str::<ErrorCode>(&encoded).unwrap(), code);
            )+
        }
    };
}

error_codes! {
    HistoryNotFound => "HISTORY_NOT_FOUND",
    EpisodeUnavailable => "EPISODE_UNAVAILABLE",
    DetailUnavailable => "DETAIL_UNAVAILABLE",
    SiteUnavailable => "SITE_UNAVAILABLE",
    PanAuthRequired => "PAN_AUTH_REQUIRED",
    PanAuthExpired => "PAN_AUTH_EXPIRED",
    PanQuotaFull => "PAN_QUOTA_FULL",
    PackIncompatible => "PACK_INCOMPATIBLE",
    PackVerificationFailed => "PACK_VERIFICATION_FAILED",
    ProxyTaskInvalid => "PROXY_TASK_INVALID",
    UpstreamRejected => "UPSTREAM_REJECTED",
    UpstreamOffline => "UPSTREAM_OFFLINE",
    Cancelled => "CANCELLED",
    Network => "NETWORK",
    Timeout => "TIMEOUT",
    RateLimited => "RATE_LIMITED",
    NotConfigured => "NOT_CONFIGURED",
    Protocol => "PROTOCOL",
    InvalidInput => "INVALID_INPUT",
    Storage => "STORAGE",
    PlaybackUnsupported => "PLAYBACK_UNSUPPORTED",
    DecodeFailed => "DECODE_FAILED",
    FirstFrameTimeout => "FIRST_FRAME_TIMEOUT",
    CastFailed => "CAST_FAILED",
    PanPermissionDenied => "PAN_PERMISSION_DENIED",
    ShareInvalid => "SHARE_INVALID",
    SharePasswordRequired => "SHARE_PASSWORD_REQUIRED",
    Internal => "INTERNAL",
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, thiserror::Error)]
#[error("{}: {}", .code.as_wire_code(), .message)]
pub struct IrisError {
    pub code: ErrorCode,
    pub message: String,
    pub retryable: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub details: Option<serde_json::Value>,
}

impl IrisError {
    pub fn new(code: ErrorCode, message: impl Into<String>) -> Self {
        Self {
            code,
            message: message.into(),
            retryable: false,
            details: None,
        }
    }

    pub fn retryable(mut self, retryable: bool) -> Self {
        self.retryable = retryable;
        self
    }

    pub fn invalid_input(message: impl Into<String>) -> Self {
        Self::new(ErrorCode::InvalidInput, message)
    }

    pub const fn as_wire_code(&self) -> &'static str {
        self.code.as_wire_code()
    }
}
