//! Concurrent HLS `.ts` / `.m4s` sliding-window prefetcher, singleflight deduplication,
//! and bounded LRU segment cache for `StreamProxyServer`.

use std::collections::HashMap;
use std::io;
use std::sync::{Arc, Mutex as StdMutex};
use std::time::{Duration, Instant};

use axum::body::Bytes;
use axum::http::{HeaderMap, StatusCode, header};
use tokio::io::AsyncWriteExt;
use tokio::net::TcpStream;
use tokio::sync::{Notify, Semaphore};
use tokio_util::sync::CancellationToken;

use crate::stream_proxy::{ProxyStreamSpec, StreamProxyInner, fetch_with_redirects};
use crate::stream_proxy_hls::{
    MAX_PLAYLIST_BYTES, response_looks_like_hls, rewrite_hls_playlist_with_segments,
};

const HLS_CACHE_MAX_BYTES: usize = 24 * 1024 * 1024;
const HLS_MAX_SEGMENT_BYTES: usize = 12 * 1024 * 1024;
const HLS_PREFETCH_WINDOW: usize = 5;
const HLS_MAX_WORKERS_PER_STREAM: usize = 5;
const HLS_SEGMENT_TIMEOUT: Duration = Duration::from_secs(12);
const HLS_HEDGE_DELAY: Duration = Duration::from_millis(3_500);
const HLS_MAX_RETRIES: usize = 3;
const PLAYLIST_CACHE_TTL: Duration = Duration::from_secs(10);

#[derive(Clone)]
pub(crate) struct CachedSegment {
    pub content_type: Option<String>,
    pub bytes: Bytes,
}

#[derive(Default)]
struct HlsSegmentCache {
    entries: HashMap<(u64, String), (u64, CachedSegment)>,
    total_bytes: usize,
    tick: u64,
}

impl HlsSegmentCache {
    fn get(&mut self, stream_seq: u64, url: &str) -> Option<CachedSegment> {
        self.tick = self.tick.wrapping_add(1);
        let tick = self.tick;
        let entry = self.entries.get_mut(&(stream_seq, url.to_string()))?;
        entry.0 = tick;
        Some(entry.1.clone())
    }

    fn insert(&mut self, stream_seq: u64, url: String, seg: CachedSegment) {
        if seg.bytes.len() > HLS_MAX_SEGMENT_BYTES || seg.bytes.len() > HLS_CACHE_MAX_BYTES {
            return;
        }
        self.tick = self.tick.wrapping_add(1);
        let tick = self.tick;
        let key = (stream_seq, url);
        if let Some((_, old)) = self.entries.remove(&key) {
            self.total_bytes = self.total_bytes.saturating_sub(old.bytes.len());
        }
        while self.total_bytes + seg.bytes.len() > HLS_CACHE_MAX_BYTES {
            let Some(oldest) = self
                .entries
                .iter()
                .min_by_key(|(_, (t, _))| *t)
                .map(|(k, _)| k.clone())
            else {
                break;
            };
            if let Some((_, evicted)) = self.entries.remove(&oldest) {
                self.total_bytes = self.total_bytes.saturating_sub(evicted.bytes.len());
            }
        }
        self.total_bytes += seg.bytes.len();
        self.entries.insert(key, (tick, seg));
    }

    fn remove_stream(&mut self, stream_seq: u64) {
        let mut freed = 0usize;
        self.entries.retain(|(seq, _), (_, seg)| {
            if *seq == stream_seq {
                freed += seg.bytes.len();
                false
            } else {
                true
            }
        });
        self.total_bytes = self.total_bytes.saturating_sub(freed);
    }
}

struct InFlightSegment {
    notify: Notify,
    result: StdMutex<Option<Result<CachedSegment, String>>>,
    started_at: Instant,
}

impl InFlightSegment {
    fn new() -> Self {
        Self {
            notify: Notify::new(),
            result: StdMutex::new(None),
            started_at: Instant::now(),
        }
    }

