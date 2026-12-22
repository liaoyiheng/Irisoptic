use std::{collections::VecDeque, io, sync::Arc};

use axum::{
    body::Body,
    http::{HeaderValue, Method, StatusCode},
    response::Response,
};
use bytes::{Bytes, BytesMut};
use futures_util::{StreamExt, stream};
use parking_lot::Mutex;
use tokio::sync::{Notify, OwnedSemaphorePermit};
use tokio_util::{
    sync::{CancellationToken, DropGuard},
    task::AbortOnDropHandle,
};

use super::{
    ContentRange, Download, MediaInfo, RequestedRange, Source, Task, Upstream, fetch,
    media_response_headers,
    range_session::{CHUNK, WORKERS, can_split},
    transfer_error,
};

struct Chunk {
    bytes: Bytes,
    _slot: OwnedSemaphorePermit,
}

#[derive(Default)]
struct Cache {
    chunks: Mutex<VecDeque<io::Result<Chunk>>>,
    ready: Notify,
}

struct Reader {
    cache: Arc<Cache>,
    remaining: u64,
    cancel: CancellationToken,
    _guard: DropGuard,
    _permit: OwnedSemaphorePermit,
}

impl Reader {
    async fn next(mut self) -> io::Result<Option<(Bytes, Self)>> {
        if self.remaining == 0 {
            return Ok(None);
        }
        loop {
            if self.cancel.is_cancelled() {
                return Err(transfer_error());
            }
            let chunk = self.cache.chunks.lock().pop_front();
            if let Some(result) = chunk {
                let bytes = result?.bytes;
                self.remaining -= bytes.len() as u64;
                return Ok(Some((bytes, self)));
            }
            tokio::select! {
                _ = self.cancel.cancelled() => return Err(transfer_error()),
                _ = self.cache.ready.notified() => (),
            }
        }
    }
}

pub(super) fn first_range(bounds: ContentRange) -> ContentRange {
    ContentRange {
        end: bounds.end.min(bounds.start.saturating_add(CHUNK - 1)),
        ..bounds
    }
}

pub(super) fn response_headers(
    upstream: &Upstream,
    bounds: ContentRange,
    partial: bool,
) -> axum::http::response::Builder {
    let info = MediaInfo {
        content_range: partial.then_some(bounds),
        length: Some(bounds.len()),
        total: Some(bounds.total),
        unsatisfiable: false,
        can_resume: true,
        validator: None,
    };
    let status = if partial {
        StatusCode::PARTIAL_CONTENT
    } else {
        StatusCode::OK
    };
    media_response_headers(upstream, status, &info)
}

pub(super) struct Window {
    pub client: reqwest::Client,
    pub task: Arc<Task>,
    pub bounds: ContentRange,
    pub cancel: CancellationToken,
    pub first: Upstream,
    pub first_worker: OwnedSemaphorePermit,
    pub info: MediaInfo,
}

impl Window {
    pub(super) fn response(
        self,
        partial: bool,
        permit: OwnedSemaphorePermit,
    ) -> Result<Response, StatusCode> {
        let headers = response_headers(&self.first, self.bounds, partial);
        let cache = Arc::new(Cache::default());
        let reader = Reader {
            cache: cache.clone(),
            remaining: self.bounds.len(),
            cancel: self.cancel.clone(),
            _guard: self.cancel.clone().drop_guard(),
            _permit: permit,
        };
        let cancel = self.cancel.clone();
        let task = self.task.clone();
        tokio::spawn(async move {
            let _guard = cancel.clone().drop_guard();
            let lifetime = async {
                self.fill(&cache).await;
                std::future::pending::<()>().await;
            };
            tokio::select! {
                _ = cancel.cancelled() => (),
                _ = task.expired() => (),
                _ = lifetime => (),
            }
            cache.chunks.lock().clear();
        });
        headers
            .body(Body::from_stream(stream::try_unfold(reader, Reader::next)))
            .map_err(|_| StatusCode::BAD_GATEWAY)
    }

    async fn fill(self, cache: &Cache) {
        let source = self.first.source.clone();
        let validator = self.info.validator.clone();
        let mut first = Some((self.first, self.first_worker, self.info));
        let slots = self.task.ranges.slots.clone();
        // Reserve in file order before spawning. Later slices cannot starve the next reader.
        let ranges = stream::unfold(self.bounds, move |mut bounds| {
            let slots = slots.clone();
            async move {
                if bounds.start > bounds.end {
                    return None;
                }
                let next = first_range(bounds);
                bounds.start = next.end + 1;
                let slot = slots.acquire_owned().await.ok()?;
                Some(((next, slot), bounds))
            }
        });
        let downloads = ranges
            .map(|(range, slot)| {
                let job = Slice {
                    client: self.client.clone(),
                    task: self.task.clone(),
                    source: source.clone(),
                    validator: validator.clone(),
                    range,
                    slot,
                };
                AbortOnDropHandle::new(tokio::spawn(job.download(first.take())))
            })
            .buffered(WORKERS);
        tokio::pin!(downloads);
        while let Some(joined) = downloads.next().await {
            let result = joined.unwrap_or_else(|_| Err(transfer_error()));
            let failed = result.is_err();
            cache.chunks.lock().push_back(result);
            cache.ready.notify_one();
            if failed {
                break;
            }
        }
    }
}

type OpenSlice = (Upstream, OwnedSemaphorePermit, MediaInfo);

struct Slice {
    client: reqwest::Client,
    task: Arc<Task>,
    source: Source,
    validator: Option<HeaderValue>,
    range: ContentRange,
    slot: OwnedSemaphorePermit,
}

impl Slice {
    async fn open(&self) -> io::Result<OpenSlice> {
        let permit = self
            .task
            .ranges
            .workers
            .clone()
            .acquire_owned()
            .await
            .map_err(|_| transfer_error())?;
        let range = format!("bytes={}-{}", self.range.start, self.range.end);
        let upstream = fetch(
            &self.client,
            &self.task,
            self.source.clone(),
            Method::GET,
            Some(&range),
            self.validator.as_ref(),
        )
        .await
        .map_err(|_| transfer_error())?;
        let requested = RequestedRange::From {
            start: self.range.start,
            end: Some(self.range.end),
        };
        let info = MediaInfo::new(&upstream.response, Some(requested), true)
            .map_err(|_| transfer_error())?;
        if !can_split(&upstream)
            || info.content_range != Some(self.range)
            || (self.validator.is_some() && self.validator != info.validator)
        {
            return Err(transfer_error());
        }
        Ok((upstream, permit, info))
    }

    async fn download(self, first: Option<OpenSlice>) -> io::Result<Chunk> {
        let (upstream, permit, info) = match first {
            Some(first) => first,
            None => self.open().await?,
        };
        let mut download = Download {
            client: self.client,
            task: self.task,
            upstream,
            permit,
            info,
            received: 0,
            retries: 0,
        };
        let mut bytes = BytesMut::with_capacity(self.range.len() as usize);
        while let Some((data, next)) = download.next().await? {
            bytes.extend_from_slice(&data);
            download = next;
        }
        Ok(Chunk {
            bytes: bytes.freeze(),
            _slot: self.slot,
        })
    }
}
