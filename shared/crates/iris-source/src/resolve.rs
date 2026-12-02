use iris_model::{
    EpisodeItem, HeaderEntry, IrisError, MediaKey, PlayRequest, ResolveOutcome, SubtitleTrack,
};
use serde_json::{Map, Value};
use url::Url;

const DIRECT_MEDIA_EXTENSIONS: &[&str] = &[".m3u8", ".mp4", ".flv", ".mpd", ".mkv"];

/// Standard TVBox / FongMi VIP platform flags passed to spider `play` / `playerContent` calls.
pub const DEFAULT_VIP_FLAGS: &[&str] = &[
    "youku",
    "qq",
    "iqiyi",
    "qiyi",
    "mgtv",
    "bilibili",
    "sohu",
    "letv",
    "pptv",
    "migu",
    "1905",
    "cntv",
    "xigua",
    "fun",
    "wasu",
    "renrenmi",
    "leshi",
];

const INLINE_HEADER_MARKERS: &[&str] = &[
    "@referer=",
    "@user-agent=",
    "@cookie=",
    "@origin=",
    "@authorization=",
];

/// Returns `true` if `raw` is an `http(s)://` URL whose path ends with a direct media suffix
/// (`.m3u8`, `.mp4`, `.flv`, `.mpd`, `.mkv`).
pub fn is_direct_media_url(raw: &str) -> bool {
    let trimmed = raw.trim();
    let Ok(parsed) = Url::parse(trimmed) else {
        return false;
    };
    if !matches!(parsed.scheme(), "http" | "https") {
        return false;
    }
    let path_lower = parsed.path().to_ascii_lowercase();
    DIRECT_MEDIA_EXTENSIONS
        .iter()
        .any(|ext| path_lower.ends_with(ext))
}

/// Infers a short format hint (`hls`, `mp4`, `flv`, `dash`, `mkv`) from a media URL path.
pub fn infer_format_hint(raw: &str) -> Option<String> {
    let parsed = Url::parse(raw.trim()).ok()?;
    let path_lower = parsed.path().to_ascii_lowercase();
    if path_lower.ends_with(".m3u8") {
        Some("hls".to_string())
    } else if path_lower.ends_with(".mp4") {
        Some("mp4".to_string())
    } else if path_lower.ends_with(".flv") {
        Some("flv".to_string())
    } else if path_lower.ends_with(".mpd") {
        Some("dash".to_string())
    } else if path_lower.ends_with(".mkv") {
        Some("mkv".to_string())
    } else {
        None
    }
}

/// Strips TVBox inline header suffixes (`@Referer=...`, `@User-Agent=...`, `@Cookie=...`,
/// `@Origin=...`, `@Authorization=...`, case-insensitive) from `raw_url` and upgrades
/// protocol-relative `//...` URLs to `https://...`.
pub fn split_tvbox_inline_headers(raw_url: &str) -> (String, Vec<HeaderEntry>) {
    let trimmed = raw_url.trim();
    if trimmed.is_empty() {
        return (String::new(), Vec::new());
    }

    let normalized = if trimmed.starts_with("//") {
        format!("https:{trimmed}")
    } else {
        trimmed.to_string()
    };

    let lower = normalized.to_ascii_lowercase();
    let Some(earliest) = INLINE_HEADER_MARKERS
        .iter()
        .filter_map(|marker| lower.find(marker))
        .min()
    else {
        return (normalized, Vec::new());
    };

    let clean_url = normalized[..earliest].trim().to_string();
    let suffix = &normalized[earliest..];
    let split_points = collect_inline_header_split_points(suffix);
    let mut headers = Vec::new();

    for (idx, &start) in split_points.iter().enumerate() {
        let end = split_points.get(idx + 1).copied().unwrap_or(suffix.len());
        let segment = &suffix[start + 1..end];
        let Some((raw_key, raw_val)) = segment.split_once('=') else {
            continue;
        };
        let Some(canonical_name) = canonical_inline_header_name(raw_key.trim()) else {
            continue;
        };
        let value = raw_val.trim();
        if value.is_empty() {
            continue;
        }
        merge_headers(
            &mut headers,
            vec![HeaderEntry {
                name: canonical_name.to_string(),
                value: value.to_string(),
            }],
        );
    }

    (clean_url, headers)
}

