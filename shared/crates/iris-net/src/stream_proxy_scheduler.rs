//! Shared singleflight block scheduler, byte-budgeted LRU cache, AIMD rate-limit guard,
//! and hedged slow-tail racing for `StreamProxyServer` Range streaming.

use std::collections::HashMap;
use std::io;
use std::sync::{Arc, Mutex as StdMutex};
use std::time::{Duration, Instant};

use axum::body::Bytes;
use axum::http::{HeaderMap, HeaderValue, header};
use tokio::sync::{Notify, Semaphore};
use tokio_util::sync::CancellationToken;
use url::Url;

use crate::stream_proxy::{
    ProxyStreamSpec, StreamProxyInner, fetch_with_redirects, fetch_with_url,
};
use crate::stream_proxy_range::ProbeMeta;

pub(crate) const SMALL_BLOCK_SIZE: u64 = 512 * 1024;
const MEDIUM_BLOCK_SIZE: u64 = 1024 * 1024;
const LARGE_BLOCK_SIZE: u64 = 2 * 1024 * 1024;
const MEDIUM_FILE_THRESHOLD: u64 = 64 * 1024 * 1024;
const LARGE_FILE_THRESHOLD: u64 = 512 * 1024 * 1024;

const GLOBAL_CACHE_MAX_BYTES: usize = 64 * 1024 * 1024;
const READAHEAD_BYTES: u64 = 24 * 1024 * 1024;
const MAX_WORKERS_SMALL: usize = 8;
const MAX_WORKERS_LARGE: usize = 12;
const MIN_WORKERS: usize = 4;
const AIMD_RECOVERY_STREAK: usize = 8;
const RATE_LIMIT_MUTE_DURATION: Duration = Duration::from_secs(15);

const HEDGE_MIN_MS: u64 = 1_800;
const HEDGE_MAX_MS: u64 = 4_500;
const CHUNK_BODY_TIMEOUT: Duration = Duration::from_secs(12);
const MAX_CHUNK_RETRIES: usize = 4;

/// Picks an adaptive block size based on total file size to minimize CDN Range QPS
/// on large cloud-drive media while preserving 512 KiB granularity for smaller files.
pub(crate) fn adaptive_block_size(total_size: u64) -> u64 {
    if total_size >= LARGE_FILE_THRESHOLD {
        LARGE_BLOCK_SIZE
    } else if total_size >= MEDIUM_FILE_THRESHOLD {
        MEDIUM_BLOCK_SIZE
    } else {
        SMALL_BLOCK_SIZE
    }
}

/// Byte-budgeted LRU block cache shared across active streams (64 MiB default cap).
#[derive(Default)]
pub(crate) struct ByteBudgetBlockCache {
    entries: HashMap<(u64, u64), (u64, Bytes)>,
    total_bytes: usize,
    tick: u64,
}

impl ByteBudgetBlockCache {
    pub(crate) fn get(&mut self, stream_seq: u64, block_idx: u64) -> Option<Bytes> {
        self.tick = self.tick.wrapping_add(1);
        let tick = self.tick;
        let entry = self.entries.get_mut(&(stream_seq, block_idx))?;
        entry.0 = tick;
        Some(entry.1.clone())
    }

    pub(crate) fn insert(&mut self, stream_seq: u64, block_idx: u64, data: Bytes) {
        if data.len() > GLOBAL_CACHE_MAX_BYTES {
            return;
        }
        self.tick = self.tick.wrapping_add(1);
        let tick = self.tick;
        let key = (stream_seq, block_idx);

        if let Some((_, old)) = self.entries.remove(&key) {
            self.total_bytes = self.total_bytes.saturating_sub(old.len());
        }

        while self.total_bytes + data.len() > GLOBAL_CACHE_MAX_BYTES {
            let Some(oldest_key) = self
                .entries
                .iter()
                .min_by_key(|(_, (t, _))| *t)
                .map(|(k, _)| *k)
            else {
                break;
            };
            if let Some((_, evicted)) = self.entries.remove(&oldest_key) {
                self.total_bytes = self.total_bytes.saturating_sub(evicted.len());
            }
        }

        self.total_bytes += data.len();
        self.entries.insert(key, (tick, data));
    }

    pub(crate) fn remove_stream(&mut self, stream_seq: u64) {
        let mut freed = 0usize;
        self.entries.retain(|&(seq, _), (_, bytes)| {
            if seq == stream_seq {
                freed += bytes.len();
                false
            } else {
                true
            }
        });
        self.total_bytes = self.total_bytes.saturating_sub(freed);
    }
}