    fn finish(&self, outcome: Result<CachedSegment, String>) {
        if let Ok(mut g) = self.result.lock() {
            if g.is_none() {
                *g = Some(outcome);
            }
        }
        self.notify.notify_waiters();
    }

    fn get_result(&self) -> Option<Result<CachedSegment, String>> {
        self.result.lock().ok().and_then(|g| g.clone())
    }
}

struct SegmentFlightGuard {
    prefetcher: Arc<HlsPrefetcher>,
    key: (u64, String),
    entry: Arc<InFlightSegment>,
}

impl Drop for SegmentFlightGuard {
    fn drop(&mut self) {
        if let Ok(mut map) = self.prefetcher.inflight.lock() {
            if map.get(&self.key).is_some_and(|e| Arc::ptr_eq(e, &self.entry)) {
                map.remove(&self.key);
            }
        }
        self.entry
            .finish(Err("hls segment worker cancelled".to_string()));
    }
}

struct PlaylistIndex {
    segments: Vec<String>,
    positions: HashMap<String, usize>,
}

/// Manages concurrent HLS segment prefetching and caching across active streams.
#[derive(Default)]
pub(crate) struct HlsPrefetcher {
    cache: StdMutex<HlsSegmentCache>,
    playlists: StdMutex<HashMap<u64, Arc<PlaylistIndex>>>,
    warm_playlists: StdMutex<HashMap<u64, (Instant, String)>>,
    inflight: StdMutex<HashMap<(u64, String), Arc<InFlightSegment>>>,
    semaphores: StdMutex<HashMap<u64, Arc<Semaphore>>>,
}

impl HlsPrefetcher {
    pub(crate) fn remove_stream(&self, stream_seq: u64) {
        if let Ok(mut g) = self.cache.lock() {
            g.remove_stream(stream_seq);
        }
        if let Ok(mut g) = self.playlists.lock() {
            g.remove(&stream_seq);
        }
        if let Ok(mut g) = self.warm_playlists.lock() {
            g.remove(&stream_seq);
        }
        if let Ok(mut g) = self.semaphores.lock() {
            g.remove(&stream_seq);
        }
    }

    pub(crate) fn take_warm_playlist(&self, stream_seq: u64) -> Option<String> {
        let mut guard = self.warm_playlists.lock().ok()?;
        let (cached_at, body) = guard.remove(&stream_seq)?;
        (cached_at.elapsed() <= PLAYLIST_CACHE_TTL).then_some(body)
    }

    pub(crate) fn register_playlist_and_prefetch(
        self: &Arc<Self>,
        state: &Arc<StreamProxyInner>,
        stream_seq: u64,
        base_spec: &ProxyStreamSpec,
        segments: Vec<String>,
    ) {
        if segments.is_empty() {
            return;
        }
        let mut positions = HashMap::with_capacity(segments.len());
        for (idx, seg) in segments.iter().enumerate() {
            positions.entry(seg.clone()).or_insert(idx);
        }
        let index = Arc::new(PlaylistIndex {
            segments,
            positions,
        });
        if let Ok(mut map) = self.playlists.lock() {
            map.insert(stream_seq, Arc::clone(&index));
        }
        self.prefetch_from_index(state, stream_seq, base_spec, &index, 0);
    }

    pub(crate) fn is_known_segment(&self, stream_seq: u64, seg_url: &str) -> bool {
        self.playlists
            .lock()
            .ok()
            .and_then(|map| map.get(&stream_seq).map(|idx| idx.positions.contains_key(seg_url)))
            .unwrap_or(false)
    }

