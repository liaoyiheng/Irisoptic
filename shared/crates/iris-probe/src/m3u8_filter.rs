//! In-process HLS M3U8 ad-splice stripper and URI normalizer.
//!
//! Designed to run inside both Desktop (`libmpv` `stream_cb`) and Android (Media3 `DataSource`)
//! with zero local HTTP proxy ports.

use std::collections::HashMap;

use serde::{Deserialize, Serialize};
use url::Url;

/// Result of filtering an HLS playlist in memory.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct M3u8FilterResult {
    /// Filtered playlist text with absolute segment/key/map URIs.
    pub cleaned_playlist: String,
    /// Number of ad segments removed.
    pub removed_segments: usize,
    /// Total duration (in seconds) of removed ad segments.
    pub removed_duration_secs: f64,
    /// True when input is a master playlist (returned unmodified).
    pub is_master: bool,
}

#[derive(Debug, Clone)]
struct SegmentEntry {
    duration_secs: f64,
    raw_tags: Vec<String>,
    resolved_uri: String,
    active_key_line: Option<String>,
    active_map_line: Option<String>,
}

#[derive(Debug, Clone)]
struct DiscontinuityBlock {
    segments: Vec<SegmentEntry>,
}

impl DiscontinuityBlock {
    fn total_duration(&self) -> f64 {
        self.segments.iter().map(|s| s.duration_secs).sum()
    }

    fn dominant_prefix(&self) -> String {
        let mut counts: HashMap<String, usize> = HashMap::new();
        for seg in &self.segments {
            *counts.entry(uri_dir_prefix(&seg.resolved_uri)).or_insert(0) += 1;
        }
        counts
            .into_iter()
            .max_by_key(|(_, count)| *count)
            .map(|(prefix, _)| prefix)
            .unwrap_or_default()
    }

    fn has_explicit_ad_marker(&self) -> bool {
        !self.segments.is_empty() && self.segments.iter().all(|s| is_explicit_ad_uri(&s.resolved_uri))
    }
}

