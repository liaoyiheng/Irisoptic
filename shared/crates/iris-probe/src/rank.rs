//! Deterministic stream candidate scoring and ranking.

use std::collections::HashMap;

use crate::model::{DeviceCapabilities, ProbeRecord, RankedCandidate, StreamCandidate};

const SCORE_PLAYBACK_VERIFIED: i32 = 1000;
const SCORE_MANIFEST_AND_SEGMENT: i32 = 700;
const SCORE_MANIFEST_ONLY: i32 = 500;
const SCORE_RESOLVE_ONLY: i32 = 300;
const SCORE_UNPROBED: i32 = 200;
const SCORE_CATALOG_ONLY: i32 = 150;
const SCORE_FAILED: i32 = 50;

const PENALTY_EXPIRED: i32 = 600;
const PENALTY_UNSUPPORTED_HDR: i32 = 450;
const PENALTY_UNSUPPORTED_HEVC: i32 = 450;

/// Ranks stream candidates deterministically using multi-stage probe evidence,
/// local device capabilities, and measured latency.
///
/// Ordering guarantees:
/// 1. Higher verification stage wins (`PlaybackVerified > Manifest+Segment > ManifestOnly > ResolveOnly`).
/// 2. `expired` candidates are heavily demoted (prompting re-resolution without blacklisting the source).
/// 3. Candidates requiring HDR or HEVC on devices without support are demoted.
/// 4. Lower latency ranks higher, with stronger weighting when `prefer_low_latency` is enabled.
/// 5. Ties break deterministically by `latency_ms` ascending, then `candidate.id` ascending.
pub fn rank_candidates(
    candidates: &[StreamCandidate],
    records: &[ProbeRecord],
    caps: &DeviceCapabilities,
) -> Vec<RankedCandidate> {
    let latest_records = index_latest_records(records);

    let mut ranked: Vec<RankedCandidate> = candidates
        .iter()
        .map(|candidate| {
            let record = latest_records.get(candidate.id.as_str()).copied();
            score_candidate(candidate, record, caps)
        })
        .collect();

    ranked.sort_by(|a, b| {
        b.score
            .cmp(&a.score)
            .then_with(|| {
                a.latency_ms
                    .unwrap_or(u32::MAX)
                    .cmp(&b.latency_ms.unwrap_or(u32::MAX))
            })
            .then_with(|| a.candidate.id.cmp(&b.candidate.id))
    });

    ranked
}

fn index_latest_records(records: &[ProbeRecord]) -> HashMap<&str, &ProbeRecord> {
    let mut map: HashMap<&str, &ProbeRecord> = HashMap::with_capacity(records.len());
    for record in records {
        match map.get(record.candidate_id.as_str()) {
            Some(existing) if existing.last_checked_ms > record.last_checked_ms => {}
            _ => {
                map.insert(record.candidate_id.as_str(), record);
            }
        }
    }
    map
}

fn score_candidate(
    candidate: &StreamCandidate,
    record: Option<&ProbeRecord>,
    caps: &DeviceCapabilities,
) -> RankedCandidate {
    let mut score = 0i32;
    let mut reasons = Vec::new();
    let mut expired = false;
    let mut latency_ms = None;
    let mut highest_stage = None;

    if let Some(rec) = record {
        expired = rec.expired;
        latency_ms = rec.latency_ms;
        highest_stage = rec.highest_stage();

        let (stage_score, stage_reason) = health_tier_score(rec);
        score += stage_score;
        reasons.push(stage_reason.to_string());

        if rec.expired {
            score -= PENALTY_EXPIRED;
            reasons.push("expired_url".to_string());
        }

        if let Some(ms) = rec.latency_ms {
            score += latency_bonus(ms, caps.prefer_low_latency);
        }
    } else {
        score += SCORE_UNPROBED;
        reasons.push("unprobed".to_string());
    }

    if candidate.is_hdr && !caps.supports_hdr {
        score -= PENALTY_UNSUPPORTED_HDR;
        reasons.push("hdr_unsupported".to_string());
    }

    if is_hevc_codec(candidate.codec_hint.as_deref()) && !caps.supports_hevc {
        score -= PENALTY_UNSUPPORTED_HEVC;
        reasons.push("hevc_unsupported".to_string());
    }

    if !caps.prefer_low_latency
        && let Some(kbps) = candidate.bitrate_kbps
    {
        score += bitrate_tie_bonus(kbps);
    }

    RankedCandidate {
        candidate: candidate.clone(),
        score,
        highest_stage,
        expired,
        latency_ms,
        reasons,
    }
}

fn health_tier_score(rec: &ProbeRecord) -> (i32, &'static str) {
    if rec.playback_ok {
        return (SCORE_PLAYBACK_VERIFIED, "playback_verified");
    }
    if rec.manifest_ok && rec.first_segment_ok {
        return (SCORE_MANIFEST_AND_SEGMENT, "manifest_and_segment_ok");
    }
    if rec.manifest_ok {
        return (SCORE_MANIFEST_ONLY, "manifest_only_ok");
    }
    if rec.last_error.is_some() {
        return (SCORE_FAILED, "probe_failed");
    }
    if rec.resolve_ok {
        return (SCORE_RESOLVE_ONLY, "resolve_only");
    }
    if rec.catalog_ok {
        return (SCORE_CATALOG_ONLY, "catalog_only");
    }
    (SCORE_UNPROBED, "unprobed")
}

fn latency_bonus(latency_ms: u32, prefer_low_latency: bool) -> i32 {
    if prefer_low_latency {
        let penalty = (latency_ms / 10).min(240) as i32;
        240 - penalty
    } else {
        let penalty = (latency_ms / 25).min(120) as i32;
        120 - penalty
    }
}

fn bitrate_tie_bonus(bitrate_kbps: u32) -> i32 {
    // Small bounded bonus (0..=20) so bitrate acts only as a gentle tie-breaker.
    (bitrate_kbps / 1000).min(20) as i32
}

pub(crate) fn is_hevc_codec(codec_hint: Option<&str>) -> bool {
    let Some(raw) = codec_hint else {
        return false;
    };
    let lower = raw.to_ascii_lowercase();
    lower.contains("hevc")
        || lower.contains("h265")
        || lower.contains("h.265")
        || lower.contains("hev1")
        || lower.contains("hvc1")
}