fn collect_inline_header_split_points(suffix: &str) -> Vec<usize> {
    let bytes = suffix.as_bytes();
    let mut points = Vec::new();
    for (idx, &b) in bytes.iter().enumerate() {
        if b != b'@' {
            continue;
        }
        let rest = &bytes[idx + 1..];
        let Some(eq_pos) = rest.iter().position(|&c| c == b'=') else {
            continue;
        };
        if eq_pos == 0 {
            continue;
        }
        let key_bytes = &rest[..eq_pos];
        let valid_key = key_bytes[0].is_ascii_alphabetic()
            && key_bytes
                .iter()
                .all(|&c| c.is_ascii_alphanumeric() || c == b'-' || c == b'_');
        if valid_key {
            points.push(idx);
        }
    }
    points
}

fn canonical_inline_header_name(key: &str) -> Option<&'static str> {
    match key.to_ascii_lowercase().as_str() {
        "referer" => Some("Referer"),
        "user-agent" => Some("User-Agent"),
        "cookie" => Some("Cookie"),
        "origin" => Some("Origin"),
        "authorization" => Some("Authorization"),
        _ => None,
    }
}

/// Merges `extra` headers into `base` with case-insensitive deduplication.
/// Existing headers in `base` take priority and are never overwritten.
pub fn merge_headers(base: &mut Vec<HeaderEntry>, extra: Vec<HeaderEntry>) {
    for entry in extra {
        let name = entry.name.trim();
        let value = entry.value.trim();
        if name.is_empty() || value.is_empty() {
            continue;
        }
        if !base.iter().any(|h| h.name.eq_ignore_ascii_case(name)) {
            base.push(HeaderEntry {
                name: name.to_string(),
                value: value.to_string(),
            });
        }
    }
}

/// Percent-encodes a URL query parameter value per RFC 3986 unreserved characters.
pub fn percent_encode_url_component(input: &str) -> String {
    const HEX: &[u8; 16] = b"0123456789ABCDEF";
    let mut out = String::with_capacity(input.len() * 3 / 2);
    for &b in input.as_bytes() {
        if b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_' | b'.' | b'~') {
            out.push(b as char);
        } else {
            out.push('%');
            out.push(HEX[(b >> 4) as usize] as char);
            out.push(HEX[(b & 0x0F) as usize] as char);
        }
    }
    out
}

/// Resolves a CMS XML/JSON episode token directly without an upstream resolve endpoint.
pub(crate) fn resolve_cms_token(
    play_url_prefix: Option<&str>,
    media_key: MediaKey,
    line_key: &str,
    episode: &EpisodeItem,
    generation: u64,
) -> ResolveOutcome {
    let token = episode.token.trim();
    if token.is_empty() {
        return ResolveOutcome::Unsupported {
            reason: "empty episode token".to_string(),
        };
    }

    let (clean_token, inline_headers) = split_tvbox_inline_headers(token);
    if clean_token.is_empty() {
        return ResolveOutcome::Unsupported {
            reason: "empty episode token".to_string(),
        };
    }

    if let Some(stripped_video) = strip_prefix_ignore_case(&clean_token, "video://") {
        let trimmed_video = stripped_video.trim();
        if trimmed_video.is_empty() {
            return ResolveOutcome::Unsupported {
                reason: "empty episode token".to_string(),
            };
        }
        return ResolveOutcome::NeedsParser {
            raw_url: trimmed_video.to_string(),
            headers: inline_headers,
        };
    }

    if has_prefix_ignore_case(&clean_token, "proxy://") {
        return ResolveOutcome::Direct(PlayRequest {
            media_key,
            episode_key: episode.key.clone(),
            line_key: line_key.to_string(),
            format_hint: None,
            url: clean_token,
            headers: inline_headers,
            subtitles: Vec::new(),
            start_position_ms: 0,
            request_generation: generation,
            danmaku_url: None,
            format_hint_override: None,
        });
    }

    if is_direct_media_url(&clean_token) {
        return ResolveOutcome::Direct(PlayRequest {
            media_key,
            episode_key: episode.key.clone(),
            line_key: line_key.to_string(),
            format_hint: infer_format_hint(&clean_token),
            url: clean_token,
            headers: inline_headers,
            subtitles: Vec::new(),
            start_position_ms: 0,
            request_generation: generation,
            danmaku_url: None,
            format_hint_override: None,
        });
    }

    let lower = clean_token.to_ascii_lowercase();
    if lower.starts_with("http://") || lower.starts_with("https://") {
        return ResolveOutcome::NeedsParser {
            raw_url: clean_token,
            headers: inline_headers,
        };
    }

    if let Some(prefix) = play_url_prefix.map(str::trim).filter(|s| !s.is_empty()) {
        return ResolveOutcome::NeedsParser {
            raw_url: format!("{prefix}{clean_token}"),
            headers: inline_headers,
        };
    }

    ResolveOutcome::Unsupported {
        reason: format!("episode token is not a direct media url: {token}"),
    }
}