    pub(crate) async fn serve_segment(
        self: &Arc<Self>,
        socket: &mut TcpStream,
        state: &Arc<StreamProxyInner>,
        stream_seq: u64,
        base_spec: &ProxyStreamSpec,
        seg_url: &str,
        keep_alive: bool,
    ) -> io::Result<Option<bool>> {
        let index = self
            .playlists
            .lock()
            .ok()
            .and_then(|map| map.get(&stream_seq).cloned());
        if let Some(ref idx) = index {
            if let Some(&pos) = idx.positions.get(seg_url) {
                self.prefetch_from_index(state, stream_seq, base_spec, idx, pos + 1);
            }
        }

        if let Some(cached) = self.get_cached(stream_seq, seg_url) {
            write_cached_segment(socket, &cached, keep_alive).await?;
            return Ok(Some(keep_alive));
        }

        let cancel = state.shutdown.child_token();
        let entry = self.spawn_or_attach(state, stream_seq, base_spec, seg_url.to_string());
        let remaining = HLS_HEDGE_DELAY.saturating_sub(entry.started_at.elapsed());

        let seg_res = tokio::select! {
            biased;
            _ = cancel.cancelled() => return Ok(Some(false)),
            res = await_segment(&entry, &cancel) => res,
            _ = tokio::time::sleep(remaining) => {
                if let Some(cached) = self.get_cached(stream_seq, seg_url) {
                    Ok(cached)
                } else {
                    self.race_hedged_segment(state, stream_seq, base_spec, seg_url, &entry, &cancel).await
                }
            }
        };

        match seg_res {
            Ok(seg) => {
                write_cached_segment(socket, &seg, keep_alive).await?;
                Ok(Some(keep_alive))
            }
            Err(_) => Ok(None),
        }
    }

    async fn race_hedged_segment(
        self: &Arc<Self>,
        state: &Arc<StreamProxyInner>,
        stream_seq: u64,
        base_spec: &ProxyStreamSpec,
        seg_url: &str,
        entry: &Arc<InFlightSegment>,
        cancel: &CancellationToken,
    ) -> Result<CachedSegment, io::Error> {
        let hedge_cancel = cancel.child_token();
        let state_h = Arc::clone(state);
        let prefetcher_h = Arc::clone(self);
        let mut seg_spec = base_spec.clone();
        seg_spec.url = seg_url.to_string();
        let url_owned = seg_url.to_string();
        let hc = hedge_cancel.clone();

        let mut hedge_handle = tokio::spawn(async move {
            let res = fetch_segment_once(&state_h, &seg_spec, &hc).await;
            if let Ok(ref seg) = res {
                prefetcher_h.insert_cached(stream_seq, url_owned, seg.clone());
            }
            res
        });

        tokio::select! {
            biased;
            _ = cancel.cancelled() => {
                hedge_cancel.cancel();
                hedge_handle.abort();
                Err(io::Error::new(io::ErrorKind::Interrupted, "cancelled"))
            }
            primary = await_segment(entry, cancel) => {
                hedge_cancel.cancel();
                hedge_handle.abort();
                primary
            }
            hedged = &mut hedge_handle => match hedged {
                Ok(Ok(seg)) => {
                    entry.finish(Ok(seg.clone()));
                    Ok(seg)
                }
                Ok(Err(_)) | Err(_) => await_segment(entry, cancel).await,
            }
        }
    }

    fn prefetch_from_index(
        self: &Arc<Self>,
        state: &Arc<StreamProxyInner>,
        stream_seq: u64,
        base_spec: &ProxyStreamSpec,
        index: &PlaylistIndex,
        start_pos: usize,
    ) {
        if start_pos >= index.segments.len() || state.shutdown.is_cancelled() {
            return;
        }
        let end_pos = (start_pos + HLS_PREFETCH_WINDOW).min(index.segments.len());
        for seg_url in &index.segments[start_pos..end_pos] {
            if self.get_cached(stream_seq, seg_url).is_some() {
                continue;
            }
            let _ = self.spawn_or_attach(state, stream_seq, base_spec, seg_url.clone());
        }
    }

