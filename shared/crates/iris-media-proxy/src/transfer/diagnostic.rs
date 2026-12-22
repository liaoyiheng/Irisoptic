use axum::{
    body::Body,
    http::{Response as HttpResponse, StatusCode, header},
    response::Response,
};

use super::{Task, Upstream, header_text};

pub(super) fn failure(status: StatusCode, code: &'static str) -> Response {
    HttpResponse::builder()
        .status(status)
        .header("X-Iris-Proxy-Diagnostic", code)
        .body(Body::empty())
        .expect("fixed proxy diagnostic")
}

pub(super) fn non_manifest(task: &Task, upstream: &Upstream, body: &[u8], head: bool) -> Response {
    let status = upstream.response.status().as_u16();
    let content_type = header_text(upstream.response.headers(), header::CONTENT_TYPE)
        .and_then(|value| value.split(';').next())
        .map(str::trim)
        .unwrap_or_default();
    let content_type = match content_type {
        "application/json"
        | "text/json"
        | "text/html"
        | "text/plain"
        | "application/octet-stream"
        | "application/vnd.apple.mpegurl"
        | "application/x-mpegURL" => content_type,
        _ => "other",
    };
    let mut diagnostic = format!("hls_non_m3u8;status={status}");
    if let Some((name, number)) = error_number(body) {
        diagnostic.push_str(&format!(";{name}={number}"));
    }
    tracing::warn!(
        req = task.request_id.as_deref(),
        task = %task.log_alias,
        status, content_type, diagnostic = %diagnostic,
        "upstream HLS manifest rejected"
    );
    HttpResponse::builder()
        .status(StatusCode::BAD_GATEWAY)
        .header("X-Iris-Proxy-Diagnostic", &diagnostic)
        .header(header::CONTENT_TYPE, "text/plain; charset=utf-8")
        .header(header::CONTENT_LENGTH, diagnostic.len())
        .body(if head {
            Body::empty()
        } else {
            Body::from(diagnostic)
        })
        .expect("diagnostic contains only fixed labels and integers")
}

// Inspect top-level fields only. Ignore nested objects, quoted messages and escapes.
fn error_number(body: &[u8]) -> Option<(&'static str, i32)> {
    let text = std::str::from_utf8(body.get(..body.len().min(8192))?).ok()?;
    let fields = text
        .trim_start_matches('\u{feff}')
        .trim()
        .strip_prefix('{')?
        .strip_suffix('}')?;
    let mut start = 0;
    let mut depth = 0usize;
    let mut quoted = false;
    let mut escaped = false;
    for (index, byte) in fields.bytes().chain([b',']).enumerate() {
        match byte {
            _ if escaped => escaped = false,
            b'\\' if quoted => escaped = true,
            b'"' => quoted = !quoted,
            _ if quoted => (),
            b'[' | b'{' => depth += 1,
            b']' | b'}' => depth = depth.checked_sub(1)?,
            b',' if depth == 0 => {
                let (key, value) = fields[start..index].split_once(':')?;
                start = index + 1;
                let key = match key.trim() {
                    "\"errno\"" => "errno",
                    "\"code\"" => "code",
                    "\"error_code\"" => "error_code",
                    _ => continue,
                };
                if let Ok(number) = axum::Json::<i32>::from_bytes(value.trim().as_bytes()) {
                    return Some((key, number.0));
                }
            }
            _ => (),
        }
    }
    None
}
