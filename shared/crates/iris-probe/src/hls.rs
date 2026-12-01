//! HLS manifest and first-segment reachability probing built on `m3u8-rs`.

use std::sync::Arc;
use std::time::{Instant, SystemTime, UNIX_EPOCH};

use iris_model::{HeaderEntry, IrisError};
use iris_net::HttpFetcher;
use m3u8_rs::{MasterPlaylist, MediaPlaylist, Playlist, VariantStream};
use tokio_util::sync::CancellationToken;
use tracing::debug;
use url::Url;

use crate::model::{
    HlsPlaylistKind, HlsProbeOptions, HlsProbeResult, HlsVariantSummary, ProbeRecord,
    StreamCandidate,
};

/// Probes an HLS candidate's manifest (Master -> best Media variant, or direct Media)
/// and verifies the first segment reachability using default options.
pub async fn probe_hls_manifest(
    fetcher: Arc<dyn HttpFetcher>,
    candidate: &StreamCandidate,
    cancel: CancellationToken,
) -> Result<HlsProbeResult, IrisError> {
    probe_hls_manifest_with_options(fetcher, candidate, HlsProbeOptions::default(), cancel).await
}

/// Probes an HLS candidate with explicit `HlsProbeOptions`.
pub async fn probe_hls_manifest_with_options(
    fetcher: Arc<dyn HttpFetcher>,
    candidate: &StreamCandidate,
    options: HlsProbeOptions,
    cancel: CancellationToken,
) -> Result<HlsProbeResult, IrisError> {
    if cancel.is_cancelled() {
        return Err(IrisError::Cancelled);
    }

    let base_url = Url::parse(candidate.url.trim()).map_err(|e| {
        IrisError::InvalidInput(format!("invalid candidate url '{}': {e}", candidate.url))
    })?;

    let started = Instant::now();
    let mut record = ProbeRecord::new(&candidate.id, now_epoch_ms());
    record.resolve_ok = true;

    let manifest_text = match fetch_with_cancel(
        fetcher.as_ref(),
        base_url.as_str(),
        &candidate.headers,
        cancel.clone(),
    )
    .await
    {
        Ok(text) => text,
        Err(IrisError::Cancelled) => return Err(IrisError::Cancelled),
        Err(err) => {
            apply_fetch_error(&mut record, &err, elapsed_ms(started));
            return Ok(empty_probe_result(record, None));
        }
    };

    let parsed = match m3u8_rs::parse_playlist_res(manifest_text.as_bytes()) {
        Ok(playlist) => playlist,
        Err(err) => {
            record.latency_ms = Some(elapsed_ms(started));
            record.last_error = Some(format!("invalid HLS playlist: {err}"));
            return Ok(empty_probe_result(record, None));
        }
    };

    match parsed {
        Playlist::MasterPlaylist(master) => {
            probe_master_playlist(
                fetcher.as_ref(),
                &base_url,
                master,
                &candidate.headers,
                options,
                cancel,
                started,
                record,
            )
            .await
        }
        Playlist::MediaPlaylist(media) => {
            probe_media_playlist(
                fetcher.as_ref(),
                &base_url,
                media,
                &candidate.headers,
                options,
                cancel,
                started,
                record,
                HlsPlaylistKind::Media,
                Vec::new(),
                None,
            )
            .await
        }
    }
}

