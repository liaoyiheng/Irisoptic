use std::{collections::HashMap, sync::Arc};

use axum::{
    body::Body,
    http::{Method, StatusCode, header},
    response::Response,
};
use iris_model::{MediaFormatHint, ProxyStreamKind};
use parking_lot::Mutex;
use tokio::sync::Semaphore;
use tokio_util::sync::CancellationToken;

use super::{
    ContentRange, MediaInfo, RequestedRange, Source, Task, Upstream, detect, fetch, fetch_probe,
    header_text, is_manifest,
    range_cache::{Window, first_range, response_headers},
    range_not_satisfiable,
};

pub(super) const CHUNK: u64 = 1024 * 1024;
const MIN_SIZE: u64 = 2 * CHUNK;
pub(super) const WORKERS: usize = 4;
const SLOTS: usize = 16;

pub(crate) struct RangeSession {
    direct: bool,
    pub(super) workers: Arc<Semaphore>,
    pub(super) slots: Arc<Semaphore>,
    readers: Mutex<HashMap<String, CancellationToken>>,
}

impl RangeSession {
    pub(crate) fn new(kind: ProxyStreamKind, hint: MediaFormatHint) -> Self {
        Self {
            direct: kind == ProxyStreamKind::Direct
                && !matches!(
                    hint,
                    MediaFormatHint::Hls | MediaFormatHint::Flv | MediaFormatHint::MpegTs
                ),
            workers: Arc::new(Semaphore::new(WORKERS)),
            slots: Arc::new(Semaphore::new(SLOTS)),
            readers: Mutex::default(),
        }
    }

    pub(super) fn eligible(&self, source: &Source) -> bool {
        self.direct && source.depth == 0 && !live_or_manifest(source)
    }

    pub(crate) fn release(&self, alias: &str) {
        if let Some(reader) = self.readers.lock().remove(alias) {
            reader.cancel();
        }
    }

    // Each local or LAN alias owns its own seek window.
    pub(super) fn begin(&self, origin: &str, task: &Task) -> CancellationToken {
        let alias = origin.rsplit('/').next().unwrap_or(origin);
        let token = task.cancel.child_token();
        let mut readers = self.readers.lock();
        readers.retain(|_, reader| !reader.is_cancelled());
        if let Some(previous) = readers.insert(alias.to_owned(), token.clone()) {
            previous.cancel();
        }
        token
    }
}

fn live_or_manifest(source: &Source) -> bool {
    let path = source.url.path().to_ascii_lowercase();
    source.hls
        || path.contains("/live/")
        || path.ends_with("/live")
        || [".m3u8", ".mpd", ".flv", ".ts", ".m3u", ".ism", "/manifest"]
            .iter()
            .any(|suffix| path.ends_with(suffix))
}

pub(super) fn can_split(upstream: &Upstream) -> bool {
    let headers = upstream.response.headers();
    let mime = header_text(headers, header::CONTENT_TYPE)
        .unwrap_or_default()
        .split(';')
        .next()
        .unwrap_or_default()
        .trim()
        .to_ascii_lowercase();
    !is_manifest(upstream)
        && !detect::non_media_type(upstream)
        && !live_or_manifest(&upstream.source)
        && !matches!(
            mime.as_str(),
            "application/dash+xml" | "video/mp2t" | "video/x-flv"
        )
        && !headers.contains_key("icy-metaint")
        && !headers.contains_key("icy-name")
        && header_text(headers, header::CONTENT_ENCODING)
            .is_none_or(|s| s.eq_ignore_ascii_case("identity"))
}

pub(super) enum Opened {
    Single(Upstream),
    Response(Response),
    Window(Window),
}

// A bounded probe that fits in one slice needs neither a seek window nor a cache slot.
// Even with the main window full, it can stream through the regular request permit.
fn single_slice_probe(range: RequestedRange) -> bool {
    match range {
        RequestedRange::Suffix(count) => count <= CHUNK,
        RequestedRange::From {
            start,
            end: Some(end),
        } => end.saturating_sub(start) < CHUNK,
        RequestedRange::From { end: None, .. } => false,
    }
}

pub(super) async fn open(
    client: &reqwest::Client,
    task: &Arc<Task>,
    source: &Source,
    origin: &str,
    method: &Method,
    range: Option<&str>,
    has_range: bool,
) -> Result<Opened, StatusCode> {
    let requested = range.and_then(RequestedRange::parse);
    if has_range && requested.is_none() {
        return fetch(client, task, source.clone(), method.clone(), None, None)
            .await
            .map(Opened::Single);
    }
    let single = requested.is_some_and(single_slice_probe);
    let reader = if !single && task.ranges.eligible(source) && *method == Method::GET {
        task.ranges.begin(origin, task)
    } else {
        task.cancel.child_token()
    };
    let guard = reader.clone().drop_guard();
    let probe = probe(client, task, source, method, requested).await?;
    let mut normalized = None;
    if let Some(total) = probe.total.filter(|&n| n > 0 || requested.is_some()) {
        let full = RequestedRange::From {
            start: 0,
            end: None,
        };
        let Some(bounds) = requested.unwrap_or(full).resolve(total) else {
            return Ok(Opened::Response(range_not_satisfiable(Some(total))));
        };
        if matches!(requested, Some(RequestedRange::Suffix(_))) {
            normalized = Some(format!("bytes={}-{}", bounds.start, bounds.end));
        }
        if *method == Method::HEAD
            && let Some(upstream) = &probe.response
            && (probe.split || upstream.response.status() == StatusCode::PARTIAL_CONTENT)
        {
            let headers = response_headers(upstream, bounds, requested.is_some());
            return headers
                .body(Body::empty())
                .map(Opened::Response)
                .map_err(|_| StatusCode::BAD_GATEWAY);
        }
        // Only a confirmed large-file transfer is superseded by another request.
        // Concurrent single-connection GETs must still complete independently.
        if probe.split && !single && *method == Method::GET {
            let opening = open_window(client, task, source, bounds, &reader);
            if let Some(opened) = reader
                .run_until_cancelled(opening)
                .await
                .ok_or(StatusCode::GONE)??
            {
                if matches!(opened, Opened::Window(_)) {
                    guard.disarm();
                }
                return Ok(opened);
            }
        }
    }
    if let Some(upstream) = probe.response {
        return Ok(Opened::Single(upstream));
    }
    fetch(
        client,
        task,
        source.clone(),
        method.clone(),
        normalized.as_deref().or(range),
        None,
    )
    .await
    .map(Opened::Single)
}

