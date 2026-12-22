use super::*;
use iris_model::TorrentStreamSource;

const MAX_PROBE_BYTES: u64 = 8 * 1024 * 1024;

tokio::task_local! { static PROBE: bool; }

impl crate::StreamProxyServer {
    /// Scoped to opening this Range, including across task migration. Other
    /// TorrentByteStream implementations keep their ordinary offset contract.
    pub fn is_torrent_probe() -> bool {
        PROBE.try_with(|probe| *probe).unwrap_or(false)
    }
}

pub(crate) async fn respond(
    task: Arc<Task>,
    source: TorrentStreamSource,
    origin: &str,
    method: Method,
    headers: HeaderMap,
) -> Result<Response, StatusCode> {
    let total = source.size_bytes();
    let mut response = Response::builder()
        .header(header::ACCEPT_RANGES, "bytes")
        .header(header::CONTENT_TYPE, source.content_type());
    let (start, len, is_probe) = if let Some(value) = headers.get(header::RANGE) {
        let requested = value.to_str().ok().and_then(RequestedRange::parse);
        let Some((requested, bounds)) =
            requested.and_then(|range| range.resolve(total).map(|bounds| (range, bounds)))
        else {
            return Ok(range_not_satisfiable(Some(total)));
        };
        response = response
            .status(StatusCode::PARTIAL_CONTENT)
            .header(header::CONTENT_RANGE, bounds.to_string());
        (
            bounds.start,
            bounds.len(),
            is_probe_range(requested, bounds.len()),
        )
    } else {
        (0, total, false)
    };
    let response = response.header(header::CONTENT_LENGTH, len);
    if method == Method::HEAD {
        return response
            .body(Body::empty())
            .map_err(|_| StatusCode::BAD_GATEWAY);
    }
    let permit = task
        .requests
        .clone()
        .try_acquire_owned()
        .map_err(|_| StatusCode::TOO_MANY_REQUESTS)?;
    let cancel = if is_probe {
        task.cancel.child_token()
    } else {
        task.ranges.begin(origin, &task)
    };
    let guard = cancel.clone().drop_guard();
    let reader = tokio::select! {
        biased;
        _ = cancel.cancelled() => return Err(StatusCode::GONE),
        _ = task.expired() => return Err(StatusCode::GONE),
        r = PROBE.scope(is_probe, source.open_reader(start, cancel.clone())) => r.map_err(|_| StatusCode::BAD_GATEWAY)?,
    };
    let state = (reader, len, task, cancel, guard, permit);
    let body = stream::try_unfold(
        state,
        |(mut reader, left, task, cancel, guard, permit)| async move {
            if left == 0 {
                return Ok(None);
            }
            let max = left.min(64 * 1024) as usize;
            let chunk = tokio::select! {
                biased;
                _ = cancel.cancelled() => return Err(io::ErrorKind::Interrupted.into()),
                _ = task.expired() => return Err(io::ErrorKind::TimedOut.into()),
                chunk = reader.read(max) => chunk.map_err(io::Error::other)?,
            };
            if chunk.is_empty() || chunk.len() > max {
                return Err(io::Error::from(io::ErrorKind::UnexpectedEof));
            }
            task.add_bytes(chunk.len());
            let next = left - chunk.len() as u64;
            Ok(Some((chunk, (reader, next, task, cancel, guard, permit))))
        },
    );
    response
        .body(Body::from_stream(body))
        .map_err(|_| StatusCode::BAD_GATEWAY)
}

fn is_probe_range(requested: RequestedRange, len: u64) -> bool {
    match requested {
        RequestedRange::Suffix(_) => true,
        RequestedRange::From { end: Some(_), .. } => len <= MAX_PROBE_BYTES,
        RequestedRange::From { end: None, .. } => false,
    }
}
