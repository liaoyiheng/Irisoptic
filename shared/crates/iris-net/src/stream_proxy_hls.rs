//! HLS `.m3u8` playlist detection and relative/sub-resource URI rewriting for `StreamProxyServer`.

use axum::http::header;
use url::Url;

/// Maximum playlist size (4 MiB) buffered in memory for URI rewriting.
pub(crate) const MAX_PLAYLIST_BYTES: usize = 4 * 1024 * 1024;

/// Returns true if a URL path clearly looks like an HLS `.m3u8` playlist.
pub(crate) fn url_looks_like_hls(raw_url: &str) -> bool {
    Url::parse(raw_url)
        .ok()
        .map(|u| u.path().to_ascii_lowercase().ends_with(".m3u8"))
        .unwrap_or(false)
}

/// Returns true if an upstream HTTP response is likely an HLS `.m3u8` playlist.
pub(crate) fn response_looks_like_hls(resp: &reqwest::Response) -> bool {
    let status = resp.status().as_u16();
    if status != 200 && status != 206 {
        return false;
    }
    if let Some(ct) = resp
        .headers()
        .get(header::CONTENT_TYPE.as_str())
        .and_then(|v| v.to_str().ok())
    {
        let lower = ct.to_ascii_lowercase();
        if lower.contains("mpegurl") {
            return true;
        }
    }
    resp.url().path().to_ascii_lowercase().ends_with(".m3u8")
}

/// Encodes bytes as lowercase hex for query-safe URL transport (immune to `%`, `&`, `{`, `}`).
pub(crate) fn encode_hex(input: &str) -> String {
    const HEX: &[u8; 16] = b"0123456789abcdef";
    let bytes = input.as_bytes();
    let mut out = String::with_capacity(bytes.len() * 2);
    for &b in bytes {
        out.push(HEX[(b >> 4) as usize] as char);
        out.push(HEX[(b & 0x0f) as usize] as char);
    }
    out
}

/// Decodes a hex-encoded UTF-8 string.
pub(crate) fn decode_hex(hex: &str) -> Option<String> {
    let bytes = hex.as_bytes();
    if bytes.is_empty() || bytes.len() % 2 != 0 {
        return None;
    }
    let mut out = Vec::with_capacity(bytes.len() / 2);
    for pair in bytes.chunks_exact(2) {
        let hi = hex_nibble(pair[0])?;
        let lo = hex_nibble(pair[1])?;
        out.push((hi << 4) | lo);
    }
    String::from_utf8(out).ok()
}

fn hex_nibble(b: u8) -> Option<u8> {
    match b {
        b'0'..=b'9' => Some(b - b'0'),
        b'a'..=b'f' => Some(b - b'a' + 10),
        b'A'..=b'F' => Some(b - b'A' + 10),
        _ => None,
    }
}

/// Parses `/proxy/stream/<token>` or `/proxy/stream/<token>/sub?u=<hex_url>`.
pub(crate) fn parse_proxy_route(raw_path: &str) -> Option<(&str, Option<String>)> {
    let (path_part, query_part) = match raw_path.split_once('?') {
        Some((p, q)) => (p, Some(q)),
        None => (raw_path, None),
    };
    let rest = path_part.strip_prefix("/proxy/stream/")?;
    if rest.is_empty() {
        return None;
    }
    if let Some((token, suffix)) = rest.split_once('/') {
        if token.is_empty() || suffix != "sub" {
            return None;
        }
        let query = query_part?;
        for pair in query.split('&') {
            if let Some((k, v)) = pair.split_once('=') {
                if k == "u" {
                    let decoded = decode_hex(v)?;
                    let parsed = Url::parse(&decoded).ok()?;
                    if parsed.scheme() == "http" || parsed.scheme() == "https" {
                        return Some((token, Some(decoded)));
                    }
                    return None;
                }
            }
        }
        return None;
    }
    Some((rest, None))
}

/// Rewrites an `#EXTM3U` playlist and also collects the ordered list of absolute media segment
/// URLs (empty for master playlists containing `#EXT-X-STREAM-INF`) for concurrent prefetching.
pub(crate) fn rewrite_hls_playlist_with_segments(
    body: &str,
    base_url: &Url,
    token: &str,
) -> Option<(String, Vec<String>)> {
    let trimmed = body.trim_start_matches('\u{feff}').trim_start();
    if !trimmed.starts_with("#EXTM3U") {
        return None;
    }

    let is_master_playlist = body.contains("#EXT-X-STREAM-INF");
    let mut segments = Vec::new();
    let mut out = String::with_capacity(body.len() + body.len() / 2);
    for raw_line in body.lines() {
        let line = raw_line.trim_end_matches('\r');
        let line_trimmed = line.trim();
        if line_trimmed.is_empty() {
            out.push('\n');
            continue;
        }
        if line_trimmed.starts_with('#') {
            out.push_str(&rewrite_tag_uris(line, base_url, token));
            out.push('\n');
            continue;
        }
        if let Some((proxied, resolved_abs)) =
            build_sub_proxy_path_with_url(line_trimmed, base_url, token)
        {
            if !is_master_playlist && !resolved_abs.to_ascii_lowercase().contains(".m3u8") {
                segments.push(resolved_abs);
            }
            out.push_str(&proxied);
        } else {
            out.push_str(line);
        }
        out.push('\n');
    }
    Some((out, segments))
}

fn rewrite_tag_uris(line: &str, base_url: &Url, token: &str) -> String {
    let Some(first_pos) = line.find("URI=\"") else {
        return line.to_string();
    };
    let mut result = String::with_capacity(line.len() + 64);
    let mut rest = line;
    let mut search_pos = first_pos;
    loop {
        let prefix_end = search_pos + 5; // after `URI="`
        result.push_str(&rest[..prefix_end]);
        let after_quote = &rest[prefix_end..];
        let Some(close_idx) = after_quote.find('"') else {
            result.push_str(after_quote);
            break;
        };
        let raw_uri = &after_quote[..close_idx];
        if let Some(proxied) = build_sub_proxy_path(raw_uri, base_url, token) {
            result.push_str(&proxied);
        } else {
            result.push_str(raw_uri);
        }
        result.push('"');
        rest = &after_quote[close_idx + 1..];
        match rest.find("URI=\"") {
            Some(next_pos) => search_pos = next_pos,
            None => {
                result.push_str(rest);
                break;
            }
        }
    }
    result
}

fn build_sub_proxy_path(raw_uri: &str, base_url: &Url, token: &str) -> Option<String> {
    build_sub_proxy_path_with_url(raw_uri, base_url, token).map(|(p, _)| p)
}

fn build_sub_proxy_path_with_url(
    raw_uri: &str,
    base_url: &Url,
    token: &str,
) -> Option<(String, String)> {
    let trimmed = raw_uri.trim();
    if trimmed.is_empty() || trimmed.starts_with("data:") {
        return None;
    }
    let resolved = base_url.join(trimmed).ok()?;
    if resolved.scheme() != "http" && resolved.scheme() != "https" {
        return None;
    }
    let abs = resolved.to_string();
    let proxied = format!("/proxy/stream/{token}/sub?u={}", encode_hex(&abs));
    Some((proxied, abs))
}
