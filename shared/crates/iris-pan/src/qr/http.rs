use std::{collections::BTreeMap, time::{Duration, SystemTime, UNIX_EPOCH}};

use iris_model::{CancellationToken, ErrorCode, HttpFetcher, HttpMethod, HttpRequest, HttpResponse, IrisError};
use serde_json::Value;
use url::Url;

use super::check_cancel;

const DESKTOP_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
const MAX_REDIRECTS: usize = 6;

pub(super) type CookieJar = BTreeMap<String, String>;

pub(super) fn request(url: impl Into<String>, cancel: &CancellationToken) -> HttpRequest {
    let mut req = HttpRequest::get(url);
    req.cancel = cancel.clone();
    req.follow_redirects = false;
    req.timeout = Some(Duration::from_secs(15));
    req.headers.insert("User-Agent".into(), DESKTOP_UA.into());
    req
}

pub(super) fn set_query(req: &mut HttpRequest, pairs: &[(&str, &str)]) {
    req.query.extend(pairs.iter().map(|(key, value)| ((*key).into(), (*value).into())));
}

pub(super) fn set_form(req: &mut HttpRequest, pairs: &[(&str, &str)]) {
    req.method = HttpMethod::Post;
    req.headers.insert("Content-Type".into(), "application/x-www-form-urlencoded".into());
    let form: String = url::form_urlencoded::Serializer::new(String::new())
        .extend_pairs(pairs.iter().copied())
        .finish();
    req.body = Some(form.into());
}

pub(super) fn referer(req: &mut HttpRequest, referer: &str) {
    req.headers.insert("Referer".into(), referer.into());
}

pub(super) fn set_cookie(req: &mut HttpRequest, cookies: &CookieJar) {
    if !cookies.is_empty() {
        req.headers.insert("Cookie".into(), format_cookies(cookies, &[]));
    }
}

pub(super) async fn send(http: &dyn HttpFetcher, req: HttpRequest) -> Result<HttpResponse, IrisError> {
    let cancel = req.cancel.clone();
    check_cancel(&cancel)?;
    let result = http.send(req).await;
    check_cancel(&cancel)?;
    result.map_err(|error| {
        IrisError::new(error.code, "网盘扫码请求失败").retryable(error.retryable)
    })
}

pub(super) async fn json(http: &dyn HttpFetcher, req: HttpRequest) -> Result<Value, IrisError> {
    let resp = send(http, req).await?;
    check_status(&resp)?;
    serde_json::from_slice(&resp.body).map_err(|_| protocol("扫码响应 JSON 无效"))
}

pub(super) fn check_status(resp: &HttpResponse) -> Result<(), IrisError> {
    if (200..300).contains(&resp.status) {
        return Ok(());
    }
    Err(IrisError::new(ErrorCode::UpstreamRejected, format!("网盘扫码请求返回 HTTP {}", resp.status)))
}

pub(super) async fn collect_redirects(
    http: &dyn HttpFetcher,
    mut req: HttpRequest,
    cookies: &mut CookieJar,
    domain: &str,
) -> Result<HttpResponse, IrisError> {
    let mut url = req.resolved_url()?;
    for hop in 0..=MAX_REDIRECTS {
        if !is_provider_url(&url, domain) {
            return Err(protocol("扫码登录跳转目标无效"));
        }
        req.url = url.to_string();
        req.query.clear();
        req.headers.remove("Cookie");
        set_cookie(&mut req, cookies);
        let response = send(http, req.clone()).await?;
        let redirect = matches!(response.status, 301 | 302 | 303 | 307 | 308);
        if !redirect {
            check_status(&response)?;
        }
        collect_cookies(&response, cookies);
        let Some(location) = response.headers.get("location").filter(|_| redirect) else {
            return Ok(response);
        };
        if hop == MAX_REDIRECTS {
            return Err(protocol("网盘扫码登录跳转次数过多"));
        }
        url = location.to_str().ok().and_then(|location| url.join(location).ok())
            .ok_or_else(|| protocol("扫码登录跳转地址无效"))?;
        url.set_fragment(None);
    }
    unreachable!("last redirect returns an error")
}

fn is_provider_url(url: &Url, domain: &str) -> bool {
    url.scheme() == "https" && url.port_or_known_default() == Some(443)
        && url.username().is_empty() && url.password().is_none()
        && url.host_str().is_some_and(|host| {
            host == domain || host.strip_suffix(domain).is_some_and(|parent| parent.ends_with('.'))
        })
}

pub(super) fn collect_cookies(resp: &HttpResponse, cookies: &mut CookieJar) {
    for line in resp.headers.get_all("set-cookie").iter().filter_map(|value| value.to_str().ok()) {
        let first = line.split(';').next().unwrap_or_default().trim();
        if let Some((name, value)) = first.split_once('=').filter(|(name, _)| !name.is_empty()) {
            if value.is_empty() {
                cookies.remove(name);
            } else {
                cookies.insert(name.into(), value.into());
            }
        }
    }
}

pub(super) fn format_cookies(cookies: &CookieJar, first: &[&str]) -> String {
    first.iter().filter_map(|key| cookies.get(*key).map(|value| (*key, value)))
        .chain(cookies.iter().filter(|(key, _)| !first.contains(&key.as_str())).map(|(key, value)| (key.as_str(), value)))
        .map(|(key, value)| format!("{key}={value}"))
        .collect::<Vec<_>>()
        .join("; ")
}

pub(super) fn nonempty(value: &Value) -> Option<&str> {
    value.as_str().map(str::trim).filter(|value| !value.is_empty())
}

pub(super) fn text(value: &Value, message: &'static str) -> Result<String, IrisError> {
    nonempty(value).map(str::to_owned).ok_or_else(|| protocol(message))
}

pub(super) fn scalar(value: &Value) -> Option<String> {
    match value {
        Value::Number(number) => Some(number.to_string()),
        _ => nonempty(value).map(str::to_owned),
    }
}

pub(super) fn integer(value: &Value) -> Option<i64> {
    value.as_i64().or_else(|| nonempty(value)?.parse().ok())
}

pub(super) fn protocol(message: &'static str) -> IrisError {
    IrisError::new(ErrorCode::Protocol, message)
}

pub(super) fn now_millis() -> u64 {
    SystemTime::now().duration_since(UNIX_EPOCH).unwrap_or_default().as_millis() as u64
}
