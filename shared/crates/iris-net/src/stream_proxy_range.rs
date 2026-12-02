//! Concurrent multi-range chunked streaming, bounded LRU block cache, and retry
//! recovery for `StreamProxyServer`.

use std::collections::{HashMap, VecDeque};
use std::io;
use std::sync::{Arc, Mutex as StdMutex};
use std::time::Duration;

use axum::body::Bytes;
use axum::http::{HeaderMap, HeaderValue, StatusCode, header};
use tokio::io::AsyncWriteExt;
use tokio::net::TcpStream;
use tokio::sync::mpsc;
use tokio_util::sync::CancellationToken;
use url::Url;

use crate::stream_proxy::{
    ProxyStreamSpec, StreamProxyInner, fetch_with_redirects, fetch_with_url,
    write_passthrough_response, write_simple_response,
};

pub(crate) const BLOCK_SIZE: u64 = 512 * 1024;
pub(crate) const MIN_CONCURRENT_FILE_SIZE: u64 = 1024 * 1024;
const CONCURRENT_WORKERS: usize = 8;
const CHANNEL_BUFFER_CHUNKS: usize = 4;
const MAX_CHUNK_RETRIES: usize = 3;
const GLOBAL_CACHE_MAX_BLOCKS: usize = 64;

#[derive(Debug, Clone)]
pub(crate) struct ProbeMeta {
    pub total_size: u64,
    pub content_type: Option<HeaderValue>,
    pub etag: Option<HeaderValue>,
    pub last_modified: Option<HeaderValue>,
    pub resolved_url: Url,
}

#[derive(Debug, Clone)]
pub(crate) enum ProbeState {
    Unknown,
    RangeCapable(ProbeMeta),
    DirectOnly,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(crate) enum ParsedRange {
    /// `bytes=start-end` (bounded)
    Bounded { start: u64, end: u64 },
    /// `bytes=start-` (open-ended)
    From { start: u64 },
    /// `bytes=-suffix`
    Suffix { len: u64 },
}

#[derive(Default)]
pub(crate) struct BlockCache {
    entries: HashMap<(u64, u64), (u64, Bytes)>,
    tick: u64,
}

impl BlockCache {
    pub(crate) fn get(&mut self, stream_seq: u64, block_idx: u64) -> Option<Bytes> {
        self.tick = self.tick.wrapping_add(1);
        let tick = self.tick;
        let entry = self.entries.get_mut(&(stream_seq, block_idx))?;
        entry.0 = tick;
        Some(entry.1.clone())
    }

