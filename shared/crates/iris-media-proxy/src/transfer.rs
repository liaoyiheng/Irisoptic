use std::{io, sync::Arc, time::Instant};

use axum::{
    body::Body,
    http::{HeaderMap, HeaderValue, Method, Response as HttpResponse, StatusCode, header},
    response::Response,
};
use bytes::{Bytes, BytesMut};
use futures_util::stream;
use iris_model::HttpRequest;
use iris_net::filter_headers_for_redirect;
use tokio::sync::OwnedSemaphorePermit;

use crate::registry::{Source, Task};

mod hls;
mod range;
use range::{ContentRange, RequestedRange, range_not_satisfiable};

const MAX_MANIFEST: usize = 2 * 1024 * 1024;

struct Upstream {
    response: reqwest::Response,
    source: Source,
}

fn log_upstream_status(upstream: &Upstream, mapped_status: StatusCode) {
    tracing::warn!(
        upstream_status = upstream.response.status().as_u16(),
        mapped_status = mapped_status.as_u16(),
        host = upstream.source.url.host_str().unwrap_or("-"),
        "upstream media request returned an unexpected status"
    );
}

async fn fetch(
    client: &reqwest::Client,
    task: &Task,
    mut source: Source,
    method: Method,
    range: Option<&str>,
    if_range: Option<&HeaderValue>,
) -> Result<Upstream, StatusCode> {
    for hops in 0..=5 {
        let mut request = client.request(method.clone(), source.url.clone());
        for (name, value) in &source.headers {
            if ![
                "range",
                "if-range",
                "accept-encoding",
                "content-length",
                "transfer-encoding",
                "connection",
                "host",
            ]
            .iter()
            .any(|reserved| name.eq_ignore_ascii_case(reserved))
            {
                request = request.header(name, value);
            }
        }
        request = request.header(header::ACCEPT_ENCODING, "identity");
        if let Some(range) = range {
            request = request.header(header::RANGE, range);
        }
        if let Some(validator) = if_range {
            request = request.header(header::IF_RANGE, validator);
        }
        let response = until_cancelled(task, &source.url, request.send()).await?;
        if !matches!(response.status().as_u16(), 301 | 302 | 303 | 307 | 308) {
            return Ok(Upstream { response, source });
        }
        if hops == 5 {
            break;
        }
        let location = response
            .headers()
            .get(header::LOCATION)
            .and_then(|value| value.to_str().ok())
            .ok_or(StatusCode::BAD_GATEWAY)?;
        let location = source
            .url
            .join(location)
            .map_err(|_| StatusCode::BAD_GATEWAY)?;
        let destination = HttpRequest::get(location.as_str())
            .resolved_url()
            .map_err(|_| StatusCode::BAD_GATEWAY)?;
        source.headers = filter_headers_for_redirect(
            &source.url,
            &destination,
            &source.headers,
            &task.allowed_domains,
        );
        source.url = destination;
    }
    Err(StatusCode::BAD_GATEWAY)
}

async fn until_cancelled<T>(
    task: &Task,
    url: &url::Url,
    result: impl Future<Output = Result<T, reqwest::Error>>,
) -> Result<T, StatusCode> {
    tokio::pin!(result);
    let result = loop {
        tokio::select! {
            biased;
            _ = task.cancel.cancelled() => return Err(StatusCode::GONE),
            _ = tokio::time::sleep_until(task.deadline().into()) => {
                if task.is_expired(Instant::now()) {
                    return Err(StatusCode::GONE);
                }
            }
            result = &mut result => break result,
        }
    };
    result.map_err(|error| {
        let timeout = error.is_timeout();
        tracing::warn!(
            host = url.host_str().unwrap_or("-"),
            timeout,
            connect = error.is_connect(),
            "upstream media request failed"
        );
        if timeout { StatusCode::GATEWAY_TIMEOUT } else { StatusCode::BAD_GATEWAY }
    })
}

