//! Provider-specific QR login protocol implementations for supported cloud drives.

use std::collections::BTreeMap;
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

use base64::Engine;
use iris_model::{IrisError, PanQrLoginState};
use iris_net::HttpFetcher;
use serde_json::Value;
use tokio_util::sync::CancellationToken;

use crate::pan_qr::{
    PanQrPollOutcome, collect_set_cookies, extract_non_empty_str, extract_scalar_string,
    format_cookie_jar, outcome_confirmed, outcome_state, send_http_and_parse_json,
    send_http_and_parse_json_with_timeout, url_encode, value_to_non_empty_string,
};
use crate::redact::redact_sensitive_text;

pub(crate) const DEFAULT_EXPIRES_IN_SEC: u64 = 180;

static CAS_REQUEST_SEQ: AtomicU64 = AtomicU64::new(1);

#[derive(Debug, Clone)]
pub(crate) enum ProviderSessionData {
    Cas {
        pan_id: String,
        token: String,
        request_id: String,
    },
    Aliyun {
        t: String,
        ck: String,
    },
    Baidu {
        sign: String,
        gid: String,
        cookie: String,
    },
    P115 {
        uid: String,
        time: String,
        sign: String,
    },
    P189 {
        uuid: String,
    },
}

pub(crate) struct StartedQrSession {
    pub qr_url: String,
    pub expires_in_sec: u64,
    pub tip: String,
    pub data: ProviderSessionData,
}

struct CasProviderConfig {
    pan_id: &'static str,
    client_id: &'static str,
    cas_base: &'static str,
    qr_prefix: &'static str,
    qr_suffix: &'static str,
    account_info_prefix: &'static str,
    account_referer: &'static str,
    drive_config_url: &'static str,
    tip: &'static str,
}

const QUARK_CAS: CasProviderConfig = CasProviderConfig {
    pan_id: "quark",
    client_id: "532",
    cas_base: "https://uop.quark.cn",
    qr_prefix: "https://su.quark.cn/4_eMHBJ?token=",
    qr_suffix: "&client_id=532&ssb=weblogin&uc_param_str=&uc_biz_str=S%3Acustom%7COPT%3ASAREA%400%7COPT%3AIMMERSIVE%401%7COPT%3ABACK_BTN_STYLE%400",
    account_info_prefix: "https://pan.quark.cn/account/info?st=",
    account_referer: "https://pan.quark.cn/",
    drive_config_url: "https://drive-pc.quark.cn/1/clouddrive/config?pr=ucpro&fr=pc&uc_param_str=",
    tip: "请使用夸克 App 扫描二维码",
};

const UC_CAS: CasProviderConfig = CasProviderConfig {
    pan_id: "uc",
    client_id: "381",
    cas_base: "https://api.open.uc.cn",
    qr_prefix: "https://su.uc.cn/1_n0ZCv?uc_param_str=dsdnfrpfbivesscpgimibtbmnijblauputogpintnwktprchmt&token=",
    qr_suffix: "&client_id=381&uc_biz_str=S%3Acustom%7CC%3Atitlebar_fix",
    account_info_prefix: "https://drive.uc.cn/account/info?st=",
    account_referer: "https://drive.uc.cn/",
    drive_config_url: "https://pc-api.uc.cn/1/clouddrive/config?pr=UCBrowser&fr=pc&uc_param_str=",
    tip: "请使用 UC 浏览器 / UC 网盘 App 扫描二维码",
};

fn cas_config_for(pan_id: &str) -> Option<&'static CasProviderConfig> {
    match pan_id {
        "quark" => Some(&QUARK_CAS),
        "uc" => Some(&UC_CAS),
        _ => None,
    }
}

pub(crate) async fn start_qr_session(
    fetcher: &dyn HttpFetcher,
    pan_id: &str,
    cancel: CancellationToken,
) -> Result<StartedQrSession, IrisError> {
    if let Some(cfg) = cas_config_for(pan_id) {
        return start_cas_qr(fetcher, cfg, cancel).await;
    }
    match pan_id {
        "aliyun" => start_aliyun_qr(fetcher, cancel).await,
        "baidu" => crate::pan_qr_baidu::start_baidu_qr(fetcher, cancel).await,
        "p115" => start_115_qr(fetcher, cancel).await,
        "p189" => crate::pan_qr_p189::start_p189_qr(fetcher, cancel).await,
        other => Err(IrisError::NotSupported(format!(
            "QR login is not supported for pan '{other}'"
        ))),
    }
}

