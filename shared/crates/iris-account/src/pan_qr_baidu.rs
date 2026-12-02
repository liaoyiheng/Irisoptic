//! Baidu Netdisk passport QR login protocol driver.

use std::collections::BTreeMap;
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

use iris_model::{HeaderEntry, IrisError, PanQrLoginState};
use iris_net::{HttpErrorKind, HttpFetcher, RichHttpRequest, RichHttpResponse};
use serde_json::Value;
use tokio_util::sync::CancellationToken;

use crate::pan_qr::{
    DESKTOP_USER_AGENT, PanQrPollOutcome, collect_set_cookies, extract_non_empty_str,
    format_cookie_jar, outcome_confirmed, outcome_state, safe_url_label, url_encode,
};
use crate::pan_qr_providers::{
    DEFAULT_EXPIRES_IN_SEC, ProviderSessionData, StartedQrSession, expired_outcome,
    extract_optional_str,
};
use crate::redact::redact_sensitive_text;

const BAIDU_TIP: &str = "请使用百度网盘 App 或百度 App 扫码登录";
const BAIDU_HTTP_TIMEOUT_MS: u64 = 15_000;
const BAIDU_POLL_TIMEOUT_MS: u64 = 4_000;
const PRIMARY_COOKIE_KEYS: &[&str] = &["BDUSS", "STOKEN", "PTOKEN"];

static BAIDU_GID_SEQ: AtomicU64 = AtomicU64::new(1);

/// Starts a Baidu Netdisk QR login session via `passport.baidu.com/v2/api/getqrcode`.
pub(crate) async fn start_baidu_qr(
    fetcher: &dyn HttpFetcher,
    cancel: CancellationToken,
) -> Result<StartedQrSession, IrisError> {
    let gid = generate_gid();
    let tt = now_millis();
    let url = format!(
        "https://passport.baidu.com/v2/api/getqrcode?lp=pc&qrloginfrom=pc&gid={}&tpl=netdisk&apiver=v3&tt={tt}",
        url_encode(&gid)
    );
    let resp = send_baidu_get(fetcher, &url, &[], true, BAIDU_HTTP_TIMEOUT_MS, cancel)
        .await?
        .ok_or_else(|| IrisError::Network(format!("{}: request timed out", safe_url_label(&url))))?;
    let label = safe_url_label(&url);
    ensure_status_range(&resp, &label, 200, 300)?;

    let json = parse_json_or_jsonp(&resp.body, &label)?;
    let errno = extract_i64(json.get("errno"))
        .ok_or_else(|| IrisError::Parse("baidu QR start response missing errno".to_string()))?;
    if errno != 0 {
        return Err(IrisError::Parse(format!("baidu QR start failed with errno {errno}")));
    }

    let sign = extract_non_empty_str(&json, "sign", "baidu")?;
    let qr_url = format!(
        "https://wappass.baidu.com/wp/?qrlogin=&sign={}&lp=pc&qrloginfrom=pc",
        url_encode(&sign)
    );
    Ok(StartedQrSession {
        qr_url,
        expires_in_sec: DEFAULT_EXPIRES_IN_SEC,
        tip: BAIDU_TIP.to_string(),
        data: ProviderSessionData::Baidu { sign, gid },
    })
}

/// Polls a Baidu Netdisk QR login session via `passport.baidu.com/channel/unicast`.
pub(crate) async fn poll_baidu_qr(
    fetcher: &dyn HttpFetcher,
    sign: &str,
    gid: &str,
    cancel: CancellationToken,
) -> Result<PanQrPollOutcome, IrisError> {
    let tt = now_millis();
    let url = format!(
        "https://passport.baidu.com/channel/unicast?channel_id={}&gid={}&tpl=netdisk&apiver=v3&tt={tt}",
        url_encode(sign),
        url_encode(gid)
    );
    let Some(resp) =
        send_baidu_get(fetcher, &url, &[], true, BAIDU_POLL_TIMEOUT_MS, cancel.clone()).await?
    else {
        return Ok(outcome_state(PanQrLoginState::Waiting, None));
    };

    let label = safe_url_label(&url);
    ensure_status_range(&resp, &label, 200, 300)?;
    let json = parse_json_or_jsonp(&resp.body, &label)?;
    let errno = extract_i64(json.get("errno"))
        .ok_or_else(|| IrisError::Parse("baidu QR poll response missing errno".to_string()))?;

    match errno {
        1 => Ok(outcome_state(PanQrLoginState::Waiting, None)),
        2 => Ok(expired_outcome()),
        0 => handle_channel_v(fetcher, &json, cancel).await,
        other => Ok(outcome_state(
            PanQrLoginState::Failed,
            Some(format!("unexpected baidu QR errno {other}")),
        )),
    }
}

