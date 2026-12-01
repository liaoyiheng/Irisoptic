//! Multi-stage probing and candidate selection data models.

use iris_model::HeaderEntry;
use serde::{Deserialize, Serialize};

/// Progressive verification stages for a stream candidate.
///
/// Higher stages imply stronger evidence of actual playability on this device,
/// rather than treating a bare HTTP 200 as "playable".
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash, Serialize, Deserialize)]
pub enum ProbeStage {
    CatalogReadable,
    ResolveSucceeded,
    ManifestProbeOk,
    PlaybackVerified,
}

/// Time-stamped multi-stage health evidence for a single stream candidate.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ProbeRecord {
    pub candidate_id: String,
    pub catalog_ok: bool,
    pub resolve_ok: bool,
    pub manifest_ok: bool,
    pub first_segment_ok: bool,
    pub playback_ok: bool,
    pub latency_ms: Option<u32>,
    pub last_checked_ms: i64,
    pub last_error: Option<String>,
    pub expired: bool,
}

impl ProbeRecord {
    /// Creates an initial probe record for a candidate before manifest probing.
    pub fn new(candidate_id: impl Into<String>, checked_at_ms: i64) -> Self {
        Self {
            candidate_id: candidate_id.into(),
            catalog_ok: false,
            resolve_ok: false,
            manifest_ok: false,
            first_segment_ok: false,
            playback_ok: false,
            latency_ms: None,
            last_checked_ms: checked_at_ms,
            last_error: None,
            expired: false,
        }
    }

    /// Returns the highest verified stage currently evidenced by this record.
    pub fn highest_stage(&self) -> Option<ProbeStage> {
        if self.playback_ok {
            return Some(ProbeStage::PlaybackVerified);
        }
        if self.manifest_ok && self.first_segment_ok {
            return Some(ProbeStage::ManifestProbeOk);
        }
        if self.resolve_ok {
            return Some(ProbeStage::ResolveSucceeded);
        }
        if self.catalog_ok {
            return Some(ProbeStage::CatalogReadable);
        }
        None
    }

    /// Records real playback verification feedback from the local player.
    pub fn mark_playback_verified(&mut self, checked_at_ms: i64, latency_ms: Option<u32>) {
        self.playback_ok = true;
        self.expired = false;
        self.last_error = None;
        self.last_checked_ms = checked_at_ms;
        if latency_ms.is_some() {
            self.latency_ms = latency_ms;
        }
    }
}

/// Local playback device capabilities used to demote incompatible candidates.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct DeviceCapabilities {
    pub supports_hdr: bool,
    pub supports_hevc: bool,
    pub prefer_low_latency: bool,
}

impl Default for DeviceCapabilities {
    fn default() -> Self {
        Self {
            supports_hdr: false,
            supports_hevc: true,
            prefer_low_latency: false,
        }
    }
}

/// Candidate stream entry to be probed and ranked.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct StreamCandidate {
    pub id: String,
    pub url: String,
    pub headers: Vec<HeaderEntry>,
    pub is_hdr: bool,
    pub codec_hint: Option<String>,
    pub bitrate_kbps: Option<u32>,
}

/// Classification of the parsed HLS playlist document.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum HlsPlaylistKind {
    Master,
    Media,
}

/// Summary of a variant stream discovered inside an HLS Master Playlist.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct HlsVariantSummary {
    pub url: String,
    pub bandwidth: u64,
    pub average_bandwidth: Option<u64>,
    pub width: Option<u64>,
    pub height: Option<u64>,
    pub codecs: Option<String>,
}

/// Tunable behavior for HLS manifest and first-segment probing.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct HlsProbeOptions {
    /// Whether to perform a lightweight GET request against the resolved first segment URL.
    pub verify_first_segment: bool,
    /// Optional byte range upper bound (inclusive) sent in `Range: bytes=0-<end>` for segment probing.
    pub segment_range_end: Option<u32>,
}

impl Default for HlsProbeOptions {
    fn default() -> Self {
        Self {
            verify_first_segment: true,
            segment_range_end: Some(1023),
        }
    }
}

/// Detailed output from probing an HLS stream candidate.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct HlsProbeResult {
    pub record: ProbeRecord,
    pub playlist_kind: Option<HlsPlaylistKind>,
    pub variants: Vec<HlsVariantSummary>,
    pub selected_variant_url: Option<String>,
    pub first_segment_url: Option<String>,
    pub segment_count: usize,
    pub target_duration_secs: Option<u64>,
    pub is_endlist: bool,
}

/// Ranked candidate paired with its computed score and diagnostic reasons.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct RankedCandidate {
    pub candidate: StreamCandidate,
    pub score: i32,
    pub highest_stage: Option<ProbeStage>,
    pub expired: bool,
    pub latency_ms: Option<u32>,
    pub reasons: Vec<String>,
}
