//! China Telecom Cloud Drive (Tianyi 189) TV QR session signing and refresh helpers.

use std::collections::BTreeMap;
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

use crate::credentials::CredentialFields;
use crate::driver::HeaderEntry;
use serde_json::Value;
use url::Url;

use crate::driver::{PanContext, PanError, PanVerifyOutcome, cred_str, http_text_request};
use crate::drivers::crypto_util::{format_http_date_gmt, hmac_sha1_hex_upper};

const TV_API_BASE: &str = "https://api.cloud.189.cn";
const TV_APP_KEY: &str = "600100885";
const TV_APP_SECRET: &str = "fe5734c74c2f96a38157f420b32dc995";
const TV_CLIENT_QUERY: &str = "clientType=FAMILY_TV&version=6.5.5&channelId=home02&clientSn=unknown&model=PJX110&osFamily=Android&osVersion=35&networkAccessMode=WIFI&telecomsOperator=46011";
const TV_UA: &str = "Mozilla/5.0 (Linux; Android 15; PJX110) AppleWebKit/537.36 (KHTML, like Gecko) Mobile Safari/537.36";

static REQ_SEQ: AtomicU64 = AtomicU64::new(1);

#[derive(Clone, Debug)]
pub(crate) struct TvSession {
    pub(crate) session_key: String,
    pub(crate) session_secret: String,
    pub(crate) access_token: Option<String>,
    updated: CredentialFields,
}

impl TvSession {
    pub(crate) fn from_creds(creds: &BTreeMap<String, String>) -> Option<Self> {
        let sk = cred_str(creds, &["session_key"]).map(str::to_string);
        let ss = cred_str(creds, &["session_secret"]).map(str::to_string);
        let at = cred_str(creds, &["access_token"]).map(str::to_string);
        match (sk, ss, at) {
            (Some(session_key), Some(session_secret), access_token) => Some(Self {
                session_key,
                session_secret,
                access_token,
                updated: CredentialFields::new(),
            }),
            (_, _, Some(access_token)) => Some(Self {
                session_key: String::new(),
                session_secret: String::new(),
                access_token: Some(access_token),
                updated: CredentialFields::new(),
            }),
            _ => None,
        }
    }

    pub(crate) fn updated_creds(
        &self,
        base: &BTreeMap<String, String>,
    ) -> Option<BTreeMap<String, String>> {
        if self.updated.is_empty() {
            return None;
        }
        let mut next = base.clone();
        next.extend(self.updated.clone());
        Some(next)
    }
}

pub(crate) async fn verify_tv_session(
    ctx: &PanContext<'_>,
    mut tv: TvSession,
) -> Result<PanVerifyOutcome, PanError> {
    if tv.session_key.is_empty() || tv.session_secret.is_empty() {
        refresh_tv_session(ctx, &mut tv).await?;
    }
    let size_json = tv_signed_get_json(ctx, &mut tv, "/portal/getUserSizeInfo.action", &[]).await?;
    let nickname = val_str(size_json.get("account"))
        .or_else(|| cred_str(ctx.creds, &["nickname"]))
        .map(str::to_string);

    Ok(PanVerifyOutcome {
        nickname,
        updated_creds: tv.updated_creds(ctx.creds),
    })
}

pub(crate) async fn tv_get_download_url(
    ctx: &PanContext<'_>,
    tv: &mut TvSession,
    file_id: &str,
    share_id: &str,
) -> Result<Value, PanError> {
    if tv.session_key.is_empty() || tv.session_secret.is_empty() {
        refresh_tv_session(ctx, tv).await?;
    }
    tv_signed_get_json(
        ctx,
        tv,
        "/open/file/getFileDownloadUrl.action",
        &[("fileId", file_id), ("dt", "1"), ("shareId", share_id)],
    )
    .await
}