/// Parses a Type 4 HTTP resolve JSON payload (`url`, `playUrl`, `header`/`headers`, `parse`, `jx`, `sub`/`subs`).
pub(crate) fn parse_type4_resolve_response(
    raw: &str,
    media_key: MediaKey,
    line_key: &str,
    episode: &EpisodeItem,
    generation: u64,
) -> Result<ResolveOutcome, IrisError> {
    parse_tvbox_player_content(
        raw,
        "type 4 resolve",
        media_key,
        line_key,
        episode,
        generation,
    )
}

/// Parses a TVBox / FongMi `playerContent` JSON response (`url`, `playUrl`/`play_url`, `parse`, `jx`,
/// `header`/`headers`, `sub`/`subs`) into a [`ResolveOutcome`].
pub fn parse_tvbox_player_content(
    raw: &str,
    source_label: &str,
    media_key: MediaKey,
    line_key: &str,
    episode: &EpisodeItem,
    generation: u64,
) -> Result<ResolveOutcome, IrisError> {
    let cleaned = raw.trim_start_matches('\u{feff}').trim();
    let value: Value = serde_json::from_str(cleaned)
        .map_err(|e| IrisError::Parse(format!("invalid {source_label} JSON: {e}")))?;
    let obj = value
        .as_object()
        .ok_or_else(|| IrisError::Parse(format!("{source_label} JSON must be an object")))?;

    let raw_url = extract_play_url(obj.get("url"));
    if raw_url.is_empty() {
        return Ok(ResolveOutcome::Unsupported {
            reason: format!("{source_label} returned empty url"),
        });
    }

    let (mut url, inline_headers) = split_tvbox_inline_headers(&raw_url);
    if url.is_empty() {
        return Ok(ResolveOutcome::Unsupported {
            reason: format!("{source_label} returned empty url"),
        });
    }

    let mut headers = parse_headers(obj.get("header").or_else(|| obj.get("headers")));
    merge_headers(&mut headers, inline_headers);

    let is_proxy_url = has_prefix_ignore_case(&url, "proxy://");
    let mut forced_video_parse = false;
    if let Some(stripped_video) = strip_prefix_ignore_case(&url, "video://") {
        let trimmed_video = stripped_video.trim();
        if trimmed_video.is_empty() {
            return Ok(ResolveOutcome::Unsupported {
                reason: format!("{source_label} returned empty video:// url"),
            });
        }
        url = trimmed_video.to_string();
        forced_video_parse = true;
    }

    let play_url = obj
        .get("playUrl")
        .or_else(|| obj.get("play_url"))
        .and_then(Value::as_str)
        .map(str::trim)
        .unwrap_or_default();
    let has_valid_play_url =
        !is_proxy_url && (play_url.starts_with("http://") || play_url.starts_with("https://"));
    if has_valid_play_url && !url.starts_with(play_url) {
        url = if play_url.ends_with('=') || play_url.ends_with('?') {
            format!("{play_url}{}", percent_encode_url_component(&url))
        } else {
            format!("{play_url}{url}")
        };
    }

    let parse_flag = if is_proxy_url {
        0
    } else if forced_video_parse {
        1
    } else {
        parse_flag_value(obj.get("parse"))
    };
    let jx_flag = if is_proxy_url {
        0
    } else {
        parse_flag_value(obj.get("jx"))
    };
    let play_url_needs_parser = has_valid_play_url && !is_direct_media_url(&url);

    if parse_flag == 1 || jx_flag == 1 || play_url_needs_parser {
        return Ok(ResolveOutcome::NeedsParser {
            raw_url: url,
            headers,
        });
    }

    let subtitles = parse_subtitles(obj.get("sub").or_else(|| obj.get("subs")));
    let danmaku_url = obj
        .get("danmaku")
        .or_else(|| obj.get("danmuku"))
        .and_then(Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToOwned::to_owned);
    let format_hint = infer_format_hint(&url);
    let format_hint_override = obj
        .get("format")
        .and_then(Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToOwned::to_owned);

    Ok(ResolveOutcome::Direct(PlayRequest {
        media_key,
        episode_key: episode.key.clone(),
        line_key: line_key.to_string(),
        format_hint,
        url,
        headers,
        subtitles,
        start_position_ms: 0,
        request_generation: generation,
        danmaku_url,
        format_hint_override,
    }))
}