pub(crate) async fn poll_qr_session(
    fetcher: &dyn HttpFetcher,
    data: &ProviderSessionData,
    cancel: CancellationToken,
) -> Result<PanQrPollOutcome, IrisError> {
    match data {
        ProviderSessionData::Cas { pan_id, token, request_id } => {
            let cfg = cas_config_for(pan_id).ok_or_else(|| {
                IrisError::NotSupported(format!("QR login is not supported for pan '{pan_id}'"))
            })?;
            poll_cas_qr(fetcher, cfg, token, request_id, cancel).await
        }
        ProviderSessionData::Aliyun { t, ck } => poll_aliyun_qr(fetcher, t, ck, cancel).await,
        ProviderSessionData::Baidu { sign, gid, cookie } => {
            crate::pan_qr_baidu::poll_baidu_qr(fetcher, sign, gid, cookie, cancel).await
        }
        ProviderSessionData::P115 { uid, time, sign } => {
            poll_115_qr(fetcher, uid, time, sign, cancel).await
        }
        ProviderSessionData::P189 { uuid } => {
            crate::pan_qr_p189::poll_p189_qr(fetcher, uuid, cancel).await
        }
    }
}

async fn start_cas_qr(
    fetcher: &dyn HttpFetcher,
    cfg: &CasProviderConfig,
    cancel: CancellationToken,
) -> Result<StartedQrSession, IrisError> {
    let request_id = next_request_id();
    let url = format!(
        "{}/cas/ajax/getTokenForQrcodeLogin?client_id={}&v=1.2&request_id={}",
        cfg.cas_base,
        cfg.client_id,
        url_encode(&request_id)
    );
    let (_, json) = send_http_and_parse_json(fetcher, "GET", &url, &[], None, cancel).await?;
    let token = json
        .pointer("/data/members/token")
        .and_then(Value::as_str)
        .filter(|s| !s.is_empty())
        .ok_or_else(|| {
            IrisError::Parse(format!("{} QR start response missing token", cfg.pan_id))
        })?
        .to_string();

    let qr_url = format!("{}{}{}", cfg.qr_prefix, url_encode(&token), cfg.qr_suffix);
    Ok(StartedQrSession {
        qr_url,
        expires_in_sec: DEFAULT_EXPIRES_IN_SEC,
        tip: cfg.tip.to_string(),
        data: ProviderSessionData::Cas {
            pan_id: cfg.pan_id.to_string(),
            token,
            request_id,
        },
    })
}

async fn poll_cas_qr(
    fetcher: &dyn HttpFetcher,
    cfg: &CasProviderConfig,
    token: &str,
    request_id: &str,
    cancel: CancellationToken,
) -> Result<PanQrPollOutcome, IrisError> {
    let url = format!(
        "{}/cas/ajax/getServiceTicketByQrcodeToken?client_id={}&v=1.2&token={}&request_id={}",
        cfg.cas_base,
        cfg.client_id,
        url_encode(token),
        url_encode(request_id)
    );
    let (_, json) = send_http_and_parse_json(fetcher, "GET", &url, &[], None, cancel.clone()).await?;
    let status = json.get("status").and_then(Value::as_i64).ok_or_else(|| {
        IrisError::Parse(format!("{} QR poll response missing status", cfg.pan_id))
    })?;

    match status {
        50004001 => Ok(outcome_state(PanQrLoginState::Waiting, None)),
        50004002 => Ok(expired_outcome()),
        2000000 => {
            let st = extract_optional_str(json.pointer("/data/members/service_ticket"))
                .ok_or_else(|| {
                    IrisError::Parse(format!(
                        "{} QR poll confirmed but missing service_ticket",
                        cfg.pan_id
                    ))
                })?;
            exchange_cas_cookies(fetcher, cfg, &st, cancel).await
        }
        other => {
            let msg = json
                .get("message")
                .and_then(Value::as_str)
                .map(redact_sensitive_text)
                .unwrap_or_else(|| format!("unexpected CAS QR status {other}"));
            Ok(outcome_state(PanQrLoginState::Failed, Some(msg)))
        }
    }
}

