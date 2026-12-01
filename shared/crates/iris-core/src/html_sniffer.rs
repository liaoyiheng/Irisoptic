use iris_source::{is_direct_media_url, split_tvbox_inline_headers};
use serde_json::Value;

const PLAYER_AAAA_SCAN_WINDOW: usize = 8192;

/// Extracts a direct media URL from HTML, checking MacCMS `player_aaaa` (`encrypt=0/1/2`)
/// first and falling back to scanning the page for `.m3u8`/`.mp4`/`.flv`/`.mkv` links.
pub(super) fn extract_media_url_from_html(html: &str) -> Option<String> {
    if let Some(pos) = html.find("player_aaaa") {
        let window_end = clamp_char_boundary(html, pos.saturating_add(PLAYER_AAAA_SCAN_WINDOW));
        let slice = &html[pos..window_end];
        if let Some(url) = extract_maccms_player_aaaa_url(slice) {
            return Some(url);
        }
        let unescaped_slice = slice.replace("\\/", "/");
        if let Some(url) = find_direct_media_url(&unescaped_slice) {
            return Some(url);
        }
    }

    let unescaped = html.replace("\\/", "/");
    find_direct_media_url(&unescaped)
}

fn extract_maccms_player_aaaa_url(slice: &str) -> Option<String> {
    let json_slice = extract_balanced_json_object(slice)?;
    let value: Value = serde_json::from_str(json_slice).ok()?;
    let obj = value.as_object()?;
    let raw_url = obj.get("url").and_then(Value::as_str)?.trim();
    if raw_url.is_empty() {
        return None;
    }

    let encrypt = parse_int_flag(obj.get("encrypt"));
    let decoded = match encrypt {
        1 => percent_decode_unescape(raw_url),
        2 => decode_base64_utf8(raw_url)
            .map(|b64_text| percent_decode_unescape(&b64_text))
            .unwrap_or_else(|| percent_decode_unescape(raw_url)),
        _ => raw_url.to_string(),
    };
    let trimmed = decoded.trim();
    let (clean, _) = split_tvbox_inline_headers(trimmed);
    if is_http_url(&clean) && (is_direct_media_url(&clean) || contains_media_extension(&clean)) {
        Some(trimmed.to_string())
    } else {
        None
    }
}

fn extract_balanced_json_object(text: &str) -> Option<&str> {
    let start = text.find('{')?;
    let mut depth = 0usize;
    let mut in_string = false;
    let mut escaped = false;

    for (offset, ch) in text[start..].char_indices() {
        if in_string {
            if escaped {
                escaped = false;
            } else if ch == '\\' {
                escaped = true;
            } else if ch == '"' {
                in_string = false;
            }
            continue;
        }
        match ch {
            '"' => in_string = true,
            '{' => depth += 1,
            '}' => {
                depth = depth.saturating_sub(1);
                if depth == 0 {
                    return Some(&text[start..start + offset + 1]);
                }
            }
            _ => {}
        }
    }
    None
}

fn parse_int_flag(val: Option<&Value>) -> i64 {
    let Some(v) = val else {
        return 0;
    };
    if let Some(n) = v.as_i64() {
        return n;
    }
    v.as_str()
        .and_then(|s| s.trim().parse::<i64>().ok())
        .unwrap_or(0)
}

fn find_direct_media_url(text: &str) -> Option<String> {
    let mut search_start = 0;
    while let Some(rel) = text[search_start..].find("http") {
        let start = search_start + rel;
        let rest = &text[start..];
        if !(rest.starts_with("http://") || rest.starts_with("https://")) {
            search_start = start + 4;
            continue;
        }
        let end = rest
            .find(|c: char| {
                matches!(
                    c,
                    '"' | '\'' | '<' | '>' | ' ' | '\t' | '\r' | '\n' | '\\' | ')' | ']'
                )
            })
            .unwrap_or(rest.len());
        let candidate = rest[..end].replace("&amp;", "&");
        if contains_media_extension(&candidate) {
            return Some(candidate);
        }
        search_start = start + end.max(4);
    }
    None
}

fn contains_media_extension(url: &str) -> bool {
    let lower = url.to_ascii_lowercase();
    lower.contains(".m3u8")
        || lower.contains(".mp4")
        || lower.contains(".flv")
        || lower.contains(".mkv")
}

/// Extracts the first usable `<iframe src="...">` (or `data-src`) attribute value from HTML.
pub(super) fn extract_first_iframe_src(html: &str) -> Option<String> {
    let lower = html.to_ascii_lowercase();
    let mut cursor = 0;

    while let Some(rel) = lower[cursor..].find("<iframe") {
        let tag_start = cursor + rel;
        let after_name = tag_start + "<iframe".len();
        if let Some(next_byte) = html.as_bytes().get(after_name)
            && !next_byte.is_ascii_whitespace()
            && *next_byte != b'>'
            && *next_byte != b'/'
        {
            cursor = after_name;
            continue;
        }
        let Some(tag_end_rel) = html[after_name..].find('>') else {
            break;
        };
        let tag_attrs = &html[after_name..after_name + tag_end_rel];
        if let Some(src) = extract_html_attr(tag_attrs, "src")
            .or_else(|| extract_html_attr(tag_attrs, "data-src"))
        {
            let cleaned = src.replace("&amp;", "&").trim().to_string();
            let cleaned_lower = cleaned.to_ascii_lowercase();
            if !cleaned.is_empty()
                && !cleaned_lower.starts_with("about:")
                && !cleaned_lower.starts_with("javascript:")
                && !cleaned.starts_with('#')
            {
                return Some(cleaned);
            }
        }
        cursor = after_name + tag_end_rel + 1;
    }
    None
}

