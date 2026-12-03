//! Tianyi Cloud (189) TV QR login protocol driver (`189_tv` / `api.cloud.189.cn`).

use std::collections::BTreeMap;
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

use iris_model::{HeaderEntry, IrisError, PanQrLoginState};
use iris_net::{HttpErrorKind, HttpFetcher, RichHttpRequest, RichHttpResponse};
use serde_json::Value;
use tokio_util::sync::CancellationToken;

use crate::pan_qr::{
    PanQrPollOutcome, outcome_confirmed_map, outcome_state, safe_url_label, url_encode,
};
use crate::pan_qr_providers::{
    DEFAULT_EXPIRES_IN_SEC, ProviderSessionData, StartedQrSession, expired_outcome,
    extract_optional_str,
};
use crate::redact::redact_sensitive_text;

const P189_API_BASE: &str = "https://api.cloud.189.cn";
const P189_GET_UUID_PATH: &str = "/family/manage/getQrCodeUUID.action";
const P189_POLL_RESULT_PATH: &str = "/family/manage/qrcodeLoginResult.action";
const P189_MERGE_LOGIN_PATH: &str = "/family/manage/loginFamilyMerge.action";

const TV_APP_KEY: &str = "600100885";
const TV_APP_SECRET: &str = "fe5734c74c2f96a38157f420b32dc995";
const TV_CLIENT_QUERY: &str = "clientType=FAMILY_TV&version=6.5.5&channelId=home02&clientSn=unknown&model=PJX110&osFamily=Android&osVersion=35&networkAccessMode=WIFI&telecomsOperator=46011";
const P189_TIP: &str = "请使用天翼云盘 App 扫描二维码登录";
const P189_TIMEOUT_MS: u64 = 15_000;

static P189_REQ_SEQ: AtomicU64 = AtomicU64::new(1);

/// Starts a Tianyi Cloud 189 TV QR login session via `getQrCodeUUID.action`.
pub(crate) async fn start_p189_qr(
    fetcher: &dyn HttpFetcher,
    cancel: CancellationToken,
) -> Result<StartedQrSession, IrisError> {
    let resp = send_signed_get(fetcher, P189_GET_UUID_PATH, &[], cancel).await?;
    let label = safe_url_label(&resp.url);
    if !(200..300).contains(&resp.status) {
        return Err(IrisError::Network(format!(
            "{label}: unexpected HTTP status {}",
            resp.status
        )));
    }

    let uuid = extract_field_json_or_xml(&resp.body, &["uuid"])
        .ok_or_else(|| IrisError::Parse("p189 QR start response missing uuid".to_string()))?;

    Ok(StartedQrSession {
        qr_url: uuid.clone(),
        expires_in_sec: DEFAULT_EXPIRES_IN_SEC,
        tip: P189_TIP.to_string(),
        data: ProviderSessionData::P189 { uuid },
    })
}

/// Polls a Tianyi Cloud 189 TV QR login session via `qrcodeLoginResult.action`.
pub(crate) async fn poll_p189_qr(
    fetcher: &dyn HttpFetcher,
    uuid: &str,
    cancel: CancellationToken,
) -> Result<PanQrPollOutcome, IrisError> {
    let resp = send_signed_get(fetcher, P189_POLL_RESULT_PATH, &[("uuid", uuid)], cancel.clone()).await?;

    if let Some(access_token) = extract_field_json_or_xml(&resp.body, &["accessToken", "e189AccessToken"]) {
        return exchange_p189_session(fetcher, &access_token, cancel).await;
    }

    let res_code = extract_field_json_or_xml(&resp.body, &["res_code", "code"]).unwrap_or_default();
    let res_msg = extract_field_json_or_xml(&resp.body, &["res_message", "message"]).unwrap_or_default();
    let combined = format!("{res_code} {res_msg}").to_ascii_lowercase();

    if combined.contains("qrcoderollloginfail")
        || combined.contains("notscan")
        || combined.contains("waiting")
        || (resp.status == 400 && combined.contains("rolllogin"))
    {
        return Ok(outcome_state(PanQrLoginState::Waiting, None));
    }
    if combined.contains("scan") && !combined.contains("fail") {
        return Ok(outcome_state(
            PanQrLoginState::Scanned,
            Some("已扫码，请在手机上确认登录".to_string()),
        ));
    }
    if combined.contains("expire")
        || combined.contains("timeout")
        || combined.contains("invalid")
        || combined.contains("notexist")
    {
        return Ok(expired_outcome());
    }
    if resp.status == 400 {
        // Tianyi TV QR polling returns HTTP 400 before user confirms on mobile.
        return Ok(outcome_state(PanQrLoginState::Waiting, None));
    }

    let detail = if res_msg.is_empty() {
        format!("天翼扫码状态异常 (HTTP {})", resp.status)
    } else {
        redact_sensitive_text(&res_msg)
    };
    Ok(outcome_state(PanQrLoginState::Failed, Some(detail)))
}