async fn exchange_cas_cookies(
    fetcher: &dyn HttpFetcher,
    cfg: &CasProviderConfig,
    service_ticket: &str,
    cancel: CancellationToken,
) -> Result<PanQrPollOutcome, IrisError> {
    let info_url = format!(
        "{}{}&lw=scan",
        cfg.account_info_prefix,
        url_encode(service_ticket)
    );
    let (info_resp, info_json) = send_http_and_parse_json(
        fetcher,
        "GET",
        &info_url,
        &[("Referer", cfg.account_referer)],
        None,
        cancel.clone(),
    )
    .await?;

    let nickname = extract_optional_str(info_json.pointer("/data/nickname"));

    let mut cookie_jar = BTreeMap::new();
    collect_set_cookies(&info_resp, &mut cookie_jar);
    let initial_cookie = format_cookie_jar(&cookie_jar);

    let config_headers: Vec<(&str, &str)> = if initial_cookie.is_empty() {
        vec![("Referer", cfg.account_referer)]
    } else {
        vec![
            ("Cookie", initial_cookie.as_str()),
            ("Referer", cfg.account_referer),
        ]
    };

    let (cfg_resp, _) = send_http_and_parse_json(
        fetcher,
        "GET",
        cfg.drive_config_url,
        &config_headers,
        None,
        cancel,
    )
    .await?;
    collect_set_cookies(&cfg_resp, &mut cookie_jar);

    let merged_cookie = format_cookie_jar(&cookie_jar);
    if merged_cookie.is_empty() {
        return Err(IrisError::Parse(format!(
            "{} cookie exchange returned no cookies",
            cfg.pan_id
        )));
    }
    Ok(outcome_confirmed("cookie", merged_cookie, nickname))
}

async fn start_aliyun_qr(
    fetcher: &dyn HttpFetcher,
    cancel: CancellationToken,
) -> Result<StartedQrSession, IrisError> {
    const URL: &str = "https://passport.aliyundrive.com/newlogin/qrcode/generate.do?appName=aliyun_drive&fromSite=52&appEntrance=web&isMobile=false&lang=zh_CN&returnUrl=&bizParams=&_bx-v=2.2.3";
    let (_, json) = send_http_and_parse_json(fetcher, "GET", URL, &[], None, cancel).await?;
    let data = json
        .pointer("/content/data")
        .ok_or_else(|| IrisError::Parse("aliyun QR start missing content.data".to_string()))?;

    let qr_url = extract_non_empty_str(data, "codeContent", "aliyun")?;
    let t = extract_scalar_string(data, "t", "aliyun")?;
    let ck = extract_non_empty_str(data, "ck", "aliyun")?;

    Ok(StartedQrSession {
        qr_url,
        expires_in_sec: DEFAULT_EXPIRES_IN_SEC,
        tip: "请使用阿里云盘 App 扫描二维码".to_string(),
        data: ProviderSessionData::Aliyun { t, ck },
    })
}

