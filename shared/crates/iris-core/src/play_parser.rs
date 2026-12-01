use std::time::Duration;

use iris_model::{HeaderEntry, ParseEntry};
use iris_net::HttpFetcher;
use iris_parse::resolve_relative_url;
use iris_source::{
    is_direct_media_url, merge_headers, percent_encode_url_component, split_tvbox_inline_headers,
};
use serde_json::{Map, Value};
use tokio_util::sync::CancellationToken;

#[path = "html_sniffer.rs"]
mod html_sniffer;

use html_sniffer::{extract_first_iframe_src, extract_media_url_from_html, is_http_url};
#[cfg(test)]
use html_sniffer::{decode_base64_utf8, percent_decode_unescape};

const CHROME_USER_AGENT: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
const MAX_JSON_PARSERS: usize = 5;
const JSON_PARSER_TIMEOUT: Duration = Duration::from_secs(5);
const HTML_SNIFF_TIMEOUT: Duration = Duration::from_secs(6);
const MAX_WEB_PARSERS: usize = 3;
const WEB_PARSER_TIMEOUT: Duration = Duration::from_secs(4);

/// Executes the full TVBox playback resolution chain for a `NeedsParser` HTTP(S) URL:
/// 1. Direct media check
/// 2. Type 1 JSON API parsers (`parses` with `raw_type == 1`, max 5, 5s each)
/// 3. Enhanced HTML / MacCMS (`encrypt=1/2`) / 1-hop `iframe` sniffing (6s)
/// 4. Type 0 Web parser sniffing fallback (`parses` with `raw_type == 0`, max 3, 4s each)
pub(super) async fn resolve_needs_parser(
    fetcher: &dyn HttpFetcher,
    raw_url: &str,
    headers: &[HeaderEntry],
    parses: &[ParseEntry],
    cancel: CancellationToken,
) -> Option<(String, Vec<HeaderEntry>)> {
    if cancel.is_cancelled() {
        return None;
    }

    // Step 1: Direct media URL can be promoted immediately without network calls.
    if is_direct_media_url(raw_url) {
        return Some((raw_url.to_string(), headers.to_vec()));
    }

    // Step 2: Type 1 JSON API parsers.
    if let Some(resolved) =
        try_json_parsers(fetcher, raw_url, headers, parses, cancel.clone()).await
    {
        return Some(resolved);
    }
    if cancel.is_cancelled() {
        return None;
    }

    // Step 3: Direct page HTML / MacCMS / 1-hop iframe sniffing.
    if let Some(resolved) =
        try_sniff_html_media_url(fetcher, raw_url, headers, HTML_SNIFF_TIMEOUT, cancel.clone())
            .await
    {
        return Some(resolved);
    }
    if cancel.is_cancelled() {
        return None;
    }

    // Step 4: Type 0 Web parser sniffing fallback.
    try_web_parsers(fetcher, raw_url, headers, parses, cancel).await
}

async fn try_json_parsers(
    fetcher: &dyn HttpFetcher,
    raw_url: &str,
    original_headers: &[HeaderEntry],
    parses: &[ParseEntry],
    cancel: CancellationToken,
) -> Option<(String, Vec<HeaderEntry>)> {
    let ua_headers = vec![HeaderEntry {
        name: "User-Agent".to_string(),
        value: CHROME_USER_AGENT.to_string(),
    }];

    for parser in parses
        .iter()
        .filter(|p| p.raw_type == 1 && is_http_url(p.url.trim()))
        .take(MAX_JSON_PARSERS)
    {
        if cancel.is_cancelled() {
            return None;
        }
        let req_url = build_parser_request_url(&parser.url, raw_url);
        let attempt_cancel = cancel.child_token();
        let fetched = tokio::time::timeout(
            JSON_PARSER_TIMEOUT,
            fetcher.get_text(&req_url, &ua_headers, attempt_cancel.clone()),
        )
        .await;
        let body = match fetched {
            Ok(Ok(text)) => text,
            Ok(Err(_)) => continue,
            Err(_) => {
                attempt_cancel.cancel();
                continue;
            }
        };
        if let Some(resolved) = parse_json_parser_response(&body, raw_url, original_headers) {
            return Some(resolved);
        }
    }
    None
}

async fn try_web_parsers(
    fetcher: &dyn HttpFetcher,
    raw_url: &str,
    original_headers: &[HeaderEntry],
    parses: &[ParseEntry],
    cancel: CancellationToken,
) -> Option<(String, Vec<HeaderEntry>)> {
    for parser in parses
        .iter()
        .filter(|p| p.raw_type == 0 && is_http_url(p.url.trim()))
        .take(MAX_WEB_PARSERS)
    {
        if cancel.is_cancelled() {
            return None;
        }
        let req_url = build_parser_request_url(&parser.url, raw_url);
        if let Some(resolved) = try_sniff_html_media_url(
            fetcher,
            &req_url,
            original_headers,
            WEB_PARSER_TIMEOUT,
            cancel.clone(),
        )
        .await
        {
            return Some(resolved);
        }
    }
    None
}