async fn exchange_p189_session(
    fetcher: &dyn HttpFetcher,
    access_token: &str,
    cancel: CancellationToken,
) -> Result<PanQrPollOutcome, IrisError> {
    let resp = send_signed_get(
        fetcher,
        P189_MERGE_LOGIN_PATH,
        &[("e189AccessToken", access_token)],
        cancel,
    )
    .await?;
    let label = safe_url_label(&resp.url);
    if !(200..300).contains(&resp.status) {
        return Err(IrisError::Network(format!(
            "{label}: unexpected HTTP status {}",
            resp.status
        )));
    }

    let session_key = extract_field_json_or_xml(&resp.body, &["sessionKey"])
        .ok_or_else(|| IrisError::Parse("p189 loginFamilyMerge missing sessionKey".to_string()))?;
    let session_secret = extract_field_json_or_xml(&resp.body, &["sessionSecret"])
        .ok_or_else(|| IrisError::Parse("p189 loginFamilyMerge missing sessionSecret".to_string()))?;

    let mut creds = BTreeMap::new();
    creds.insert("access_token".to_string(), access_token.to_string());
    creds.insert("session_key".to_string(), session_key);
    creds.insert("session_secret".to_string(), session_secret);
    if let Some(fkey) = extract_field_json_or_xml(&resp.body, &["familySessionKey"]) {
        creds.insert("family_session_key".to_string(), fkey);
    }
    if let Some(fsec) = extract_field_json_or_xml(&resp.body, &["familySessionSecret"]) {
        creds.insert("family_session_secret".to_string(), fsec);
    }
    let nickname = extract_field_json_or_xml(&resp.body, &["loginName", "nickName", "userName"]);
    Ok(outcome_confirmed_map(creds, nickname))
}

async fn send_signed_get(
    fetcher: &dyn HttpFetcher,
    path: &str,
    extra_query: &[(&str, &str)],
    cancel: CancellationToken,
) -> Result<RichHttpResponse, IrisError> {
    if cancel.is_cancelled() {
        return Err(IrisError::Cancelled);
    }

    let mut url = format!("{P189_API_BASE}{path}?{TV_CLIENT_QUERY}");
    for (k, v) in extra_query {
        url.push('&');
        url.push_str(&url_encode(k));
        url.push('=');
        url.push_str(&url_encode(v));
    }

    let ts = now_millis();
    let signature = app_key_hmac_sha1(TV_APP_SECRET, TV_APP_KEY, "GET", path, ts);
    let headers = vec![
        HeaderEntry { name: "Timestamp".into(), value: ts.to_string() },
        HeaderEntry { name: "X-Request-ID".into(), value: next_request_uuid() },
        HeaderEntry { name: "AppKey".into(), value: TV_APP_KEY.into() },
        HeaderEntry { name: "AppSignature".into(), value: signature },
        HeaderEntry { name: "Accept".into(), value: "application/json;charset=UTF-8".into() },
    ];

    let resp = fetcher
        .send_rich_request(
            RichHttpRequest {
                method: "GET".to_string(),
                url: url.clone(),
                headers,
                body: None,
                follow_redirects: true,
                timeout_ms: Some(P189_TIMEOUT_MS),
                max_bytes: None,
            },
            cancel.clone(),
        )
        .await;

    if let Some(kind) = resp.error_kind {
        if kind == HttpErrorKind::Cancelled || cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }
        let label = safe_url_label(&url);
        let detail = resp
            .error_message
            .map(|m| redact_sensitive_text(&m))
            .unwrap_or_else(|| format!("http {kind:?} error"));
        return Err(IrisError::Network(format!("{label}: {detail}")));
    }
    Ok(resp)
}