struct AdaptiveThrottle {
    worker_limit: usize,
    success_streak: usize,
    ema_block_ms: u64,
    hedge_muted_until: Option<Instant>,
}

impl Default for AdaptiveThrottle {
    fn default() -> Self {
        Self {
            worker_limit: MAX_WORKERS_LARGE,
            success_streak: 0,
            ema_block_ms: 800,
            hedge_muted_until: None,
        }
    }
}

impl AdaptiveThrottle {
    fn record_success(&mut self, elapsed: Duration) {
        let sample = elapsed.as_millis().clamp(50, 15_000) as u64;
        self.ema_block_ms = (self.ema_block_ms.saturating_mul(7) + sample) / 8;
        self.success_streak += 1;
        if self.success_streak >= AIMD_RECOVERY_STREAK && self.worker_limit < MAX_WORKERS_LARGE {
            self.worker_limit += 1;
            self.success_streak = 0;
        }
    }

    fn record_rate_limit(&mut self) {
        self.worker_limit = (self.worker_limit / 2).max(MIN_WORKERS);
        self.success_streak = 0;
        self.hedge_muted_until = Some(Instant::now() + RATE_LIMIT_MUTE_DURATION);
    }

    fn effective_workers(&self, total_size: u64) -> usize {
        let ceiling = if total_size >= MEDIUM_FILE_THRESHOLD {
            MAX_WORKERS_LARGE
        } else {
            MAX_WORKERS_SMALL
        };
        self.worker_limit.min(ceiling).max(MIN_WORKERS)
    }

    fn hedge_delay(&self) -> Option<Duration> {
        if self
            .hedge_muted_until
            .is_some_and(|until| Instant::now() < until)
        {
            return None;
        }
        let ms = (self.ema_block_ms.saturating_mul(5) / 2).clamp(HEDGE_MIN_MS, HEDGE_MAX_MS);
        Some(Duration::from_millis(ms))
    }
}

struct InFlightBlock {
    notify: Notify,
    result: StdMutex<Option<Result<Bytes, String>>>,
    started_at: Instant,
}

impl InFlightBlock {
    fn new() -> Self {
        Self {
            notify: Notify::new(),
            result: StdMutex::new(None),
            started_at: Instant::now(),
        }
    }

    fn finish(&self, outcome: Result<Bytes, String>) {
        if let Ok(mut guard) = self.result.lock() {
            if guard.is_none() {
                *guard = Some(outcome);
            }
        }
        self.notify.notify_waiters();
    }

    fn get_result(&self) -> Option<Result<Bytes, String>> {
        self.result.lock().ok().and_then(|g| g.clone())
    }
}

struct InFlightGuard {
    scheduler: Arc<RangeScheduler>,
    key: (u64, u64),
    entry: Arc<InFlightBlock>,
}

impl Drop for InFlightGuard {
    fn drop(&mut self) {
        if let Ok(mut map) = self.scheduler.inflight.lock() {
            if map.get(&self.key).is_some_and(|e| Arc::ptr_eq(e, &self.entry)) {
                map.remove(&self.key);
            }
        }
        self.entry.finish(Err("block worker cancelled".to_string()));
    }
}

/// Persistent per-proxy Range scheduler combining singleflight deduplication,
/// decoupled sliding-window readahead, byte-budgeted LRU caching, and hedged racing.
#[derive(Default)]
pub(crate) struct RangeScheduler {
    cache: StdMutex<ByteBudgetBlockCache>,
    inflight: StdMutex<HashMap<(u64, u64), Arc<InFlightBlock>>>,
    throttle: StdMutex<AdaptiveThrottle>,
    semaphores: StdMutex<HashMap<u64, Arc<Semaphore>>>,
}

impl RangeScheduler {
    pub(crate) fn get_cached(&self, stream_seq: u64, block_idx: u64) -> Option<Bytes> {
        self.cache
            .lock()
            .ok()
            .and_then(|mut g| g.get(stream_seq, block_idx))
    }

    pub(crate) fn insert_cached(&self, stream_seq: u64, block_idx: u64, data: Bytes) {
        if let Ok(mut g) = self.cache.lock() {
            g.insert(stream_seq, block_idx, data);
        }
    }