/// Strips inserted ad discontinuity blocks from an HLS media playlist and resolves
/// all relative segment, key, and init-map URIs against `base_url`.
pub fn strip_m3u8_ads(playlist: &str, base_url: &str) -> M3u8FilterResult {
    let trimmed = playlist.trim_start_matches('\u{feff}');
    if !trimmed.contains("#EXTM3U") {
        return M3u8FilterResult {
            cleaned_playlist: playlist.to_string(),
            removed_segments: 0,
            removed_duration_secs: 0.0,
            is_master: false,
        };
    }

    if trimmed.contains("#EXT-X-STREAM-INF") {
        return M3u8FilterResult {
            cleaned_playlist: resolve_master_uris(trimmed, base_url),
            removed_segments: 0,
            removed_duration_secs: 0.0,
            is_master: true,
        };
    }

    let base = Url::parse(base_url.trim()).ok();
    let mut header_lines: Vec<String> = Vec::new();
    let mut blocks: Vec<DiscontinuityBlock> = vec![DiscontinuityBlock {
        segments: Vec::new(),
    }];
    let mut pending_tags: Vec<String> = Vec::new();
    let mut pending_duration: f64 = 0.0;
    let mut current_key: Option<String> = None;
    let mut current_map: Option<String> = None;
    let mut has_endlist = false;
    let mut seen_first_segment = false;

    for raw_line in trimmed.lines() {
        let line = raw_line.trim();
        if line.is_empty() {
            continue;
        }

        if line == "#EXT-X-ENDLIST" {
            has_endlist = true;
            continue;
        }

        if line == "#EXT-X-DISCONTINUITY" {
            if !blocks.last().map(|b| b.segments.is_empty()).unwrap_or(true) {
                blocks.push(DiscontinuityBlock {
                    segments: Vec::new(),
                });
            }
            continue;
        }

        if line.starts_with("#EXT-X-KEY:") {
            let resolved_key = rewrite_tag_uri(line, base.as_ref());
            current_key = Some(resolved_key);
            continue;
        }

        if line.starts_with("#EXT-X-MAP:") {
            let resolved_map = rewrite_tag_uri(line, base.as_ref());
            current_map = Some(resolved_map);
            continue;
        }

        if line.starts_with("#EXTINF:") {
            seen_first_segment = true;
            pending_duration = parse_extinf_duration(line);
            pending_tags.push(line.to_string());
            continue;
        }

        if line.starts_with('#') {
            if !seen_first_segment && is_playlist_header_tag(line) {
                header_lines.push(line.to_string());
            } else if seen_first_segment {
                pending_tags.push(line.to_string());
            } else {
                header_lines.push(line.to_string());
            }
            continue;
        }

        // Segment URI line
        seen_first_segment = true;
        let resolved_uri = resolve_uri(line, base.as_ref());
        let entry = SegmentEntry {
            duration_secs: pending_duration,
            raw_tags: std::mem::take(&mut pending_tags),
            resolved_uri,
            active_key_line: current_key.clone(),
            active_map_line: current_map.clone(),
        };
        pending_duration = 0.0;
        if let Some(last) = blocks.last_mut() {
            last.segments.push(entry);
        }
    }

    blocks.retain(|b| !b.segments.is_empty());
    if blocks.is_empty() {
        return M3u8FilterResult {
            cleaned_playlist: playlist.to_string(),
            removed_segments: 0,
            removed_duration_secs: 0.0,
            is_master: false,
        };
    }

    let total_duration: f64 = blocks.iter().map(DiscontinuityBlock::total_duration).sum();
    let total_segments: usize = blocks.iter().map(|b| b.segments.len()).sum();

    let (kept_blocks, removed_segments, removed_duration_secs) =
        select_kept_blocks(&blocks, total_duration, total_segments);

    let cleaned_playlist = render_media_playlist(&header_lines, &kept_blocks, has_endlist);
    M3u8FilterResult {
        cleaned_playlist,
        removed_segments,
        removed_duration_secs,
        is_master: false,
    }
}

/// Resolves the highest-bandwidth media variant URL from an HLS master playlist.
pub fn select_best_variant_url(master_playlist: &str, base_url: &str) -> Option<String> {
    let base = Url::parse(base_url.trim()).ok();
    let mut best: Option<(u64, String)> = None;
    let mut next_bw: Option<u64> = None;

    for raw_line in master_playlist.lines() {
        let line = raw_line.trim();
        if line.is_empty() {
            continue;
        }
        if let Some(rest) = line.strip_prefix("#EXT-X-STREAM-INF:") {
            next_bw = Some(parse_bandwidth(rest));
            continue;
        }
        if line.starts_with('#') {
            continue;
        }
        if let Some(bw) = next_bw.take() {
            let resolved = resolve_uri(line, base.as_ref());
            if best.as_ref().map(|(b, _)| bw > *b).unwrap_or(true) {
                best = Some((bw, resolved));
            }
        }
    }

    best.map(|(_, url)| url)
}

