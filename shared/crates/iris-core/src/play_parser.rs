use std::sync::Arc;
use std::time::Duration;

use iris_model::{HeaderEntry, ParseEntry, SubtitleTrack};
use iris_net::HttpFetcher;
use iris_parse::resolve_relative_url;
use iris_source::{
    DEFAULT_VIP_FLAGS, is_direct_media_url, merge_headers, percent_encode_url_component,
    split_tvbox_inline_headers,
};
use serde_json::{Map, Value};
use tokio::task::JoinSet;
use tokio_util::sync::CancellationToken;

#[path = "html_sniffer.rs"]
mod html_sniffer;

use html_sniffer::{extract_first_iframe_src, extract_media_url_from_html, is_http_url};
#[cfg(test)]
use html_sniffer::{decode_base64_utf8, percent_decode_unescape};

const CHROME_USER_AGENT: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
const MAX_JSON_PARSERS: usize = 5;
const JSON_PARSER_TIMEOUT: Duration = Duration::from_secs(5);
const HTML_SNIFF_TIMEOUT: Duration = Duration::from_secs(4);
const MAX_WEB_PARSERS: usize = 3;
const WEB_PARSER_TIMEOUT: Duration = Duration::from_secs(4);

#[derive(Debug, Clone, PartialEq, Eq)]
pub(super) struct ParsedPlayResult {
    pub url: String,
    pub headers: Vec<HeaderEntry>,
    pub subtitles: Vec<SubtitleTrack>,
    pub danmaku_url: Option<String>,
    pub format_hint_override: Option<String>,
}

/// Executes the full TVBox playback resolution chain for a `NeedsParser` HTTP(S) URL:
/// 1. Direct media check
/// 2. Type 1 JSON API parsers (`parses` with `raw_type == 1`, filtered by `play_flag`/`flags`,
///    raced concurrently like TVBoxOS `JsonParallel`, max 5, 5s timeout)
/// 3. Enhanced HTML / MacCMS (`encrypt=1/2`) / 1-hop `iframe` sniffing (6s)
/// 4. Type 0 Web parser sniffing fallback (`parses` with `raw_type == 0`, max 3, 4s each)
pub(super) async fn resolve_needs_parser(
    fetcher: Arc<dyn HttpFetcher>,
    raw_url: &str,
    headers: &[HeaderEntry],
    parses: &[ParseEntry],
    play_flag: &str,
    config_flags: &[String],
    cancel: CancellationToken,
) -> Option<ParsedPlayResult> {
    if cancel.is_cancelled() {
        return None;
    }

    // Step 1: Direct media URL can be promoted immediately without network calls.
    if is_direct_media_url(raw_url) {
        return Some(ParsedPlayResult {
            url: raw_url.to_string(),
            headers: headers.to_vec(),
            subtitles: Vec::new(),
            danmaku_url: None,
            format_hint_override: None,
        });
    }

    // Step 2: Concurrent Type 1 JSON API parsers (JsonParallel).
    if let Some(resolved) = try_json_parsers_parallel(
        Arc::clone(&fetcher),
        raw_url,
        headers,
        parses,
        play_flag,
        config_flags,
        cancel.clone(),
    )
    .await
    {
        return Some(resolved);
    }
    if cancel.is_cancelled() {
        return None;
    }

    // Step 3 & 4: Race direct page HTML/MacCMS/iframe sniffing against Type 0 Web parsers concurrently.
    let (url, sniffed_headers) = race_sniff_and_web_parsers(
        fetcher,
        raw_url,
        headers,
        parses,
        play_flag,
        config_flags,
        cancel,
    )
    .await?;
    Some(ParsedPlayResult {
        url,
        headers: sniffed_headers,
        subtitles: Vec::new(),
        danmaku_url: None,
        format_hint_override: None,
    })
}

