//! Multi-stage stream probing and device-aware candidate ranking for Irisoptic.

pub mod hls;
pub mod m3u8_filter;
pub mod model;
pub mod rank;

#[cfg(test)]
mod tests;

pub use hls::{probe_hls_manifest, probe_hls_manifest_with_options};
pub use m3u8_filter::{M3u8FilterResult, select_best_variant_url, strip_m3u8_ads};
pub use model::{
    DeviceCapabilities, HlsPlaylistKind, HlsProbeOptions, HlsProbeResult, HlsVariantSummary,
    ProbeRecord, ProbeStage, RankedCandidate, StreamCandidate,
};
pub use rank::rank_candidates;