fn select_kept_blocks(
    blocks: &[DiscontinuityBlock],
    total_duration: f64,
    total_segments: usize,
) -> (Vec<DiscontinuityBlock>, usize, f64) {
    // Single contiguous block without discontinuities: only drop explicitly marked ad URIs.
    if blocks.len() == 1 {
        let mut kept_segs = Vec::with_capacity(blocks[0].segments.len());
        let mut removed_segs = 0usize;
        let mut removed_dur = 0.0f64;
        for seg in &blocks[0].segments {
            if is_explicit_ad_uri(&seg.resolved_uri) {
                removed_segs += 1;
                removed_dur += seg.duration_secs;
            } else {
                kept_segs.push(seg.clone());
            }
        }
        if kept_segs.is_empty() {
            return (blocks.to_vec(), 0, 0.0);
        }
        return (
            vec![DiscontinuityBlock {
                segments: kept_segs,
            }],
            removed_segs,
            removed_dur,
        );
    }

    let mut prefix_durations: HashMap<String, f64> = HashMap::new();
    for block in blocks {
        let prefix = block.dominant_prefix();
        *prefix_durations.entry(prefix).or_insert(0.0) += block.total_duration();
    }
    let main_prefix = prefix_durations
        .into_iter()
        .max_by(|a, b| a.1.total_cmp(&b.1))
        .map(|(p, _)| p)
        .unwrap_or_default();

    let mut keep_flags = vec![true; blocks.len()];
    for (idx, block) in blocks.iter().enumerate() {
        let dur = block.total_duration();
        let seg_count = block.segments.len();
        let prefix = block.dominant_prefix();
        let is_short = dur <= 45.0
            && seg_count <= 15
            && (total_duration <= 0.0 || dur < total_duration * 0.15);

        if !is_short {
            continue;
        }

        let explicit_ad = block.has_explicit_ad_marker();
        let different_prefix = !main_prefix.is_empty() && prefix != main_prefix;
        let interior_splice = idx > 0
            && idx + 1 < blocks.len()
            && seg_count <= 10
            && dur <= 35.0
            && blocks[idx - 1].dominant_prefix() == main_prefix
            && blocks[idx + 1].dominant_prefix() == main_prefix
            && is_stem_outlier(
                &blocks[idx - 1].segments,
                &block.segments,
                &blocks[idx + 1].segments,
            );

        if explicit_ad || different_prefix || interior_splice {
            keep_flags[idx] = false;
        }
    }

    let mut kept = Vec::new();
    let mut removed_segs = 0usize;
    let mut removed_dur = 0.0f64;
    for (idx, block) in blocks.iter().enumerate() {
        if keep_flags[idx] {
            kept.push(block.clone());
        } else {
            removed_segs += block.segments.len();
            removed_dur += block.total_duration();
        }
    }

    // Safety guard: never drop everything or >40% of playlist duration.
    let kept_segs: usize = kept.iter().map(|b| b.segments.len()).sum();
    if kept_segs == 0
        || (total_duration > 0.0 && removed_dur > total_duration * 0.40)
        || (total_segments > 0 && removed_segs > total_segments / 2)
    {
        return (blocks.to_vec(), 0, 0.0);
    }

    (kept, removed_segs, removed_dur)
}

fn render_media_playlist(
    header_lines: &[String],
    blocks: &[DiscontinuityBlock],
    has_endlist: bool,
) -> String {
    let mut out = Vec::new();
    if header_lines.is_empty() || !header_lines[0].starts_with("#EXTM3U") {
        out.push("#EXTM3U".to_string());
    }
    for h in header_lines {
        out.push(h.clone());
    }

    let mut last_emitted_key: Option<String> = None;
    let mut last_emitted_map: Option<String> = None;

    for (block_idx, block) in blocks.iter().enumerate() {
        if block_idx > 0 {
            out.push("#EXT-X-DISCONTINUITY".to_string());
        }
        for seg in &block.segments {
            if seg.active_key_line != last_emitted_key {
                if let Some(ref key_line) = seg.active_key_line {
                    out.push(key_line.clone());
                }
                last_emitted_key = seg.active_key_line.clone();
            }
            if seg.active_map_line != last_emitted_map {
                if let Some(ref map_line) = seg.active_map_line {
                    out.push(map_line.clone());
                }
                last_emitted_map = seg.active_map_line.clone();
            }
            for tag in &seg.raw_tags {
                out.push(tag.clone());
            }
            out.push(seg.resolved_uri.clone());
        }
    }

    if has_endlist {
        out.push("#EXT-X-ENDLIST".to_string());
    }
    out.join("\n") + "\n"
}

