use std::{io, sync::Arc};

use axum::{
    body::Body,
    http::{HeaderMap, HeaderValue, Method, Response as HttpResponse, StatusCode, header},
    response::Response,
};
use bytes::{Bytes, BytesMut};
use futures_util::stream;
use tokio::sync::OwnedSemaphorePermit;

use crate::registry::{Source, Task};

mod detect;
mod diagnostic;
mod hls;
mod range;
mod range_cache;
mod range_session;
pub(crate) mod torrent;
mod upstream;
use range::{ContentRange, RequestedRange, range_not_satisfiable};
pub(crate) use range_session::RangeSession;
use upstream::{Upstream, fetch, fetch_probe, until_cancelled};

const MAX_MANIFEST: usize = 2 * 1024 * 1024;

pub(crate) async fn respond(
    client: &reqwest::Client,
    task: Arc<Task>,
    source: Source,
    origin: &str,
    method: Method,
    headers: HeaderMap,
) -> Result<Response, StatusCode> {
    let (source, _) = task.refresh.current(source);
    let permit = task
        .requests
        .clone()
        .try_acquire_owned()
        .map_err(|_| StatusCode::TOO_MANY_REQUESTS)?;
    let range = headers
        .get(header::RANGE)
        .map(|value| value.to_str().unwrap_or_default());
    let parsed = range.and_then(RequestedRange::parse);
    let known_manifest = source.hls || source.url.path().to_ascii_lowercase().ends_with(".m3u8");
    let outgoing_range = if known_manifest {
        None
    } else {
        range.filter(|_| parsed.is_some())
    };
    let opening = range_session::open(
        client,
        &task,
        &source,
        origin,
        &method,
        outgoing_range,
        range.is_some(),
    );
    let mut upstream = match opening.await? {
        range_session::Opened::Response(response) => return Ok(response),
        range_session::Opened::Window(window) => {
            return respond_window(client, &task, window, origin, parsed.is_some(), permit).await;
        }
        range_session::Opened::Single(upstream) => upstream,
    };
    let head = method == Method::HEAD;
    let head_probe = head
        && upstream.response.status().is_success()
        && !is_manifest(&upstream)
        && detect::non_media_type(&upstream);
    if head_probe {
        // A text Content-Type can still carry an HLS manifest.
        upstream = fetch(client, &task, source, Method::GET, outgoing_range, None).await?;
    }
    if let Some(response) = inspect(&task, &mut upstream, !head || head_probe).await? {
        return Ok(response);
    }
    if is_manifest(&upstream) || upstream.format == Some("hls") {
        return finish_manifest(client, &task, upstream, origin, head, head && !head_probe).await;
    }
    let status = upstream.response.status();
    let info = MediaInfo::new(&upstream.response, parsed, range.is_some())?;
    if info.unsatisfiable {
        return Ok(range_not_satisfiable(info.total));
    }
    let response = media_response_headers(&upstream, status, &info);
    let body = if method == Method::HEAD {
        Body::empty()
    } else {
        let download = Download {
            client: client.clone(),
            task,
            upstream,
            permit,
            info,
            received: 0,
            retries: 0,
        };
        Body::from_stream(stream::try_unfold(download, Download::next))
    };
    response.body(body).map_err(|_| StatusCode::BAD_GATEWAY)
}

async fn respond_window(
    client: &reqwest::Client,
    task: &Arc<Task>,
    mut window: range_cache::Window,
    origin: &str,
    partial: bool,
    permit: OwnedSemaphorePermit,
) -> Result<Response, StatusCode> {
    let guard = window.cancel.clone().drop_guard();
    let inspection = inspect(task, &mut window.first, true);
    if let Some(response) = window
        .cancel
        .run_until_cancelled(inspection)
        .await
        .ok_or(StatusCode::GONE)??
    {
        return Ok(response);
    }
    if window.first.format == Some("hls") {
        return finish_manifest(client, task, window.first, origin, false, false).await;
    }
    guard.disarm();
    window.response(partial, permit)
}

async fn inspect(
    task: &Task,
    upstream: &mut Upstream,
    read_body: bool,
) -> Result<Option<Response>, StatusCode> {
    if let Some(response) = check_upstream_status(task, upstream) {
        return Ok(Some(response));
    }
    if !read_body || is_manifest(upstream) {
        return Ok(None);
    }
    match detect::probe(task, upstream).await? {
        detect::Detected::Format(format) => {
            upstream.format = Some(format);
            tracing::debug!(req = task.request_id.as_deref(), task = %task.log_alias, format, "detected upstream media format");
            Ok(None)
        }
        detect::Detected::NonMedia => {
            let code = "upstream_non_media";
            tracing::warn!(req = task.request_id.as_deref(), task = %task.log_alias, diagnostic = code, "upstream media probe rejected");
            Ok(Some(diagnostic::failure(StatusCode::BAD_GATEWAY, code)))
        }
        detect::Detected::Unknown => Ok(None),
    }
}

