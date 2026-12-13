pub mod bilibili;
pub mod douyu;
pub mod huya;

use std::{collections::BTreeMap, time::Duration};

use iris_model::{
    CancellationToken, ErrorCode, HttpFetcher, HttpRequest, HttpResponse, IrisError, LivePlatform,
    LiveRoomKey, LiveRoomSummary, LiveStreamCandidate, MediaFormatHint,
};
use serde_json::{Value, json};
use url::Url;

use crate::registry::RoomStatus;

const USER_AGENT: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
pub(crate) const DESKTOP_UA: &str = USER_AGENT;

async fn request(
    http: &dyn HttpFetcher,
    mut req: HttpRequest,
    cancel: &CancellationToken,
) -> Result<HttpResponse, IrisError> {
    let timeout = Duration::from_secs(10);
    req.cancel = cancel.child_token();
    let _cancel_on_drop = req.cancel.clone().drop_guard();
    req.timeout = Some(timeout);
    req.headers
        .entry("User-Agent".into())
        .or_insert_with(|| USER_AGENT.into());
    let endpoint = Url::parse(&req.url).ok();
    let result = tokio::select! {
        biased;
        _ = cancel.cancelled() => return Err(cancelled()),
        response = tokio::time::timeout(timeout, http.send(req)) => response,
    };
    let response = result.map_err(|_| {
        IrisError::new(ErrorCode::Timeout, "Live platform request timed out").retryable(true)
    })??;
    if !(200..300).contains(&response.status) {
        tracing::warn!(
            status = response.status,
            host = endpoint
                .as_ref()
                .and_then(Url::host_str)
                .unwrap_or_default(),
            path = endpoint.as_ref().map(Url::path).unwrap_or_default(),
            "Live platform HTTP request rejected"
        );
        let code = match response.status {
            429 => ErrorCode::RateLimited,
            500..=599 => ErrorCode::SiteUnavailable,
            _ => ErrorCode::UpstreamRejected,
        };
        let mut error = IrisError::new(code, format!("Live platform HTTP {}", response.status));
        error.retryable = response.status >= 500;
        error.details = Some(
            json!({ "httpStatus": response.status, "retryAfter": response.headers.get("retry-after").and_then(|header| header.to_str().ok()) }),
        );
        return Err(error);
    }
    if response.body.len() > 4 * 1024 * 1024 {
        return Err(protocol("Live response too large"));
    }
    Ok(response)
}

async fn fetch_json(
    http: &dyn HttpFetcher,
    req: HttpRequest,
    cancel: &CancellationToken,
) -> Result<Value, IrisError> {
    decode_json(&request(http, req, cancel).await?)
}

fn decode_json(response: &HttpResponse) -> Result<Value, IrisError> {
    serde_json::from_slice(&response.body).map_err(|_| protocol("Invalid live platform JSON"))
}

fn business_error(code: i64) -> IrisError {
    let mut error = IrisError::new(
        ErrorCode::UpstreamRejected,
        format!("Live platform rejected request ({code})"),
    );
    error.details = Some(json!({"businessCode": code}));
    error
}

fn cancelled() -> IrisError {
    IrisError::new(ErrorCode::Cancelled, "Live request cancelled")
}
fn protocol(message: &str) -> IrisError {
    IrisError::new(ErrorCode::Protocol, message)
}
pub(crate) fn auth_required() -> IrisError {
    IrisError::new(
        ErrorCode::PanAuthRequired,
        "Sign in to Bilibili to use this quality",
    )
}

fn text(value: &Value) -> Option<&str> {
    value
        .as_str()
        .map(str::trim)
        .filter(|text| !text.is_empty())
}
fn id(value: &Value) -> Option<String> {
    text(value)
        .map(str::to_owned)
        .or_else(|| value.as_u64().map(|number| number.to_string()))
}
fn u64_value(value: &Value) -> Option<u64> {
    value.as_u64().or_else(|| text(value)?.parse().ok())
}
fn i64_value(value: &Value) -> Option<i64> {
    value.as_i64().or_else(|| text(value)?.parse().ok())
}
fn flag(value: &Value) -> Option<bool> {
    value
        .as_bool()
        .or_else(|| i64_value(value).map(|number| number != 0))
}

fn first_text<'a>(row: &'a Value, keys: &[&str]) -> Option<&'a str> {
    keys.iter().find_map(|key| text(&row[*key]))
}
fn rows<'a>(value: &'a Value) -> impl Iterator<Item = &'a Value> {
    value.as_array().into_iter().flatten()
}

fn media_url(value: &str) -> Option<String> {
    let value = if value.starts_with("//") {
        format!("https:{value}")
    } else {
        value.to_owned()
    };
    let parsed = Url::parse(&value).ok()?;
    (matches!(parsed.scheme(), "http" | "https")
        && parsed.host().is_some()
        && parsed.username().is_empty()
        && parsed.password().is_none()
        && !value.chars().any(char::is_control))
    .then_some(value)
}

fn candidate(
    url: &str,
    id: &str,
    format: MediaFormatHint,
    referer: &str,
) -> Option<LiveStreamCandidate> {
    Some(LiveStreamCandidate {
        quality_id: id.into(),
        url: media_url(url)?,
        format,
        headers: BTreeMap::from([
            ("Referer".into(), referer.into()),
            ("User-Agent".into(), DESKTOP_UA.into()),
        ]),
        expires_at_ms: None,
    })
}

fn summary(
    platform: LivePlatform,
    room_id: String,
    title: Option<&str>,
    anchor: Option<&str>,
    cover: Option<&str>,
    count: Option<u64>,
    status: RoomStatus,
) -> LiveRoomSummary {
    LiveRoomSummary {
        key: LiveRoomKey { platform, room_id },
        title: title.unwrap_or_default().into(),
        anchor_name: anchor.unwrap_or_default().into(),
        cover_url: cover.and_then(media_url),
        is_live: status == RoomStatus::Online,
        viewer_count: count,
    }
}

fn room_id(value: &str) -> Result<&str, IrisError> {
    if value.is_empty() || value.len() > 30 || !value.bytes().all(|byte| byte.is_ascii_digit()) {
        return Err(IrisError::invalid_input("Invalid live room ID"));
    }
    Ok(value)
}