pub(crate) async fn respond(
    client: &reqwest::Client,
    task: Arc<Task>,
    source: Source,
    origin: &str,
    method: Method,
    headers: HeaderMap,
) -> Result<Response, StatusCode> {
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
    let mut normalized_range = None;
    if !known_manifest && let Some(request @ RequestedRange::Suffix(_)) = parsed {
        let probe = fetch(client, &task, source.clone(), Method::HEAD, None, None).await?;
        let total = header_text(probe.response.headers(), header::CONTENT_LENGTH)
            .and_then(|value| value.parse().ok());
        if probe.response.status() == StatusCode::OK
            && !is_manifest(&probe)
            && let Some(total) = total
        {
            let Some(bounds) = request.resolve(total) else {
                return Ok(range_not_satisfiable(Some(total)));
            };
            normalized_range = Some(format!("bytes={}-{}", bounds.start, bounds.end));
        }
    }
    let upstream = fetch(
        client,
        &task,
        source,
        method.clone(),
        normalized_range.as_deref().or(outgoing_range),
        None,
    )
    .await?;
    let status = upstream.response.status();
    if let Some(response) = check_upstream_status(&upstream)? {
        return Ok(response);
    }
    if is_manifest(&upstream) {
        let upstream = if method == Method::HEAD || status != StatusCode::OK {
            fetch(client, &task, upstream.source, Method::GET, None, None).await?
        } else {
            upstream
        };
        return manifest_response(&task, upstream, origin, method == Method::HEAD).await;
    }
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

fn check_upstream_status(upstream: &Upstream) -> Result<Option<Response>, StatusCode> {
    let status = upstream.response.status();
    if matches!(status, StatusCode::OK | StatusCode::PARTIAL_CONTENT) {
        return Ok(None);
    }
    if status == StatusCode::RANGE_NOT_SATISFIABLE {
        log_upstream_status(upstream, status);
        let total = header_text(upstream.response.headers(), header::CONTENT_RANGE)
            .and_then(|value| value.strip_prefix("bytes */"))
            .and_then(|value| value.parse().ok());
        return Ok(Some(range_not_satisfiable(total)));
    }
    let mapped_status = if status.is_client_error() {
        StatusCode::FAILED_DEPENDENCY
    } else {
        StatusCode::SERVICE_UNAVAILABLE
    };
    log_upstream_status(upstream, mapped_status);
    Err(mapped_status)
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
            let chunk = until_cancelled(
                &self.task,
                &self.upstream.source.url,
                self.upstream.response.chunk(),
            )
            .await;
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
        if upstream.source.url != self.upstream.source.url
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

async fn manifest_response(
    task: &Task,
    mut upstream: Upstream,
    origin: &str,
    head: bool,
) -> Result<Response, StatusCode> {
    if upstream.response.status() != StatusCode::OK {
        log_upstream_status(&upstream, StatusCode::BAD_GATEWAY);
        return Err(StatusCode::BAD_GATEWAY);
    }
    let url = &upstream.source.url;
    let reject = |reason| {
        tracing::warn!(
            host = url.host_str().unwrap_or("-"),
            reason,
            "upstream HLS manifest rejected"
        );
        StatusCode::BAD_GATEWAY
    };
    let mut body = BytesMut::new();
    while let Some(chunk) = until_cancelled(task, url, upstream.response.chunk()).await? {
        if body.len() + chunk.len() > MAX_MANIFEST {
            return Err(reject("body_size_limit"));
        }
        body.extend_from_slice(&chunk);
    }
    let manifest = std::str::from_utf8(&body).map_err(|_| reject("invalid_utf8"))?;
    let manifest = manifest.trim_start_matches('\u{FEFF}').trim_start();
    if !manifest.starts_with("#EXTM3U") {
        return Err(reject("missing_header"));
    }
    let rewritten = hls::rewrite(task, &upstream.source, origin, manifest).map_err(reject)?;
    HttpResponse::builder()
        .header(header::CONTENT_TYPE, "application/vnd.apple.mpegurl")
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