async fn handle_channel_v(
    fetcher: &dyn HttpFetcher,
    json: &Value,
    cancel: CancellationToken,
) -> Result<PanQrPollOutcome, IrisError> {
    let channel_v = match json.get("channel_v") {
        Some(Value::String(raw)) => serde_json::from_str::<Value>(raw.trim())
            .map_err(|e| IrisError::Parse(format!("baidu QR poll invalid channel_v JSON: {e}")))?,
        Some(obj @ Value::Object(_)) => obj.clone(),
        _ => return Err(IrisError::Parse("baidu QR poll response missing channel_v".to_string())),
    };

    let status = extract_i64(channel_v.get("status"))
        .ok_or_else(|| IrisError::Parse("baidu QR poll channel_v missing status".to_string()))?;
    match status {
        1 => Ok(outcome_state(PanQrLoginState::Scanned, Some("已扫码，请在手机上确认登录".to_string()))),
        2 => Ok(expired_outcome()),
        3 => Ok(outcome_state(PanQrLoginState::Cancelled, Some("已取消扫码登录".to_string()))),
        0 => {
            let v = extract_non_empty_str(&channel_v, "v", "baidu")?;
            exchange_baidu_login(fetcher, &v, cancel).await
        }
        other => Ok(outcome_state(PanQrLoginState::Failed, Some(format!("unexpected baidu QR status {other}")))),
    }
}

async fn exchange_baidu_login(
    fetcher: &dyn HttpFetcher,
    v: &str,
    cancel: CancellationToken,
) -> Result<PanQrPollOutcome, IrisError> {
    let tt = now_millis();
    let login_url = format!(
        "https://passport.baidu.com/v3/login/main/qrbdusslogin?v={tt}&bduss={}&u=https%3A%2F%2Fpan.baidu.com%2Fdisk%2Fmain&loginVersion=v4&qrcode=1&tpl=netdisk&apiver=v3&tt={tt}",
        url_encode(v)
    );
    let label = safe_url_label(&login_url);
    let login_resp =
        send_baidu_get(fetcher, &login_url, &[], true, BAIDU_HTTP_TIMEOUT_MS, cancel.clone())
            .await?
            .ok_or_else(|| IrisError::Network(format!("{label}: request timed out")))?;
    ensure_status_range(&login_resp, &label, 200, 400)?;

    let mut cookie_jar = BTreeMap::new();
    collect_set_cookies(&login_resp, &mut cookie_jar);
    let mut nickname = extract_qrbdusslogin_fallback(&login_resp.body, &mut cookie_jar);

    let Some(bduss) = cookie_jar.get("BDUSS").filter(|s| !s.is_empty()).cloned() else {
        return Ok(outcome_state(
            PanQrLoginState::Failed,
            Some("百度登录未获取到 BDUSS 凭证".to_string()),
        ));
    };

    if !cookie_jar.get("STOKEN").is_some_and(|s| !s.is_empty()) {
        let cookie_header = format!("BDUSS={bduss}");
        let disk_resp = send_baidu_get(
            fetcher,
            "https://pan.baidu.com/disk/main",
            &[("Cookie", cookie_header.as_str())],
            false,
            BAIDU_HTTP_TIMEOUT_MS,
            cancel.clone(),
        )
        .await;
        match disk_resp {
            Ok(Some(r)) if (200..400).contains(&r.status) => collect_set_cookies(&r, &mut cookie_jar),
            Err(IrisError::Cancelled) => return Err(IrisError::Cancelled),
            _ => {}
        }
    }

    if nickname.is_none() {
        nickname = fetch_baidu_uinfo_nickname(fetcher, &cookie_jar, cancel).await?;
    }
    Ok(outcome_confirmed("cookie", format_baidu_cookie(&cookie_jar), nickname))
}

