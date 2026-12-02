use iris_model::HeaderEntry;
use serde_json::{Map, Value};
use url::Url;

/// Resolves `raw` against `base_url` when `raw` is a relative URL path.
pub fn resolve_relative_url(base_url: &str, raw: &str) -> String {
    let trimmed = raw.trim();
    if trimmed.is_empty() || has_url_scheme(trimmed) {
        return trimmed.to_string();
    }
    let Ok(base) = Url::parse(base_url) else {
        return trimmed.to_string();
    };
    match base.join(trimmed) {
        Ok(joined) => joined.to_string(),
        Err(_) => trimmed.to_string(),
    }
}

pub(crate) fn resolve_spider_url(base_url: &str, raw: &str) -> String {
    let trimmed = raw.trim();
    if trimmed
        .as_bytes()
        .get(..4)
        .is_some_and(|head| head.eq_ignore_ascii_case(b"img+"))
    {
        let prefix = &trimmed[..4];
        let rest = &trimmed[4..];
        return format!("{prefix}{}", resolve_spider_url(base_url, rest));
    }
    if let Some((url_part, suffix)) = trimmed.split_once(';') {
        format!("{};{suffix}", resolve_relative_url(base_url, url_part))
    } else {
        resolve_relative_url(base_url, trimmed)
    }
}

/// Resolves `"./` and `"../` relative path literals across a JSON document against `source_url`,
/// mirroring TVBoxOS `ApiConfig.fixContentPath` while skipping invalid or non-HTTP/file base URLs.
pub(crate) fn fix_content_path(source_url: &str, content: &str) -> String {
    let Ok(base) = Url::parse(source_url) else {
        return content.to_string();
    };
    if !matches!(base.scheme().to_ascii_lowercase().as_str(), "http" | "https" | "file") {
        return content.to_string();
    }
    if !content.contains("\"./") && !content.contains("\"../") {
        return content.to_string();
    }

    let mut out = String::with_capacity(content.len() + 64);
    let mut rest = content;
    while let Some(pos) = find_next_rel_quote(rest) {
        out.push_str(&rest[..pos + 1]);
        let after_open_quote = &rest[pos + 1..];
        if let Some(close_rel) = after_open_quote.find('"') {
            let candidate = &after_open_quote[..close_rel];
            if !candidate.contains('\\')
                && !candidate.contains('\n')
                && !candidate.contains('\r')
                && (candidate.starts_with("./") || candidate.starts_with("../"))
            {
                if let Ok(joined) = base.join(candidate) {
                    out.push_str(joined.as_str());
                } else {
                    out.push_str(candidate);
                }
                rest = &after_open_quote[close_rel..];
                continue;
            }
        }
        rest = after_open_quote;
    }
    out.push_str(rest);
    out
}

fn find_next_rel_quote(input: &str) -> Option<usize> {
    let a = input.find("\"./");
    let b = input.find("\"../");
    match (a, b) {
        (Some(x), Some(y)) => Some(x.min(y)),
        (Some(x), None) => Some(x),
        (None, Some(y)) => Some(y),
        (None, None) => None,
    }
}

pub(crate) fn resolve_if_path_like(base_url: &str, raw: &str) -> String {
    let trimmed = raw.trim();
    if trimmed.is_empty() || has_url_scheme(trimmed) {
        return trimmed.to_string();
    }
    let lower = trimmed.to_ascii_lowercase();
    if trimmed.starts_with("./")
        || trimmed.starts_with("../")
        || trimmed.starts_with('/')
        || has_extension(&lower, ".js")
        || has_extension(&lower, ".py")
        || has_extension(&lower, ".json")
        || has_extension(&lower, ".txt")
        || has_extension(&lower, ".m3u")
        || has_extension(&lower, ".m3u8")
    {
        resolve_relative_url(base_url, trimmed)
    } else {
        trimmed.to_string()
    }
}

pub(crate) fn parse_ext_field(source_url: &str, value: Option<&Value>) -> Option<String> {
    let val = value?;
    match val {
        Value::Null => None,
        Value::String(s) => {
            let trimmed = s.trim();
            if trimmed.is_empty() {
                return None;
            }
            if !has_url_scheme(trimmed) && !trimmed.starts_with('{') && !trimmed.starts_with('[') {
                let lower = trimmed.to_ascii_lowercase();
                let is_rel_prefix = trimmed.starts_with("./")
                    || trimmed.starts_with("../")
                    || trimmed.starts_with('/');
                let is_rel_script_path = trimmed.contains('/')
                    && (has_extension(&lower, ".json")
                        || has_extension(&lower, ".js")
                        || has_extension(&lower, ".txt")
                        || has_extension(&lower, ".py"));
                if is_rel_prefix || is_rel_script_path {
                    return Some(resolve_relative_url(source_url, trimmed));
                }
            }
            Some(trimmed.to_string())
        }
        Value::Object(_) | Value::Array(_) => serde_json::to_string(val).ok(),
        other => Some(other.to_string()),
    }
}

