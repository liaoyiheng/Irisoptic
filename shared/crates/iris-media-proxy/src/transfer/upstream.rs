use std::{collections::VecDeque, sync::Arc};

use axum::http::{HeaderValue, Method, StatusCode, header};
use bytes::Bytes;
use iris_model::HttpRequest;
use iris_net::filter_headers_for_redirect;

use super::{Source, Task};

pub(super) struct Upstream {
    pub(super) response: reqwest::Response,
    pub(super) source: Source,
    pub(super) refreshed: bool,
    pub(super) replay: VecDeque<Bytes>,
    pub(super) probe_error: Option<StatusCode>,
    pub(super) format: Option<&'static str>,
}

impl Upstream {
    pub(super) async fn chunk(&mut self, task: &Task) -> Result<Option<Bytes>, StatusCode> {
        if let Some(chunk) = self.replay.pop_front() {
            if task.cancel.is_cancelled() || task.is_expired(std::time::Instant::now()) {
                return Err(StatusCode::GONE);
            }
            return Ok(Some(chunk));
        }
        if let Some(error) = self.probe_error.take() {
            return Err(error);
        }
        until_cancelled(task, self.response.chunk()).await
    }
}

pub(super) async fn fetch(
    client: &reqwest::Client,
    task: &Arc<Task>,
    source: Source,
    method: Method,
    range: Option<&str>,
    if_range: Option<&HeaderValue>,
) -> Result<Upstream, StatusCode> {
    let (source, refreshed) = task.refresh.current(source);
    let mut upstream = fetch_once(
        client,
        task,
        source.clone(),
        method.clone(),
        range,
        if_range,
    )
    .await?;
    upstream.refreshed = refreshed;
    if !refreshed
        && matches!(upstream.response.status().as_u16(), 403 | 410)
        && let Some(target) = task.refresh.renew(task, &source).await
    {
        upstream = fetch_once(client, task, target, method, range, if_range).await?;
        upstream.refreshed = true;
    }
    Ok(upstream)
}

async fn fetch_once(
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
        let response = until_cancelled(task, request.send()).await?;
        if !matches!(response.status().as_u16(), 301 | 302 | 303 | 307 | 308) {
            return Ok(Upstream {
                response,
                source,
                refreshed: false,
                replay: VecDeque::new(),
                probe_error: None,
                format: None,
            });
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

pub(super) async fn fetch_probe(
    client: &reqwest::Client,
    task: &Task,
    source: Source,
    method: Method,
    range: Option<&str>,
) -> Result<Upstream, StatusCode> {
    let (source, refreshed) = task.refresh.current(source);
    let mut upstream = fetch_once(client, task, source, method, range, None).await?;
    upstream.refreshed = refreshed;
    Ok(upstream)
}

pub(super) async fn until_cancelled<T>(
    task: &Task,
    result: impl Future<Output = Result<T, reqwest::Error>>,
) -> Result<T, StatusCode> {
    let result = tokio::select! {
        biased;
        _ = task.cancel.cancelled() => return Err(StatusCode::GONE),
        _ = task.expired() => return Err(StatusCode::GONE),
        result = result => result,
    };
    result.map_err(|error| {
        let timeout = error.is_timeout();
        tracing::warn!(
            req = task.request_id.as_deref(),
            task = %task.log_alias,
            timeout,
            connect = error.is_connect(),
            "upstream media request failed"
        );
        if timeout {
            StatusCode::GATEWAY_TIMEOUT
        } else {
            StatusCode::BAD_GATEWAY
        }
    })
}
