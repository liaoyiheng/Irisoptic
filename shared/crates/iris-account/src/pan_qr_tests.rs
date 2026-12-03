//! Unit tests and ignored live endpoint probe for the pan QR login engine.

use std::collections::VecDeque;
use std::sync::Mutex;
use std::time::{Duration, Instant};

use base64::Engine;
use iris_model::{HeaderEntry, IrisError, PanQrLoginState};
use iris_net::{
    BoxFuture, HttpErrorKind, HttpFetcher, IrisHttpClient, NetConfig, RichHttpRequest,
    RichHttpResponse,
};
use tokio_util::sync::CancellationToken;

use crate::pan_qr::{PanQrLoginManager, SUPPORTED_QR_PANS, encode_qr_matrix};

struct RecordedRequest {
    method: String,
    url: String,
    headers: Vec<HeaderEntry>,
    body: Option<Vec<u8>>,
}

struct MockHttpFetcher {
    responses: Mutex<VecDeque<RichHttpResponse>>,
    requests: Mutex<Vec<RecordedRequest>>,
}

impl MockHttpFetcher {
    fn new(responses: Vec<RichHttpResponse>) -> Self {
        Self {
            responses: Mutex::new(VecDeque::from(responses)),
            requests: Mutex::new(Vec::new()),
        }
    }

    fn take_requests(&self) -> Vec<RecordedRequest> {
        std::mem::take(&mut *self.requests.lock().unwrap())
    }
}

impl HttpFetcher for MockHttpFetcher {
    fn get_text<'a>(
        &'a self,
        _url: &'a str,
        _headers: &'a [HeaderEntry],
        _cancel: CancellationToken,
    ) -> BoxFuture<'a, Result<String, IrisError>> {
        Box::pin(async { Err(IrisError::Internal("unused in QR tests".to_string())) })
    }

    fn send_rich_request<'a>(
        &'a self,
        req: RichHttpRequest,
        _cancel: CancellationToken,
    ) -> BoxFuture<'a, RichHttpResponse> {
        Box::pin(async move {
            let url = req.url.clone();
            self.requests.lock().unwrap().push(RecordedRequest {
                method: req.method,
                url: req.url,
                headers: req.headers,
                body: req.body,
            });
            self.responses
                .lock()
                .unwrap()
                .pop_front()
                .unwrap_or_else(|| RichHttpResponse {
                    status: 500,
                    url,
                    headers: Vec::new(),
                    set_cookies: Vec::new(),
                    body: b"{}".to_vec(),
                    truncated: false,
                    error_kind: None,
                    error_message: None,
                })
        })
    }
}

fn json_resp(url: &str, body: &str, set_cookies: Vec<&str>) -> RichHttpResponse {
    RichHttpResponse {
        status: 200,
        url: url.to_string(),
        headers: Vec::new(),
        set_cookies: set_cookies.into_iter().map(str::to_string).collect(),
        body: body.as_bytes().to_vec(),
        truncated: false,
        error_kind: None,
        error_message: None,
    }
}

fn assert_has_desktop_ua(req: &RecordedRequest) {
    let ua = req
        .headers
        .iter()
        .find(|h| h.name.eq_ignore_ascii_case("user-agent"))
        .map(|h| h.value.as_str())
        .unwrap_or("");
    assert!(ua.contains("Mozilla/5.0"), "missing desktop UA: {ua}");
}

#[test]
fn encode_qr_matrix_produces_valid_row_major_bits() {
    let (size, bits) = encode_qr_matrix("https://su.quark.cn/4_eMHBJ?token=demo").unwrap();
    assert!(size >= 21);
    assert_eq!(bits.len(), (size as usize) * (size as usize));
    assert!(bits.chars().all(|c| c == '0' || c == '1'));
    assert!(bits.starts_with("1111111"));

    let err = encode_qr_matrix("").unwrap_err();
    assert!(matches!(err, IrisError::InvalidInput(_)));
}