pub(crate) fn app_key_hmac_sha1(
    secret: &str,
    app_key: &str,
    method: &str,
    request_uri: &str,
    timestamp_ms: u64,
) -> String {
    let payload = format!(
        "AppKey={app_key}&Operate={method}&RequestURI={request_uri}&Timestamp={timestamp_ms}"
    );
    let mac = hmac_sha1(secret.as_bytes(), payload.as_bytes());
    hex_upper(&mac)
}

fn extract_field_json_or_xml(body: &[u8], keys: &[&str]) -> Option<String> {
    if let Ok(json) = serde_json::from_slice::<Value>(body) {
        for key in keys {
            if let Some(val) = extract_optional_str(json.get(*key)) {
                return Some(val);
            }
        }
    }
    let text = std::str::from_utf8(body).ok()?;
    for key in keys {
        let open = format!("<{key}>");
        let close = format!("</{key}>");
        if let Some(start) = text.find(&open) {
            let rest = &text[start + open.len()..];
            if let Some(end) = rest.find(&close) {
                let val = rest[..end].trim();
                if !val.is_empty() {
                    return Some(val.to_string());
                }
            }
        }
    }
    None
}

fn hmac_sha1(key: &[u8], msg: &[u8]) -> [u8; 20] {
    let mut k_block = [0u8; 64];
    if key.len() > 64 {
        let h = sha1_digest(key);
        k_block[..20].copy_from_slice(&h);
    } else {
        k_block[..key.len()].copy_from_slice(key);
    }
    let mut ipad = [0x36u8; 64];
    let mut opad = [0x5cu8; 64];
    for i in 0..64 {
        ipad[i] ^= k_block[i];
        opad[i] ^= k_block[i];
    }
    let mut inner = Vec::with_capacity(64 + msg.len());
    inner.extend_from_slice(&ipad);
    inner.extend_from_slice(msg);
    let inner_hash = sha1_digest(&inner);

    let mut outer = Vec::with_capacity(64 + 20);
    outer.extend_from_slice(&opad);
    outer.extend_from_slice(&inner_hash);
    sha1_digest(&outer)
}