    pub(crate) fn insert(&mut self, stream_seq: u64, block_idx: u64, data: Bytes) {
        self.tick = self.tick.wrapping_add(1);
        let tick = self.tick;
        let key = (stream_seq, block_idx);
        if self.entries.contains_key(&key) {
            self.entries.insert(key, (tick, data));
            return;
        }
        if self.entries.len() >= GLOBAL_CACHE_MAX_BLOCKS {
            if let Some(oldest_key) = self
                .entries
                .iter()
                .min_by_key(|(_, (t, _))| *t)
                .map(|(k, _)| *k)
            {
                self.entries.remove(&oldest_key);
            }
        }
        self.entries.insert(key, (tick, data));
    }
}

pub(crate) fn parse_single_range_header(raw: &str) -> Option<ParsedRange> {
    let trimmed = raw.trim();
    let rest = trimmed.strip_prefix("bytes=")?;
    if rest.contains(',') {
        return None;
    }
    let (left, right) = rest.split_once('-')?;
    let left = left.trim();
    let right = right.trim();
    if left.is_empty() {
        let len: u64 = right.parse().ok()?;
        return (len > 0).then_some(ParsedRange::Suffix { len });
    }
    let start: u64 = left.parse().ok()?;
    if right.is_empty() {
        return Some(ParsedRange::From { start });
    }
    let end: u64 = right.parse().ok()?;
    Some(ParsedRange::Bounded { start, end })
}

pub(crate) fn resolve_range_bounds(
    parsed: Option<ParsedRange>,
    total_size: u64,
) -> Result<(u64, u64, bool), StatusCode> {
    if total_size == 0 {
        return Err(StatusCode::RANGE_NOT_SATISFIABLE);
    }
    let last = total_size - 1;
    match parsed {
        None => Ok((0, last, false)),
        Some(ParsedRange::From { start }) => {
            if start > last {
                Err(StatusCode::RANGE_NOT_SATISFIABLE)
            } else {
                Ok((start, last, true))
            }
        }
        Some(ParsedRange::Bounded { start, end }) => {
            if start > last || start > end {
                Err(StatusCode::RANGE_NOT_SATISFIABLE)
            } else {
                Ok((start, end.min(last), true))
            }
        }
        Some(ParsedRange::Suffix { len }) => {
            let start = total_size.saturating_sub(len);
            Ok((start, last, true))
        }
    }
}

pub(crate) fn parse_content_range_total(header_val: &str) -> Option<(u64, u64, u64)> {
    let rest = header_val.trim().strip_prefix("bytes ")?;
    let (span, total_str) = rest.split_once('/')?;
    let total: u64 = total_str.trim().parse().ok()?;
    let (start_s, end_s) = span.split_once('-')?;
    let start: u64 = start_s.trim().parse().ok()?;
    let end: u64 = end_s.trim().parse().ok()?;
    if total == 0 || start > end || end >= total {
        return None;
    }
    Some((start, end, total))
}

fn is_playlist_or_text_content_type(ct: Option<&HeaderValue>) -> bool {
    let Some(raw) = ct.and_then(|v| v.to_str().ok()) else {
        return false;
    };
    let lower = raw.to_ascii_lowercase();
    lower.contains("mpegurl")
        || lower.starts_with("text/")
        || lower.contains("json")
        || lower.contains("xml")
}

pub(crate) fn extract_probe_meta_from_response(resp: &reqwest::Response) -> Option<ProbeMeta> {
    if resp.status().as_u16() != 206 {
        return None;
    }
    let cr = resp
        .headers()
        .get(header::CONTENT_RANGE.as_str())?
        .to_str()
        .ok()?;
    let (_, _, total_size) = parse_content_range_total(cr)?;
    if total_size < MIN_CONCURRENT_FILE_SIZE {
        return None;
    }
    let content_type = resp
        .headers()
        .get(header::CONTENT_TYPE.as_str())
        .and_then(|v| HeaderValue::from_bytes(v.as_bytes()).ok());
    if is_playlist_or_text_content_type(content_type.as_ref()) {
        return None;
    }
    let etag = resp
        .headers()
        .get(header::ETAG.as_str())
        .and_then(|v| HeaderValue::from_bytes(v.as_bytes()).ok());
    let last_modified = resp
        .headers()
        .get(header::LAST_MODIFIED.as_str())
        .and_then(|v| HeaderValue::from_bytes(v.as_bytes()).ok());
    Some(ProbeMeta {
        total_size,
        content_type,
        etag,
        last_modified,
        resolved_url: resp.url().clone(),
    })
}

/// Streams a range-capable file over `socket` using concurrent 512 KB range workers,
/// returning `Ok(true)` if the connection can stay alive for keep-alive reuse.
pub(crate) async fn write_concurrent_range_response(
    socket: &mut TcpStream,
    state: Arc<StreamProxyInner>,
    stream_seq: u64,
    spec: ProxyStreamSpec,
    meta: ProbeMeta,
    parsed_range: Option<ParsedRange>,
    is_head: bool,
    keep_alive: bool,
    prefetched_block: Option<(u64, Bytes)>,
) -> io::Result<bool> {
    let (start, end, is_partial) = match resolve_range_bounds(parsed_range, meta.total_size) {
        Ok(v) => v,
        Err(status) => {
            let extra = format!("Content-Range: bytes */{}\r\n", meta.total_size);
            write_simple_response(socket, status, "", Some(&extra), keep_alive).await?;
            return Ok(keep_alive);
        }
    };

    let content_len = end - start + 1;
    let status = if is_partial {
        StatusCode::PARTIAL_CONTENT
    } else {
        StatusCode::OK
    };

    let mut head = format!(
        "HTTP/1.1 {} {}\r\nAccept-Ranges: bytes\r\nContent-Length: {}\r\n",
        status.as_u16(),
        status.canonical_reason().unwrap_or("OK"),
        content_len
    );
    if is_partial {
        head.push_str(&format!(
            "Content-Range: bytes {start}-{end}/{}\r\n",
            meta.total_size
        ));
    }
    if let Some(ct) = meta.content_type.as_ref().and_then(|v| v.to_str().ok()) {
        head.push_str(&format!("Content-Type: {ct}\r\n"));
    }
    if let Some(etag) = meta.etag.as_ref().and_then(|v| v.to_str().ok()) {
        head.push_str(&format!("ETag: {etag}\r\n"));
    }
    if let Some(lm) = meta.last_modified.as_ref().and_then(|v| v.to_str().ok()) {
        head.push_str(&format!("Last-Modified: {lm}\r\n"));
    }
    head.push_str(if keep_alive {
        "Connection: keep-alive\r\n\r\n"
    } else {
        "Connection: close\r\n\r\n"
    });

    socket.write_all(head.as_bytes()).await?;
    if is_head {
        socket.flush().await?;
        return Ok(keep_alive);
    }

    if let Some((blk_idx, bytes)) = prefetched_block {
        cache_insert(&state.block_cache, stream_seq, blk_idx, bytes);
    }

    let cancel = state.shutdown.child_token();
    let (tx, mut rx) = mpsc::channel::<Result<Bytes, io::Error>>(CHANNEL_BUFFER_CHUNKS);
    spawn_range_producer(state, stream_seq, spec, meta, start, end, tx, cancel.clone());

    let mut written: u64 = 0;
    loop {
        let item = tokio::select! {
            biased;
            _ = socket.readable() => {
                let mut peek = [0u8; 1];
                match socket.try_read(&mut peek) {
                    Ok(0) => {
                        cancel.cancel();
                        return Ok(false);
                    }
                    Err(ref e) if e.kind() == io::ErrorKind::WouldBlock => {
                        continue;
                    }
                    Err(_) => {
                        cancel.cancel();
                        return Ok(false);
                    }
                    Ok(_) => {
                        // Unexpected pipelined bytes; keep draining until rx yields.
                        match rx.recv().await {
                            Some(v) => v,
                            None => break,
                        }
                    }
                }
            }
            next = rx.recv() => match next {
                Some(v) => v,
                None => break,
            }
        };
        match item {
            Ok(chunk) => {
                if let Err(err) = socket.write_all(&chunk).await {
                    cancel.cancel();
                    return Err(err);
                }
                written += chunk.len() as u64;
            }
            Err(err) => {
                cancel.cancel();
                tracing::warn!(stream_seq, written, content_len, error = %err, "stream proxy aborted range response");
                return Ok(false);
            }
        }
    }
    socket.flush().await?;
    Ok(keep_alive && written == content_len)
}

/// Handles the first open-ended `GET` when `ProbeState::Unknown` by requesting the first
/// aligned block (`BLOCK_SIZE`). If upstream returns `206` for a large range-capable file,
/// caches `ProbeMeta` + that first block and streams the rest concurrently with zero wasted RTT.
pub(crate) async fn handle_initial_probe_get(
    socket: &mut TcpStream,
    state: Arc<StreamProxyInner>,
    token: &str,
    stream_seq: u64,
    spec: ProxyStreamSpec,
    probe_cell: Arc<tokio::sync::Mutex<ProbeState>>,
    parsed_range: Option<ParsedRange>,
    downstream_headers: &HeaderMap,
    keep_alive: bool,
) -> io::Result<bool> {
    let start_offset = match parsed_range {
        None => 0,
        Some(ParsedRange::From { start }) => start,
        Some(ParsedRange::Bounded { start, .. }) => start,
        Some(ParsedRange::Suffix { .. }) => {
            return direct_passthrough(socket, &state, token, &spec, downstream_headers, keep_alive).await;
        }
    };
    let first_block_idx = start_offset / BLOCK_SIZE;
    let blk_start = first_block_idx * BLOCK_SIZE;
    let blk_end = blk_start + BLOCK_SIZE - 1;

    let mut probe_headers = HeaderMap::new();
    if let Ok(v) = HeaderValue::from_str(&format!("bytes={blk_start}-{blk_end}")) {
        probe_headers.insert(header::RANGE, v);
    }

    let upstream = match fetch_with_redirects(
        &state.upstream,
        &spec,
        reqwest::Method::GET,
        &probe_headers,
    )
    .await
    {
        Ok(resp) => resp,
        Err((status, msg)) => {
            write_simple_response(socket, status, &msg, None, false).await?;
            return Ok(false);
        }
    };

    let Some(meta) = extract_probe_meta_from_response(&upstream) else {
        let status_u16 = upstream.status().as_u16();
        let is_small_206 = status_u16 == 206;
        if status_u16 == 200 || is_small_206 {
            *probe_cell.lock().await = ProbeState::DirectOnly;
        }
        if is_small_206 {
            drop(upstream);
            return direct_passthrough(socket, &state, token, &spec, downstream_headers, keep_alive).await;
        }
        return write_passthrough_response(socket, upstream, false, token, keep_alive).await;
    };

    let expected_end = blk_end.min(meta.total_size - 1);
    let expected_len = (expected_end - blk_start + 1) as usize;
    let prefetched = match upstream.bytes().await {
        Ok(bytes) if bytes.len() == expected_len => Some((first_block_idx, bytes)),
        Ok(bytes) => {
            tracing::warn!(
                stream_seq,
                first_block_idx,
                got = bytes.len(),
                expected = expected_len,
                "stream proxy initial block truncated; will retry via chunk workers"
            );
            None
        }
        Err(err) => {
            tracing::warn!(stream_seq, first_block_idx, error = %err, "stream proxy initial block read error");
            None
        }
    };

    *probe_cell.lock().await = ProbeState::RangeCapable(meta.clone());
    write_concurrent_range_response(
        socket,
        state,
        stream_seq,
        spec,
        meta,
        parsed_range,
        false,
        keep_alive,
        prefetched,
    )
    .await
}

async fn direct_passthrough(
    socket: &mut TcpStream,
    state: &StreamProxyInner,
    token: &str,
    spec: &ProxyStreamSpec,
    downstream_headers: &HeaderMap,
    keep_alive: bool,
) -> io::Result<bool> {
    match fetch_with_redirects(&state.upstream, spec, reqwest::Method::GET, downstream_headers).await
    {
        Ok(resp) => write_passthrough_response(socket, resp, false, token, keep_alive).await,
        Err((status, msg)) => {
            write_simple_response(socket, status, &msg, None, false).await?;
            Ok(false)
        }
    }
}

fn spawn_range_producer(
    state: Arc<StreamProxyInner>,
    stream_seq: u64,
    spec: ProxyStreamSpec,
    meta: ProbeMeta,
    req_start: u64,
    req_end: u64,
    tx: mpsc::Sender<Result<Bytes, io::Error>>,
    cancel: CancellationToken,
) {
    tokio::spawn(async move {
        let first_block = req_start / BLOCK_SIZE;
        let last_block = req_end / BLOCK_SIZE;
        let mut next_to_spawn = first_block;
        let mut inflight: VecDeque<(u64, tokio::task::JoinHandle<Result<Bytes, io::Error>>)> =
            VecDeque::with_capacity(CONCURRENT_WORKERS);

        loop {
            while inflight.len() < CONCURRENT_WORKERS && next_to_spawn <= last_block {
                let blk_idx = next_to_spawn;
                next_to_spawn += 1;
                let handle = spawn_block_task(
                    Arc::clone(&state),
                    stream_seq,
                    spec.clone(),
                    meta.clone(),
                    blk_idx,
                    cancel.clone(),
                );
                inflight.push_back((blk_idx, handle));
            }

            let Some((blk_idx, mut handle)) = inflight.pop_front() else {
                break;
            };

            let block_res = tokio::select! {
                biased;
                _ = cancel.cancelled() => {
                    handle.abort();
                    break;
                }
                joined = &mut handle => match joined {
                    Ok(res) => res,
                    Err(err) => Err(io::Error::other(format!("chunk task join error: {err}"))),
                }
            };

            let block_bytes = match block_res {
                Ok(b) => b,
                Err(err) => {
                    let _ = tx.send(Err(err)).await;
                    break;
                }
            };

            let blk_start = blk_idx * BLOCK_SIZE;
            let slice_start = req_start.saturating_sub(blk_start) as usize;
            let blk_end = (blk_start + block_bytes.len() as u64).saturating_sub(1);
            let slice_end = (req_end.min(blk_end) - blk_start + 1) as usize;
            let slice = block_bytes.slice(slice_start..slice_end);

            let send_ok = tokio::select! {
                biased;
                _ = cancel.cancelled() => false,
                res = tx.send(Ok(slice)) => res.is_ok(),
            };
            if !send_ok {
                break;
            }
        }

        cancel.cancel();
        for (_, h) in inflight {
            h.abort();
        }
    });
}

fn spawn_block_task(
    state: Arc<StreamProxyInner>,
    stream_seq: u64,
    spec: ProxyStreamSpec,
    meta: ProbeMeta,
    block_idx: u64,
    cancel: CancellationToken,
) -> tokio::task::JoinHandle<Result<Bytes, io::Error>> {
    tokio::spawn(async move {
        if let Some(cached) = cache_get(&state.block_cache, stream_seq, block_idx) {
            return Ok(cached);
        }

        let blk_start = block_idx * BLOCK_SIZE;
        let blk_end = (blk_start + BLOCK_SIZE - 1).min(meta.total_size - 1);
        let expected_len = (blk_end - blk_start + 1) as usize;
        let mut range_hdrs = HeaderMap::new();
        range_hdrs.insert(
            header::RANGE,
            HeaderValue::from_str(&format!("bytes={blk_start}-{blk_end}"))
                .expect("valid range header"),
        );

        let mut last_err = String::new();
        for attempt in 0..MAX_CHUNK_RETRIES {
            if cancel.is_cancelled() {
                return Err(io::Error::new(io::ErrorKind::Interrupted, "stream cancelled"));
            }
            if attempt > 0 {
                let backoff = Duration::from_millis(250 * (1u64 << (attempt - 1)));
                tokio::select! {
                    biased;
                    _ = cancel.cancelled() => {
                        return Err(io::Error::new(io::ErrorKind::Interrupted, "stream cancelled"));
                    }
                    _ = tokio::time::sleep(backoff) => {}
                }
            }

            let resp_res = if attempt == 0 {
                fetch_with_url(
                    &state.upstream,
                    &spec,
                    &meta.resolved_url,
                    reqwest::Method::GET,
                    &range_hdrs,
                )
                .await
            } else {
                fetch_with_redirects(&state.upstream, &spec, reqwest::Method::GET, &range_hdrs)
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

            let status = resp.status().as_u16();
            if status != 206
                && !(status == 200 && blk_start == 0 && expected_len as u64 == meta.total_size)
            {
                last_err = format!("unexpected upstream HTTP {status} for block {block_idx}");
                tracing::warn!(stream_seq, block_idx, attempt, status, "chunk unexpected status, retrying");
                continue;
            }

            let body_res = tokio::select! {
                biased;
                _ = cancel.cancelled() => {
                    return Err(io::Error::new(io::ErrorKind::Interrupted, "stream cancelled"));
                }
                b = resp.bytes() => b,
            };

            match body_res {
                Ok(bytes) if bytes.len() == expected_len => {
                    cache_insert(&state.block_cache, stream_seq, block_idx, bytes.clone());
                    return Ok(bytes);
                }
                Ok(bytes) => {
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
                Err(err) => {
                    last_err = format!("chunk {block_idx} stream read error: {err}");
                    tracing::warn!(stream_seq, block_idx, attempt, error = %err, "chunk body read error, retrying");
                }
            }
        }

        Err(io::Error::new(io::ErrorKind::UnexpectedEof, last_err))
    })
}

fn cache_get(cache: &StdMutex<BlockCache>, stream_seq: u64, block_idx: u64) -> Option<Bytes> {
    cache
        .lock()
        .ok()
        .and_then(|mut guard| guard.get(stream_seq, block_idx))
}

fn cache_insert(cache: &StdMutex<BlockCache>, stream_seq: u64, block_idx: u64, data: Bytes) {
    if let Ok(mut guard) = cache.lock() {
        guard.insert(stream_seq, block_idx, data);
    }
}