fn select_parsers_for_flag<'a>(
    parses: &'a [ParseEntry],
    raw_type: i32,
    play_flag: &str,
    config_flags: &[String],
    limit: usize,
) -> Vec<&'a ParseEntry> {
    let flag_trimmed = play_flag.trim();
    let eligible: Vec<&ParseEntry> = parses
        .iter()
        .filter(|p| p.raw_type == raw_type && is_http_url(p.url.trim()))
        .collect();

    if eligible.is_empty() {
        return Vec::new();
    }

    let mut matched_specific: Vec<&ParseEntry> = Vec::new();
    let mut generic: Vec<&ParseEntry> = Vec::new();

    for p in &eligible {
        if p.ext_flags.is_empty() {
            generic.push(*p);
        } else if !flag_trimmed.is_empty()
            && p.ext_flags
                .iter()
                .any(|f| f.trim().eq_ignore_ascii_case(flag_trimmed))
        {
            matched_specific.push(*p);
        }
    }

    let is_vip_or_flagged = !flag_trimmed.is_empty()
        && (config_flags
            .iter()
            .any(|f| f.trim().eq_ignore_ascii_case(flag_trimmed))
            || DEFAULT_VIP_FLAGS
                .iter()
                .any(|f| f.eq_ignore_ascii_case(flag_trimmed)));

    let mut ordered = Vec::with_capacity(limit);
    for p in matched_specific {
        if ordered.len() >= limit {
            break;
        }
        ordered.push(p);
    }
    if is_vip_or_flagged || ordered.is_empty() {
        for p in generic {
            if ordered.len() >= limit {
                break;
            }
            ordered.push(p);
        }
    }
    if ordered.is_empty() {
        for p in eligible {
            if ordered.len() >= limit {
                break;
            }
            ordered.push(p);
        }
    }
    ordered
}

async fn try_json_parsers_parallel(
    fetcher: Arc<dyn HttpFetcher>,
    raw_url: &str,
    original_headers: &[HeaderEntry],
    parses: &[ParseEntry],
    play_flag: &str,
    config_flags: &[String],
    cancel: CancellationToken,
) -> Option<ParsedPlayResult> {
    let selected = select_parsers_for_flag(parses, 1, play_flag, config_flags, MAX_JSON_PARSERS);
    if selected.is_empty() {
        return None;
    }

    let race_cancel = cancel.child_token();
    let mut join_set = JoinSet::new();

    for parser in selected {
        let req_url = build_parser_request_url(&parser.url, raw_url);
        let mut req_headers = parser.ext_headers.clone();
        if !req_headers
            .iter()
            .any(|h| h.name.eq_ignore_ascii_case("user-agent"))
        {
            req_headers.push(HeaderEntry {
                name: "User-Agent".to_string(),
                value: CHROME_USER_AGENT.to_string(),
            });
        }
        let f = Arc::clone(&fetcher);
        let raw_owned = raw_url.to_string();
        let orig_headers = original_headers.to_vec();
        let attempt_cancel = race_cancel.child_token();

        join_set.spawn(async move {
            let fetched = tokio::time::timeout(
                JSON_PARSER_TIMEOUT,
                f.get_text(&req_url, &req_headers, attempt_cancel.clone()),
            )
            .await;
            let body = match fetched {
                Ok(Ok(text)) => text,
                Ok(Err(_)) => return None,
                Err(_) => {
                    attempt_cancel.cancel();
                    return None;
                }
            };
            parse_json_parser_response(&body, &raw_owned, &orig_headers)
        });
    }

    let mut winner = None;
    while let Some(joined) = join_set.join_next().await {
        if let Ok(Some(resolved)) = joined {
            race_cancel.cancel();
            winner = Some(resolved);
            break;
        }
    }
    join_set.abort_all();
    winner
}

async fn race_sniff_and_web_parsers(
    fetcher: Arc<dyn HttpFetcher>,
    raw_url: &str,
    original_headers: &[HeaderEntry],
    parses: &[ParseEntry],
    play_flag: &str,
    config_flags: &[String],
    cancel: CancellationToken,
) -> Option<(String, Vec<HeaderEntry>)> {
    let selected = select_parsers_for_flag(parses, 0, play_flag, config_flags, MAX_WEB_PARSERS);
    if selected.is_empty() {
        return try_sniff_html_media_url(
            fetcher.as_ref(),
            raw_url,
            original_headers,
            HTML_SNIFF_TIMEOUT,
            cancel,
        )
        .await;
    }

    let race_cancel = cancel.child_token();
    let mut join_set = JoinSet::new();

    {
        let f = Arc::clone(&fetcher);
        let page_url = raw_url.to_string();
        let headers = original_headers.to_vec();
        let attempt_cancel = race_cancel.child_token();
        join_set.spawn(async move {
            try_sniff_html_media_url(
                f.as_ref(),
                &page_url,
                &headers,
                HTML_SNIFF_TIMEOUT,
                attempt_cancel,
            )
            .await
        });
    }

    for parser in selected {
        let f = Arc::clone(&fetcher);
        let req_url = build_parser_request_url(&parser.url, raw_url);
        let mut req_headers = original_headers.to_vec();
        merge_headers(&mut req_headers, parser.ext_headers.clone());
        let attempt_cancel = race_cancel.child_token();
        join_set.spawn(async move {
            try_sniff_html_media_url(
                f.as_ref(),
                &req_url,
                &req_headers,
                WEB_PARSER_TIMEOUT,
                attempt_cancel,
            )
            .await
        });
    }

    let mut winner = None;
    while let Some(joined) = join_set.join_next().await {
        if let Ok(Some(resolved)) = joined {
            race_cancel.cancel();
            winner = Some(resolved);
            break;
        }
    }
    join_set.abort_all();
    winner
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
    } else if base.contains('?') {
        format!("{base}&url={encoded}")
    } else {
        format!("{base}?url={encoded}")
    }
}

