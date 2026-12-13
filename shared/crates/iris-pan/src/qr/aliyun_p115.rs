use std::time::Duration;

use base64::{Engine as _, engine::general_purpose::STANDARD};
use iris_model::{CancellationToken, ErrorCode, HttpFetcher, IrisError};
use serde_json::Value;

use super::http::{format_cookies, integer, json, nonempty, protocol, referer, request, scalar, set_form, set_query, text};
use super::{QrSession, confirmed, pending, scanned};
use crate::auth::ProviderProgress;

const P115_HOME: &str = "https://115.com/";

pub(super) async fn start_aliyun(http: &dyn HttpFetcher, cancel: &CancellationToken) -> Result<(String, QrSession), IrisError> {
    let req = request("https://passport.aliyundrive.com/newlogin/qrcode/generate.do?appName=aliyun_drive&fromSite=52&appEntrance=web&isMobile=false&lang=zh_CN&returnUrl=&bizParams=&_bx-v=2.2.3", cancel);
    let response = json(http, req).await?;
    let data = &response["content"]["data"];
    let scan_url = text(&data["codeContent"], "阿里云盘扫码响应缺少二维码")?;
    let t = scalar(&data["t"]).ok_or_else(|| protocol("阿里云盘扫码响应缺少时间参数"))?;
    let ck = text(&data["ck"], "阿里云盘扫码响应缺少会话参数")?;
    Ok((scan_url, QrSession::Aliyun { t, ck }))
}

pub(super) async fn poll_aliyun(http: &dyn HttpFetcher, t: &str, ck: &str, cancel: &CancellationToken) -> Result<ProviderProgress, IrisError> {
    let mut req = request("https://passport.aliyundrive.com/newlogin/qrcode/query.do?appName=aliyun_drive&fromSite=52&_bx-v=2.2.3", cancel);
    set_form(&mut req, &[
        ("t", t), ("ck", ck), ("appName", "aliyun_drive"), ("appEntrance", "web"),
        ("isMobile", "false"), ("lang", "zh_CN"), ("returnUrl", ""), ("navlanguage", "zh-CN"), ("bizParams", ""),
    ]);
    let response = json(http, req).await?;
    let data = &response["content"]["data"];
    match nonempty(&data["qrCodeStatus"]) {
        Some("NEW") => Ok(pending()),
        Some("SCANED") => Ok(scanned()),
        Some("EXPIRED") => Ok(ProviderProgress::Expired),
        Some("CANCELED") => Ok(ProviderProgress::Cancelled),
        Some("CONFIRMED") => decode_aliyun(data),
        _ => Err(protocol("阿里云盘扫码状态异常")),
    }
}

fn decode_aliyun(data: &Value) -> Result<ProviderProgress, IrisError> {
    let encoded = nonempty(&data["bizExt"]).ok_or_else(|| protocol("阿里云盘扫码确认缺少登录结果"))?;
    let raw = STANDARD.decode(encoded).map_err(|_| protocol("阿里云盘扫码登录结果编码无效"))?;
    let decoded: Value = serde_json::from_str(&String::from_utf8_lossy(&raw))
        .map_err(|_| protocol("阿里云盘扫码登录结果格式无效"))?;
    let token = text(&decoded["pds_login_result"]["refreshToken"], "阿里云盘扫码确认缺少登录凭据")?;
    Ok(confirmed("refresh_token", token))
}

pub(super) async fn start_115(http: &dyn HttpFetcher, cancel: &CancellationToken) -> Result<(String, QrSession), IrisError> {
    let mut req = request("https://qrcodeapi.115.com/api/1.0/web/1.0/token/", cancel);
    referer(&mut req, P115_HOME);
    let response = json(http, req).await?;
    let data = &response["data"];
    let uid = text(&data["uid"], "115 网盘扫码响应缺少会话标识")?;
    let time = scalar(&data["time"]).ok_or_else(|| protocol("115 网盘扫码响应缺少时间参数"))?;
    let sign = text(&data["sign"], "115 网盘扫码响应缺少签名")?;
    let scan_url = nonempty(&data["qrcode"]).map(str::to_owned)
        .unwrap_or_else(|| format!("https://115.com/scan/dg-{uid}"));
    Ok((scan_url, QrSession::P115 { uid, time, sign }))
}

pub(super) async fn poll_115(http: &dyn HttpFetcher, uid: &str, time: &str, sign: &str, cancel: &CancellationToken) -> Result<ProviderProgress, IrisError> {
    let mut req = request("https://qrcodeapi.115.com/get/status/", cancel);
    set_query(&mut req, &[("uid", uid), ("time", time), ("sign", sign)]);
    referer(&mut req, P115_HOME);
    req.timeout = Some(Duration::from_secs(8));
    let data = match json(http, req).await {
        Err(error) if error.code == ErrorCode::Timeout => return Ok(pending()),
        result => result?,
    };
    if integer(&data["code"]).or_else(|| integer(&data["data"]["code"])) == Some(40199002) {
        return Ok(ProviderProgress::Expired);
    }
    match integer(&data["data"]["status"]).or_else(|| integer(&data["status"])) {
        Some(0) => Ok(pending()),
        Some(1) => Ok(scanned()),
        Some(-1) => Ok(ProviderProgress::Cancelled),
        Some(-2) => Ok(ProviderProgress::Expired),
        Some(2) => exchange_115(http, uid, cancel).await,
        None if integer(&data["state"]) == Some(1) => Ok(pending()),
        _ => Err(protocol("115 网盘扫码状态异常")),
    }
}

async fn exchange_115(http: &dyn HttpFetcher, uid: &str, cancel: &CancellationToken) -> Result<ProviderProgress, IrisError> {
    let mut req = request("https://passportapi.115.com/app/1.0/web/1.0/login/qrcode", cancel);
    referer(&mut req, P115_HOME);
    set_form(&mut req, &[("account", uid), ("app", "web")]);
    let response = json(http, req).await?;
    let map = response["data"]["cookie"].as_object().ok_or_else(|| protocol("115 网盘扫码确认缺少登录凭据"))?;
    let cookies: super::http::CookieJar = map.iter().filter_map(|(key, value)| Some((key.clone(), scalar(value)?))).collect();
    if cookies.is_empty() {
        return Err(protocol("115 网盘扫码确认缺少登录凭据"));
    }
    Ok(confirmed("cookie", format_cookies(&cookies, &["UID", "CID", "SEID", "KID"])))
}