fn check_upstream_status(task: &Task, upstream: &Upstream) -> Option<Response> {
    let status = upstream.response.status();
    if matches!(status, StatusCode::OK | StatusCode::PARTIAL_CONTENT) {
        return None;
    }
    if status == StatusCode::RANGE_NOT_SATISFIABLE {
        let total = header_text(upstream.response.headers(), header::CONTENT_RANGE)
            .and_then(|value| value.strip_prefix("bytes */"))
            .and_then(|value| value.parse().ok());
        return Some(range_not_satisfiable(total));
    }
    let mapped_status = if status.is_client_error() {
        StatusCode::FAILED_DEPENDENCY
    } else {
        StatusCode::SERVICE_UNAVAILABLE
    };
    let code = match status.as_u16() {
        401 => Some("upstream_unauthorized"),
        403 => Some("upstream_forbidden"),
        404 | 410 => Some("upstream_not_found"),
        _ => None,
    };
    tracing::warn!(req = task.request_id.as_deref(), task = %task.log_alias,
        upstream_status = status.as_u16(), mapped_status = mapped_status.as_u16(),
        diagnostic = code, "upstream media request returned an unexpected status");
    if let Some(code) = code {
        Some(diagnostic::failure(mapped_status, code))
    } else {
        Some(
            HttpResponse::builder()
                .status(mapped_status)
                .body(Body::empty())
                .unwrap(),
        )
    }
}

fn media_response_headers(
    upstream: &Upstream,
    status: StatusCode,
    info: &MediaInfo,
) -> axum::http::response::Builder {
    let mut response = HttpResponse::builder()
        .status(status)
        .header(header::ACCEPT_RANGES, "bytes");
    let upstream_headers = upstream.response.headers();
    response = response.header(
        header::CONTENT_TYPE,
        upstream_headers
            .get(header::CONTENT_TYPE)
            .cloned()
            .unwrap_or_else(|| HeaderValue::from_static("application/octet-stream")),
    );
    if let Some(encoding) = upstream_headers.get(header::CONTENT_ENCODING) {
        response = response.header(header::CONTENT_ENCODING, encoding);
    }
    if let Some(content_range) = info.content_range {
        response = response.header(header::CONTENT_RANGE, content_range.to_string());
    }
    if let Some(length) = info.length {
        response = response.header(header::CONTENT_LENGTH, length);
    }
    if let Some(format) = upstream.format {
        response = response.header("X-Iris-Detected-Format", format);
    }
    response
}

struct MediaInfo {
    content_range: Option<ContentRange>,
    length: Option<u64>,
    total: Option<u64>,
    unsatisfiable: bool,
    can_resume: bool,
    validator: Option<HeaderValue>,
}

impl MediaInfo {
    fn new(
        upstream: &reqwest::Response,
        requested: Option<RequestedRange>,
        has_range: bool,
    ) -> Result<Self, StatusCode> {
        let headers = upstream.headers();
        let length =
            header_text(headers, header::CONTENT_LENGTH).and_then(|value| value.parse().ok());
        let content_range = if upstream.status() == StatusCode::PARTIAL_CONTENT {
            let parsed = header_text(headers, header::CONTENT_RANGE)
                .and_then(ContentRange::parse)
                .ok_or(StatusCode::BAD_GATEWAY)?;
            let expected = requested.and_then(|request| request.resolve(parsed.total));
            if expected.is_none_or(|want| {
                parsed.start != want.start || parsed.end > want.end || parsed.total != want.total
            }) || length.is_some_and(|length| length != parsed.len())
            {
                return Err(StatusCode::BAD_GATEWAY);
            }
            Some(parsed)
        } else {
            None
        };
        let total = content_range.map(|range| range.total).or(length);
        let unsatisfiable = has_range
            && (requested.is_none()
                || total.is_some_and(|total| {
                    requested.and_then(|range| range.resolve(total)).is_none()
                }));
        let validator = headers
            .get(header::ETAG)
            .filter(|value| value.as_bytes().starts_with(b"\""))
            .or_else(|| headers.get(header::LAST_MODIFIED))
            .cloned();
        let can_resume = content_range.is_some()
            || header_text(headers, header::ACCEPT_RANGES)
                .is_some_and(|value| value.eq_ignore_ascii_case("bytes"));
        Ok(Self {
            content_range,
            length: content_range.map(ContentRange::len).or(length),
            total,
            unsatisfiable,
            can_resume,
            validator,
        })
    }
}

fn header_text(headers: &HeaderMap, name: header::HeaderName) -> Option<&str> {
    headers.get(name).and_then(|value| value.to_str().ok())
}

struct Download {
    client: reqwest::Client,
    task: Arc<Task>,
    upstream: Upstream,
    permit: OwnedSemaphorePermit,
    info: MediaInfo,
    received: u64,
    retries: u8,
}