async fn poll_aliyun_qr(
    fetcher: &dyn HttpFetcher,
    t: &str,
    ck: &str,
    cancel: CancellationToken,
) -> Result<PanQrPollOutcome, IrisError> {
    const URL: &str = "https://passport.aliyundrive.com/newlogin/qrcode/query.do?appName=aliyun_drive&fromSite=52&_bx-v=2.2.3";
    let body = url::form_urlencoded::Serializer::new(String::new())
        .append_pair("t", t)
        .append_pair("ck", ck)
        .append_pair("appName", "aliyun_drive")
        .append_pair("appEntrance", "web")
        .append_pair("isMobile", "false")
        .append_pair("lang", "zh_CN")
        .append_pair("returnUrl", "")
        .append_pair("navlanguage", "zh-CN")
        .append_pair("bizParams", "")
        .finish();

    let (_, json) = send_http_and_parse_json(
        fetcher,
        "POST",
        URL,
        &[("Content-Type", "application/x-www-form-urlencoded")],
        Some(body.into_bytes()),
        cancel,
    )
    .await?;

    let data = json
        .pointer("/content/data")
        .ok_or_else(|| IrisError::Parse("aliyun QR poll missing content.data".to_string()))?;
    let status = extract_non_empty_str(data, "qrCodeStatus", "aliyun")?;

    match status.as_str() {
        "NEW" => Ok(outcome_state(PanQrLoginState::Waiting, None)),
        "SCANED" => Ok(outcome_state(PanQrLoginState::Scanned, None)),
        "EXPIRED" => Ok(expired_outcome()),
        "CANCELED" => Ok(outcome_state(
            PanQrLoginState::Cancelled,
            Some("已取消扫码登录".to_string()),
        )),
        "CONFIRMED" => decode_aliyun_biz_ext(data),
        other => Ok(outcome_state(
            PanQrLoginState::Failed,
            Some(format!("unexpected aliyun QR status '{other}'")),
        )),
    }
}

fn decode_aliyun_biz_ext(data: &Value) -> Result<PanQrPollOutcome, IrisError> {
    let biz_ext = extract_non_empty_str(data, "bizExt", "aliyun")?;
    let raw_bytes = base64::engine::general_purpose::STANDARD
        .decode(biz_ext.trim())
        .map_err(|e| IrisError::Parse(format!("failed to base64-decode aliyun bizExt: {e}")))?;

    let decoded_str = match String::from_utf8(raw_bytes) {
        Ok(utf8) => utf8,
        Err(err) => encoding_rs::GBK.decode(&err.into_bytes()).0.into_owned(),
    };

    let ext_json: Value = serde_json::from_str(&decoded_str)
        .map_err(|e| IrisError::Parse(format!("invalid JSON in aliyun bizExt: {e}")))?;
    let refresh_token = extract_optional_str(ext_json.pointer("/pds_login_result/refreshToken"))
        .ok_or_else(|| IrisError::Parse("aliyun bizExt missing refreshToken".to_string()))?;
    let nickname = extract_optional_str(ext_json.pointer("/pds_login_result/nickName"));

    Ok(outcome_confirmed("refresh_token", refresh_token, nickname))
}

async fn start_115_qr(
    fetcher: &dyn HttpFetcher,
    cancel: CancellationToken,
) -> Result<StartedQrSession, IrisError> {
    // Use 115 Web QR channel, which returns an official `https://115.com/scan/dg-...` QR URL
    // accepted by modern 115 mobile App (the legacy `tv` channel is rejected as expired on scan).
    const URL: &str = "https://qrcodeapi.115.com/api/1.0/web/1.0/token/";
    let Some((_, json)) = send_http_and_parse_json_with_timeout(
        fetcher,
        "GET",
        URL,
        &[("Referer", "https://115.com/")],
        None,
        15_000,
        false,
        cancel,
    )
    .await?
    else {
        return Err(IrisError::Network("p115 QR start request timed out".to_string()));
    };
    let data = json
        .get("data")
        .ok_or_else(|| IrisError::Parse("p115 QR start missing data".to_string()))?;

    let uid = extract_non_empty_str(data, "uid", "p115")?;
    let time = extract_scalar_string(data, "time", "p115")?;
    let sign = extract_non_empty_str(data, "sign", "p115")?;
    let qr_url = extract_optional_str(data.get("qrcode"))
        .unwrap_or_else(|| format!("https://115.com/scan/dg-{uid}"));

    Ok(StartedQrSession {
        qr_url,
        expires_in_sec: DEFAULT_EXPIRES_IN_SEC,
        tip: "请使用 115 生活 App 扫描二维码登录".to_string(),
        data: ProviderSessionData::P115 { uid, time, sign },
    })
}