fn extract_qrbdusslogin_fallback(body: &[u8], cookie_jar: &mut BTreeMap<String, String>) -> Option<String> {
    let json = parse_json_or_jsonp(body, "baidu qrbdusslogin").ok()?;
    let scopes = [Some(&json), json.get("data"), json.get("user")];
    let mut nickname = None;

    for scope in scopes.into_iter().flatten() {
        for (lower_key, upper_key) in [("bduss", "BDUSS"), ("ptoken", "PTOKEN"), ("stoken", "STOKEN")] {
            if cookie_jar.get(upper_key).is_some_and(|s| !s.is_empty()) {
                continue;
            }
            if let Some(val) = extract_optional_str(scope.get(lower_key).or_else(|| scope.get(upper_key))) {
                cookie_jar.insert(upper_key.to_string(), val);
            }
        }
        if nickname.is_none() {
            nickname = extract_optional_str(
                scope.get("displayname").or_else(|| scope.get("displayName")).or_else(|| scope.get("uname")),
            );
        }
    }
    nickname
}

async fn fetch_baidu_uinfo_nickname(
    fetcher: &dyn HttpFetcher,
    cookie_jar: &BTreeMap<String, String>,
    cancel: CancellationToken,
) -> Result<Option<String>, IrisError> {
    let cookie_header = format_cookie_jar(cookie_jar);
    let resp = match send_baidu_get(
        fetcher,
        "https://pan.baidu.com/rest/2.0/xpan/nas?method=uinfo",
        &[("Cookie", cookie_header.as_str())],
        true,
        BAIDU_HTTP_TIMEOUT_MS,
        cancel,
    )
    .await
    {
        Ok(Some(r)) if (200..300).contains(&r.status) => r,
        Err(IrisError::Cancelled) => return Err(IrisError::Cancelled),
        _ => return Ok(None),
    };
    let Ok(json) = parse_json_or_jsonp(&resp.body, "baidu uinfo") else {
        return Ok(None);
    };
    Ok(extract_optional_str(json.get("baidu_name").or_else(|| json.get("netdisk_name"))))
}

fn format_baidu_cookie(cookie_jar: &BTreeMap<String, String>) -> String {
    let mut parts = Vec::with_capacity(cookie_jar.len());
    for key in PRIMARY_COOKIE_KEYS {
        if let Some(val) = cookie_jar.get(*key).filter(|s| !s.is_empty()) {
            parts.push(format!("{key}={val}"));
        }
    }
    for (key, val) in cookie_jar {
        if !PRIMARY_COOKIE_KEYS.contains(&key.as_str()) && !val.is_empty() {
            parts.push(format!("{key}={val}"));
        }
    }
    parts.join("; ")
}

async fn send_baidu_get(
    fetcher: &dyn HttpFetcher,
    url: &str,
    extra_headers: &[(&str, &str)],
    follow_redirects: bool,
    timeout_ms: u64,
    cancel: CancellationToken,
) -> Result<Option<RichHttpResponse>, IrisError> {
    if cancel.is_cancelled() {
        return Err(IrisError::Cancelled);
    }

    let mut headers = Vec::with_capacity(extra_headers.len() + 1);
    headers.push(HeaderEntry {
        name: "User-Agent".to_string(),
        value: DESKTOP_USER_AGENT.to_string(),
    });
    for (name, value) in extra_headers {
        headers.push(HeaderEntry { name: (*name).to_string(), value: (*value).to_string() });
    }

    let resp = fetcher
        .send_rich_request(
            RichHttpRequest {
                method: "GET".to_string(),
                url: url.to_string(),
                headers,
                body: None,
                follow_redirects,
                timeout_ms: Some(timeout_ms),
                max_bytes: None,
            },
            cancel.clone(),
        )
        .await;

    if let Some(kind) = resp.error_kind {
        if kind == HttpErrorKind::Cancelled || cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }
        if kind == HttpErrorKind::Timeout {
            return Ok(None);
        }
        let label = safe_url_label(url);
        let detail = resp
            .error_message
            .as_deref()
            .map(sanitize_error_detail)
            .unwrap_or_else(|| format!("http {kind:?} error"));
        return Err(IrisError::Network(format!("{label}: {detail}")));
    }
    Ok(Some(resp))
}