fn resolve_master_uris(playlist: &str, base_url: &str) -> String {
    let base = Url::parse(base_url.trim()).ok();
    let mut out = Vec::new();
    for raw_line in playlist.lines() {
        let line = raw_line.trim();
        if line.is_empty() {
            continue;
        }
        if line.starts_with("#EXT-X-MEDIA:") || line.starts_with("#EXT-X-I-FRAME-STREAM-INF:") {
            out.push(rewrite_tag_uri(line, base.as_ref()));
        } else if line.starts_with('#') {
            out.push(line.to_string());
        } else {
            out.push(resolve_uri(line, base.as_ref()));
        }
    }
    out.join("\n") + "\n"
}

fn is_playlist_header_tag(line: &str) -> bool {
    line == "#EXTM3U"
        || line.starts_with("#EXT-X-VERSION:")
        || line.starts_with("#EXT-X-TARGETDURATION:")
        || line.starts_with("#EXT-X-MEDIA-SEQUENCE:")
        || line.starts_with("#EXT-X-PLAYLIST-TYPE:")
        || line.starts_with("#EXT-X-ALLOW-CACHE:")
        || line.starts_with("#EXT-X-INDEPENDENT-SEGMENTS")
}

fn parse_extinf_duration(line: &str) -> f64 {
    let rest = line.strip_prefix("#EXTINF:").unwrap_or("");
    let num = rest.split(',').next().unwrap_or("").trim();
    num.parse::<f64>().unwrap_or(0.0).max(0.0)
}

fn parse_bandwidth(attrs: &str) -> u64 {
    for part in attrs.split(',') {
        let trimmed = part.trim();
        if let Some(val) = trimmed.strip_prefix("BANDWIDTH=") {
            if let Ok(bw) = val.trim_matches('"').parse::<u64>() {
                return bw;
            }
        }
    }
    0
}

fn resolve_uri(raw: &str, base: Option<&Url>) -> String {
    let trimmed = raw.trim();
    if trimmed.starts_with("http://") || trimmed.starts_with("https://") {
        return trimmed.to_string();
    }
    if let Some(b) = base {
        if let Ok(joined) = b.join(trimmed) {
            return joined.into();
        }
    }
    trimmed.to_string()
}

fn rewrite_tag_uri(line: &str, base: Option<&Url>) -> String {
    let Some(start) = line.find("URI=\"") else {
        return line.to_string();
    };
    let val_start = start + 5;
    let Some(rel_end) = line[val_start..].find('"') else {
        return line.to_string();
    };
    let raw_uri = &line[val_start..val_start + rel_end];
    let resolved = resolve_uri(raw_uri, base);
    format!(
        "{}{}{}",
        &line[..val_start],
        resolved,
        &line[val_start + rel_end..]
    )
}

fn uri_dir_prefix(uri: &str) -> String {
    if let Ok(parsed) = Url::parse(uri) {
        let host = parsed.host_str().unwrap_or("").to_ascii_lowercase();
        let path = parsed.path();
        let dir = match path.rfind('/') {
            Some(pos) => &path[..=pos],
            None => "/",
        };
        return format!("{host}{dir}");
    }
    match uri.rfind('/') {
        Some(pos) => uri[..=pos].to_string(),
        None => String::new(),
    }
}

fn is_explicit_ad_uri(uri: &str) -> bool {
    let lower = uri.to_ascii_lowercase();
    lower.contains("/ad/")
        || lower.contains("/ads/")
        || lower.contains("/advert")
        || lower.contains("guanggao")
        || lower.contains("adjump")
}

fn filename_alpha_prefix(uri: &str) -> String {
    let file = uri
        .split('?')
        .next()
        .unwrap_or(uri)
        .rsplit('/')
        .next()
        .unwrap_or("");
    file.chars()
        .take_while(|c| !c.is_ascii_digit() && *c != '.')
        .collect::<String>()
        .to_ascii_lowercase()
}

