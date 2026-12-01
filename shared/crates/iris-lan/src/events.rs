//! Event and payload types for LAN push, browser remote control, and DLNA DMR.

use iris_model::HeaderEntry;
use serde::{Deserialize, Serialize};

/// Payload pushed from another LAN device or the built-in browser remote UI.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "snake_case")]
pub enum PushPayload {
    MediaUrl {
        url: String,
        #[serde(default)]
        title: Option<String>,
        #[serde(default)]
        headers: Vec<HeaderEntry>,
    },
    ConfigUrl {
        url: String,
        #[serde(default)]
        name: Option<String>,
    },
}

impl PushPayload {
    /// Returns the primary URL carried by this push payload.
    pub fn url(&self) -> &str {
        match self {
            Self::MediaUrl { url, .. } | Self::ConfigUrl { url, .. } => url,
        }
    }
}

/// Playback or text-input command issued by a remote controller or DLNA transport action.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "action", content = "value", rename_all = "snake_case")]
pub enum RemoteControlCommand {
    Play,
    Pause,
    Toggle,
    Stop,
    SeekDeltaMs(i64),
    VolumeDelta(i8),
    InputText(String),
}

/// Event broadcast by [`crate::LanServer`] to subscribers in the host application.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum LanEvent {
    PushReceived(PushPayload),
    RemoteCommand(RemoteControlCommand),
    DlnaSetUri {
        uri: String,
        metadata: Option<String>,
    },
    DlnaTransport(RemoteControlCommand),
}
