use std::collections::HashMap;
use std::sync::{Arc, RwLock};

use base64::Engine as _;
use base64::engine::general_purpose::{STANDARD as BASE64_STANDARD, STANDARD_NO_PAD as BASE64_NO_PAD};
use encoding_rs::Encoding;
use iris_model::HeaderEntry;
use iris_net::HttpRequest;
use iris_net::HttpFetcher;
use iris_parse::resolve_relative_url;
use scraper::{ElementRef, Html, Selector};
use serde_json::{Value, json};
use tokio::runtime::Handle;
use tokio_util::sync::CancellationToken;

#[allow(dead_code)]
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
    http_request_sync(
        fetcher,
        handle,
        cancel,
        script_cache,
        cacheable_url,
        url,
        &json!({
            "method": method,
            "headers": parse_headers_json(headers_json).into_iter().map(|h| (h.name, h.value)).collect::<HashMap<String, String>>()
        }).to_string(),
    )
}

pub(crate) fn http_request_sync(
    fetcher: &Arc<dyn HttpFetcher>,
    handle: &Handle,
    cancel: &CancellationToken,
    script_cache: &Arc<RwLock<HashMap<String, String>>>,
    cacheable_url: Option<&str>,
    url: &str,
    opt_json: &str,
) -> String {
    if cancel.is_cancelled() {
        return json!({
            "status": 0,
            "body": "",
            "error": "operation cancelled",
        })
        .to_string();
    }

    let mut method = "GET".to_string();
    let mut headers_map = HashMap::new();
    let mut body_bytes: Option<Vec<u8>> = None;
    let mut follow_redirects = true;
    let mut timeout_ms = 30000;
    let mut buffer_mode = 0; // 0 = utf8/lossy, 2 = base64

    if let Ok(val) = serde_json::from_str::<Value>(opt_json) {
        if let Some(m) = val.get("method").and_then(|v| v.as_str()) {
            method = m.trim().to_ascii_uppercase();
        }
        if let Some(obj) = val.get("headers").and_then(|v| v.as_object()) {
            for (k, v) in obj {
                if let Some(s) = v.as_str() {
                    headers_map.insert(k.clone(), s.to_string());
                }
            }
        }
        if let Some(b) = val.get("body") {
            match b {
                Value::String(s) => {
                    body_bytes = Some(s.as_bytes().to_vec());
                }
                Value::Object(_) | Value::Array(_) => {
                    if let Ok(s) = serde_json::to_string(b) {
                        body_bytes = Some(s.as_bytes().to_vec());
                    }
                }
                _ => {}
            }
        }
        if let Some(data_val) = val.get("data") {
            match data_val {
                Value::String(s) => {
                    body_bytes = Some(s.as_bytes().to_vec());
                }
                Value::Object(_) => {
                    let mut pairs = Vec::new();
                    if let Some(obj) = data_val.as_object() {
                        for (k, v) in obj {
                            let vs = match v {
                                Value::String(s) => s.clone(),
                                _ => v.to_string(),
                            };
                            pairs.push(format!("{}={}", url::form_urlencoded::byte_serialize(k.as_bytes()).collect::<String>(), url::form_urlencoded::byte_serialize(vs.as_bytes()).collect::<String>()));
                        }
                    }
                    body_bytes = Some(pairs.join("&").as_bytes().to_vec());
                    if !headers_map.contains_key("Content-Type") && !headers_map.contains_key("content-type") {
                        headers_map.insert("Content-Type".to_string(), "application/x-www-form-urlencoded".to_string());
                    }
                }
                _ => {}
            }
        }
        if let Some(red) = val.get("redirect") {
            if red == 0 || red == false {
                follow_redirects = false;
            }
        }
        if let Some(to) = val.get("timeout").and_then(|v| v.as_u64()) {
            timeout_ms = to as u32;
        }
        if let Some(buf) = val.get("buffer").and_then(|v| v.as_u64()) {
            buffer_mode = buf as i32;
        }
    }

    let is_get = method == "GET" || method.is_empty();
    let should_cache = is_get && cacheable_url.is_some_and(|u| u == url);
    if should_cache {
        if let Ok(guard) = script_cache.read() {
            if let Some(cached) = guard.get(url) {
                let mut res_headers = HashMap::new();
                res_headers.insert("content-type".to_string(), "text/html; charset=utf-8".to_string());
                return json!({
                    "status": 200,
                    "code": 200,
                    "headers": res_headers,
                    "cookie": "",
                    "content": cached,
                    "body": cached,
                    "error": Value::Null,
                })
                .to_string();
            }
        }
    }

    let headers_vec: Vec<HeaderEntry> = headers_map
        .into_iter()
        .map(|(k, v)| HeaderEntry { name: k, value: v })
        .collect();

    let req = HttpRequest {
        method,
        url: url.to_string(),
        headers: headers_vec,
        body: body_bytes,
        follow_redirects,
        timeout_ms: Some(timeout_ms as u64),
    };

    match handle.block_on(fetcher.send_request(req, cancel.clone())) {
        Ok(resp) => {
            if should_cache {
                if let Ok(mut guard) = script_cache.write() {
                    let text_body = String::from_utf8_lossy(&resp.body).into_owned();
                    guard.insert(url.to_string(), text_body);
                }
            }

            let mut resp_headers = HashMap::new();
            let mut content_type_str = String::new();
            for h in &resp.headers {
                let k_lower = h.name.to_ascii_lowercase();
                if k_lower == "content-type" {
                    content_type_str = h.value.clone();
                }
                resp_headers.insert(k_lower, h.value.clone());
            }

            let mut set_cookie = String::new();
            for h in &resp.headers {
                if h.name.eq_ignore_ascii_case("set-cookie") {
                    if !set_cookie.is_empty() {
                        set_cookie.push_str("; ");
                    }
                    set_cookie.push_str(&h.value);
                }
            }

            // Detect encoding from Content-Type or body prefix
            let encoding = detect_encoding(&content_type_str, &resp.body);
            let (decoded_text, _, _) = encoding.decode(&resp.body);
            let text = decoded_text.into_owned();

            let body_output = if buffer_mode == 2 {
                BASE64_STANDARD.encode(&resp.body)
            } else {
                text.clone()
            };

            json!({
                "status": resp.status,
                "code": resp.status,
                "headers": resp_headers,
                "cookie": set_cookie,
                "content": text,
                "body": body_output,
                "error": Value::Null,
            })
            .to_string()
        }
        Err(err) => json!({
            "status": 0,
            "code": 0,
            "headers": {},
            "cookie": "",
            "content": "",
            "body": "",
            "error": err.to_string(),
        })
        .to_string(),
    }
}

