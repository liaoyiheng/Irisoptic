use iris_model::{HeaderEntry, LiveChannel, LiveGroup, LiveStreamCandidate};

const DEFAULT_GROUP_NAME: &str = "默认分组";

/// Returns `true` if `raw` is an IPTV M3U channel playlist (starts with `#EXTM3U`, contains
/// `#EXTINF`, and is NOT a single-stream HLS media or master playlist).
pub fn is_iptv_m3u(raw: &str) -> bool {
    let cleaned = raw.trim_start_matches('\u{feff}').trim();
    let upper = cleaned.to_ascii_uppercase();
    upper.starts_with("#EXTM3U")
        && upper.contains("#EXTINF")
        && !is_hls_media_playlist(cleaned)
}

/// Returns `true` if `raw` looks like a single-stream HLS media or master playlist.
pub fn is_hls_media_playlist(raw: &str) -> bool {
    let upper = raw.to_ascii_uppercase();
    upper.contains("#EXT-X-TARGETDURATION") || upper.contains("#EXT-X-STREAM-INF")
}

/// Returns `true` if `raw` uses TVBox TXT `,#genre#` grouping syntax.
pub fn is_tvbox_txt(raw: &str) -> bool {
    raw.to_ascii_lowercase().contains(",#genre#")
}

#[derive(Default)]
struct PendingExtinf {
    name: String,
    group: String,
    tvg_id: Option<String>,
    logo_url: Option<String>,
    headers: Vec<HeaderEntry>,
}

/// Parses an IPTV M3U playlist into ordered `LiveGroup`s.
/// Same-name channels within the same group merge into multiple `LiveStreamCandidate`s;
/// channels in different groups are never merged.
pub fn parse_iptv_m3u(raw: &str) -> Vec<LiveGroup> {
    let cleaned = raw.trim_start_matches('\u{feff}');
    let mut groups: Vec<LiveGroup> = Vec::new();
    let mut pending: Option<PendingExtinf> = None;

    for raw_line in cleaned.lines() {
        let line = raw_line.trim();
        if line.is_empty() {
            continue;
        }
        if line.starts_with("#EXTINF") {
            pending = Some(parse_extinf_line(line));
            continue;
        }
        if let Some(opt) = line.strip_prefix("#EXTVLCOPT:") {
            if let Some(info) = pending.as_mut() {
                if let Some(ua) = opt.strip_prefix("http-user-agent=") {
                    info.headers.push(HeaderEntry {
                        name: "User-Agent".to_string(),
                        value: ua.trim().to_string(),
                    });
                } else if let Some(referer) = opt.strip_prefix("http-referrer=") {
                    info.headers.push(HeaderEntry {
                        name: "Referer".to_string(),
                        value: referer.trim().to_string(),
                    });
                }
            }
            continue;
        }
        if line.starts_with('#') {
            continue;
        }

        let info = pending.take().unwrap_or_else(|| PendingExtinf {
            name: line.to_string(),
            group: DEFAULT_GROUP_NAME.to_string(),
            ..Default::default()
        });

        let candidate = LiveStreamCandidate {
            url: line.to_string(),
            headers: info.headers,
        };
        upsert_channel(
            &mut groups,
            &info.group,
            &info.name,
            info.tvg_id,
            info.logo_url,
            candidate,
        );
    }

    groups
}

/// Parses a TVBox TXT live list (`Group,#genre#` + `Channel,url1#url2`) into ordered `LiveGroup`s.
/// Same-name channels within the same group merge into multiple `LiveStreamCandidate`s;
/// channels in different groups are never merged.
pub fn parse_tvbox_txt_lives(raw: &str) -> Vec<LiveGroup> {
    let cleaned = raw.trim_start_matches('\u{feff}');
    let mut groups: Vec<LiveGroup> = Vec::new();
    let mut current_group = DEFAULT_GROUP_NAME.to_string();

    for raw_line in cleaned.lines() {
        let line = raw_line.trim();
        if line.is_empty() || line.starts_with('#') {
            continue;
        }

        if let Some(group_prefix) = strip_genre_suffix(line) {
            let trimmed = group_prefix.trim();
            if !trimmed.is_empty() {
                current_group = trimmed.to_string();
            }
            continue;
        }

        let Some((ch_name, urls_part)) = line.split_once(',') else {
            continue;
        };
        let channel_name = ch_name.trim();
        let urls_raw = urls_part.trim();
        if channel_name.is_empty() || urls_raw.is_empty() {
            continue;
        }

        for stream_url in urls_raw.split('#').map(str::trim).filter(|s| !s.is_empty()) {
            let candidate = LiveStreamCandidate {
                url: stream_url.to_string(),
                headers: Vec::new(),
            };
            upsert_channel(
                &mut groups,
                &current_group,
                channel_name,
                None,
                None,
                candidate,
            );
        }
    }

    groups
}