fn parse_json_parser_response(
    body: &str,
    raw_url: &str,
    original_headers: &[HeaderEntry],
) -> Option<ParsedPlayResult> {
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

    let subtitles = parse_json_subtitles(
        obj.get("subs")
            .or_else(|| obj.get("subtitles"))
            .or_else(|| data_obj.and_then(|d| d.get("subs").or_else(|| d.get("subtitles")))),
    );
    let danmaku_url = extract_non_empty_str(
        obj.get("danmaku")
            .or_else(|| obj.get("danmuku"))
            .or_else(|| data_obj.and_then(|d| d.get("danmaku").or_else(|| d.get("danmuku")))),
    );
    let format_hint_override = extract_non_empty_str(
        obj.get("format")
            .or_else(|| data_obj.and_then(|d| d.get("format"))),
    );

    Some(ParsedPlayResult {
        url: clean_url,
        headers,
        subtitles,
        danmaku_url,
        format_hint_override,
    })
}

fn extract_non_empty_str(val: Option<&Value>) -> Option<String> {
    val.and_then(Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToOwned::to_owned)
}

fn parse_json_subtitles(val: Option<&Value>) -> Vec<SubtitleTrack> {
    let Some(v) = val else {
        return Vec::new();
    };
    let mut out = Vec::new();
    match v {
        Value::String(s) => {
            let trimmed = s.trim();
            if !trimmed.is_empty() {
                out.push(SubtitleTrack {
                    url: trimmed.to_string(),
                    title: None,
                    language: None,
                    format: None,
                });
            }
        }
        Value::Array(arr) => {
            for item in arr {
                match item {
                    Value::String(s) => {
                        let trimmed = s.trim();
                        if !trimmed.is_empty() {
                            out.push(SubtitleTrack {
                                url: trimmed.to_string(),
                                title: None,
                                language: None,
                                format: None,
                            });
                        }
                    }
                    Value::Object(map) => {
                        let Some(url) = map
                            .get("url")
                            .and_then(Value::as_str)
                            .map(str::trim)
                            .filter(|s| !s.is_empty())
                        else {
                            continue;
                        };
                        out.push(SubtitleTrack {
                            url: url.to_string(),
                            title: extract_non_empty_str(map.get("name").or_else(|| map.get("title"))),
                            language: extract_non_empty_str(map.get("lang").or_else(|| map.get("language"))),
                            format: extract_non_empty_str(map.get("format")),
                        });
                    }
                    _ => {}
                }
            }
        }
        _ => {}
    }
    out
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

#[cfg(test)]
mod build_url_tests {
    use super::build_parser_request_url;

    #[test]
    fn builds_parser_request_url_for_all_base_endings() {
        let raw = "https://v.qq.com/x/cover/abc.html?a=1";
        let expected_encoded = "https%3A%2F%2Fv.qq.com%2Fx%2Fcover%2Fabc.html%3Fa%3D1";

        assert_eq!(
            build_parser_request_url("https://jx.test/api?url=", raw),
            format!("https://jx.test/api?url={expected_encoded}")
        );
        assert_eq!(
            build_parser_request_url("https://jx.test/api?", raw),
            format!("https://jx.test/api?{expected_encoded}")
        );
        assert_eq!(
            build_parser_request_url("https://jx.test/api?k=1&", raw),
            format!("https://jx.test/api?k=1&{expected_encoded}")
        );
        assert_eq!(
            build_parser_request_url(" https://jx.test/api?key=abc ", raw),
            format!("https://jx.test/api?key=abc&url={expected_encoded}")
        );
        assert_eq!(
            build_parser_request_url("https://jx.test/api", raw),
            format!("https://jx.test/api?url={expected_encoded}")
        );
    }
}