fn sha1_digest(data: &[u8]) -> [u8; 20] {
    let mut h0: u32 = 0x6745_2301;
    let mut h1: u32 = 0xEFCD_AB89;
    let mut h2: u32 = 0x98BA_DCFE;
    let mut h3: u32 = 0x1032_5476;
    let mut h4: u32 = 0xC3D2_E1F0;

    let bit_len = (data.len() as u64).wrapping_mul(8);
    let mut buf = Vec::with_capacity(data.len() + 72);
    buf.extend_from_slice(data);
    buf.push(0x80);
    while buf.len() % 64 != 56 {
        buf.push(0);
    }
    buf.extend_from_slice(&bit_len.to_be_bytes());

    let mut w = [0u32; 80];
    for chunk in buf.chunks_exact(64) {
        for i in 0..16 {
            w[i] = u32::from_be_bytes([
                chunk[i * 4],
                chunk[i * 4 + 1],
                chunk[i * 4 + 2],
                chunk[i * 4 + 3],
            ]);
        }
        for i in 16..80 {
            w[i] = (w[i - 3] ^ w[i - 8] ^ w[i - 14] ^ w[i - 16]).rotate_left(1);
        }
        let (mut a, mut b, mut c, mut d, mut e) = (h0, h1, h2, h3, h4);
        for (i, &wi) in w.iter().enumerate() {
            let (f, k) = match i {
                0..=19 => ((b & c) | ((!b) & d), 0x5A82_7999u32),
                20..=39 => (b ^ c ^ d, 0x6ED9_EBA1u32),
                40..=59 => ((b & c) | (b & d) | (c & d), 0x8F1B_BCDC),
                _ => (b ^ c ^ d, 0xCA62_C1D6),
            };
            let temp = a
                .rotate_left(5)
                .wrapping_add(f)
                .wrapping_add(e)
                .wrapping_add(k)
                .wrapping_add(wi);
            e = d;
            d = c;
            c = b.rotate_left(30);
            b = a;
            a = temp;
        }
        h0 = h0.wrapping_add(a);
        h1 = h1.wrapping_add(b);
        h2 = h2.wrapping_add(c);
        h3 = h3.wrapping_add(d);
        h4 = h4.wrapping_add(e);
    }

    let mut out = [0u8; 20];
    for (idx, word) in [h0, h1, h2, h3, h4].into_iter().enumerate() {
        out[idx * 4..idx * 4 + 4].copy_from_slice(&word.to_be_bytes());
    }
    out
}

fn hex_upper(bytes: &[u8]) -> String {
    const DIGITS: &[u8; 16] = b"0123456789ABCDEF";
    let mut out = String::with_capacity(bytes.len() * 2);
    for &b in bytes {
        out.push(DIGITS[(b >> 4) as usize] as char);
        out.push(DIGITS[(b & 0x0f) as usize] as char);
    }
    out
}

fn next_request_uuid() -> String {
    let seq = P189_REQ_SEQ.fetch_add(1, Ordering::Relaxed);
    let nanos = SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_nanos()).unwrap_or(0);
    let hi = (nanos as u64) ^ seq.wrapping_mul(0x9E37_79B9_7F4A_7C15);
    let lo = ((nanos >> 64) as u64) ^ seq.rotate_left(13) ^ 0x5A5A_A5A5_1890_0189;
    format!(
        "{:08x}-{:04x}-4{:03x}-8{:03x}-{:012x}",
        (hi >> 32) as u32,
        (hi >> 16) as u16,
        (hi as u16) & 0x0FFF,
        ((lo >> 48) as u16) & 0x0FFF,
        lo & 0xFFFF_FFFF_FFFF,
    )
}

fn now_millis() -> u64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis() as u64).unwrap_or(0)
}

#[cfg(test)]
mod tests {
    use std::collections::VecDeque;
    use std::sync::Mutex;

    use iris_net::{BoxFuture, HttpFetcher, RichHttpRequest, RichHttpResponse};

    use super::*;
    use crate::pan_qr::PanQrLoginManager;

    struct MockFetcher {
        responses: Mutex<VecDeque<RichHttpResponse>>,
        requests: Mutex<Vec<RichHttpRequest>>,
    }

    impl MockFetcher {
        fn new(responses: Vec<RichHttpResponse>) -> Self {
            Self {
                responses: Mutex::new(VecDeque::from(responses)),
                requests: Mutex::new(Vec::new()),
            }
        }
        fn take_requests(&self) -> Vec<RichHttpRequest> {
            std::mem::take(&mut *self.requests.lock().unwrap())
        }
    }

