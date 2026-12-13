use std::time::Duration;

use iris_model::{CancellationToken, ErrorCode, HttpFetcher, IrisError};
use serde_json::Value;
use uuid::Uuid;

use super::http::{CookieJar, check_status, collect_cookies, collect_redirects, format_cookies, integer, nonempty, now_millis, protocol, referer, request, send, set_cookie, set_query, text};
use super::{QrSession, confirmed, pending, scanned};
use crate::auth::ProviderProgress;

const HOME: &str = "https://pan.baidu.com/";
const DISK: &str = "https://pan.baidu.com/disk/main";
const LOGIN: &str = "https://passport.baidu.com/v3/login/main/qrbdusslogin";
const AUTH: &str = "https://passport.baidu.com/v3/login/api/auth/?return_type=5&tpl=netdisk";
const COOKIE_KEYS: &[&str] = &["BDUSS", "PTOKEN", "STOKEN"];

pub(super) async fn start(http: &dyn HttpFetcher, cancel: &CancellationToken) -> Result<(String, QrSession), IrisError> {
    let gid = Uuid::new_v4().to_string().to_ascii_uppercase();
    let timestamp = now_millis().to_string();
    let mut req = request("https://passport.baidu.com/v2/api/getqrcode?lp=pc&qrloginfrom=pc&tpl=netdisk&apiver=v3", cancel);
    set_query(&mut req, &[("gid", &gid), ("tt", &timestamp)]);
    referer(&mut req, HOME);
    let response = send(http, req).await?;
    check_status(&response)?;
    let data = json_or_jsonp(&response.body)?;
    if integer(&data["errno"]) != Some(0) {
        return Err(protocol("百度网盘请求二维码失败"));
    }
    let sign = text(&data["sign"], "百度网盘扫码响应缺少会话标识")?;
    let encoded: String = url::form_urlencoded::byte_serialize(sign.as_bytes()).collect();
    let scan_url = format!("https://wappass.baidu.com/wp/?qrlogin&t={timestamp}&error=0&sign={encoded}&cmd=login&lp=pc&tpl=netdisk&adapter=3&qrloginfrom=pc");
    let mut cookies = CookieJar::new();
    collect_cookies(&response, &mut cookies);
    Ok((scan_url, QrSession::Baidu { sign, gid, cookies }))
}

pub(super) async fn poll(http: &dyn HttpFetcher, sign: &str, gid: &str, mut cookies: CookieJar, cancel: &CancellationToken) -> Result<ProviderProgress, IrisError> {
    let timestamp = now_millis().to_string();
    let callback = format!("tangram_guid_{timestamp}");
    let mut req = request("https://passport.baidu.com/channel/unicast?tpl=netdisk&apiver=v3", cancel);
    set_query(&mut req, &[("channel_id", sign), ("gid", gid), ("tt", &timestamp), ("callback", &callback)]);
    referer(&mut req, HOME);
    set_cookie(&mut req, &cookies);
    req.timeout = Some(Duration::from_secs(8));
    let response = match send(http, req).await {
        Err(error) if error.code == ErrorCode::Timeout => return Ok(pending()),
        result => result?,
    };
    check_status(&response)?;
    let data = json_or_jsonp(&response.body)?;
    match integer(&data["errno"]) {
        Some(1) => return Ok(pending()),
        Some(2) => return Ok(ProviderProgress::Expired),
        Some(0) => (),
        _ => return Err(protocol("百度网盘扫码状态异常")),
    }
    let channel = match &data["channel_v"] {
        Value::String(raw) => json_or_jsonp(raw.as_bytes())?,
        channel => channel.clone(),
    };
    match integer(&channel["status"]) {
        Some(0) => {
            let ticket = text(&channel["v"], "百度网盘扫码确认缺少票据")?;
            collect_cookies(&response, &mut cookies);
            exchange(http, &ticket, cookies, cancel).await
        }
        Some(1) => Ok(scanned()),
        Some(2) => Ok(ProviderProgress::Expired),
        Some(3) => Ok(ProviderProgress::Cancelled),
        _ => Err(protocol("百度网盘扫码状态异常")),
    }
}

async fn exchange(http: &dyn HttpFetcher, ticket: &str, mut cookies: CookieJar, cancel: &CancellationToken) -> Result<ProviderProgress, IrisError> {
    let timestamp = now_millis().to_string();
    let mut login = request(format!("{LOGIN}?loginVersion=v4&qrcode=1&tpl=netdisk&apiver=v3"), cancel);
    set_query(&mut login, &[("v", &timestamp), ("bduss", ticket), ("u", DISK), ("tt", &timestamp)]);
    referer(&mut login, HOME);
    let response = collect_redirects(http, login, &mut cookies, "baidu.com").await?;
    if let Ok(data) = json_or_jsonp(&response.body) {
        collect_login_fields(&data, &mut cookies);
    }
    if !cookies.contains_key("BDUSS") {
        return Err(protocol("百度网盘扫码确认未返回登录凭据"));
    }
    if !cookies.contains_key("STOKEN") {
        let mut auth = request(AUTH, cancel);
        set_query(&mut auth, &[("u", DISK)]);
        supplement(http, auth, &mut cookies).await?;
    }
    if !cookies.contains_key("STOKEN") {
        supplement(http, request(DISK, cancel), &mut cookies).await?;
    }
    Ok(confirmed("cookie", format_cookies(&cookies, COOKIE_KEYS)))
}

async fn supplement(http: &dyn HttpFetcher, mut req: iris_model::HttpRequest, cookies: &mut CookieJar) -> Result<(), IrisError> {
    referer(&mut req, HOME);
    match collect_redirects(http, req, cookies, "baidu.com").await {
        Err(error) if error.code == ErrorCode::Cancelled => Err(error),
        // Some accounts return the supplemental credential only from disk/main.
        _ => Ok(()),
    }
}

fn collect_login_fields(data: &Value, cookies: &mut CookieJar) {
    for scope in [data, &data["data"], &data["user"]] {
        for &key in COOKIE_KEYS {
            if let Some(value) = nonempty(&scope[key]).or_else(|| nonempty(&scope[key.to_ascii_lowercase()])) {
                cookies.entry(key.into()).or_insert_with(|| value.into());
            }
        }
    }
}

fn json_or_jsonp(body: &[u8]) -> Result<Value, IrisError> {
    let fail = || protocol("百度网盘扫码响应格式无效");
    let text = std::str::from_utf8(body).map_err(|_| fail())?.trim();
    let json = if text.starts_with(['{', '[']) {
        text
    } else {
        let (_, payload) = text.trim_end_matches(';').trim_end().split_once('(').ok_or_else(fail)?;
        payload.strip_suffix(')').ok_or_else(fail)?
    };
    serde_json::from_str(json).map_err(|_| fail())
}