fn has_prefix_ignore_case(value: &str, prefix: &str) -> bool {
    value
        .as_bytes()
        .get(..prefix.len())
        .is_some_and(|head| head.eq_ignore_ascii_case(prefix.as_bytes()))
}

fn strip_prefix_ignore_case<'a>(value: &'a str, prefix: &str) -> Option<&'a str> {
    if has_prefix_ignore_case(value, prefix) {
        Some(&value[prefix.len()..])
    } else {
        None
    }
}

fn extract_play_url(val: Option<&Value>) -> String {
    match val {
        Some(Value::String(s)) => s.trim().to_string(),
        Some(Value::Array(arr)) => {
            // FongMi multi-quality format: ["4K", "https://...", "1080P", "https://..."]
            for item in arr {
                if let Some(s) = item.as_str() {
                    let t = s.trim();
                    if t.starts_with("http://")
                        || t.starts_with("https://")
                        || t.starts_with("rtmp://")
                        || t.starts_with("rtsp://")
                        || t.starts_with("//")
                    {
                        return t.to_string();
                    }
                }
            }
            arr.iter()
                .filter_map(Value::as_str)
                .map(str::trim)
                .find(|s| !s.is_empty())
                .unwrap_or_default()
                .to_string()
        }
        _ => String::new(),
    }
}

fn parse_flag_value(val: Option<&Value>) -> i64 {
    let Some(v) = val else {
        return 0;
    };
    if let Some(n) = v.as_i64() {
        return n;
    }
    if let Some(b) = v.as_bool() {
        return i64::from(b);
    }
    v.as_str()
        .and_then(|s| s.trim().parse::<i64>().ok())
        .unwrap_or(0)
}

fn parse_headers(val: Option<&Value>) -> Vec<HeaderEntry> {
    let Some(v) = val else {
        return Vec::new();
    };
    match v {
        Value::Object(map) => map_to_headers(map),
        Value::String(s) => serde_json::from_str::<Value>(s.trim())
            .ok()
            .and_then(|parsed| parsed.as_object().map(map_to_headers))
            .unwrap_or_default(),
        _ => Vec::new(),
    }
}

fn map_to_headers(map: &Map<String, Value>) -> Vec<HeaderEntry> {
    let mut out = Vec::with_capacity(map.len());
    for (name, val) in map {
        let value = match val {
            Value::String(s) => s.trim().to_string(),
            Value::Number(n) => n.to_string(),
            _ => continue,
        };
        if !name.trim().is_empty() && !value.is_empty() {
            out.push(HeaderEntry {
                name: name.trim().to_string(),
                value,
            });
        }
    }
    out
}

fn parse_subtitles(val: Option<&Value>) -> Vec<SubtitleTrack> {
    let Some(v) = val else {
        return Vec::new();
    };
    match v {
        Value::String(s) if !s.trim().is_empty() => vec![SubtitleTrack {
            url: s.trim().to_string(),
            title: None,
            language: None,
            format: None,
        }],
        Value::Array(arr) => arr
            .iter()
            .filter_map(|item| {
                let obj = item.as_object()?;
                let url = obj.get("url")?.as_str()?.trim();
                if url.is_empty() {
                    return None;
                }
                Some(SubtitleTrack {
                    url: url.to_string(),
                    title: obj
                        .get("name")
                        .or_else(|| obj.get("title"))
                        .and_then(Value::as_str)
                        .map(|s| s.trim().to_string())
                        .filter(|s| !s.is_empty()),
                    language: obj
                        .get("lang")
                        .or_else(|| obj.get("language"))
                        .and_then(Value::as_str)
                        .map(|s| s.trim().to_string())
                        .filter(|s| !s.is_empty()),
                    format: obj
                        .get("format")
                        .and_then(Value::as_str)
                        .map(|s| s.trim().to_string())
                        .filter(|s| !s.is_empty()),
                })
            })
            .collect(),
        _ => Vec::new(),
    }
}

#[cfg(test)]
#[path = "resolve_tests.rs"]
mod tests;