async fn tv_signed_get_json(
    ctx: &PanContext<'_>,
    tv: &mut TvSession,
    path: &str,
    params: &[(&str, &str)],
) -> Result<Value, PanError> {
    let url = build_tv_url(path, params)?;
    let first = send_signed(ctx, &url, path, &tv.session_key, &tv.session_secret).await?;
    if !is_invalid_tv_session(&first) {
        return Ok(first);
    }
    if tv.access_token.is_none() {
        return Err(PanError::AuthExpired {
            pan: "p189".into(),
            message: "天翼云盘扫码会话已失效，请重新扫码登录".into(),
        });
    }
    refresh_tv_session(ctx, tv).await?;
    let second = send_signed(ctx, &url, path, &tv.session_key, &tv.session_secret).await?;
    if is_invalid_tv_session(&second) {
        return Err(PanError::AuthExpired {
            pan: "p189".into(),
            message: "天翼云盘会话刷新后仍失效，请重新扫码登录".into(),
        });
    }
    Ok(second)
}

async fn send_signed(
    ctx: &PanContext<'_>,
    url: &str,
    request_uri: &str,
    session_key: &str,
    session_secret: &str,
) -> Result<Value, PanError> {
    let headers = tv_signature_headers(
        "GET",
        request_uri,
        session_key,
        session_secret,
        now_unix_secs(),
    );
    let (status, _, text) = http_text_request(ctx, "GET", url, headers, None, "p189").await?;
    if status == 401 || status == 403 {
        return Ok(serde_json::json!({ "errorCode": "InvalidSessionKey" }));
    }
    let json: Value = if text.trim().is_empty() {
        Value::Null
    } else {
        serde_json::from_str(&text).map_err(|err| PanError::Network {
            pan: "p189".into(),
            message: format!("天翼云盘 TV 接口 JSON 解析失败 (HTTP {status}): {err}"),
        })?
    };
    if status >= 400 && !is_invalid_tv_session(&json) {
        return Err(PanError::Network {
            pan: "p189".into(),
            message: format!("天翼云盘 TV 接口 HTTP {status}"),
        });
    }
    Ok(json)
}

async fn refresh_tv_session(ctx: &PanContext<'_>, tv: &mut TvSession) -> Result<(), PanError> {
    let at = tv
        .access_token
        .clone()
        .ok_or_else(|| PanError::AuthExpired {
            pan: "p189".into(),
            message: "天翼云盘会话已失效，请重新扫码登录".into(),
        })?;
    let path = "/family/manage/loginFamilyMerge.action";
    let mut url = format!(
        "{TV_API_BASE}{path}?e189AccessToken={}&{TV_CLIENT_QUERY}",
        encode_param(&at)
    );
    if let Ok(parsed) = Url::parse(&url) {
        url = parsed.to_string();
    }
    let headers = tv_app_signature_headers("GET", path, now_unix_secs());
    let (status, _, text) = http_text_request(ctx, "GET", &url, headers, None, "p189").await?;
    if !(200..300).contains(&status) {
        return Err(PanError::AuthExpired {
            pan: "p189".into(),
            message: format!("天翼云盘会话续期失败 (HTTP {status})，请重新扫码登录"),
        });
    }
    let fields = Fields::new(text.as_bytes()).credentials();
    let (Some(sk), Some(ss)) = (fields.get("session_key"), fields.get("session_secret")) else {
        return Err(PanError::AuthExpired {
            pan: "p189".into(),
            message: "天翼云盘续期未返回完整会话".into(),
        });
    };
    tv.session_key = sk.clone();
    tv.session_secret = ss.clone();
    if let Some(token) = fields.get("access_token") {
        tv.access_token = Some(token.clone());
    }
    tv.updated.extend(fields);
    Ok(())
}

pub(crate) fn tv_signature_headers(
    method: &str,
    request_uri: &str,
    session_key: &str,
    session_secret: &str,
    unix_secs: i64,
) -> Vec<HeaderEntry> {
    let date = format_http_date_gmt(unix_secs);
    let sign_data =
        format!("SessionKey={session_key}&Operate={method}&RequestURI={request_uri}&Date={date}");
    let sig = hmac_sha1_hex_upper(session_secret.as_bytes(), sign_data.as_bytes());
    let req_id = format!(
        "iris-189-{unix_secs}-{}",
        REQ_SEQ.fetch_add(1, Ordering::Relaxed)
    );
    vec![
        hdr("Date", &date),
        hdr("SessionKey", session_key),
        hdr("Signature", &sig),
        hdr("X-Request-ID", &req_id),
        hdr("Accept", "application/json;charset=UTF-8"),
        hdr("User-Agent", TV_UA),
    ]
}