pub(crate) fn parse_entry_ext(ext_val: Option<&Value>) -> (Vec<String>, Vec<HeaderEntry>) {
    let Some(val) = ext_val else {
        return (Vec::new(), Vec::new());
    };
    let parsed_owned;
    let map = match val {
        Value::Object(m) => m,
        Value::String(s) => {
            let Ok(Value::Object(m)) = serde_json::from_str::<Value>(s.trim()) else {
                return (Vec::new(), Vec::new());
            };
            parsed_owned = m;
            &parsed_owned
        }
        _ => return (Vec::new(), Vec::new()),
    };

    let ext_flags = map
        .get("flag")
        .and_then(Value::as_array)
        .map(|arr| {
            arr.iter()
                .filter_map(Value::as_str)
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(ToOwned::to_owned)
                .collect()
        })
        .unwrap_or_default();

    let ext_headers = map
        .get("header")
        .and_then(Value::as_object)
        .map(|hdrs| {
            hdrs.iter()
                .filter_map(|(k, v)| {
                    let name = k.trim();
                    if name.is_empty() {
                        return None;
                    }
                    let value = match v {
                        Value::String(s) => s.trim().to_string(),
                        Value::Number(n) => n.to_string(),
                        _ => return None,
                    };
                    if value.is_empty() {
                        None
                    } else {
                        Some(HeaderEntry {
                            name: name.to_string(),
                            value,
                        })
                    }
                })
                .collect()
        })
        .unwrap_or_default();

    (ext_flags, ext_headers)
}

pub(crate) fn get_u32(obj: &Map<String, Value>, key: &str) -> Option<u32> {
    let val = obj.get(key)?;
    if let Some(n) = val.as_u64() {
        return u32::try_from(n).ok();
    }
    if let Some(n) = val.as_i64() {
        return u32::try_from(n).ok();
    }
    val.as_str().and_then(|s| s.trim().parse::<u32>().ok())
}

/// Strips `//` line comments and `/* ... */` block comments outside of JSON string literals.
pub(crate) fn strip_json_comments(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    let mut chars = input.chars().peekable();
    let mut in_string = false;
    let mut escaped = false;

    while let Some(ch) = chars.next() {
        if in_string {
            out.push(ch);
            if escaped {
                escaped = false;
            } else if ch == '\\' {
                escaped = true;
            } else if ch == '"' {
                in_string = false;
            }
            continue;
        }

        if ch == '"' {
            in_string = true;
            out.push(ch);
            continue;
        }

        if ch == '/' {
            match chars.peek() {
                Some('/') => {
                    chars.next();
                    for next in chars.by_ref() {
                        if next == '\n' {
                            out.push('\n');
                            break;
                        }
                    }
                    continue;
                }
                Some('*') => {
                    chars.next();
                    while let Some(next) = chars.next() {
                        if next == '*' && chars.peek() == Some(&'/') {
                            chars.next();
                            break;
                        }
                    }
                    continue;
                }
                _ => {}
            }
        }

        out.push(ch);
    }

    out
}

pub(crate) fn get_non_empty_str(obj: &Map<String, Value>, key: &str) -> Option<String> {
    obj.get(key)
        .and_then(Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToOwned::to_owned)
}

pub(crate) fn get_i32(obj: &Map<String, Value>, key: &str) -> Option<i32> {
    let val = obj.get(key)?;
    if let Some(n) = val.as_i64() {
        return i32::try_from(n).ok();
    }
    val.as_str().and_then(|s| s.trim().parse::<i32>().ok())
}

pub(crate) fn get_bool(obj: &Map<String, Value>, key: &str, default: bool) -> bool {
    let Some(val) = obj.get(key) else {
        return default;
    };
    if let Some(b) = val.as_bool() {
        return b;
    }
    if let Some(n) = val.as_i64() {
        return n != 0;
    }
    if let Some(s) = val.as_str() {
        return match s.trim().to_ascii_lowercase().as_str() {
            "1" | "true" => true,
            "0" | "false" => false,
            _ => default,
        };
    }
    default
}

pub(crate) fn has_extension(lower: &str, ext: &str) -> bool {
    let path_only = lower.split(['?', '#']).next().unwrap_or(lower);
    path_only.ends_with(ext)
}

fn has_url_scheme(value: &str) -> bool {
    let lower = value.to_ascii_lowercase();
    lower.starts_with("http://")
        || lower.starts_with("https://")
        || lower.starts_with("file://")
        || lower.starts_with("assets://")
        || lower.starts_with("clan://")
}
