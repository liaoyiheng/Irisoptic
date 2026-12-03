//! Concurrent multi-range streaming, zero-wait initial probe streaming, and warm-up
//! for `StreamProxyServer`.

use std::io;
use std::sync::{Arc, Mutex as StdMutex};

use axum::body::Bytes;
use axum::http::{HeaderMap, HeaderValue, StatusCode, header};
use tokio::io::AsyncWriteExt;
use tokio::net::TcpStream;
use tokio::sync::Mutex;
use url::Url;

use crate::stream_proxy::{
    ProxyStreamSpec, StreamProxyInner, fetch_with_redirects, write_passthrough_response,
    write_simple_response,
};
use crate::stream_proxy_scheduler::{SMALL_BLOCK_SIZE, adaptive_block_size};

pub(crate) const BLOCK_SIZE: u64 = SMALL_BLOCK_SIZE;
pub(crate) const MIN_CONCURRENT_FILE_SIZE: u64 = 1024 * 1024;

#[derive(Debug, Clone)]
pub(crate) struct ProbeMeta {
    pub total_size: u64,
    pub block_size: u64,
    pub content_type: Option<HeaderValue>,
    pub etag: Option<HeaderValue>,
    pub last_modified: Option<HeaderValue>,
    resolved_url: Arc<StdMutex<Url>>,
}

impl ProbeMeta {
    pub(crate) fn current_resolved_url(&self) -> Url {
        self.resolved_url
            .lock()
            .map(|g| g.clone())
            .unwrap_or_else(|e| e.into_inner().clone())
    }

    pub(crate) fn update_resolved_url(&self, next: Url) {
        if let Ok(mut guard) = self.resolved_url.lock() {
            *guard = next;
        }
    }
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
        block_size: adaptive_block_size(total_size),
        content_type,
        etag,
        last_modified,
        resolved_url: Arc::new(StdMutex::new(resp.url().clone())),
    })
}

fn build_range_response_head(
    meta: &ProbeMeta,
    start: u64,
    end: u64,
    is_partial: bool,
    keep_alive: bool,
) -> String {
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
    head
}

/// Streams a range-capable file over `socket` backed by the shared `RangeScheduler`
/// (singleflight + decoupled background readahead + hedged tail-latency racing).
#[allow(clippy::too_many_arguments)]
pub(crate) async fn write_concurrent_range_response(
    socket: &mut TcpStream,
    state: Arc<StreamProxyInner>,
    stream_seq: u64,
    spec: ProxyStreamSpec,
    meta: ProbeMeta,
    parsed_range: Option<ParsedRange>,
    is_head: bool,
    keep_alive: bool,
) -> io::Result<bool> {
    let (start, end, is_partial) = match resolve_range_bounds(parsed_range, meta.total_size) {
        Ok(v) => v,
        Err(status) => {
            let extra = format!("Content-Range: bytes */{}\r\n", meta.total_size);
            write_simple_response(socket, status, "", Some(&extra), keep_alive).await?;
            return Ok(keep_alive);
        }
    };

    let head = build_range_response_head(&meta, start, end, is_partial, keep_alive);
    socket.write_all(head.as_bytes()).await?;
    if is_head {
        socket.flush().await?;
        return Ok(keep_alive);
    }

    let ok = stream_range_via_scheduler(socket, state, stream_seq, spec, meta, start, end).await?;
    Ok(keep_alive && ok)
}