fn upsert_channel(
    groups: &mut Vec<LiveGroup>,
    group_name: &str,
    channel_name: &str,
    tvg_id: Option<String>,
    logo_url: Option<String>,
    candidate: LiveStreamCandidate,
) {
    let group_idx = match groups.iter().position(|g| g.name == group_name) {
        Some(idx) => idx,
        None => {
            groups.push(LiveGroup {
                name: group_name.to_string(),
                channels: Vec::new(),
            });
            groups.len() - 1
        }
    };

    let channels = &mut groups[group_idx].channels;
    if let Some(existing) = channels.iter_mut().find(|c| c.name == channel_name) {
        if existing.tvg_id.is_none() {
            existing.tvg_id = tvg_id;
        }
        if existing.logo_url.is_none() {
            existing.logo_url = logo_url;
        }
        existing.streams.push(candidate);
    } else {
        channels.push(LiveChannel {
            name: channel_name.to_string(),
            tvg_id,
            logo_url,
            streams: vec![candidate],
        });
    }
}

fn parse_extinf_line(line: &str) -> PendingExtinf {
    let (meta_part, title_part) = split_extinf_comma(line);
    let tvg_id = extract_attr(meta_part, "tvg-id");
    let logo_url = extract_attr(meta_part, "tvg-logo");
    let group = extract_attr(meta_part, "group-title")
        .unwrap_or_else(|| DEFAULT_GROUP_NAME.to_string());
    let tvg_name = extract_attr(meta_part, "tvg-name");

    let trimmed_title = title_part.trim();
    let name = if !trimmed_title.is_empty() {
        trimmed_title.to_string()
    } else {
        tvg_name.unwrap_or_default()
    };

    PendingExtinf {
        name,
        group,
        tvg_id,
        logo_url,
        headers: Vec::new(),
    }
}

fn split_extinf_comma(line: &str) -> (&str, &str) {
    let mut in_quotes = false;
    for (idx, ch) in line.char_indices() {
        match ch {
            '"' => in_quotes = !in_quotes,
            ',' if !in_quotes => return (&line[..idx], &line[idx + 1..]),
            _ => {}
        }
    }
    (line, "")
}

fn extract_attr(meta: &str, attr_name: &str) -> Option<String> {
    let lower_meta = meta.to_ascii_lowercase();
    let needle = format!("{}=\"", attr_name.to_ascii_lowercase());
    let start = lower_meta.find(&needle)? + needle.len();
    let rest = &meta[start..];
    let end = rest.find('"')?;
    let val = rest[..end].trim();
    if val.is_empty() {
        None
    } else {
        Some(val.to_string())
    }
}

fn strip_genre_suffix(line: &str) -> Option<&str> {
    let lower = line.to_ascii_lowercase();
    let suffix = ",#genre#";
    if lower.ends_with(suffix) {
        Some(&line[..line.len() - suffix.len()])
    } else {
        None
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const SAMPLE_M3U: &str = include_str!("../../../fixtures/sample_iptv.m3u");
    const SAMPLE_TXT: &str = include_str!("../../../fixtures/sample_tvbox_lives.txt");

    #[test]
    fn parses_m3u_and_merges_only_within_same_group() {
        let m3u = format!(
            "{SAMPLE_M3U}\n\
            #EXTINF:-1 tvg-id=\"demo1\" group-title=\"Demo\",Demo Channel 1\n\
            #EXTVLCOPT:http-user-agent=CustomUA/1.0\n\
            https://stream.example.invalid/live/demo1_backup/index.m3u8\n\
            #EXTINF:-1 tvg-id=\"demo1\" group-title=\"Other\",Demo Channel 1\n\
            https://stream.example.invalid/live/demo1_other/index.m3u8\n"
        );

        let groups = parse_iptv_m3u(&m3u);
        assert_eq!(groups.len(), 2);
        assert_eq!(groups[0].name, "Demo");
        assert_eq!(groups[0].channels.len(), 2);
        assert_eq!(groups[0].channels[0].name, "Demo Channel 1");
        assert_eq!(groups[0].channels[0].streams.len(), 2);
        assert_eq!(groups[0].channels[0].streams[1].headers.len(), 1);
        assert_eq!(groups[0].channels[0].streams[1].headers[0].name, "User-Agent");

        // Same channel name in "Other" group must NOT merge with "Demo" group.
        assert_eq!(groups[1].name, "Other");
        assert_eq!(groups[1].channels.len(), 1);
        assert_eq!(groups[1].channels[0].streams.len(), 1);
    }

    #[test]
    fn parses_tvbox_txt_and_merges_only_within_same_group() {
        let groups = parse_tvbox_txt_lives(SAMPLE_TXT);
        assert_eq!(groups.len(), 2);
        assert_eq!(groups[0].name, "央视频道");
        assert_eq!(groups[0].channels.len(), 2);
        assert_eq!(groups[0].channels[0].name, "CCTV-1");
        assert_eq!(groups[0].channels[0].streams.len(), 3);
        assert_eq!(
            groups[0].channels[0].streams[2].url,
            "https://stream.example.invalid/live/cctv1_c.m3u8"
        );

        // CCTV-1 in 地方频道 stays separate from CCTV-1 in 央视频道.
        assert_eq!(groups[1].name, "地方频道");
        assert_eq!(groups[1].channels.len(), 2);
        assert_eq!(groups[1].channels[0].name, "CCTV-1");
        assert_eq!(groups[1].channels[0].streams.len(), 1);
    }
}