fn tv_app_signature_headers(method: &str, request_uri: &str, unix_secs: i64) -> Vec<HeaderEntry> {
    let date = format_http_date_gmt(unix_secs);
    let sign_data =
        format!("AppKey={TV_APP_KEY}&Operate={method}&RequestURI={request_uri}&Date={date}");
    let sig = hmac_sha1_hex_upper(TV_APP_SECRET.as_bytes(), sign_data.as_bytes());
    let req_id = format!(
        "iris-189-app-{unix_secs}-{}",
        REQ_SEQ.fetch_add(1, Ordering::Relaxed)
    );
    vec![
        hdr("Date", &date),
        hdr("AppKey", TV_APP_KEY),
        hdr("AppSignature", &sig),
        hdr("X-Request-ID", &req_id),
        hdr("Accept", "application/json;charset=UTF-8"),
        hdr("User-Agent", TV_UA),
    ]
}

pub(crate) struct Fields<'a> {
    json: Option<Value>,
    body: &'a [u8],
}

impl<'a> Fields<'a> {
    pub(crate) fn new(body: &'a [u8]) -> Self {
        Self {
            json: serde_json::from_slice(body).ok(),
            body,
        }
    }

    pub(crate) fn credentials(&self) -> CredentialFields {
        [
            ("access_token", "accessToken"),
            ("session_key", "sessionKey"),
            ("session_secret", "sessionSecret"),
            ("family_session_key", "familySessionKey"),
            ("family_session_secret", "familySessionSecret"),
            ("refresh_token", "refreshToken"),
            ("cookie", "cookie"),
        ]
        .into_iter()
        .filter_map(|(key, wire)| self.get(&[wire, key]).map(|value| (key.into(), value)))
        .collect()
    }

    pub(crate) fn get(&self, keys: &[&str]) -> Option<String> {
        if let Some(json) = &self.json {
            return keys.iter().find_map(|key| match &json[*key] {
                Value::Number(n) => Some(n.to_string()),
                v => val_str(Some(v)).map(str::to_owned),
            });
        }
        let body = std::str::from_utf8(self.body).ok()?;
        keys.iter().find_map(|key| {
            let (_, tail) = body.split_once(&format!("<{key}>"))?;
            let (value, _) = tail.split_once(&format!("</{key}>"))?;
            let value = value.trim();
            (!value.is_empty()).then(|| value.to_owned())
        })
    }
}

fn is_invalid_tv_session(json: &Value) -> bool {
    ["errorCode", "res_code", "code", "errorMsg", "res_message"]
        .iter()
        .filter_map(|k| json.get(*k).and_then(Value::as_str))
        .any(|v| {
            v.contains("InvalidSessionKey")
                || v.contains("userSessionBO is null")
                || v.contains("UserInvalidOpenToken")
        })
}

fn build_tv_url(path: &str, params: &[(&str, &str)]) -> Result<String, PanError> {
    let base = format!("{TV_API_BASE}{path}?{TV_CLIENT_QUERY}");
    let mut url = Url::parse(&base).map_err(|err| PanError::Network {
        pan: "p189".into(),
        message: format!("构造天翼云盘 TV URL 失败: {err}"),
    })?;
    {
        let mut pairs = url.query_pairs_mut();
        for (k, v) in params {
            pairs.append_pair(k, v);
        }
    }
    Ok(url.to_string())
}

fn encode_param(val: &str) -> String {
    url::form_urlencoded::byte_serialize(val.as_bytes()).collect()
}

fn now_unix_secs() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0)
}

fn hdr(name: &str, value: &str) -> HeaderEntry {
    HeaderEntry {
        name: name.into(),
        value: value.into(),
    }
}

fn val_str(val: Option<&Value>) -> Option<&str> {
    val.and_then(Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())
}