/// Handles the first open-ended `GET` when `ProbeState::Unknown` with zero-wait first-byte
/// streaming: sends response headers immediately upon receiving upstream `206` headers,
/// launches parallel background workers right away, and streams the initial 512 KiB chunks
/// directly to the player while buffering them into cache.
#[allow(clippy::too_many_arguments)]
pub(crate) async fn handle_initial_probe_get(
    socket: &mut TcpStream,
    state: Arc<StreamProxyInner>,
    token: &str,
    stream_seq: u64,
    spec: ProxyStreamSpec,
    probe_cell: Arc<Mutex<ProbeState>>,
    parsed_range: Option<ParsedRange>,
    downstream_headers: &HeaderMap,
    keep_alive: bool,
) -> io::Result<bool> {
    let start_offset = match parsed_range {
        None => 0,
        Some(ParsedRange::From { start }) => start,
        Some(ParsedRange::Bounded { start, .. }) => start,
        Some(ParsedRange::Suffix { .. }) => {
            return direct_passthrough(socket, &state, token, &spec, downstream_headers, keep_alive)
                .await;
        }
    };

    let probe_end = start_offset + SMALL_BLOCK_SIZE - 1;
    let mut probe_headers = HeaderMap::new();
    if let Ok(v) = HeaderValue::from_str(&format!("bytes={start_offset}-{probe_end}")) {
        probe_headers.insert(header::RANGE, v);
    }

    let mut upstream = match fetch_with_redirects(
        &state.range_upstream,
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
            return direct_passthrough(socket, &state, token, &spec, downstream_headers, keep_alive)
                .await;
        }
        return write_passthrough_response(socket, upstream, false, token, keep_alive).await;
    };

    *probe_cell.lock().await = ProbeState::RangeCapable(meta.clone());

    let (req_start, req_end, is_partial) = match resolve_range_bounds(parsed_range, meta.total_size)
    {
        Ok(v) => v,
        Err(status) => {
            let extra = format!("Content-Range: bytes */{}\r\n", meta.total_size);
            write_simple_response(socket, status, "", Some(&extra), keep_alive).await?;
            return Ok(keep_alive);
        }
    };

    // Write HTTP headers to the player immediately without waiting for the 512 KiB body.
    let head = build_range_response_head(&meta, req_start, req_end, is_partial, keep_alive);
    socket.write_all(head.as_bytes()).await?;

    let expected_probe_end = probe_end.min(meta.total_size - 1);
    let expected_probe_len = (expected_probe_end - start_offset + 1) as usize;
    let is_aligned_full_block =
        start_offset % meta.block_size == 0 && expected_probe_len as u64 == meta.block_size.min(meta.total_size - start_offset);

    // Kick off parallel background workers immediately while block 0 streams to the player!
    let last_block = req_end / meta.block_size;
    let prefetch_start = if is_aligned_full_block {
        (start_offset / meta.block_size) + 1
    } else {
        start_offset / meta.block_size
    };
    state.scheduler.schedule_readahead(
        &state,
        stream_seq,
        &spec,
        &meta,
        prefetch_start,
        last_block,
    );

    let max_to_send = req_end - req_start + 1;
    let mut streamed: u64 = 0;
    let mut cache_buf = if is_aligned_full_block {
        Some(Vec::with_capacity(expected_probe_len))
    } else {
        None
    };

    while streamed < max_to_send {
        match upstream.chunk().await {
            Ok(Some(chunk)) => {
                if chunk.is_empty() {
                    continue;
                }
                if let Some(ref mut buf) = cache_buf {
                    buf.extend_from_slice(&chunk);
                }
                let remaining = (max_to_send - streamed) as usize;
                let take = chunk.len().min(remaining);
                socket.write_all(&chunk[..take]).await?;
                streamed += take as u64;
            }
            Ok(None) => break,
            Err(err) => {
                tracing::warn!(
                    stream_seq,
                    streamed,
                    error = %err,
                    "initial probe stream interrupted; seamlessly continuing via RangeScheduler"
                );
                cache_buf = None;
                break;
            }
        }
    }

    if let Some(buf) = cache_buf {
        if buf.len() == expected_probe_len {
            let blk_idx = start_offset / meta.block_size;
            state
                .scheduler
                .insert_cached(stream_seq, blk_idx, Bytes::from(buf));
        }
    }

    let next_offset = req_start + streamed;
    if next_offset > req_end {
        socket.flush().await?;
        return Ok(keep_alive);
    }

    let ok = stream_range_via_scheduler(
        socket,
        state,
        stream_seq,
        spec,
        meta,
        next_offset,
        req_end,
    )
    .await?;
    Ok(keep_alive && ok)
}

