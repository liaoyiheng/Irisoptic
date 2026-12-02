use iris_model::{TmdbConfig, TmdbTestResult};

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiTmdbConfig {
    pub api_key: String,
    pub region: String,
    pub language: String,
    pub api_base_url: String,
    pub image_base_url: String,
}

impl From<TmdbConfig> for FfiTmdbConfig {
    fn from(value: TmdbConfig) -> Self {
        Self {
            api_key: value.api_key,
            region: value.region,
            language: value.language,
            api_base_url: value.api_base_url,
            image_base_url: value.image_base_url,
        }
    }
}

impl From<FfiTmdbConfig> for TmdbConfig {
    fn from(value: FfiTmdbConfig) -> Self {
        Self {
            api_key: value.api_key,
            region: value.region,
            language: value.language,
            api_base_url: value.api_base_url,
            image_base_url: value.image_base_url,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiTmdbTestResult {
    pub ok: bool,
    pub message: String,
    pub latency_ms: u64,
}

impl From<TmdbTestResult> for FfiTmdbTestResult {
    fn from(value: TmdbTestResult) -> Self {
        Self {
            ok: value.ok,
            message: value.message,
            latency_ms: value.latency_ms,
        }
    }
}

impl From<FfiTmdbTestResult> for TmdbTestResult {
    fn from(value: FfiTmdbTestResult) -> Self {
        Self {
            ok: value.ok,
            message: value.message,
            latency_ms: value.latency_ms,
        }
    }
}