fn detect_encoding(content_type: &str, body: &[u8]) -> &'static Encoding {
    let ct_lower = content_type.to_ascii_lowercase();
    if ct_lower.contains("gbk") || ct_lower.contains("gb2312") || ct_lower.contains("gb18030") {
        return encoding_rs::GBK;
    }
    if ct_lower.contains("utf-16le") {
        return encoding_rs::UTF_16LE;
    }
    if ct_lower.contains("utf-16be") {
        return encoding_rs::UTF_16BE;
    }

    // Heuristic: check if body contains GBK meta tag or is valid UTF-8
    if std::str::from_utf8(body).is_err() {
        return encoding_rs::GBK;
    }
    encoding_rs::UTF_8
}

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
        let attr = attr_name.trim();
        if let Some(val) = el.value().attr(attr) {
            return json!({ "found": true, "value": val }).to_string();
        }
        for desc in el.descendants().filter_map(ElementRef::wrap) {
            if let Some(val) = desc.value().attr(attr) {
                return json!({ "found": true, "value": val }).to_string();
            }
        }
        return json!({ "found": false, "value": "" }).to_string();
    }

    json!({ "found": false, "value": "" }).to_string()
}

pub(crate) fn html_traverse(fragment_html: &str, op: &str, selector_str: &str) -> String {
    let doc = parse_html_auto(fragment_html);
    let root_el = doc
        .root_element()
        .children()
        .filter_map(ElementRef::wrap)
        .next();

    let Some(el) = root_el else {
        return "[]".to_string();
    };

    let op_trim = op.trim().to_ascii_lowercase();
    let sel = if !selector_str.trim().is_empty() {
        Selector::parse(selector_str.trim()).ok()
    } else {
        None
    };

    let mut matched_elements = Vec::new();

    match op_trim.as_str() {
        "children" => {
            for child in el.children().filter_map(ElementRef::wrap) {
                if let Some(ref s) = sel {
                    if s.matches(&child) {
                        matched_elements.push(child);
                    }
                } else {
                    matched_elements.push(child);
                }
            }
        }
        "parent" => {
            if let Some(p) = el.parent().and_then(ElementRef::wrap) {
                if let Some(ref s) = sel {
                    if s.matches(&p) {
                        matched_elements.push(p);
                    }
                } else {
                    matched_elements.push(p);
                }
            }
        }
        "next" => {
            let mut next_el = el.next_sibling().and_then(ElementRef::wrap);
            while let Some(n) = next_el {
                if let Some(ref s) = sel {
                    if s.matches(&n) {
                        matched_elements.push(n);
                        break;
                    }
                } else {
                    matched_elements.push(n);
                    break;
                }
                next_el = n.next_sibling().and_then(ElementRef::wrap);
            }
        }
        "prev" => {
            let mut prev_el = el.prev_sibling().and_then(ElementRef::wrap);
            while let Some(p) = prev_el {
                if let Some(ref s) = sel {
                    if s.matches(&p) {
                        matched_elements.push(p);
                        break;
                    }
                } else {
                    matched_elements.push(p);
                    break;
                }
                prev_el = p.prev_sibling().and_then(ElementRef::wrap);
            }
        }
        "siblings" => {
            if let Some(p) = el.parent().and_then(ElementRef::wrap) {
                for sibling in p.children().filter_map(ElementRef::wrap) {
                    if sibling.id() != el.id() {
                        if let Some(ref s) = sel {
                            if s.matches(&sibling) {
                                matched_elements.push(sibling);
                            }
                        } else {
                            matched_elements.push(sibling);
                        }
                    }
                }
            }
        }
        "val" => {
            let val = el.value().attr("value").or_else(|| el.value().attr("val")).unwrap_or("");
            return json!([val]).to_string();
        }
        "has_class" | "hasclass" => {
            let cls = selector_str.trim();
            let mut found_has = el.value().has_class(cls, scraper::CaseSensitivity::CaseSensitive);
            if !found_has {
                if let Ok(sel) = Selector::parse(cls) {
                    found_has = doc.select(&sel).next().is_some() || el.value().has_class(cls, scraper::CaseSensitivity::CaseSensitive);
                }
            }
            return json!([found_has.to_string()]).to_string();
        }
        _ => {}
    }

    let res: Vec<String> = matched_elements.iter().map(|e| e.html()).collect();
    serde_json::to_string(&res).unwrap_or_else(|_| "[]".to_string())
}

pub(crate) fn console_log(level: &str, message: &str) {
    match level {
        "error" => tracing::warn!(target: "iris_script::console", "JS console.error: {message}"),
        "warn" => tracing::debug!(target: "iris_script::console", "JS console.warn: {message}"),
        _ => tracing::debug!(target: "iris_script::console", "JS console.log: {message}"),
    }
}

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
            results.push(text.trim().to_string());
        } else if mode_lower == "html" {
            results.push(element.html());
        } else if let Some(attr_val) = element.value().attr(mode) {
            results.push(attr_val.trim().to_string());
        } else {
            results.push(String::new());
        }
    }

    serde_json::to_string(&results).unwrap_or_else(|_| "[]".to_string())
}

pub(crate) fn base64_encode(input: &str) -> String {
    BASE64_STANDARD.encode(input.as_bytes())
}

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

pub(crate) fn md5_hex(input: &str) -> String {
    crate::crypto::crypto_hash("md5", &crate::crypto::hex_encode(input.as_bytes()))
}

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

#[allow(dead_code)]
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