async fn poll_115_qr(
    fetcher: &dyn HttpFetcher,
    uid: &str,
    time: &str,
    sign: &str,
    cancel: CancellationToken,
) -> Result<PanQrPollOutcome, IrisError> {
    let url = format!(
        "https://qrcodeapi.115.com/get/status/?uid={}&time={}&sign={}",
        url_encode(uid),
        url_encode(time),
        url_encode(sign)
    );
    let Some((_, json)) = send_http_and_parse_json_with_timeout(
        fetcher,
        "GET",
        &url,
        &[("Referer", "https://115.com/")],
        None,
        8_000,
        true,
        cancel.clone(),
    )
    .await?
    else {
        return Ok(outcome_state(PanQrLoginState::Waiting, None));
    };

    let code = json
        .get("code")
        .or_else(|| json.pointer("/data/code"))
        .and_then(Value::as_i64);
    if code == Some(40199002) {
        return Ok(expired_outcome());
    }

    let status = match json
        .pointer("/data/status")
        .or_else(|| json.get("status"))
        .and_then(Value::as_i64)
    {
        Some(status) => status,
        None if json.get("state").and_then(Value::as_i64) == Some(1) => {
            return Ok(outcome_state(PanQrLoginState::Waiting, None));
        }
        None => {
            return Err(IrisError::Parse(
                "p115 QR poll response missing status".to_string(),
            ));
        }
    };

    match status {
        0 => Ok(outcome_state(PanQrLoginState::Waiting, None)),
        1 => Ok(outcome_state(PanQrLoginState::Scanned, None)),
        -1 => Ok(outcome_state(
            PanQrLoginState::Cancelled,
            Some("已取消扫码登录".to_string()),
        )),
        -2 => Ok(expired_outcome()),
        2 => exchange_115_login(fetcher, uid, cancel).await,
        other => Ok(outcome_state(
            PanQrLoginState::Failed,
            Some(format!("unexpected p115 QR status {other}")),
        )),
    }
}

async fn exchange_115_login(
    fetcher: &dyn HttpFetcher,
    uid: &str,
    cancel: CancellationToken,
) -> Result<PanQrPollOutcome, IrisError> {
    const URL: &str = "https://passportapi.115.com/app/1.0/web/1.0/login/qrcode";
    let body = url::form_urlencoded::Serializer::new(String::new())
        .append_pair("account", uid)
        .append_pair("app", "web")
        .finish();

    let (_, json) = send_http_and_parse_json(
        fetcher,
        "POST",
        URL,
        &[
            ("Content-Type", "application/x-www-form-urlencoded"),
            ("Referer", "https://115.com/"),
        ],
        Some(body.into_bytes()),
        cancel,
    )
    .await?;

    let data = json
        .get("data")
        .ok_or_else(|| IrisError::Parse("p115 login response missing data".to_string()))?;
    let cookie_obj = data
        .get("cookie")
        .and_then(Value::as_object)
        .ok_or_else(|| IrisError::Parse("p115 login response missing data.cookie".to_string()))?;

    let mut pairs = Vec::new();
    for key in ["UID", "CID", "SEID", "KID"] {
        if let Some(val) = cookie_obj.get(key).and_then(value_to_non_empty_string) {
            pairs.push(format!("{key}={val}"));
        }
    }
    for (k, v) in cookie_obj {
        if matches!(k.as_str(), "UID" | "CID" | "SEID" | "KID") {
            continue;
        }
        if let Some(val) = value_to_non_empty_string(v) {
            pairs.push(format!("{k}={val}"));
        }
    }

    if pairs.is_empty() {
        return Err(IrisError::Parse(
            "p115 login response data.cookie has no cookie values".to_string(),
        ));
    }

    let nickname = extract_optional_str(data.get("user_name"));

    Ok(outcome_confirmed("cookie", pairs.join("; "), nickname))
}

pub(crate) fn expired_outcome() -> PanQrPollOutcome {
    outcome_state(PanQrLoginState::Expired, Some("二维码已过期".to_string()))
}

pub(crate) fn extract_optional_str(value: Option<&Value>) -> Option<String> {
    value
        .and_then(Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(str::to_string)
}

fn next_request_id() -> String {
    let seq = CAS_REQUEST_SEQ.fetch_add(1, Ordering::Relaxed);
    let nanos = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_nanos() as u64)
        .unwrap_or(0);
    format!("{nanos:016x}{seq:016x}")
}