    fn spawn_or_attach(
        self: &Arc<Self>,
        state: &Arc<StreamProxyInner>,
        stream_seq: u64,
        base_spec: &ProxyStreamSpec,
        seg_url: String,
    ) -> Arc<InFlightSegment> {
        let key = (stream_seq, seg_url.clone());
        let entry = {
            let Ok(mut map) = self.inflight.lock() else {
                let f = Arc::new(InFlightSegment::new());
                f.finish(Err("hls inflight lock poisoned".to_string()));
                return f;
            };
            if let Some(existing) = map.get(&key) {
                return Arc::clone(existing);
            }
            let e = Arc::new(InFlightSegment::new());
            map.insert(key.clone(), Arc::clone(&e));
            e
        };

        let prefetcher = Arc::clone(self);
        let state_cloned = Arc::clone(state);
        let mut seg_spec = base_spec.clone();
        seg_spec.url = seg_url.clone();
        let sem = self.stream_semaphore(stream_seq);
        let shutdown = state.shutdown.clone();
        let entry_for_task = Arc::clone(&entry);

        tokio::spawn(async move {
            let _guard = SegmentFlightGuard {
                prefetcher: Arc::clone(&prefetcher),
                key,
                entry: Arc::clone(&entry_for_task),
            };
            let permit = tokio::select! {
                biased;
                _ = shutdown.cancelled() => return,
                p = sem.acquire_owned() => match p {
                    Ok(p) => p,
                    Err(_) => return,
                }
            };
            if let Some(cached) = prefetcher.get_cached(stream_seq, &seg_url) {
                entry_for_task.finish(Ok(cached));
                drop(permit);
                return;
            }

            let mut last_err = String::new();
            for attempt in 0..HLS_MAX_RETRIES {
                if shutdown.is_cancelled() {
                    return;
                }
                if attempt > 0 {
                    tokio::time::sleep(Duration::from_millis(200 * attempt as u64)).await;
                }
                match fetch_segment_once(&state_cloned, &seg_spec, &shutdown).await {
                    Ok(seg) => {
                        prefetcher.insert_cached(stream_seq, seg_url, seg.clone());
                        entry_for_task.finish(Ok(seg));
                        drop(permit);
                        return;
                    }
                    Err(err) => {
                        last_err = err.to_string();
                    }
                }
            }
            drop(permit);
            entry_for_task.finish(Err(last_err));
        });

        entry
    }

    fn get_cached(&self, stream_seq: u64, url: &str) -> Option<CachedSegment> {
        self.cache.lock().ok().and_then(|mut g| g.get(stream_seq, url))
    }

    fn insert_cached(&self, stream_seq: u64, url: String, seg: CachedSegment) {
        if let Ok(mut g) = self.cache.lock() {
            g.insert(stream_seq, url, seg);
        }
    }

    fn stream_semaphore(&self, stream_seq: u64) -> Arc<Semaphore> {
        if let Ok(mut map) = self.semaphores.lock() {
            return map
                .entry(stream_seq)
                .or_insert_with(|| Arc::new(Semaphore::new(HLS_MAX_WORKERS_PER_STREAM)))
                .clone();
        }
        Arc::new(Semaphore::new(HLS_MAX_WORKERS_PER_STREAM))
    }
}

