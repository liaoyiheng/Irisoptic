use std::collections::HashMap;
use std::sync::{Arc, RwLock};

use base64::Engine as _;
use base64::engine::general_purpose::{STANDARD as BASE64_STANDARD, STANDARD_NO_PAD as BASE64_NO_PAD};
use iris_model::HeaderEntry;
use iris_net::HttpFetcher;
use iris_parse::resolve_relative_url;
use md5::{Digest, Md5};
use scraper::{ElementRef, Html, Selector};
use serde_json::{Value, json};
use tokio::runtime::Handle;
use tokio_util::sync::CancellationToken;

/// Synchronous bridge used by `__iris_http_get(url, headersJson, method)` inside QuickJS.
/// Executes the async `HttpFetcher::get_text` on the provided Tokio handle.
/// When `cacheable_url` matches `url` (for static rule `ext` scripts on GET), the response body
/// is cached in `script_cache` to avoid repeated remote fetches across spider calls.
pub(crate) fn http_get_sync(
    fetcher: &Arc<dyn HttpFetcher>,
    handle: &Handle,
    cancel: &CancellationToken,
    script_cache: &Arc<RwLock<HashMap<String, String>>>,
    cacheable_url: Option<&str>,
    url: &str,
    headers_json: &str,
    method: &str,
) -> String {
    if cancel.is_cancelled() {
        return json!({
            "status": 0,
            "body": "",
            "error": "operation cancelled",
        })
        .to_string();
    }

    let normalized_method = method.trim().to_ascii_uppercase();
    let is_get = normalized_method.is_empty() || normalized_method == "GET";
    if !is_get {
        tracing::debug!(
            method = %normalized_method,
            url = %url,
            "JS spider requested non-GET method; falling back to HttpFetcher::get_text"
        );
    }

    let should_cache = is_get && cacheable_url.is_some_and(|u| u == url);
    if should_cache {
        if let Ok(guard) = script_cache.read() {
            if let Some(cached) = guard.get(url) {
                return json!({
                    "status": 200,
                    "body": cached,
                })
                .to_string();
            }
        }
    }

    let headers = parse_headers_json(headers_json);
    match handle.block_on(fetcher.get_text(url, &headers, cancel.clone())) {
        Ok(body) => {
            if should_cache {
                if let Ok(mut guard) = script_cache.write() {
                    guard.insert(url.to_string(), body.clone());
                }
            }
            json!({
                "status": 200,
                "body": body,
            })
            .to_string()
        }
        Err(err) => json!({
            "status": 0,
            "body": "",
            "error": err.to_string(),
        })
        .to_string(),
    }
}

/// Extracts `text`, `inner_html`, `outer_html`, or `attr:<name>` from the root element of an HTML fragment.
/// Returns a JSON object `{ "found": bool, "value": string }`.
pub(crate) fn html_extract_node(fragment_html: &str, mode: &str) -> String {
    let doc = parse_html_auto(fragment_html);
    let root_el = doc
        .root_element()
        .children()
        .filter_map(ElementRef::wrap)
        .next();

    let mode_trimmed = mode.trim();
    if mode_trimmed == "text" {
        let text: String = match root_el {
            Some(el) => el.text().collect(),
            None => doc.root_element().text().collect(),
        };
        return json!({ "found": true, "value": text }).to_string();
    }

    let Some(el) = root_el else {
        return json!({ "found": false, "value": "" }).to_string();
    };

    if mode_trimmed == "inner_html" {
        return json!({ "found": true, "value": el.inner_html() }).to_string();
    }
    if mode_trimmed == "outer_html" {
        return json!({ "found": true, "value": el.html() }).to_string();
    }
    if let Some(attr_name) = mode_trimmed.strip_prefix("attr:") {
        if let Some(val) = el.value().attr(attr_name.trim()) {
            return json!({ "found": true, "value": val }).to_string();
        }
        return json!({ "found": false, "value": "" }).to_string();
    }

    json!({ "found": false, "value": "" }).to_string()
}