async fn open_window(
    client: &reqwest::Client,
    task: &Arc<Task>,
    source: &Source,
    bounds: ContentRange,
    reader: &CancellationToken,
) -> Result<Option<Opened>, StatusCode> {
    let first_worker = task
        .ranges
        .workers
        .clone()
        .acquire_owned()
        .await
        .map_err(|_| StatusCode::GONE)?;
    let first = first_range(bounds);
    let range = format!("bytes={}-{}", first.start, first.end);
    let upstream = fetch(
        client,
        task,
        source.clone(),
        Method::GET,
        Some(&range),
        None,
    )
    .await?;
    if upstream.response.status() == StatusCode::OK {
        return Ok(Some(Opened::Single(upstream)));
    }
    if matches!(upstream.response.status().as_u16(), 401 | 403 | 404 | 410) {
        return Ok(Some(Opened::Single(upstream)));
    }
    if upstream.response.status() != StatusCode::PARTIAL_CONTENT || !can_split(&upstream) {
        return Ok(None);
    }
    let Ok(info) = MediaInfo::new(&upstream.response, RequestedRange::parse(&range), true) else {
        return Ok(None);
    };
    if info.content_range != Some(first) {
        return Ok(None);
    }
    Ok(Some(Opened::Window(Window {
        client: client.clone(),
        task: task.clone(),
        bounds,
        cancel: reader.clone(),
        first: upstream,
        first_worker,
        info,
    })))
}

#[derive(Default)]
struct Probe {
    pub total: Option<u64>,
    pub split: bool,
    pub response: Option<Upstream>,
}

async fn probe(
    client: &reqwest::Client,
    task: &Task,
    source: &Source,
    method: &Method,
    requested: Option<RequestedRange>,
) -> Result<Probe, StatusCode> {
    let eligible = task.ranges.eligible(source);
    if !eligible && !matches!(requested, Some(RequestedRange::Suffix(_))) {
        return Ok(Probe::default());
    }
    let head = fetch_probe(client, task, source.clone(), Method::HEAD, None).await;
    if let Ok(upstream) = head {
        let status = upstream.response.status();
        let headers = upstream.response.headers();
        let total = header_text(headers, header::CONTENT_LENGTH).and_then(|s| s.parse().ok());
        if status == StatusCode::OK && (total.is_some_and(|n| n > 0) || !can_split(&upstream)) {
            let split = eligible
                && can_split(&upstream)
                && total.is_some_and(|n| n >= MIN_SIZE)
                && header_text(headers, header::ACCEPT_RANGES)
                    .is_some_and(|s| s.eq_ignore_ascii_case("bytes"));
            return Ok(Probe {
                total: total
                    .filter(|_| !is_manifest(&upstream) && !detect::non_media_type(&upstream)),
                split,
                response: (*method == Method::HEAD && (requested.is_none() || split))
                    .then_some(upstream),
            });
        }
        if !matches!(status.as_u16(), 200 | 403 | 405 | 501)
            || (status == StatusCode::FORBIDDEN && task.refresh.enabled())
        {
            return Ok(Probe::default());
        }
    }
    if !eligible {
        return Ok(Probe::default());
    }
    let partial = fetch_probe(client, task, source.clone(), Method::GET, Some("bytes=0-0")).await;
    let upstream = match partial {
        Ok(upstream) => upstream,
        Err(StatusCode::GONE) => return Err(StatusCode::GONE),
        Err(_) => return Ok(Probe::default()),
    };
    if upstream.response.status() == StatusCode::OK {
        return Ok(Probe {
            response: Some(upstream),
            ..Probe::default()
        });
    }
    let bounds = header_text(upstream.response.headers(), header::CONTENT_RANGE)
        .and_then(ContentRange::parse);
    if upstream.response.status() != StatusCode::PARTIAL_CONTENT
        || !can_split(&upstream)
        || !matches!(
            bounds,
            Some(ContentRange {
                start: 0,
                end: 0,
                ..
            })
        )
    {
        return Ok(Probe::default());
    }
    let total = bounds.map(|range| range.total);
    Ok(Probe {
        total,
        split: total.is_some_and(|n| n >= MIN_SIZE),
        response: (*method == Method::HEAD).then_some(upstream),
    })
}