/// Proactively fetches an HLS playlist in the background, caches the rewritten playlist,
/// and starts prefetching the first window of `.ts` segments before the player connects.
pub(crate) async fn warm_hls_stream(
    state: Arc<StreamProxyInner>,
    token: String,
    stream_seq: u64,
    spec: ProxyStreamSpec,
) {
    if state.shutdown.is_cancelled() {
        return;
    }
    let empty_hdrs = HeaderMap::new();
    let Ok(resp) = fetch_with_redirects(&state.upstream, &spec, reqwest::Method::GET, &empty_hdrs)
        .await
    else {
        return;
    };
    if !response_looks_like_hls(&resp) {
        return;
    }
    if resp
        .content_length()
        .is_some_and(|len| len > MAX_PLAYLIST_BYTES as u64)
    {
        return;
    }
    let base_url = resp.url().clone();
    let Ok(raw_bytes) = resp.bytes().await else {
        return;
    };
    let Ok(text) = std::str::from_utf8(&raw_bytes) else {
        return;
    };
    let Some((rewritten, segments)) = rewrite_hls_playlist_with_segments(text, &base_url, &token)
    else {
        return;
    };
    if let Ok(mut map) = state.hls_prefetcher.warm_playlists.lock() {
        map.insert(stream_seq, (Instant::now(), rewritten));
    }
    state
        .hls_prefetcher
        .register_playlist_and_prefetch(&state, stream_seq, &spec, segments);
}

async fn fetch_segment_once(
    state: &StreamProxyInner,
    seg_spec: &ProxyStreamSpec,
    cancel: &CancellationToken,
) -> Result<CachedSegment, io::Error> {
    let empty = HeaderMap::new();
    let resp = tokio::select! {
        biased;
        _ = cancel.cancelled() => {
            return Err(io::Error::new(io::ErrorKind::Interrupted, "cancelled"));
        }
        res = fetch_with_redirects(&state.range_upstream, seg_spec, reqwest::Method::GET, &empty) => {
            res.map_err(|(st, msg)| io::Error::other(format!("hls segment {st}: {msg}")))?
        }
    };
    let status = resp.status().as_u16();
    if status != 200 && status != 206 {
        return Err(io::Error::other(format!("hls segment unexpected HTTP {status}")));
    }
    if resp
        .content_length()
        .is_some_and(|len| len > HLS_MAX_SEGMENT_BYTES as u64)
    {
        return Err(io::Error::other("hls segment exceeds cache cap"));
    }
    let content_type = resp
        .headers()
        .get(header::CONTENT_TYPE.as_str())
        .and_then(|v| v.to_str().ok())
        .map(str::to_string);
    let bytes = tokio::select! {
        biased;
        _ = cancel.cancelled() => {
            return Err(io::Error::new(io::ErrorKind::Interrupted, "cancelled"));
        }
        res = tokio::time::timeout(HLS_SEGMENT_TIMEOUT, resp.bytes()) => {
            res.map_err(|_| io::Error::new(io::ErrorKind::TimedOut, "hls segment timeout"))?
                .map_err(|e| io::Error::new(io::ErrorKind::BrokenPipe, e))?
        }
    };
    Ok(CachedSegment {
        content_type,
        bytes,
    })
}

async fn await_segment(
    entry: &InFlightSegment,
    cancel: &CancellationToken,
) -> Result<CachedSegment, io::Error> {
    loop {
        if let Some(res) = entry.get_result() {
            return res.map_err(io::Error::other);
        }
        let notified = entry.notify.notified();
        if let Some(res) = entry.get_result() {
            return res.map_err(io::Error::other);
        }
        tokio::select! {
            biased;
            _ = cancel.cancelled() => {
                return Err(io::Error::new(io::ErrorKind::Interrupted, "cancelled"));
            }
            _ = notified => {}
        }
    }
}

async fn write_cached_segment(
    socket: &mut TcpStream,
    seg: &CachedSegment,
    keep_alive: bool,
) -> io::Result<()> {
    let ct = seg
        .content_type
        .as_deref()
        .unwrap_or("video/mp2t");
    let head = format!(
        "HTTP/1.1 {} {}\r\nContent-Type: {ct}\r\nContent-Length: {}\r\nConnection: {}\r\n\r\n",
        StatusCode::OK.as_u16(),
        StatusCode::OK.canonical_reason().unwrap_or("OK"),
        seg.bytes.len(),
        if keep_alive { "keep-alive" } else { "close" }
    );
    socket.write_all(head.as_bytes()).await?;
    socket.write_all(&seg.bytes).await?;
    socket.flush().await
}