fn extract_html_attr(tag_attrs: &str, attr_name: &str) -> Option<String> {
    let lower = tag_attrs.to_ascii_lowercase();
    let mut cursor = 0;

    while let Some(rel) = lower[cursor..].find(attr_name) {
        let pos = cursor + rel;
        let prev_ok = pos == 0
            || !tag_attrs.as_bytes()[pos - 1].is_ascii_alphanumeric()
                && tag_attrs.as_bytes()[pos - 1] != b'-'
                && tag_attrs.as_bytes()[pos - 1] != b'_';
        let after_name = pos + attr_name.len();
        cursor = after_name;
        if !prev_ok {
            continue;
        }

        let rest = tag_attrs[after_name..].trim_start();
        let Some(after_eq) = rest.strip_prefix('=') else {
            continue;
        };
        let val_start = after_eq.trim_start();
        if let Some(quoted) = val_start.strip_prefix('"') {
            if let Some(end) = quoted.find('"') {
                return Some(quoted[..end].to_string());
            }
        } else if let Some(quoted) = val_start.strip_prefix('\'') {
            if let Some(end) = quoted.find('\'') {
                return Some(quoted[..end].to_string());
            }
        } else {
            let end = val_start
                .find(|c: char| c.is_ascii_whitespace() || c == '>' || c == '/')
                .unwrap_or(val_start.len());
            if end > 0 {
                return Some(val_start[..end].to_string());
            }
        }
    }
    None
}

pub(super) fn is_http_url(url: &str) -> bool {
    url.starts_with("http://") || url.starts_with("https://")
}

fn clamp_char_boundary(s: &str, mut idx: usize) -> usize {
    idx = idx.min(s.len());
    while idx > 0 && !s.is_char_boundary(idx) {
        idx -= 1;
    }
    idx
}

/// Lightweight RFC 4648 Base64 decoder (standard & URL-safe, ignores ASCII whitespace).
pub(super) fn decode_base64_utf8(input: &str) -> Option<String> {
    let mut out = Vec::with_capacity(input.len() * 3 / 4);
    let mut buf = 0u32;
    let mut bits = 0u8;

    for &b in input.as_bytes() {
        let val = match b {
            b'A'..=b'Z' => b - b'A',
            b'a'..=b'z' => b - b'a' + 26,
            b'0'..=b'9' => b - b'0' + 52,
            b'+' | b'-' => 62,
            b'/' | b'_' => 63,
            b'=' => break,
            b' ' | b'\t' | b'\r' | b'\n' => continue,
            _ => return None,
        };
        buf = (buf << 6) | u32::from(val);
        bits += 6;
        if bits >= 8 {
            bits -= 8;
            out.push(((buf >> bits) & 0xFF) as u8);
        }
    }
    String::from_utf8(out).ok()
}

/// Decodes percent-encoded (`%XX`) and JS `escape()` (`%uXXXX`) strings.
pub(super) fn percent_decode_unescape(input: &str) -> String {
    let bytes = input.as_bytes();
    let mut out = String::with_capacity(input.len());
    let mut pending = Vec::new();
    let mut i = 0;

    let flush_pending = |pending: &mut Vec<u8>, out: &mut String| {
        if !pending.is_empty() {
            out.push_str(&String::from_utf8_lossy(pending));
            pending.clear();
        }
    };

    while i < bytes.len() {
        if bytes[i] == b'%' {
            if i + 5 < bytes.len()
                && (bytes[i + 1] == b'u' || bytes[i + 1] == b'U')
                && let Some(cp) = parse_hex_u16(&bytes[i + 2..i + 6])
                && let Some(ch) = char::from_u32(u32::from(cp))
            {
                flush_pending(&mut pending, &mut out);
                out.push(ch);
                i += 6;
                continue;
            }
            if i + 2 < bytes.len()
                && let Some(byte) = parse_hex_u8(bytes[i + 1], bytes[i + 2])
            {
                pending.push(byte);
                i += 3;
                continue;
            }
        }
        pending.push(bytes[i]);
        i += 1;
    }

    flush_pending(&mut pending, &mut out);
    out
}

fn parse_hex_digit(b: u8) -> Option<u8> {
    match b {
        b'0'..=b'9' => Some(b - b'0'),
        b'a'..=b'f' => Some(b - b'a' + 10),
        b'A'..=b'F' => Some(b - b'A' + 10),
        _ => None,
    }
}

fn parse_hex_u8(hi: u8, lo: u8) -> Option<u8> {
    Some((parse_hex_digit(hi)? << 4) | parse_hex_digit(lo)?)
}

fn parse_hex_u16(slice: &[u8]) -> Option<u16> {
    if slice.len() != 4 {
        return None;
    }
    let hi = parse_hex_u8(slice[0], slice[1])?;
    let lo = parse_hex_u8(slice[2], slice[3])?;
    Some((u16::from(hi) << 8) | u16::from(lo))
}