/// Forwards JS `console.log`/`warn`/`error` output to `tracing`.
pub(crate) fn console_log(level: &str, message: &str) {
    match level {
        "error" => tracing::warn!(target: "iris_script::console", "JS console.error: {message}"),
        "warn" => tracing::debug!(target: "iris_script::console", "JS console.warn: {message}"),
        _ => tracing::debug!(target: "iris_script::console", "JS console.log: {message}"),
    }
}

/// Selects elements from `html` using `css_selector` and extracts text, outer HTML, or an attribute.
/// Returns a JSON array of strings.
pub(crate) fn html_select(html: &str, css_selector: &str, attr_or_text: &str) -> String {
    let selector_str = css_selector.trim();
    if selector_str.is_empty() {
        return "[]".to_string();
    }

    let Ok(selector) = Selector::parse(selector_str) else {
        return "[]".to_string();
    };

    let doc = parse_html_auto(html);
    let mode = attr_or_text.trim();
    let mode_lower = mode.to_ascii_lowercase();

    let mut results = Vec::new();
    for element in doc.select(&selector) {
        if mode_lower == "text" {
            let text: String = element.text().collect();
            let trimmed = text.trim();
            if !trimmed.is_empty() {
                results.push(trimmed.to_string());
            }
        } else if mode_lower == "html" {
            results.push(element.html());
        } else if let Some(attr_val) = element.value().attr(mode) {
            results.push(attr_val.trim().to_string());
        }
    }

    serde_json::to_string(&results).unwrap_or_else(|_| "[]".to_string())
}

/// Encodes a UTF-8 string into standard Base64.
pub(crate) fn base64_encode(input: &str) -> String {
    BASE64_STANDARD.encode(input.as_bytes())
}

/// Decodes a standard Base64 string into UTF-8 text (strips whitespace, tolerates missing padding,
/// lossy on non-UTF-8 bytes, empty on invalid Base64).
pub(crate) fn base64_decode(input: &str) -> String {
    let compact: String = input.chars().filter(|c| !c.is_ascii_whitespace()).collect();
    if compact.is_empty() {
        return String::new();
    }
    match BASE64_STANDARD
        .decode(&compact)
        .or_else(|_| BASE64_NO_PAD.decode(compact.trim_end_matches('=')))
    {
        Ok(bytes) => String::from_utf8_lossy(&bytes).into_owned(),
        Err(_) => String::new(),
    }
}

/// Computes the lowercase 32-character hexadecimal MD5 digest of `input`.
pub(crate) fn md5_hex(input: &str) -> String {
    let mut hasher = Md5::new();
    hasher.update(input.as_bytes());
    let digest = hasher.finalize();
    let mut out = String::with_capacity(32);
    for byte in digest {
        use std::fmt::Write as _;
        let _ = write!(&mut out, "{byte:02x}");
    }
    out
}

/// Resolves a potentially relative URL against `base_url`.
pub(crate) fn resolve_url(base_url: &str, raw: &str) -> String {
    resolve_relative_url(base_url, raw)
}

fn parse_html_auto(html: &str) -> Html {
    let prefix: String = html.chars().take(128).collect();
    let lower = prefix.to_ascii_lowercase();
    if lower.contains("<!doctype") || lower.contains("<html") || lower.contains("<body") {
        Html::parse_document(html)
    } else {
        Html::parse_fragment(html)
    }
}

fn parse_headers_json(raw: &str) -> Vec<HeaderEntry> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Vec::new();
    }
    let Ok(value) = serde_json::from_str::<Value>(trimmed) else {
        return Vec::new();
    };
    let Some(obj) = value.as_object() else {
        return Vec::new();
    };

    let mut headers = Vec::with_capacity(obj.len());
    for (name, val) in obj {
        let value_str = match val {
            Value::String(s) => s.trim().to_string(),
            Value::Number(n) => n.to_string(),
            Value::Bool(b) => b.to_string(),
            _ => continue,
        };
        if !name.trim().is_empty() && !value_str.is_empty() {
            headers.push(HeaderEntry {
                name: name.trim().to_string(),
                value: value_str,
            });
        }
    }
    headers
}
