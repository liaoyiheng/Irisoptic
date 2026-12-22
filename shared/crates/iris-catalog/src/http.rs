use std::time::Duration;

use chrono::{DateTime, Utc};
use iris_model::{CancellationToken, ErrorCode, HttpFetcher, HttpRequest, IrisError};
use iris_net::redact_url_secrets;
use serde::de::DeserializeOwned;
use serde_json::json;
use url::Url;

pub(crate) fn base_url(input: &str) -> Result<String, IrisError> {
    let url = HttpRequest::get(input).resolved_url()?;
    if url.query().is_some() || input.contains('#') {
        return Err(IrisError::invalid_input(
            "Base URL cannot contain a query or fragment",
        ));
    }
    Ok(url.as_str().trim_end_matches('/').to_owned())
}

pub(crate) fn cancelled() -> IrisError {
    IrisError::new(ErrorCode::Cancelled, "Catalog request cancelled")
}

pub(crate) fn check_cancel(cancel: &CancellationToken) -> Result<(), IrisError> {
    if cancel.is_cancelled() {
        return Err(cancelled());
    }
    Ok(())
}

pub(crate) fn protocol(message: &'static str) -> IrisError {
    IrisError::new(ErrorCode::Protocol, message)
}

pub(crate) async fn send<T: DeserializeOwned>(
    http: &dyn HttpFetcher,
    request: HttpRequest,
) -> Result<T, IrisError> {
    let cancel = request.cancel.clone();
    let url = redact_url_secrets(request.resolved_url()?.as_str());
    let result = tokio::select! {
        biased;
        _ = cancel.cancelled() => return Err(cancelled()),
        result = http.send(request) => result,
    };
    check_cancel(&cancel)?;
    let response = result.map_err(|error| {
        IrisError::new(error.code, format!("Catalog request failed at {url}"))
            .retryable(error.retryable)
    })?;
    if !(200..300).contains(&response.status) {
        let code = if response.status == 429 {
            ErrorCode::RateLimited
        } else {
            ErrorCode::UpstreamRejected
        };
        let mut error = IrisError::new(code, format!("Catalog HTTP {} at {url}", response.status))
            .retryable(matches!(response.status, 429 | 500..=599));
        error.details = Some(json!({ "status": response.status }));
        if response.status == 429 {
            let delay = response
                .headers
                .get("retry-after")
                .and_then(|header| header.to_str().ok())
                .and_then(retry_after);
            if let Some(delay) = delay {
                error.details =
                    Some(json!({ "status": 429, "retryAfterSeconds": delay.as_secs() }));
            }
        }
        return Err(error);
    }
    serde_json::from_slice(&response.body).map_err(|_| {
        IrisError::new(
            ErrorCode::Protocol,
            format!("Invalid catalog JSON at {url}"),
        )
    })
}

fn retry_after(value: &str) -> Option<Duration> {
    let value = value.trim();
    if let Ok(seconds) = value.parse() {
        return Some(Duration::from_secs(seconds));
    }
    let then = DateTime::parse_from_rfc2822(value).ok()?;
    let seconds = then
        .signed_duration_since(Utc::now())
        .num_milliseconds()
        .max(0) as u64;
    Some(Duration::from_secs(seconds.div_ceil(1_000)))
}

pub(crate) fn image_base(input: &str) -> Result<String, IrisError> {
    let url = absolute_image(input.trim(), true)
        .ok_or_else(|| IrisError::invalid_input("Invalid image base URL"))?;
    base_url(url.as_str())
}

fn absolute_image(input: &str, allow_local_http: bool) -> Option<Url> {
    let mut url = if input.starts_with("//") {
        Url::parse(&format!("https:{input}")).ok()?
    } else {
        Url::parse(input).ok()?
    };
    if !matches!(url.scheme(), "http" | "https")
        || !url.username().is_empty()
        || url.password().is_some()
    {
        return None;
    }
    let local = matches!(url.host_str()?, "127.0.0.1" | "localhost" | "10.0.2.2");
    if url.scheme() == "http" && !(allow_local_http && local) {
        url.set_scheme("https").ok()?;
    }
    Some(url)
}

pub(crate) fn image_url(base: Option<&str>, size: Option<&str>, path: &str) -> Option<String> {
    let path = path.trim();
    if path.is_empty() || path.contains('\\') {
        return None;
    }
    let absolute = path.starts_with("//") || path.split('/').next()?.contains(':');
    let source = if absolute {
        let source = absolute_image(path, base.is_some())?;
        // TMDB absolute URLs already include a size. Bangumi proxies replace the origin.
        if size.is_some() || base.is_none() {
            return Some(source.into());
        }
        Some(source)
    } else {
        None
    };
    let mut url = Url::parse(base.unwrap_or("https://lain.bgm.tv")).ok()?;
    let (path, query) = match &source {
        Some(source) => (source.path(), source.query()),
        None => path
            .split_once('?')
            .map_or((path, None), |(p, q)| (p, Some(q))),
    };
    let mut target = url.path().trim_end_matches('/').to_owned();
    for part in size
        .into_iter()
        .chain(path.split('/').filter(|s| !s.is_empty()))
    {
        if matches!(
            part.to_ascii_lowercase().replace("%2e", ".").as_str(),
            "." | ".."
        ) {
            return None;
        }
        target.push('/');
        target.push_str(part);
    }
    if path.trim_matches('/').is_empty() {
        return None;
    }
    url.set_path(&target);
    url.set_query(query);
    Some(url.into())
}

pub(crate) fn year(date: &str) -> Option<u16> {
    let prefix = date.get(..4)?;
    prefix
        .bytes()
        .all(|byte| byte.is_ascii_digit())
        .then(|| prefix.parse().ok())
        .flatten()
}
