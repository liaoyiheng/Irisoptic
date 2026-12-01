use std::collections::BTreeMap;
use std::fmt;
use std::path::PathBuf;
use std::time::Duration;

use serde::{Deserialize, Serialize};
use serde_json::Value;

/// Identifies the external plugin host runtime backing a [`crate::PluginProcessClient`].
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum PluginHostKind {
    Jar,
    Python,
    Custom,
}

/// Supported NDJSON RPC operations shared across `jar-host` and `py-host`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum PluginOp {
    Ping,
    Inspect,
    Home,
    List,
    Search,
    Detail,
    Play,
    Shutdown,
}

impl fmt::Display for PluginOp {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        let name = match self {
            Self::Ping => "ping",
            Self::Inspect => "inspect",
            Self::Home => "home",
            Self::List => "list",
            Self::Search => "search",
            Self::Detail => "detail",
            Self::Play => "play",
            Self::Shutdown => "shutdown",
        };
        f.write_str(name)
    }
}

/// Single NDJSON request frame written to a plugin host's `stdin`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct PluginRequest {
    pub id: u64,
    pub op: PluginOp,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub plugin_path: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub jar_path: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub class_name: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub ext: Option<String>,
    #[serde(default)]
    pub params: Value,
}

impl PluginRequest {
    /// Builds a request aligned with `jar-host` and `py-host` field expectations.
    pub fn new(
        id: u64,
        kind: PluginHostKind,
        op: PluginOp,
        plugin_path: Option<String>,
        class_name: Option<String>,
        ext: Option<String>,
        params: Value,
    ) -> Self {
        let jar_path = match kind {
            PluginHostKind::Jar => plugin_path.clone(),
            PluginHostKind::Python | PluginHostKind::Custom => None,
        };
        Self {
            id,
            op,
            plugin_path,
            jar_path,
            class_name,
            ext,
            params,
        }
    }
}

/// Single NDJSON response frame read from a plugin host's `stdout`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PluginResponse {
    pub id: u64,
    pub ok: bool,
    pub data: Option<String>,
    pub error_code: Option<String>,
    pub error: Option<String>,
}

/// Process launch configuration for an external plugin host.
#[derive(Debug, Clone)]
pub struct PluginLaunchSpec {
    pub kind: PluginHostKind,
    pub program: PathBuf,
    pub args: Vec<String>,
    pub working_dir: Option<PathBuf>,
    pub env: BTreeMap<String, String>,
    pub default_timeout: Duration,
}

impl PluginLaunchSpec {
    /// Creates a launch spec with sensible defaults (15s per-request timeout).
    pub fn new(kind: PluginHostKind, program: impl Into<PathBuf>, args: Vec<String>) -> Self {
        Self {
            kind,
            program: program.into(),
            args,
            working_dir: None,
            env: BTreeMap::new(),
            default_timeout: Duration::from_secs(15),
        }
    }

    pub fn with_timeout(mut self, timeout: Duration) -> Self {
        self.default_timeout = timeout;
        self
    }

    pub fn with_working_dir(mut self, dir: impl Into<PathBuf>) -> Self {
        self.working_dir = Some(dir.into());
        self
    }

    pub fn with_env(mut self, key: impl Into<String>, value: impl Into<String>) -> Self {
        self.env.insert(key.into(), value.into());
        self
    }
}