#[tokio::test]
async fn unsupported_pans_return_not_supported_and_supported_list_matches() {
    assert_eq!(PanQrLoginManager::supported_pans(), SUPPORTED_QR_PANS);
    let mgr = PanQrLoginManager::new();
    let fetcher = MockHttpFetcher::new(vec![]);
    for pan in ["p123", "p139", "xunlei"] {
        let err = mgr
            .start_login(&fetcher, pan, CancellationToken::new())
            .await
            .unwrap_err();
        assert!(matches!(err, IrisError::NotSupported(_)));
    }
}

#[tokio::test]
async fn quark_start_waiting_confirmed_merges_cookies_and_removes_session() {
    let fetcher = MockHttpFetcher::new(vec![
        json_resp("https://uop.quark.cn/start", r#"{"status":2000000,"data":{"members":{"token":"qk-tok-1"}}}"#, vec![]),
        json_resp("https://uop.quark.cn/poll1", r#"{"status":50004001}"#, vec![]),
        json_resp("https://uop.quark.cn/poll2", r#"{"status":2000000,"data":{"members":{"service_ticket":"st-123"}}}"#, vec![]),
        json_resp(
            "https://pan.quark.cn/account/info",
            r#"{"data":{"nickname":"夸克用户"}}"#,
            vec!["__pus=abc; Path=/; HttpOnly", "__kp=old; Path=/"],
        ),
        json_resp(
            "https://drive-pc.quark.cn/1/clouddrive/config",
            r#"{"status":200}"#,
            vec!["__kp=new; Path=/", "__puus=xyz; Domain=.quark.cn"],
        ),
    ]);

    let mgr = PanQrLoginManager::new();
    let cancel = CancellationToken::new();
    let info = mgr.start_login(&fetcher, "quark", cancel.clone()).await.unwrap();
    assert_eq!(info.pan_id, "quark");
    assert!(info.qr_url.contains("token=qk-tok-1"));
    assert_eq!(info.qr_bits.len(), (info.qr_size as usize).pow(2));
    assert_eq!(info.tip, "请使用夸克 App 扫描二维码");

    let wait = mgr.poll_login(&fetcher, &info.session_id, cancel.clone()).await.unwrap();
    assert_eq!(wait.state, PanQrLoginState::Waiting);

    let done = mgr.poll_login(&fetcher, &info.session_id, cancel.clone()).await.unwrap();
    assert_eq!(done.state, PanQrLoginState::Confirmed);
    assert_eq!(done.nickname.as_deref(), Some("夸克用户"));
    let cookie = done.creds.as_ref().unwrap().get("cookie").unwrap();
    assert_eq!(cookie, "__kp=new; __pus=abc; __puus=xyz");
    assert!(!format!("{done:?}").contains("xyz"));

    let closed = mgr.poll_login(&fetcher, &info.session_id, cancel).await.unwrap_err();
    assert!(matches!(closed, IrisError::InvalidInput(_)));

    let reqs = fetcher.take_requests();
    assert_eq!(reqs.len(), 5);
    assert!(reqs[0].url.starts_with("https://uop.quark.cn/cas/ajax/getTokenForQrcodeLogin?"));
    assert!(reqs[1].url.starts_with("https://uop.quark.cn/cas/ajax/getServiceTicketByQrcodeToken?"));
    assert!(reqs[3].url.starts_with("https://pan.quark.cn/account/info?st=st-123"));
    assert_eq!(reqs[4].url, "https://drive-pc.quark.cn/1/clouddrive/config?pr=ucpro&fr=pc&uc_param_str=");
    reqs.iter().for_each(assert_has_desktop_ua);
    let cfg_cookie = reqs[4].headers.iter().find(|h| h.name == "Cookie").unwrap();
    assert_eq!(cfg_cookie.value, "__kp=old; __pus=abc");
}

#[tokio::test]
async fn uc_start_expired_and_confirmed_flow() {
    let fetcher = MockHttpFetcher::new(vec![
        json_resp("https://api.open.uc.cn/start", r#"{"status":2000000,"data":{"members":{"token":"uc-tok"}}}"#, vec![]),
        json_resp("https://api.open.uc.cn/poll", r#"{"status":50004002}"#, vec![]),
        json_resp("https://api.open.uc.cn/start2", r#"{"status":2000000,"data":{"members":{"token":"uc-tok-2"}}}"#, vec![]),
        json_resp("https://api.open.uc.cn/poll2", r#"{"status":2000000,"data":{"members":{"service_ticket":"uc-st"}}}"#, vec![]),
        json_resp("https://drive.uc.cn/account/info", r#"{"data":{"nickname":"UC侠"}}"#, vec!["uc_a=1; Path=/"]),
        json_resp("https://pc-api.uc.cn/1/clouddrive/config", r#"{"code":0}"#, vec!["uc_b=2; Path=/"]),
    ]);

    let mgr = PanQrLoginManager::new();
    let cancel = CancellationToken::new();
    let s1 = mgr.start_login(&fetcher, "uc", cancel.clone()).await.unwrap();
    assert!(s1.qr_url.starts_with("https://su.uc.cn/1_n0ZCv?"));
    let exp = mgr.poll_login(&fetcher, &s1.session_id, cancel.clone()).await.unwrap();
    assert_eq!(exp.state, PanQrLoginState::Expired);
    assert_eq!(mgr.active_session_count(), 0);

    let s2 = mgr.start_login(&fetcher, "uc", cancel.clone()).await.unwrap();
    let ok = mgr.poll_login(&fetcher, &s2.session_id, cancel).await.unwrap();
    assert_eq!(ok.state, PanQrLoginState::Confirmed);
    assert_eq!(ok.nickname.as_deref(), Some("UC侠"));
    assert_eq!(ok.creds.unwrap()["cookie"], "uc_a=1; uc_b=2");
}

#[tokio::test]
async fn aliyun_start_waiting_scanned_confirmed_gbk_and_cancel() {
    let gbk_json = "{\"pds_login_result\":{\"refreshToken\":\"ali-rt-gbk\",\"nickName\":\"阿里云用户\"}}";
    let (gbk_bytes, _, _) = encoding_rs::GBK.encode(gbk_json);
    let biz_ext_b64 = base64::engine::general_purpose::STANDARD.encode(gbk_bytes.as_ref());

    let fetcher = MockHttpFetcher::new(vec![
        json_resp("https://passport.aliyundrive.com/gen", r#"{"content":{"data":{"codeContent":"https://ali.qr/1","t":1700000001,"ck":"ck-1"}}}"#, vec![]),
        json_resp("https://passport.aliyundrive.com/q1", r#"{"content":{"data":{"qrCodeStatus":"NEW"}}}"#, vec![]),
        json_resp("https://passport.aliyundrive.com/q2", r#"{"content":{"data":{"qrCodeStatus":"SCANED"}}}"#, vec![]),
        json_resp("https://passport.aliyundrive.com/q3", &format!(r#"{{"content":{{"data":{{"qrCodeStatus":"CONFIRMED","bizExt":"{biz_ext_b64}"}}}}}}"#), vec![]),
        json_resp("https://passport.aliyundrive.com/gen2", r#"{"content":{"data":{"codeContent":"https://ali.qr/2","t":"1700000002","ck":"ck-2"}}}"#, vec![]),
        json_resp("https://passport.aliyundrive.com/q4", r#"{"content":{"data":{"qrCodeStatus":"EXPIRED"}}}"#, vec![]),
    ]);

    let mgr = PanQrLoginManager::new();
    let cancel = CancellationToken::new();
    let s1 = mgr.start_login(&fetcher, "aliyun", cancel.clone()).await.unwrap();
    assert_eq!(s1.qr_url, "https://ali.qr/1");

    assert_eq!(mgr.poll_login(&fetcher, &s1.session_id, cancel.clone()).await.unwrap().state, PanQrLoginState::Waiting);
    assert_eq!(mgr.poll_login(&fetcher, &s1.session_id, cancel.clone()).await.unwrap().state, PanQrLoginState::Scanned);
    let done = mgr.poll_login(&fetcher, &s1.session_id, cancel.clone()).await.unwrap();
    assert_eq!(done.state, PanQrLoginState::Confirmed);
    assert_eq!(done.nickname.as_deref(), Some("阿里云用户"));
    assert_eq!(done.creds.unwrap()["refresh_token"], "ali-rt-gbk");

    let s2 = mgr.start_login(&fetcher, "aliyun", cancel.clone()).await.unwrap();
    assert_eq!(mgr.poll_login(&fetcher, &s2.session_id, cancel).await.unwrap().state, PanQrLoginState::Expired);
    assert!(!mgr.cancel_login(&s2.session_id));

    let reqs = fetcher.take_requests();
    assert_eq!(reqs[1].method, "POST");
    assert!(reqs[1].url.starts_with("https://passport.aliyundrive.com/newlogin/qrcode/query.do?"));
    let body_str = String::from_utf8(reqs[1].body.clone().unwrap()).unwrap();
    assert!(body_str.contains("t=1700000001") && body_str.contains("ck=ck-1"));
}

#[tokio::test]
async fn p115_start_waiting_scanned_confirmed_and_expired_code() {
    let fetcher = MockHttpFetcher::new(vec![
        json_resp("https://qrcodeapi.115.com/token", r#"{"data":{"uid":"u115","time":1700,"sign":"sig","qrcode":"https://115.com/qr/u115"}}"#, vec![]),
        json_resp("https://qrcodeapi.115.com/status1", r#"{"data":{"status":0}}"#, vec![]),
        json_resp("https://qrcodeapi.115.com/status2", r#"{"data":{"status":1}}"#, vec![]),
        json_resp("https://qrcodeapi.115.com/status3", r#"{"data":{"status":2}}"#, vec![]),
        json_resp("https://passportapi.115.com/login", r#"{"data":{"user_name":"115用户","cookie":{"UID":"u1","CID":"c1","SEID":"s1","KID":"k1"}}}"#, vec![]),
        json_resp("https://qrcodeapi.115.com/token2", r#"{"data":{"uid":"u115-2","time":1701,"sign":"sig2","qrcode":"https://115.com/qr/u115-2"}}"#, vec![]),
        json_resp("https://qrcodeapi.115.com/status4", r#"{"state":0,"code":40199002,"data":[]}"#, vec![]),
    ]);

    let mgr = PanQrLoginManager::new();
    let cancel = CancellationToken::new();
    let s1 = mgr.start_login(&fetcher, "p115", cancel.clone()).await.unwrap();
    assert_eq!(mgr.poll_login(&fetcher, &s1.session_id, cancel.clone()).await.unwrap().state, PanQrLoginState::Waiting);
    assert_eq!(mgr.poll_login(&fetcher, &s1.session_id, cancel.clone()).await.unwrap().state, PanQrLoginState::Scanned);
    let done = mgr.poll_login(&fetcher, &s1.session_id, cancel.clone()).await.unwrap();
    assert_eq!(done.state, PanQrLoginState::Confirmed);
    assert_eq!(done.nickname.as_deref(), Some("115用户"));
    assert_eq!(done.creds.unwrap()["cookie"], "UID=u1; CID=c1; SEID=s1; KID=k1");

    let s2 = mgr.start_login(&fetcher, "p115", cancel.clone()).await.unwrap();
    let exp = mgr.poll_login(&fetcher, &s2.session_id, cancel).await.unwrap();
    assert_eq!(exp.state, PanQrLoginState::Expired);

    let reqs = fetcher.take_requests();
    assert_eq!(reqs[4].method, "POST");
    let body_str = String::from_utf8(reqs[4].body.clone().unwrap()).unwrap();
    assert_eq!(body_str, "account=u115&app=web");
}

#[tokio::test]
async fn p115_fallback_qr_url_timeout_empty_data_waiting_and_cancelled() {
    let fetcher = MockHttpFetcher::new(vec![
        json_resp(
            "https://qrcodeapi.115.com/token",
            r#"{"state":1,"code":0,"message":"","data":{"uid":"u115-web","time":1700,"sign":"sig"}}"#,
            vec![],
        ),
        RichHttpResponse {
            status: 0,
            url: "https://qrcodeapi.115.com/get/status/".to_string(),
            headers: Vec::new(),
            set_cookies: Vec::new(),
            body: Vec::new(),
            truncated: false,
            error_kind: Some(HttpErrorKind::Timeout),
            error_message: Some("request timed out".to_string()),
        },
        json_resp(
            "https://qrcodeapi.115.com/get/status/",
            r#"{"state":1,"code":0,"message":"","data":{}}"#,
            vec![],
        ),
        json_resp(
            "https://qrcodeapi.115.com/get/status/",
            r#"{"state":1,"code":0,"message":"","data":{"status":-1}}"#,
            vec![],
        ),
    ]);

    let mgr = PanQrLoginManager::new();
    let cancel = CancellationToken::new();
    let session = mgr.start_login(&fetcher, "p115", cancel.clone()).await.unwrap();
    assert_eq!(session.qr_url, "https://115.com/scan/dg-u115-web");

    assert_eq!(
        mgr.poll_login(&fetcher, &session.session_id, cancel.clone())
            .await
            .unwrap()
            .state,
        PanQrLoginState::Waiting
    );
    assert_eq!(
        mgr.poll_login(&fetcher, &session.session_id, cancel.clone())
            .await
            .unwrap()
            .state,
        PanQrLoginState::Waiting
    );
    let cancelled = mgr
        .poll_login(&fetcher, &session.session_id, cancel)
        .await
        .unwrap();
    assert_eq!(cancelled.state, PanQrLoginState::Cancelled);
    assert_eq!(cancelled.message.as_deref(), Some("已取消扫码登录"));
}

#[tokio::test]
async fn session_manager_enforces_cap_32_prunes_expired_and_cancels() {
    let mgr = PanQrLoginManager::new();
    let past = Instant::now() - Duration::from_secs(5);
    let future = Instant::now() + Duration::from_secs(120);

    mgr.insert_test_session_with_ttl("stale-1", "aliyun", past);
    for idx in 0..32 {
        mgr.insert_test_session_with_ttl(&format!("live-{idx}"), "aliyun", future);
    }
    assert_eq!(mgr.active_session_count(), 33);

    let fetcher = MockHttpFetcher::new(vec![
        json_resp("https://passport.aliyundrive.com/gen", r#"{"content":{"data":{"codeContent":"https://ali.qr/cap","t":"1","ck":"ck"}}}"#, vec![]),
    ]);
    let err = mgr
        .start_login(&fetcher, "aliyun", CancellationToken::new())
        .await
        .unwrap_err();
    assert!(matches!(err, IrisError::InvalidInput(_)));
    assert_eq!(mgr.active_session_count(), 32);

    assert!(mgr.cancel_login("live-0"));
    assert!(!mgr.cancel_login("live-0"));
    let ok = mgr
        .start_login(&fetcher, "aliyun", CancellationToken::new())
        .await
        .unwrap();
    assert_eq!(mgr.active_session_count(), 32);
    assert!(mgr.cancel_login(&ok.session_id));
}

#[tokio::test]
#[ignore = "hits live pan QR start endpoints over the network"]
async fn live_probe_pan_qr_start_endpoints() {
    let client = IrisHttpClient::new(NetConfig::default()).expect("build IrisHttpClient");
    let mgr = PanQrLoginManager::new();
    let cancel = CancellationToken::new();

    for pan_id in SUPPORTED_QR_PANS {
        let info = mgr
            .start_login(&client, pan_id, cancel.clone())
            .await
            .unwrap_or_else(|e| panic!("live start_login failed for {pan_id}: {e}"));
        assert!(!info.qr_url.is_empty(), "{pan_id} returned empty qr_url");
        assert!(info.qr_size >= 21, "{pan_id} invalid qr_size {}", info.qr_size);
        assert_eq!(
            info.qr_bits.len(),
            (info.qr_size as usize) * (info.qr_size as usize),
            "{pan_id} matrix bit length mismatch"
        );
        assert!(mgr.cancel_login(&info.session_id));
    }
}