impl Download {
    async fn next(mut self) -> Result<Option<(Bytes, Self)>, io::Error> {
        let _ = &self.permit;
        if self.info.length == Some(self.received) {
            return Ok(None);
        }
        loop {
            let chunk = self.upstream.chunk(&self.task).await;
            match chunk {
                Ok(Some(bytes)) => {
                    let count = bytes.len() as u64;
                    if self
                        .info
                        .length
                        .is_some_and(|length| count > length - self.received)
                    {
                        return Err(transfer_error());
                    }
                    self.received += count;
                    self.task.add_bytes(bytes.len());
                    return Ok(Some((bytes, self)));
                }
                Ok(None) if self.info.length.is_none() => return Ok(None),
                Err(StatusCode::GONE) => return Err(transfer_error()),
                _ => self.resume().await?,
            }
        }
    }

    async fn resume(&mut self) -> Result<(), io::Error> {
        let (Some(length), Some(total), Some(validator)) = (
            self.info.length,
            self.info.total,
            self.info.validator.as_ref(),
        ) else {
            return Err(transfer_error());
        };
        if !self.info.can_resume || self.retries == 3 {
            return Err(transfer_error());
        }
        self.retries += 1;
        let original_start = self.info.content_range.map_or(0, |range| range.start);
        let expected = ContentRange {
            start: original_start + self.received,
            end: original_start + length - 1,
            total,
        };
        let range = format!("bytes={}-{}", expected.start, expected.end);
        let upstream = fetch(
            &self.client,
            &self.task,
            self.upstream.source.clone(),
            Method::GET,
            Some(&range),
            Some(validator),
        )
        .await
        .map_err(|_| transfer_error())?;
        let headers = upstream.response.headers();
        if (upstream.source.url != self.upstream.source.url
            && upstream.refreshed == self.upstream.refreshed)
            || upstream.response.status() != StatusCode::PARTIAL_CONTENT
            || header_text(headers, header::CONTENT_RANGE).and_then(ContentRange::parse)
                != Some(expected)
            || !(headers.get(header::ETAG) == Some(validator)
                || headers.get(header::LAST_MODIFIED) == Some(validator))
        {
            return Err(transfer_error());
        }
        self.upstream = upstream;
        Ok(())
    }
}

fn transfer_error() -> io::Error {
    io::Error::other("Upstream media transfer ended early or changed")
}

fn is_manifest(upstream: &Upstream) -> bool {
    upstream.source.hls
        || upstream
            .source
            .url
            .path()
            .to_ascii_lowercase()
            .ends_with(".m3u8")
        || header_text(upstream.response.headers(), header::CONTENT_TYPE).is_some_and(|value| {
            value
                .split(';')
                .next()
                .is_some_and(|kind| kind.to_ascii_lowercase().contains("mpegurl"))
        })
}

async fn finish_manifest(
    client: &reqwest::Client,
    task: &Arc<Task>,
    mut upstream: Upstream,
    origin: &str,
    head: bool,
    refetch: bool,
) -> Result<Response, StatusCode> {
    if refetch || upstream.response.status() == StatusCode::PARTIAL_CONTENT {
        upstream = fetch(client, task, upstream.source, Method::GET, None, None).await?;
        if let Some(response) = check_upstream_status(task, &upstream) {
            return Ok(response);
        }
    }
    manifest_response(task, upstream, origin, head).await
}

async fn manifest_response(
    task: &Task,
    mut upstream: Upstream,
    origin: &str,
    head: bool,
) -> Result<Response, StatusCode> {
    let reject = |reason| {
        tracing::warn!(
            req = task.request_id.as_deref(),
            task = %task.log_alias,
            reason,
            "upstream HLS manifest rejected"
        );
        StatusCode::BAD_GATEWAY
    };
    let mut body = BytesMut::new();
    while let Some(chunk) = upstream.chunk(task).await? {
        if body.len() + chunk.len() > MAX_MANIFEST {
            return Ok(diagnostic::non_manifest(task, &upstream, &[], head));
        }
        body.extend_from_slice(&chunk);
    }
    let manifest = std::str::from_utf8(&body).unwrap_or_default();
    let manifest = manifest
        .trim_start()
        .trim_start_matches('\u{FEFF}')
        .trim_start();
    if upstream.response.status() != StatusCode::OK || !manifest.starts_with("#EXTM3U") {
        return Ok(diagnostic::non_manifest(task, &upstream, &body, head));
    }
    let rewritten = hls::rewrite(task, &upstream.source, origin, manifest).map_err(reject)?;
    HttpResponse::builder()
        .header(header::CONTENT_TYPE, "application/vnd.apple.mpegurl")
        .header("X-Iris-Detected-Format", "hls")
        .header(header::CONTENT_LENGTH, rewritten.len())
        .body(if head {
            Body::empty()
        } else {
            Body::from(rewritten)
        })
        .map_err(|_| StatusCode::BAD_GATEWAY)
}

#[cfg(test)]
mod tests;