    pub(crate) fn remove_stream(&self, stream_seq: u64) {
        if let Ok(mut g) = self.cache.lock() {
            g.remove_stream(stream_seq);
        }
        if let Ok(mut g) = self.semaphores.lock() {
            g.remove(&stream_seq);
        }
    }

    pub(crate) fn effective_workers(&self, total_size: u64) -> usize {
        self.throttle
            .lock()
            .map(|t| t.effective_workers(total_size))
            .unwrap_or(MAX_WORKERS_SMALL)
    }

    fn hedge_delay(&self) -> Option<Duration> {
        self.throttle.lock().ok().and_then(|t| t.hedge_delay())
    }

    fn record_success(&self, elapsed: Duration) {
        if let Ok(mut t) = self.throttle.lock() {
            t.record_success(elapsed);
        }
    }

    fn record_rate_limit(&self) {
        if let Ok(mut t) = self.throttle.lock() {
            t.record_rate_limit();
        }
    }

    fn stream_semaphore(&self, stream_seq: u64, total_size: u64) -> Arc<Semaphore> {
        if let Ok(mut map) = self.semaphores.lock() {
            return map
                .entry(stream_seq)
                .or_insert_with(|| {
                    let cap = if total_size >= MEDIUM_FILE_THRESHOLD {
                        MAX_WORKERS_LARGE
                    } else {
                        MAX_WORKERS_SMALL
                    };
                    Arc::new(Semaphore::new(cap))
                })
                .clone();
        }
        Arc::new(Semaphore::new(MAX_WORKERS_SMALL))
    }

    /// Kicks off non-blocking background singleflight prefetches for a sliding window
    /// ahead of `start_block` without duplicating cached or in-flight blocks.
    pub(crate) fn schedule_readahead(
        self: &Arc<Self>,
        state: &Arc<StreamProxyInner>,
        stream_seq: u64,
        spec: &ProxyStreamSpec,
        meta: &ProbeMeta,
        start_block: u64,
        max_block: u64,
    ) {
        if start_block > max_block || state.shutdown.is_cancelled() {
            return;
        }
        let workers = self.effective_workers(meta.total_size);
        let window_blocks = (READAHEAD_BYTES / meta.block_size.max(1))
            .clamp(4, (workers as u64).saturating_mul(2));
        let end_block = start_block
            .saturating_add(window_blocks.saturating_sub(1))
            .min(max_block);

        let mut spawned = 0usize;
        for blk_idx in start_block..=end_block {
            if spawned >= workers {
                break;
            }
            if self.get_cached(stream_seq, blk_idx).is_some() {
                continue;
            }
            if self.spawn_if_absent(state, stream_seq, spec, meta, blk_idx) {
                spawned += 1;
            }
        }
    }

    fn spawn_if_absent(
        self: &Arc<Self>,
        state: &Arc<StreamProxyInner>,
        stream_seq: u64,
        spec: &ProxyStreamSpec,
        meta: &ProbeMeta,
        block_idx: u64,
    ) -> bool {
        self.spawn_or_attach(state, stream_seq, spec, meta, block_idx).1
    }