    impl HttpFetcher for MockFetcher {
        fn get_text<'a>(&'a self, _: &'a str, _: &'a [HeaderEntry], _: CancellationToken) -> BoxFuture<'a, Result<String, IrisError>> {
            Box::pin(async { Err(IrisError::Internal("unused".into())) })
        }
        fn send_rich_request<'a>(&'a self, req: RichHttpRequest, _: CancellationToken) -> BoxFuture<'a, RichHttpResponse> {
            Box::pin(async move {
                let url = req.url.clone();
                self.requests.lock().unwrap().push(req);
                self.responses.lock().unwrap().pop_front().unwrap_or_else(|| make_resp(&url, 500, "{}"))
            })
        }
    }

    fn make_resp(url: &str, status: u16, body: &str) -> RichHttpResponse {
        RichHttpResponse {
            status,
            url: url.to_string(),
            headers: Vec::new(),
            set_cookies: Vec::new(),
            body: body.as_bytes().to_vec(),
            truncated: false,
            error_kind: None,
            error_message: None,
        }
    }

    #[test]
    fn rfc2202_hmac_sha1_vector_and_app_signature() {
        // RFC 2202 test case 2: key="Jefe", data="what do ya want for nothing?"
        let mac = hmac_sha1(b"Jefe", b"what do ya want for nothing?");
        assert_eq!(hex_upper(&mac), "EFFCDF6AE5EB2FA2D27416D5F184DF9C259A7C79");

        let sig = app_key_hmac_sha1(
            TV_APP_SECRET,
            TV_APP_KEY,
            "GET",
            P189_GET_UUID_PATH,
            1_700_000_000_000,
        );
        assert_eq!(sig.len(), 40);
        assert!(sig.chars().all(|c| c.is_ascii_hexdigit() && !c.is_ascii_lowercase()));
    }

    #[tokio::test]
    async fn p189_start_waiting_confirmed_flow_json_and_xml() {
        let fetcher = MockFetcher::new(vec![
            make_resp(
                "https://api.cloud.189.cn/family/manage/getQrCodeUUID.action",
                200,
                r#"{"uuid":"https://open.e.189.cn/api/account/qrClinentLogin.do?paras=new_uuid%3Dabc"}"#,
            ),
            make_resp(
                "https://api.cloud.189.cn/family/manage/qrcodeLoginResult.action",
                400,
                r#"{"res_code":"QrCodeRollLoginFail","res_message":"QrCodeRollLoginFail"}"#,
            ),
            make_resp(
                "https://api.cloud.189.cn/family/manage/qrcodeLoginResult.action",
                200,
                r#"{"accessToken":"atk-189"}"#,
            ),
            make_resp(
                "https://api.cloud.189.cn/family/manage/loginFamilyMerge.action",
                200,
                "<userSession><sessionKey>sk-1</sessionKey><sessionSecret>ss-1</sessionSecret><familySessionKey>fsk-1</familySessionKey><familySessionSecret>fss-1</familySessionSecret><loginName>13800001890</loginName></userSession>",
            ),
        ]);

        let mgr = PanQrLoginManager::new();
        let cancel = CancellationToken::new();
        let info = mgr.start_login(&fetcher, "p189", cancel.clone()).await.unwrap();
        assert_eq!(info.pan_id, "p189");
        assert!(info.qr_url.starts_with("https://open.e.189.cn/api/account/qrClinentLogin.do"));

        let wait = mgr.poll_login(&fetcher, &info.session_id, cancel.clone()).await.unwrap();
        assert_eq!(wait.state, PanQrLoginState::Waiting);

        let done = mgr.poll_login(&fetcher, &info.session_id, cancel).await.unwrap();
        assert_eq!(done.state, PanQrLoginState::Confirmed);
        assert_eq!(done.nickname.as_deref(), Some("13800001890"));
        let creds = done.creds.unwrap();
        assert_eq!(creds.get("access_token").map(String::as_str), Some("atk-189"));
        assert_eq!(creds.get("session_key").map(String::as_str), Some("sk-1"));
        assert_eq!(creds.get("session_secret").map(String::as_str), Some("ss-1"));
        assert_eq!(creds.get("family_session_key").map(String::as_str), Some("fsk-1"));

        let reqs = fetcher.take_requests();
        assert_eq!(reqs.len(), 4);
        assert!(reqs[0].headers.iter().any(|h| h.name == "AppSignature"));
        assert!(reqs[3].url.contains("e189AccessToken=atk-189"));
    }
}