/// Proactively probes a newly registered non-HLS stream in the background, resolving 302
/// redirects, caching block 0, and launching initial parallel readahead before the player connects.
pub(crate) async fn warm_range_stream(
    state: Arc<StreamProxyInner>,
    stream_seq: u64,
    spec: ProxyStreamSpec,
    probe_cell: Arc<Mutex<ProbeState>>,
) {
    if state.shutdown.is_cancelled() {
        return;
    }
    if !matches!(*probe_cell.lock().await, ProbeState::Unknown) {
        return;
    }

    let mut probe_headers = HeaderMap::new();
    if let Ok(v) = HeaderValue::from_str(&format!("bytes=0-{}", SMALL_BLOCK_SIZE - 1)) {
        probe_headers.insert(header::RANGE, v);
    }

    let Ok(resp) = fetch_with_redirects(
        &state.range_upstream,
        &spec,
        reqwest::Method::GET,
        &probe_headers,
    )
    .await
    else {
        return;
    };

    let Some(meta) = extract_probe_meta_from_response(&resp) else {
        return;
    };

    {
        let mut guard = probe_cell.lock().await;
        if matches!(*guard, ProbeState::Unknown) {
            *guard = ProbeState::RangeCapable(meta.clone());
        } else {
            return;
        }
    }

    let expected_len = SMALL_BLOCK_SIZE.min(meta.total_size) as usize;
    let is_block0_aligned = meta.block_size == SMALL_BLOCK_SIZE;
    let last_block = (meta.total_size - 1) / meta.block_size;

    // Immediately start parallel readahead ahead of block 0.
    state.scheduler.schedule_readahead(
        &state,
        stream_seq,
        &spec,
        &meta,
        if is_block0_aligned { 1 } else { 0 },
        last_block,
    );

    if is_block0_aligned {
        if let Ok(bytes) = resp.bytes().await {
            if bytes.len() == expected_len {
                state.scheduler.insert_cached(stream_seq, 0, bytes);
            }
        }
    }
}

async fn stream_range_via_scheduler(
    socket: &mut TcpStream,
    state: Arc<StreamProxyInner>,
    stream_seq: u64,
    spec: ProxyStreamSpec,
    meta: ProbeMeta,
    req_start: u64,
    req_end: u64,
) -> io::Result<bool> {
    let cancel = state.shutdown.child_token();
    let first_block = req_start / meta.block_size;
    let last_block = req_end / meta.block_size;

    for blk_idx in first_block..=last_block {
        if cancel.is_cancelled() {
            return Ok(false);
        }

        // Keep the decoupled background sliding window filled ahead of current playback cursor.
        state.scheduler.schedule_readahead(
            &state,
            stream_seq,
            &spec,
            &meta,
            blk_idx + 1,
            last_block,
        );

        let block_res = tokio::select! {
            biased;
            _ = wait_for_client_disconnect(socket) => {
                cancel.cancel();
                return Ok(false);
            }
            res = state.scheduler.fetch_block_for_reader(
                &state,
                stream_seq,
                &spec,
                &meta,
                blk_idx,
                &cancel,
            ) => res,
        };

        let block_bytes = match block_res {
            Ok(b) => b,
            Err(err) => {
                tracing::warn!(
                    stream_seq,
                    blk_idx,
                    error = %err,
                    "stream proxy aborted range response"
                );
                return Ok(false);
            }
        };

        let blk_start = blk_idx * meta.block_size;
        let slice_start = req_start.saturating_sub(blk_start) as usize;
        let blk_end = (blk_start + block_bytes.len() as u64).saturating_sub(1);
        let slice_end = (req_end.min(blk_end) - blk_start + 1) as usize;
        if slice_start >= slice_end || slice_end > block_bytes.len() {
            return Ok(false);
        }

        if let Err(err) = socket.write_all(&block_bytes[slice_start..slice_end]).await {
            cancel.cancel();
            return Err(err);
        }
    }

    socket.flush().await?;
    Ok(true)
}

async fn wait_for_client_disconnect(socket: &TcpStream) {
    loop {
        if socket.readable().await.is_err() {
            return;
        }
        let mut peek = [0u8; 1];
        match socket.peek(&mut peek).await {
            Ok(0) => return,
            Ok(_) => {
                // Keep-alive pipelined bytes waiting; do not treat as disconnect.
                std::future::pending::<()>().await;
            }
            Err(ref e) if e.kind() == io::ErrorKind::WouldBlock => continue,
            Err(_) => return,
        }
    }
}

async fn direct_passthrough(
    socket: &mut TcpStream,
    state: &StreamProxyInner,
    token: &str,
    spec: &ProxyStreamSpec,
    downstream_headers: &HeaderMap,
    keep_alive: bool,
) -> io::Result<bool> {
    match fetch_with_redirects(
        &state.upstream,
        spec,
        reqwest::Method::GET,
        downstream_headers,
    )
    .await
    {
        Ok(resp) => write_passthrough_response(socket, resp, false, token, keep_alive).await,
        Err((status, msg)) => {
            write_simple_response(socket, status, &msg, None, false).await?;
            Ok(false)
        }
    }
}
