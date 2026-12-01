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
    if let Some((url_part, suffix)) = trimmed.split_once(';') {
        format!("{};{suffix}", resolve_relative_url(base_url, url_part))
    } else {
        resolve_relative_url(base_url, trimmed)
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
                None
            } else if trimmed.starts_with("./") || trimmed.starts_with("../") {
                Some(resolve_relative_url(source_url, trimmed))
            } else {
                Some(trimmed.to_string())
            }
        }
        Value::Object(_) | Value::Array(_) => serde_json::to_string(val).ok(),
        other => Some(other.to_string()),
    }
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