#[allow(clippy::too_many_arguments)]
async fn probe_master_playlist(
    fetcher: &dyn HttpFetcher,
    master_url: &Url,
    master: MasterPlaylist,
    headers: &[HeaderEntry],
    options: HlsProbeOptions,
    cancel: CancellationToken,
    started: Instant,
    mut record: ProbeRecord,
) -> Result<HlsProbeResult, IrisError> {
    let variants = extract_variants(master_url, &master.variants);
    let Some(best_variant) = select_best_variant(&variants) else {
        record.latency_ms = Some(elapsed_ms(started));
        record.last_error = Some("master playlist contains no playable variants".to_string());
        return Ok(HlsProbeResult {
            record,
            playlist_kind: Some(HlsPlaylistKind::Master),
            variants,
            selected_variant_url: None,
            first_segment_url: None,
            segment_count: 0,
            target_duration_secs: None,
            is_endlist: false,
        });
    };

    let selected_url = best_variant.url.clone();
    let media_url = Url::parse(&selected_url).map_err(|e| {
        IrisError::InvalidInput(format!("invalid variant url '{selected_url}': {e}"))
    })?;

    debug!(
        candidate_id = %record.candidate_id,
        variant_url = %selected_url,
        bandwidth = best_variant.bandwidth,
        "probing selected HLS variant playlist"
    );

    let media_text = match fetch_with_cancel(fetcher, media_url.as_str(), headers, cancel.clone()).await {
        Ok(text) => text,
        Err(IrisError::Cancelled) => return Err(IrisError::Cancelled),
        Err(err) => {
            apply_fetch_error(&mut record, &err, elapsed_ms(started));
            return Ok(HlsProbeResult {
                record,
                playlist_kind: Some(HlsPlaylistKind::Master),
                variants,
                selected_variant_url: Some(selected_url),
                first_segment_url: None,
                segment_count: 0,
                target_duration_secs: None,
                is_endlist: false,
            });
        }
    };

    let media = match m3u8_rs::parse_playlist_res(media_text.as_bytes()) {
        Ok(Playlist::MediaPlaylist(media)) => media,
        Ok(Playlist::MasterPlaylist(_)) => {
            record.latency_ms = Some(elapsed_ms(started));
            record.last_error = Some("nested master playlist is not supported".to_string());
            return Ok(HlsProbeResult {
                record,
                playlist_kind: Some(HlsPlaylistKind::Master),
                variants,
                selected_variant_url: Some(selected_url),
                first_segment_url: None,
                segment_count: 0,
                target_duration_secs: None,
                is_endlist: false,
            });
        }
        Err(err) => {
            record.latency_ms = Some(elapsed_ms(started));
            record.last_error = Some(format!("invalid variant media playlist: {err}"));
            return Ok(HlsProbeResult {
                record,
                playlist_kind: Some(HlsPlaylistKind::Master),
                variants,
                selected_variant_url: Some(selected_url),
                first_segment_url: None,
                segment_count: 0,
                target_duration_secs: None,
                is_endlist: false,
            });
        }
    };

    probe_media_playlist(
        fetcher,
        &media_url,
        media,
        headers,
        options,
        cancel,
        started,
        record,
        HlsPlaylistKind::Master,
        variants,
        Some(selected_url),
    )
    .await
}

#[allow(clippy::too_many_arguments)]
async fn probe_media_playlist(
    fetcher: &dyn HttpFetcher,
    media_url: &Url,
    media: MediaPlaylist,
    headers: &[HeaderEntry],
    options: HlsProbeOptions,
    cancel: CancellationToken,
    started: Instant,
    mut record: ProbeRecord,
    playlist_kind: HlsPlaylistKind,
    variants: Vec<HlsVariantSummary>,
    selected_variant_url: Option<String>,
) -> Result<HlsProbeResult, IrisError> {
    let segment_count = media.segments.len();
    let target_duration_secs = Some(media.target_duration);
    let is_endlist = media.end_list;

    let Some(first_seg) = media.segments.first() else {
        record.manifest_ok = true;
        record.latency_ms = Some(elapsed_ms(started));
        record.last_error = Some("media playlist contains no segments".to_string());
        return Ok(HlsProbeResult {
            record,
            playlist_kind: Some(playlist_kind),
            variants,
            selected_variant_url,
            first_segment_url: None,
            segment_count,
            target_duration_secs,
            is_endlist,
        });
    };

    let first_segment_url = match resolve_relative_uri(media_url, &first_seg.uri) {
        Ok(url) => url,
        Err(err) => {
            record.manifest_ok = true;
            record.latency_ms = Some(elapsed_ms(started));
            record.last_error = Some(err);
            return Ok(HlsProbeResult {
                record,
                playlist_kind: Some(playlist_kind),
                variants,
                selected_variant_url,
                first_segment_url: None,
                segment_count,
                target_duration_secs,
                is_endlist,
            });
        }
    };

    record.manifest_ok = true;

    if options.verify_first_segment {
        let seg_headers = build_segment_headers(headers, options.segment_range_end);
        match fetch_with_cancel(fetcher, &first_segment_url, &seg_headers, cancel).await {
            Ok(_) => {
                record.first_segment_ok = true;
                record.latency_ms = Some(elapsed_ms(started));
            }
            Err(IrisError::Cancelled) => return Err(IrisError::Cancelled),
            Err(err) => {
                apply_fetch_error(&mut record, &err, elapsed_ms(started));
            }
        }
    } else {
        record.first_segment_ok = true;
        record.latency_ms = Some(elapsed_ms(started));
    }

    Ok(HlsProbeResult {
        record,
        playlist_kind: Some(playlist_kind),
        variants,
        selected_variant_url,
        first_segment_url: Some(first_segment_url),
        segment_count,
        target_duration_secs,
        is_endlist,
    })
}