fn is_stem_outlier(
    prev: &[SegmentEntry],
    mid: &[SegmentEntry],
    next: &[SegmentEntry],
) -> bool {
    let (Some(p), Some(m), Some(n)) = (prev.last(), mid.first(), next.first()) else {
        return false;
    };
    let p_stem = filename_alpha_prefix(&p.resolved_uri);
    let n_stem = filename_alpha_prefix(&n.resolved_uri);
    let m_stem = filename_alpha_prefix(&m.resolved_uri);
    !p_stem.is_empty() && p_stem == n_stem && m_stem != p_stem
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn strips_midroll_ad_discontinuity_on_different_path_and_preserves_key() {
        let m3u8 = "\
#EXTM3U
#EXT-X-VERSION:3
#EXT-X-TARGETDURATION:6
#EXT-X-KEY:METHOD=AES-128,URI=\"enc.key\"
#EXTINF:5.0,
seg001.ts
#EXTINF:5.0,
seg002.ts
#EXTINF:5.0,
seg003.ts
#EXTINF:5.0,
seg004.ts
#EXTINF:5.0,
seg005.ts
#EXTINF:5.0,
seg006.ts
#EXTINF:5.0,
seg007.ts
#EXTINF:5.0,
seg008.ts
#EXTINF:5.0,
seg009.ts
#EXTINF:5.0,
seg010.ts
#EXTINF:5.0,
seg011.ts
#EXTINF:5.0,
seg012.ts
#EXT-X-DISCONTINUITY
#EXT-X-KEY:METHOD=NONE
#EXTINF:4.0,
https://ads.example.net/promo/ad1.ts
#EXTINF:4.0,
https://ads.example.net/promo/ad2.ts
#EXT-X-DISCONTINUITY
#EXT-X-KEY:METHOD=AES-128,URI=\"enc.key\"
#EXTINF:5.0,
seg013.ts
#EXTINF:5.0,
seg014.ts
#EXT-X-ENDLIST
";
        let res = strip_m3u8_ads(m3u8, "https://cdn.movie.test/hls/2026/index.m3u8");
        assert!(!res.is_master);
        assert_eq!(res.removed_segments, 2);
        assert!((res.removed_duration_secs - 8.0).abs() < 0.01);
        assert!(!res.cleaned_playlist.contains("ads.example.net"));
        assert!(res
            .cleaned_playlist
            .contains("URI=\"https://cdn.movie.test/hls/2026/enc.key\""));
        assert!(res
            .cleaned_playlist
            .contains("https://cdn.movie.test/hls/2026/seg001.ts"));
        assert!(res
            .cleaned_playlist
            .contains("https://cdn.movie.test/hls/2026/seg014.ts"));
    }

    #[test]
    fn preserves_clean_playlist_without_ads() {
        let m3u8 = "\
#EXTM3U
#EXT-X-VERSION:3
#EXT-X-TARGETDURATION:6
#EXTINF:5.0,
001.ts
#EXTINF:5.0,
002.ts
#EXT-X-ENDLIST
";
        let res = strip_m3u8_ads(m3u8, "https://cdn.movie.test/v1/index.m3u8");
        assert_eq!(res.removed_segments, 0);
        assert!(res.cleaned_playlist.contains("https://cdn.movie.test/v1/001.ts"));
        assert!(res.cleaned_playlist.contains("https://cdn.movie.test/v1/002.ts"));
    }

    #[test]
    fn selects_highest_bandwidth_variant_from_master_playlist() {
        let master = "\
#EXTM3U
#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=1280x720
720p/index.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1920x1080
1080p/index.m3u8
";
        let best = select_best_variant_url(master, "https://cdn.movie.test/vod/master.m3u8");
        assert_eq!(
            best.as_deref(),
            Some("https://cdn.movie.test/vod/1080p/index.m3u8")
        );
        let filtered = strip_m3u8_ads(master, "https://cdn.movie.test/vod/master.m3u8");
        assert!(filtered.is_master);
        assert_eq!(filtered.removed_segments, 0);
        assert!(filtered
            .cleaned_playlist
            .contains("https://cdn.movie.test/vod/1080p/index.m3u8"));
    }
}
