use iris_model::{CancellationToken, HttpFetcher, IrisError};
use serde_json::Value;
use uuid::Uuid;

use super::http::{check_status, now_millis, protocol, request, scalar, send, set_query};
use super::{QrSession, pending, scanned, sha1};
use crate::auth::ProviderProgress;
use crate::credentials::CredentialFields;

const BASE: &str = "https://api.cloud.189.cn";
const GET_UUID: &str = "/family/manage/getQrCodeUUID.action";
const POLL: &str = "/family/manage/qrcodeLoginResult.action";
const MERGE: &str = "/family/manage/loginFamilyMerge.action";
const APP_KEY: &str = "600100885";
const APP_SECRET: &[u8] = b"fe5734c74c2f96a38157f420b32dc995";
const CLIENT_QUERY: &str = "clientType=FAMILY_TV&version=6.5.5&channelId=home02&clientSn=unknown&model=PJX110&osFamily=Android&osVersion=35&networkAccessMode=WIFI&telecomsOperator=46011";

pub(super) async fn start(http: &dyn HttpFetcher, cancel: &CancellationToken) -> Result<(String, QrSession), IrisError> {
    let response = signed_get(http, GET_UUID, &[], cancel).await?;
    check_status(&response)?;
    let fields = Fields::new(&response.body);
    let uuid = fields.get(&["uuid"]).ok_or_else(|| protocol("天翼云盘扫码响应缺少二维码标识"))?;
    Ok((uuid.clone(), QrSession::P189 { uuid }))
}

pub(super) async fn poll(http: &dyn HttpFetcher, uuid: &str, cancel: &CancellationToken) -> Result<ProviderProgress, IrisError> {
    let response = signed_get(http, POLL, &[("uuid", uuid)], cancel).await?;
    let fields = Fields::new(&response.body);
    if let Some(access_token) = fields.get(&["accessToken", "e189AccessToken"]) {
        check_status(&response)?;
        return exchange(http, access_token, cancel).await;
    }
    let code = fields.get(&["res_code", "code"]).unwrap_or_default();
    let message = fields.get(&["res_message", "message"]).unwrap_or_default();
    let state = format!("{code} {message}").to_ascii_lowercase();
    if state.contains("cancel") || state.contains("取消") {
        Ok(ProviderProgress::Cancelled)
    } else if ["expire", "timeout", "invalid", "notexist", "过期"].iter().any(|item| state.contains(item)) {
        Ok(ProviderProgress::Expired)
    } else if ["qrcoderollloginfail", "notscan", "waiting"].iter().any(|item| state.contains(item)) {
        Ok(pending())
    } else if (state.contains("scan") && !state.contains("fail")) || state.contains("已扫码") {
        Ok(scanned())
    } else if response.status == 400 {
        Ok(pending())
    } else {
        check_status(&response)?;
        Err(protocol("天翼云盘扫码状态异常"))
    }
}

async fn exchange(http: &dyn HttpFetcher, access_token: String, cancel: &CancellationToken) -> Result<ProviderProgress, IrisError> {
    let response = signed_get(http, MERGE, &[("e189AccessToken", &access_token)], cancel).await?;
    check_status(&response)?;
    let fields = Fields::new(&response.body);
    let session_key = fields.get(&["sessionKey"]).ok_or_else(|| protocol("天翼云盘扫码确认缺少会话凭据"))?;
    let session_secret = fields.get(&["sessionSecret"]).ok_or_else(|| protocol("天翼云盘扫码确认缺少会话签名凭据"))?;
    Ok(ProviderProgress::Confirmed(CredentialFields::from([
        ("access_token".into(), access_token),
        ("session_key".into(), session_key),
        ("session_secret".into(), session_secret),
    ])))
}

async fn signed_get(http: &dyn HttpFetcher, path: &str, params: &[(&str, &str)], cancel: &CancellationToken) -> Result<iris_model::HttpResponse, IrisError> {
    let mut req = request(format!("{BASE}{path}?{CLIENT_QUERY}"), cancel);
    set_query(&mut req, params);
    let timestamp = now_millis();
    let input = format!("AppKey={APP_KEY}&Operate=GET&RequestURI={path}&Timestamp={timestamp}");
    let signature = hex::encode_upper(sha1::hmac(APP_SECRET, input.as_bytes()));
    req.headers.extend([
        ("Timestamp".into(), timestamp.to_string()),
        ("X-Request-ID".into(), Uuid::new_v4().to_string()),
        ("AppKey".into(), APP_KEY.into()),
        ("AppSignature".into(), signature),
        ("Accept".into(), "application/json;charset=UTF-8".into()),
        ("User-Agent".into(), "Mozilla/5.0 (Linux; Android 15; PJX110) AppleWebKit/537.36 (KHTML, like Gecko) Mobile Safari/537.36".into()),
    ]);
    send(http, req).await
}

struct Fields<'a> {
    json: Option<Value>,
    body: &'a [u8],
}

impl<'a> Fields<'a> {
    fn new(body: &'a [u8]) -> Self {
        Self { json: serde_json::from_slice(body).ok(), body }
    }

    fn get(&self, keys: &[&str]) -> Option<String> {
        if let Some(json) = &self.json {
            return keys.iter().find_map(|key| scalar(&json[*key]));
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