    fn spawn_or_attach(
        self: &Arc<Self>,
        state: &Arc<StreamProxyInner>,
        stream_seq: u64,
        spec: &ProxyStreamSpec,
        meta: &ProbeMeta,
        block_idx: u64,
    ) -> (Arc<InFlightBlock>, bool) {
        let key = (stream_seq, block_idx);
        let entry = {
            let Ok(mut map) = self.inflight.lock() else {
                let failed = Arc::new(InFlightBlock::new());
                failed.finish(Err("scheduler inflight lock poisoned".to_string()));
                return (failed, false);
            };
            if let Some(existing) = map.get(&key) {
                return (Arc::clone(existing), false);
            }
            let e = Arc::new(InFlightBlock::new());
            map.insert(key, Arc::clone(&e));
            e
        };

        let scheduler = Arc::clone(self);
        let state_cloned = Arc::clone(state);
        let spec_cloned = spec.clone();
        let meta_cloned = meta.clone();
        let sem = self.stream_semaphore(stream_seq, meta.total_size);
        let shutdown = state.shutdown.clone();
        let entry_for_task = Arc::clone(&entry);

        tokio::spawn(async move {
            let _guard = InFlightGuard {
                scheduler: Arc::clone(&scheduler),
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
            if let Some(cached) = scheduler.get_cached(stream_seq, block_idx) {
                entry_for_task.finish(Ok(cached));
                drop(permit);
                return;
            }
            let started = Instant::now();
            let res = fetch_block_with_retries(
                &state_cloned,
                &scheduler,
                stream_seq,
                &spec_cloned,
                &meta_cloned,
                block_idx,
                &shutdown,
                false,
            )
            .await;
            drop(permit);

            match res {
                Ok(bytes) => {
                    scheduler.record_success(started.elapsed());
                    scheduler.insert_cached(stream_seq, block_idx, bytes.clone());
                    entry_for_task.finish(Ok(bytes));
                }
                Err(err) => {
                    entry_for_task.finish(Err(err.to_string()));
                }
            }
        });
        (entry, true)
    }

    /// Awaits a block needed immediately by the player socket.
    /// Attaches to an existing singleflight download if present, and launches ONE hedged
    /// backup request on a fresh TCP connection if the head block stalls past `hedge_delay`.
    pub(crate) async fn fetch_block_for_reader(
        self: &Arc<Self>,
        state: &Arc<StreamProxyInner>,
        stream_seq: u64,
        spec: &ProxyStreamSpec,
        meta: &ProbeMeta,
        block_idx: u64,
        cancel: &CancellationToken,
    ) -> Result<Bytes, io::Error> {
        if let Some(cached) = self.get_cached(stream_seq, block_idx) {
            return Ok(cached);
        }

        let (entry, _) = self.spawn_or_attach(state, stream_seq, spec, meta, block_idx);
        let Some(hedge_delay) = self.hedge_delay() else {
            return await_inflight(&entry, cancel).await;
        };

        let elapsed = entry.started_at.elapsed();
        let remaining = hedge_delay.saturating_sub(elapsed);

        tokio::select! {
            biased;
            _ = cancel.cancelled() => {
                return Err(io::Error::new(io::ErrorKind::Interrupted, "stream cancelled"));
            }
            res = await_inflight(&entry, cancel) => return res,
            _ = tokio::time::sleep(remaining) => {}
        }

        if let Some(cached) = self.get_cached(stream_seq, block_idx) {
            return Ok(cached);
        }

        tracing::debug!(
            stream_seq,
            block_idx,
            hedge_ms = hedge_delay.as_millis() as u64,
            "launching hedged backup request for slow head block"
        );

        let hedge_cancel = cancel.child_token();
        let state_h = Arc::clone(state);
        let sched_h = Arc::clone(self);
        let spec_h = spec.clone();
        let meta_h = meta.clone();
        let hc_clone = hedge_cancel.clone();

        let mut hedge_handle = tokio::spawn(async move {
            let started = Instant::now();
            let res = fetch_block_with_retries(
                &state_h,
                &sched_h,
                stream_seq,
                &spec_h,
                &meta_h,
                block_idx,
                &hc_clone,
                true,
            )
            .await;
            if let Ok(ref bytes) = res {
                sched_h.record_success(started.elapsed());
                sched_h.insert_cached(stream_seq, block_idx, bytes.clone());
            }
            res
        });

        tokio::select! {
            biased;
            _ = cancel.cancelled() => {
                hedge_cancel.cancel();
                hedge_handle.abort();
                Err(io::Error::new(io::ErrorKind::Interrupted, "stream cancelled"))
            }
            primary = await_inflight(&entry, cancel) => {
                hedge_cancel.cancel();
                hedge_handle.abort();
                primary
            }
            hedged = &mut hedge_handle => match hedged {
                Ok(Ok(bytes)) => {
                    entry.finish(Ok(bytes.clone()));
                    Ok(bytes)
                }
                Ok(Err(_)) | Err(_) => await_inflight(&entry, cancel).await,
            }
        }
    }
}

async fn await_inflight(
    entry: &InFlightBlock,
    cancel: &CancellationToken,
) -> Result<Bytes, io::Error> {
    loop {
        if let Some(res) = entry.get_result() {
            return res.map_err(|msg| io::Error::new(io::ErrorKind::UnexpectedEof, msg));
        }
        let notified = entry.notify.notified();
        if let Some(res) = entry.get_result() {
            return res.map_err(|msg| io::Error::new(io::ErrorKind::UnexpectedEof, msg));
        }
        tokio::select! {
            biased;
            _ = cancel.cancelled() => {
                return Err(io::Error::new(io::ErrorKind::Interrupted, "stream cancelled"));
            }
            _ = notified => {}
        }
    }
}

#[allow(clippy::too_many_arguments)]
async fn fetch_block_with_retries(
    state: &StreamProxyInner,
    scheduler: &RangeScheduler,
    stream_seq: u64,
    spec: &ProxyStreamSpec,
    meta: &ProbeMeta,
    block_idx: u64,
    cancel: &CancellationToken,
    is_hedge: bool,
) -> Result<Bytes, io::Error> {
    let blk_start = block_idx * meta.block_size;
    let blk_end = (blk_start + meta.block_size - 1).min(meta.total_size - 1);
    let expected_len = (blk_end - blk_start + 1) as usize;

    let mut range_hdrs = HeaderMap::new();
    range_hdrs.insert(
        header::RANGE,
        HeaderValue::from_str(&format!("bytes={blk_start}-{blk_end}"))
            .expect("valid range header"),
    );

    let max_attempts = if is_hedge { 2 } else { MAX_CHUNK_RETRIES };
    let mut last_err = String::new();

    for attempt in 0..max_attempts {
        if cancel.is_cancelled() {
            return Err(io::Error::new(io::ErrorKind::Interrupted, "stream cancelled"));
        }
        if attempt > 0 {
            let backoff = Duration::from_millis(200 * (1u64 << (attempt - 1)));
            tokio::select! {
                biased;
                _ = cancel.cancelled() => {
                    return Err(io::Error::new(io::ErrorKind::Interrupted, "stream cancelled"));
                }
                _ = tokio::time::sleep(backoff) => {}
            }
        }

        let current_url: Url = meta.current_resolved_url();
        let resp_res = if attempt == 0 {
            fetch_with_url(
                &state.range_upstream,
                spec,
                &current_url,
                reqwest::Method::GET,
                &range_hdrs,
            )
            .await
        } else {
            fetch_with_redirects(
                &state.range_upstream,
                spec,
                reqwest::Method::GET,
                &range_hdrs,
            )
            .await
        };

        let resp = match resp_res {
            Ok(r) => r,
            Err((status, msg)) => {
                last_err = format!("upstream {status}: {msg}");
                tracing::warn!(stream_seq, block_idx, attempt, err = %last_err, "chunk request failed, retrying");
                continue;
            }
        };

        let final_url = resp.url().clone();
        if final_url != current_url {
            meta.update_resolved_url(final_url);
        }

        let status = resp.status().as_u16();
        if matches!(status, 429 | 503) {
            scheduler.record_rate_limit();
            last_err = format!("upstream rate-limited HTTP {status} for block {block_idx}");
            tracing::warn!(stream_seq, block_idx, attempt, status, "chunk rate-limited, backing off");
            continue;
        }
        if status != 206
            && !(status == 200 && blk_start == 0 && expected_len as u64 == meta.total_size)
        {
            if status == 403 {
                scheduler.record_rate_limit();
            }
            last_err = format!("unexpected upstream HTTP {status} for block {block_idx}");
            tracing::warn!(stream_seq, block_idx, attempt, status, "chunk unexpected status, retrying");
            continue;
        }

        let body_res = tokio::select! {
            biased;
            _ = cancel.cancelled() => {
                return Err(io::Error::new(io::ErrorKind::Interrupted, "stream cancelled"));
            }
            res = tokio::time::timeout(CHUNK_BODY_TIMEOUT, resp.bytes()) => res,
        };

        match body_res {
            Ok(Ok(bytes)) if bytes.len() == expected_len => {
                return Ok(bytes);
            }
            Ok(Ok(bytes)) => {
                last_err = format!(
                    "truncated upstream chunk {block_idx}: got {} of {expected_len} bytes",
                    bytes.len()
                );
                tracing::warn!(
                    stream_seq,
                    block_idx,
                    attempt,
                    got = bytes.len(),
                    expected = expected_len,
                    "truncated chunk, retrying"
                );
            }
            Ok(Err(err)) => {
                last_err = format!("chunk {block_idx} stream read error: {err}");
                tracing::warn!(stream_seq, block_idx, attempt, error = %err, "chunk body read error, retrying");
            }
            Err(_) => {
                last_err = format!("chunk {block_idx} timed out after {}s", CHUNK_BODY_TIMEOUT.as_secs());
                tracing::warn!(stream_seq, block_idx, attempt, "chunk read timed out, retrying");
            }
        }
    }

    Err(io::Error::new(io::ErrorKind::UnexpectedEof, last_err))
}