pub(super) async fn try_sniff_html_media_url(
    fetcher: &dyn HttpFetcher,
    page_url: &str,
    base_headers: &[HeaderEntry],
    timeout: Duration,
    cancel: CancellationToken,
) -> Option<(String, Vec<HeaderEntry>)> {
    let attempt_cancel = cancel.child_token();
    let result = tokio::time::timeout(timeout, async {
        let req_headers = with_default_user_agent(base_headers);
        let html = fetcher
            .get_text(page_url, &req_headers, attempt_cancel.clone())
            .await
            .ok()?;

        if let Some(found) = extract_media_url_from_html(&html) {
            return finalize_sniffed_url(&found, page_url, base_headers);
        }

        // Follow at most 1 iframe hop when top-level HTML has no direct media link.
        let iframe_src = extract_first_iframe_src(&html)?;
        let iframe_url = resolve_relative_url(page_url, &iframe_src);
        if !is_http_url(&iframe_url) || iframe_url == page_url {
            return None;
        }

        let mut iframe_headers = vec![HeaderEntry {
            name: "Referer".to_string(),
            value: page_url.to_string(),
        }];
        merge_headers(&mut iframe_headers, req_headers);

        let iframe_html = fetcher
            .get_text(&iframe_url, &iframe_headers, attempt_cancel.clone())
            .await
            .ok()?;
        let found = extract_media_url_from_html(&iframe_html)?;
        finalize_sniffed_url(&found, &iframe_url, base_headers)
    })
    .await;

    match result {
        Ok(Some(resolved)) => Some(resolved),
        Ok(None) => None,
        Err(_) => {
            attempt_cancel.cancel();
            None
        }
    }
}

fn build_parser_request_url(parser_url: &str, raw_url: &str) -> String {
    let base = parser_url.trim();
    let encoded = percent_encode_url_component(raw_url);
    if base.ends_with('=') || base.ends_with('?') || base.ends_with('&') {
        format!("{base}{encoded}")
    } else {
        format!("{base}{encoded}")
    }
}

fn parse_json_parser_response(
    body: &str,
    raw_url: &str,
    original_headers: &[HeaderEntry],
) -> Option<(String, Vec<HeaderEntry>)> {
    let cleaned = body.trim_start_matches('\u{feff}').trim();
    let value: Value = serde_json::from_str(cleaned).ok()?;
    let obj = value.as_object()?;
    let data_obj = obj.get("data").and_then(Value::as_object);

    let extracted = extract_url_field(obj.get("url"))
        .or_else(|| data_obj.and_then(|d| extract_url_field(d.get("url"))))?;

    let (clean_url, inline_headers) = split_tvbox_inline_headers(&extracted);
    if !is_playable_parser_url(&clean_url, raw_url) {
        return None;
    }

    let mut headers = parse_json_headers(
        obj.get("header")
            .or_else(|| obj.get("headers"))
            .or_else(|| data_obj.and_then(|d| d.get("header").or_else(|| d.get("headers")))),
    );
    merge_headers(&mut headers, inline_headers);
    merge_headers(&mut headers, original_headers.to_vec());

    Some((clean_url, headers))
}

fn extract_url_field(val: Option<&Value>) -> Option<String> {
    match val {
        Some(Value::String(s)) => {
            let trimmed = s.trim();
            (!trimmed.is_empty()).then(|| trimmed.to_string())
        }
        Some(Value::Array(arr)) => {
            for item in arr {
                if let Some(s) = item.as_str() {
                    let t = s.trim();
                    if is_http_url(t) || t.starts_with("//") {
                        return Some(t.to_string());
                    }
                }
            }
            arr.iter()
                .filter_map(Value::as_str)
                .map(str::trim)
                .find(|s| !s.is_empty())
                .map(str::to_string)
        }
        _ => None,
    }
}

fn parse_json_headers(val: Option<&Value>) -> Vec<HeaderEntry> {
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

fn is_playable_parser_url(candidate: &str, raw_url: &str) -> bool {
    if !is_http_url(candidate) || candidate == raw_url {
        return false;
    }
    if is_direct_media_url(candidate) {
        return true;
    }
    !looks_like_html_page(candidate)
}

fn looks_like_html_page(url: &str) -> bool {
    let without_fragment = url.split('#').next().unwrap_or(url);
    let path_part = without_fragment.split('?').next().unwrap_or(without_fragment);
    let lower = path_part.to_ascii_lowercase();
    lower.ends_with(".html")
        || lower.ends_with(".htm")
        || lower.ends_with(".shtml")
        || lower.ends_with(".xhtml")
}

fn finalize_sniffed_url(
    found: &str,
    referer_fallback: &str,
    base_headers: &[HeaderEntry],
) -> Option<(String, Vec<HeaderEntry>)> {
    let (clean_url, inline_headers) = split_tvbox_inline_headers(found);
    if !is_http_url(&clean_url) {
        return None;
    }
    let mut headers = base_headers.to_vec();
    merge_headers(&mut headers, inline_headers);
    if !headers
        .iter()
        .any(|h| h.name.eq_ignore_ascii_case("referer"))
    {
        headers.push(HeaderEntry {
            name: "Referer".to_string(),
            value: referer_fallback.to_string(),
        });
    }
    Some((clean_url, headers))
}

fn with_default_user_agent(base_headers: &[HeaderEntry]) -> Vec<HeaderEntry> {
    let mut headers = base_headers.to_vec();
    if !headers
        .iter()
        .any(|h| h.name.eq_ignore_ascii_case("user-agent"))
    {
        headers.push(HeaderEntry {
            name: "User-Agent".to_string(),
            value: CHROME_USER_AGENT.to_string(),
        });
    }
    headers
}

#[cfg(test)]
#[path = "play_parser_tests.rs"]
mod tests;