async fn fetch_with_cancel(
    fetcher: &dyn HttpFetcher,
    url: &str,
    headers: &[HeaderEntry],
    cancel: CancellationToken,
) -> Result<String, IrisError> {
    if cancel.is_cancelled() {
        return Err(IrisError::Cancelled);
    }
    tokio::select! {
        biased;
        _ = cancel.cancelled() => Err(IrisError::Cancelled),
        res = fetcher.get_text(url, headers, cancel.clone()) => res,
    }
}

fn extract_variants(base_url: &Url, variants: &[VariantStream]) -> Vec<HlsVariantSummary> {
    variants
        .iter()
        .filter(|v| !v.is_i_frame && !v.uri.trim().is_empty())
        .filter_map(|v| {
            let resolved = resolve_relative_uri(base_url, &v.uri).ok()?;
            Some(HlsVariantSummary {
                url: resolved,
                bandwidth: v.bandwidth,
                average_bandwidth: v.average_bandwidth,
                width: v.resolution.map(|r| r.width),
                height: v.resolution.map(|r| r.height),
                codecs: v.codecs.clone(),
            })
        })
        .collect()
}

/// Picks the best variant deterministically: highest bandwidth, then highest pixel area, then URL.
fn select_best_variant(variants: &[HlsVariantSummary]) -> Option<&HlsVariantSummary> {
    variants.iter().max_by(|a, b| {
        let a_bw = a.average_bandwidth.unwrap_or(a.bandwidth);
        let b_bw = b.average_bandwidth.unwrap_or(b.bandwidth);
        let a_pixels = a.width.unwrap_or(0).saturating_mul(a.height.unwrap_or(0));
        let b_pixels = b.width.unwrap_or(0).saturating_mul(b.height.unwrap_or(0));
        a_bw.cmp(&b_bw)
            .then_with(|| a_pixels.cmp(&b_pixels))
            .then_with(|| b.url.cmp(&a.url))
    })
}

fn resolve_relative_uri(base_url: &Url, raw_uri: &str) -> Result<String, String> {
    let trimmed = raw_uri.trim();
    if trimmed.is_empty() {
        return Err("empty URI in HLS playlist".to_string());
    }
    base_url
        .join(trimmed)
        .map(|u| u.to_string())
        .map_err(|e| format!("failed to resolve URI '{trimmed}' against '{base_url}': {e}"))
}

fn build_segment_headers(base: &[HeaderEntry], range_end: Option<u32>) -> Vec<HeaderEntry> {
    let mut headers = base.to_vec();
    let has_range = headers
        .iter()
        .any(|h| h.name.eq_ignore_ascii_case("range"));
    if let Some(end) = range_end
        && !has_range
    {
        headers.push(HeaderEntry {
            name: "Range".to_string(),
            value: format!("bytes=0-{end}"),
        });
    }
    headers
}

fn apply_fetch_error(record: &mut ProbeRecord, err: &IrisError, latency: u32) {
    record.latency_ms = Some(latency);
    record.last_error = Some(err.to_string());
    if is_expiry_http_error(err) {
        record.expired = true;
    }
}

/// Detects HTTP 403 / 404 / 410 responses indicating an expired temporary stream URL or token.
pub(crate) fn is_expiry_http_error(err: &IrisError) -> bool {
    let IrisError::Network(msg) = err else {
        return false;
    };
    extract_http_status(msg).is_some_and(|code| matches!(code, 403 | 404 | 410))
}

fn extract_http_status(msg: &str) -> Option<u16> {
    let upper = msg.to_ascii_uppercase();
    for marker in ["HTTP ", "HTTP/", "STATUS ", "STATUS="] {
        if let Some(idx) = upper.find(marker) {
            let tail = &upper[idx + marker.len()..];
            let digits: String = tail
                .trim_start()
                .chars()
                .take_while(|c| c.is_ascii_digit())
                .collect();
            if digits.len() == 3
                && let Ok(code) = digits.parse::<u16>()
            {
                return Some(code);
            }
        }
    }
    None
}

fn empty_probe_result(
    record: ProbeRecord,
    playlist_kind: Option<HlsPlaylistKind>,
) -> HlsProbeResult {
    HlsProbeResult {
        record,
        playlist_kind,
        variants: Vec::new(),
        selected_variant_url: None,
        first_segment_url: None,
        segment_count: 0,
        target_duration_secs: None,
        is_endlist: false,
    }
}

fn elapsed_ms(started: Instant) -> u32 {
    started.elapsed().as_millis().min(u32::MAX as u128) as u32
}

fn now_epoch_ms() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis().min(i64::MAX as u128) as i64)
        .unwrap_or(0)
}