fn ensure_status_range(resp: &RichHttpResponse, label: &str, min_inc: u16, max_exc: u16) -> Result<(), IrisError> {
    if !(min_inc..max_exc).contains(&resp.status) {
        return Err(IrisError::Network(format!("{label}: unexpected HTTP status {}", resp.status)));
    }
    Ok(())
}

fn parse_json_or_jsonp(body: &[u8], label: &str) -> Result<Value, IrisError> {
    let text = std::str::from_utf8(body)
        .map_err(|e| IrisError::Parse(format!("{label}: invalid UTF-8 response: {e}")))?;
    let trimmed = text.trim();
    if trimmed.starts_with('{') || trimmed.starts_with('[') {
        return serde_json::from_str::<Value>(trimmed)
            .map_err(|e| IrisError::Parse(format!("{label}: invalid JSON response: {e}")));
    }

    let stripped = trimmed.trim_end_matches(';').trim();
    if let Some(open) = stripped.find('(')
        && stripped.ends_with(')')
    {
        let inner = stripped[open + 1..stripped.len() - 1].trim();
        return serde_json::from_str::<Value>(inner)
            .map_err(|e| IrisError::Parse(format!("{label}: invalid JSONP response: {e}")));
    }
    Err(IrisError::Parse(format!("{label}: invalid JSON response")))
}

fn extract_i64(value: Option<&Value>) -> Option<i64> {
    match value {
        Some(Value::Number(n)) => n.as_i64(),
        Some(Value::String(s)) => s.trim().parse::<i64>().ok(),
        _ => None,
    }
}

fn sanitize_error_detail(raw: &str) -> String {
    let redacted = redact_sensitive_text(raw);
    let lower = redacted.to_ascii_lowercase();
    if lower.contains("bduss=") || lower.contains("stoken=") || lower.contains("ptoken=") {
        return "redacted baidu transport error".to_string();
    }
    redacted
}

fn generate_gid() -> String {
    let seq = BAIDU_GID_SEQ.fetch_add(1, Ordering::Relaxed);
    let nanos = SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_nanos()).unwrap_or(0);
    let hi = (nanos as u64) ^ seq.wrapping_mul(0x9E37_79B9_7F4A_7C15);
    let lo = ((nanos >> 64) as u64) ^ seq.rotate_left(17) ^ 0xA5A5_5A5A_1234_5678;
    format!(
        "{:08X}-{:04X}-4{:03X}-8{:03X}-{:012X}",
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

    use iris_net::{BoxFuture, HttpErrorKind, HttpFetcher, RichHttpRequest, RichHttpResponse};

    use super::*;
    use crate::pan_qr::PanQrLoginManager;

    struct MockFetcher { responses: Mutex<VecDeque<RichHttpResponse>>, requests: Mutex<Vec<RichHttpRequest>> }
    impl MockFetcher {
        fn new(responses: Vec<RichHttpResponse>) -> Self {
            Self { responses: Mutex::new(VecDeque::from(responses)), requests: Mutex::new(Vec::new()) }
        }
        fn take_requests(&self) -> Vec<RichHttpRequest> { std::mem::take(&mut *self.requests.lock().unwrap()) }
    }

    impl HttpFetcher for MockFetcher {
        fn get_text<'a>(&'a self, _: &'a str, _: &'a [HeaderEntry], _: CancellationToken) -> BoxFuture<'a, Result<String, IrisError>> {
            Box::pin(async { Err(IrisError::Internal("unused".to_string())) })
        }
        fn send_rich_request<'a>(&'a self, req: RichHttpRequest, _: CancellationToken) -> BoxFuture<'a, RichHttpResponse> {
            Box::pin(async move {
                let url = req.url.clone();
                self.requests.lock().unwrap().push(req);
                self.responses.lock().unwrap().pop_front().unwrap_or_else(|| ok_resp(&url, 500, "{}", vec![]))
            })
        }
    }

    fn make_resp(url: &str, status: u16, body: &str, set_cookies: Vec<&str>, error_kind: Option<HttpErrorKind>) -> RichHttpResponse {
        RichHttpResponse {
            status,
            url: url.to_string(),
            headers: Vec::new(),
            set_cookies: set_cookies.into_iter().map(str::to_string).collect(),
            body: body.as_bytes().to_vec(),
            truncated: false,
            error_kind,
            error_message: error_kind.map(|_| "timed out".to_string()),
        }
    }
    fn ok_resp(url: &str, status: u16, body: &str, set_cookies: Vec<&str>) -> RichHttpResponse { make_resp(url, status, body, set_cookies, None) }
    fn timeout_resp(url: &str) -> RichHttpResponse { make_resp(url, 0, "", vec![], Some(HttpErrorKind::Timeout)) }

    #[tokio::test]
    async fn baidu_start_waiting_timeout_scanned_and_confirmed_flow() {
        let fetcher = MockFetcher::new(vec![
            ok_resp("https://passport.baidu.com/v2/api/getqrcode", 200, r#"{"errno":0,"sign":"bd-sign-1"}"#, vec![]),
            ok_resp("https://passport.baidu.com/channel/unicast", 200, r#"callback({"errno":1})"#, vec![]),
            timeout_resp("https://passport.baidu.com/channel/unicast"),
            ok_resp("https://passport.baidu.com/channel/unicast", 200, r#"{"errno":0,"channel_v":"{\"status\":1}"}"#, vec![]),
            ok_resp("https://passport.baidu.com/channel/unicast", 200, r#"{"errno":0,"channel_v":{"status":0,"v":"secret-v"}}"#, vec![]),
            ok_resp("https://passport.baidu.com/v3/login/main/qrbdusslogin", 200, r#"{"code":0}"#, vec!["BDUSS=bduss-val; Path=/; HttpOnly"]),
            ok_resp("https://pan.baidu.com/disk/main", 302, "", vec!["STOKEN=stoken-val; Path=/", "PANPSC=psc-1; Path=/"]),
            ok_resp("https://pan.baidu.com/rest/2.0/xpan/nas?method=uinfo", 200, r#"{"errno":0,"baidu_name":"百度用户"}"#, vec![]),
        ]);
        let mgr = PanQrLoginManager::new();
        let cancel = CancellationToken::new();
        let info = mgr.start_login(&fetcher, "baidu", cancel.clone()).await.unwrap();
        assert_eq!(info.pan_id, "baidu");
        assert_eq!(info.qr_url, "https://wappass.baidu.com/wp/?qrlogin=&sign=bd-sign-1&lp=pc&qrloginfrom=pc");
        assert_eq!((info.expires_in_sec, info.tip.as_str()), (180, BAIDU_TIP));
        assert!(info.qr_size >= 21 && info.qr_bits.len() == (info.qr_size as usize).pow(2));

        assert_eq!(mgr.poll_login(&fetcher, &info.session_id, cancel.clone()).await.unwrap().state, PanQrLoginState::Waiting);
        assert_eq!(mgr.poll_login(&fetcher, &info.session_id, cancel.clone()).await.unwrap().state, PanQrLoginState::Waiting);
        let scanned = mgr.poll_login(&fetcher, &info.session_id, cancel.clone()).await.unwrap();
        assert_eq!((scanned.state, scanned.message.as_deref()), (PanQrLoginState::Scanned, Some("已扫码，请在手机上确认登录")));

        let done = mgr.poll_login(&fetcher, &info.session_id, cancel).await.unwrap();
        assert_eq!((done.state, done.nickname.as_deref()), (PanQrLoginState::Confirmed, Some("百度用户")));
        let cookie = done.creds.as_ref().unwrap().get("cookie").unwrap();
        assert!(cookie.contains("BDUSS=bduss-val") && cookie.contains("STOKEN=stoken-val"));
        assert!(!format!("{done:?}").contains("bduss-val") && !format!("{done:?}").contains("stoken-val"));

        let reqs = fetcher.take_requests();
        assert_eq!(reqs.len(), 8);
        assert!(reqs[0].url.starts_with("https://passport.baidu.com/v2/api/getqrcode?"));
        assert_eq!(reqs[1].timeout_ms, Some(4_000));
        assert!(reqs[5].url.contains("bduss=secret-v"));
        assert!(!reqs[6].follow_redirects);
        assert_eq!(reqs[6].headers.iter().find(|h| h.name == "Cookie").unwrap().value, "BDUSS=bduss-val");
    }

    #[tokio::test]
    async fn baidu_expired_cancelled_failed_and_json_fallback() {
        let fetcher = MockFetcher::new(vec![
            ok_resp("https://passport.baidu.com/v2/api/getqrcode", 200, r#"{"errno":0,"sign":"bd-2"}"#, vec![]),
            ok_resp("https://passport.baidu.com/channel/unicast", 200, r#"{"errno":2}"#, vec![]),
            ok_resp("https://passport.baidu.com/v2/api/getqrcode", 200, r#"{"errno":0,"sign":"bd-3"}"#, vec![]),
            ok_resp("https://passport.baidu.com/channel/unicast", 200, r#"{"errno":0,"channel_v":{"status":2}}"#, vec![]),
            ok_resp("https://passport.baidu.com/v2/api/getqrcode", 200, r#"{"errno":0,"sign":"bd-4"}"#, vec![]),
            ok_resp("https://passport.baidu.com/channel/unicast", 200, r#"{"errno":0,"channel_v":{"status":3}}"#, vec![]),
            ok_resp("https://passport.baidu.com/v2/api/getqrcode", 200, r#"{"errno":0,"sign":"bd-5"}"#, vec![]),
            ok_resp("https://passport.baidu.com/channel/unicast", 200, r#"{"errno":0,"channel_v":{"status":0,"v":"v-5"}}"#, vec![]),
            ok_resp("https://passport.baidu.com/v3/login/main/qrbdusslogin", 200, r#"{"bduss":"j-bduss","stoken":"j-stoken","displayname":"兜底昵称"}"#, vec![]),
            ok_resp("https://passport.baidu.com/v2/api/getqrcode", 200, r#"{"errno":0,"sign":"bd-6"}"#, vec![]),
            ok_resp("https://passport.baidu.com/channel/unicast", 200, r#"{"errno":0,"channel_v":{"status":0,"v":"v-6"}}"#, vec![]),
            ok_resp("https://passport.baidu.com/v3/login/main/qrbdusslogin", 200, r#"{"errno":0}"#, vec![]),
        ]);
        let mgr = PanQrLoginManager::new();
        let cancel = CancellationToken::new();

        for expected in [PanQrLoginState::Expired, PanQrLoginState::Expired, PanQrLoginState::Cancelled] {
            let s = mgr.start_login(&fetcher, "baidu", cancel.clone()).await.unwrap();
            assert_eq!(mgr.poll_login(&fetcher, &s.session_id, cancel.clone()).await.unwrap().state, expected);
        }

        let s4 = mgr.start_login(&fetcher, "baidu", cancel.clone()).await.unwrap();
        let done = mgr.poll_login(&fetcher, &s4.session_id, cancel.clone()).await.unwrap();
        assert_eq!((done.state, done.nickname.as_deref()), (PanQrLoginState::Confirmed, Some("兜底昵称")));
        assert_eq!(done.creds.unwrap()["cookie"], "BDUSS=j-bduss; STOKEN=j-stoken");

        let s5 = mgr.start_login(&fetcher, "baidu", cancel.clone()).await.unwrap();
        assert_eq!(mgr.poll_login(&fetcher, &s5.session_id, cancel).await.unwrap().state, PanQrLoginState::Failed);
    }

    #[test]
    fn baidu_gid_matches_uuid_style_uppercase_format() {
        let gid = generate_gid();
        let parts: Vec<&str> = gid.split('-').collect();
        assert_eq!(parts.len(), 5);
        assert_eq!((parts[0].len(), parts[1].len(), parts[2].len(), parts[3].len(), parts[4].len()), (8, 4, 4, 4, 12));
        assert!(parts[2].starts_with('4') && parts[3].starts_with('8'));
        assert!(parts.iter().all(|p| p.chars().all(|c| matches!(c, '0'..='9' | 'A'..='F'))));
    }
}
