use std::collections::VecDeque;

use base64::{Engine as _, engine::general_purpose::STANDARD};
use iris_model::{HttpMethod, HttpRequest, HttpResponse};
use serde_json::{Value, json};

use super::*;
use crate::{
    PanAuthManager, PanCredentials,
    auth::{AuthEntry, AuthInput, AuthState},
    capabilities::{AuthMethod, AuthPlatform},
};

struct Step {
    path: &'static str,
    response: HttpResponse,
    cookie: Option<&'static str>,
    json_body: Option<Value>,
}

fn step(path: &'static str, body: impl Into<String>) -> Step {
    Step {
        path,
        response: HttpResponse::new(200, body.into()),
        cookie: None,
        json_body: None,
    }
}

impl Step {
    fn headers(mut self, status: u16, headers: &[(&'static str, &'static str)]) -> Self {
        self.response.status = status;
        for &(key, value) in headers {
            self.response.headers.append(key, value.parse().unwrap());
        }
        self
    }

    fn sends_cookie(mut self, cookie: &'static str) -> Self {
        self.cookie = Some(cookie);
        self
    }
}

struct Script(Mutex<VecDeque<Step>>);

#[async_trait::async_trait]
impl HttpFetcher for Script {
    async fn send(&self, req: HttpRequest) -> Result<HttpResponse, IrisError> {
        let next = self.0.lock().pop_front().expect("unexpected QR request");
        assert_eq!(req.resolved_url()?.path(), next.path);
        assert!(!req.follow_redirects);
        if let Some(cookie) = next.cookie {
            assert!(
                req.headers
                    .get("Cookie")
                    .is_some_and(|value| value == cookie)
            );
        }
        if let Some(expected) = next.json_body {
            assert!(matches!(req.method, HttpMethod::Post));
            assert_eq!(req.headers["Content-Type"], "application/json");
            assert_eq!(req.headers["Referer"], "https://www.guangyapan.com/");
            let actual: Value = serde_json::from_slice(req.body.as_ref().unwrap()).unwrap();
            assert_eq!(actual, expected);
        }
        Ok(next.response)
    }
}

async fn start(
    service: &PanQrService,
    pan: PanId,
    cancel: &CancellationToken,
    prefix: &str,
) -> String {
    let start = service.start(pan, cancel.clone()).await.unwrap();
    assert!(
        matches!(start.challenge, AuthChallenge::Qr { scan_url } if scan_url.starts_with(prefix))
    );
    assert!(Uuid::parse_str(&start.session_ref).is_ok());
    start.session_ref
}

#[derive(Clone, Copy, Debug)]
enum State {
    Pending,
    Scanned,
    Expired,
    Cancelled,
    Confirmed,
}

async fn flow(
    pan: PanId,
    prefix: &str,
    steps: Vec<Step>,
    states: &[State],
    fields: &[(&str, &str)],
) {
    let script = Arc::new(Script(Mutex::new(steps.into())));
    let service = PanQrService::new(script.clone());
    let cancel = CancellationToken::new();
    let session = start(&service, pan, &cancel, prefix).await;
    for state in states {
        let result = service.poll(pan, &session, cancel.clone()).await.unwrap();
        match (state, result) {
            (State::Pending, ProviderProgress::Pending { retry_after })
            | (State::Scanned, ProviderProgress::Scanned { retry_after }) => {
                assert!(retry_after.is_some())
            }
            (State::Expired, ProviderProgress::Expired)
            | (State::Cancelled, ProviderProgress::Cancelled) => (),
            (State::Confirmed, ProviderProgress::Confirmed(actual)) => {
                assert_eq!(actual.len(), fields.len());
                for &(key, value) in fields {
                    assert!(
                        actual.get(key).is_some_and(|expected| expected == value),
                        "unexpected field {key}"
                    );
                }
            }
            _ => panic!("QR status did not match {state:?}"),
        }
    }
    assert!(script.0.lock().is_empty());
    assert!(matches!(
        service.poll(pan, &session, cancel).await.unwrap(),
        ProviderProgress::Expired
    ));
}

const CAS_START: &str = "/cas/ajax/getTokenForQrcodeLogin";
const CAS_POLL: &str = "/cas/ajax/getServiceTicketByQrcodeToken";
const CAS_CHALLENGE: &str = r#"{"data":{"members":{"token":"fixture-qr"}}}"#;

#[tokio::test]
async fn quark_and_uc_wait_then_collect_account_and_config_cookies() {
    for (pan, prefix) in [
        (PanId::Quark, "https://su.quark.cn/"),
        (PanId::Uc, "https://su.uc.cn/"),
    ] {
        flow(
            pan,
            prefix,
            vec![
                step(CAS_START, CAS_CHALLENGE),
                step(CAS_POLL, r#"{"status":50004001}"#),
                step(
                    CAS_POLL,
                    r#"{"status":2000000,"data":{"members":{"service_ticket":"fixture-ticket"}}}"#,
                ),
                step("/account/info", "{}").headers(200, &[("set-cookie", "sid=fixture; Secure")]),
                step("/1/clouddrive/config", "{}")
                    .sends_cookie("sid=fixture")
                    .headers(200, &[("set-cookie", "aux=fixture; Secure")]),
            ],
            &[State::Pending, State::Confirmed],
            &[("cookie", "aux=fixture; sid=fixture")],
        )
        .await;
    }
}

#[tokio::test]
async fn quark_expires_and_cancellation_prunes_the_local_session() {
    flow(
        PanId::Quark,
        "https://su.quark.cn/",
        vec![
            step(CAS_START, CAS_CHALLENGE),
            step(CAS_POLL, r#"{"status":50004002}"#),
        ],
        &[State::Expired],
        &[],
    )
    .await;
    let service = PanQrService::new(Arc::new(Script(Mutex::new(
        [step(CAS_START, CAS_CHALLENGE)].into(),
    ))));
    let cancel = CancellationToken::new();
    let session = start(&service, PanId::Quark, &cancel, "https://su.quark.cn/").await;
    cancel.cancel();
    assert!(
        matches!(service.poll(PanId::Quark, &session, cancel).await, Err(error) if error.code == ErrorCode::Cancelled)
    );
    assert!(matches!(
        service
            .poll(PanId::Quark, &session, CancellationToken::new())
            .await
            .unwrap(),
        ProviderProgress::Expired
    ));
}

#[tokio::test]
async fn aliyun_waits_and_decodes_refresh_token() {
    let poll = |body: String| {
        step(
            "/newlogin/qrcode/query.do",
            format!(r#"{{"content":{{"data":{body}}}}}"#),
        )
    };
    let result = STANDARD.encode(br#"{"pds_login_result":{"refreshToken":"fixture-refresh"}}"#);
    flow(PanId::Aliyun, "https://scan.example.invalid/", vec![
        step("/newlogin/qrcode/generate.do", r#"{"content":{"data":{"codeContent":"https://scan.example.invalid/","t":42,"ck":"fixture-ck"}}}"#),
        poll(r#"{"qrCodeStatus":"NEW"}"#.into()),
        poll(r#"{"qrCodeStatus":"SCANED"}"#.into()),
        poll(format!(r#"{{"qrCodeStatus":"CONFIRMED","bizExt":"{result}"}}"#)),
    ], &[State::Pending, State::Scanned, State::Confirmed], &[("refresh_token", "fixture-refresh")]).await;
}

#[tokio::test]
async fn baidu_merges_set_cookie_headers_across_redirects() {
    let poll = |body| step("/channel/unicast", body).sends_cookie("initial=fixture");
    flow(
        PanId::Baidu,
        "https://wappass.baidu.com/wp/",
        vec![
            step(
                "/v2/api/getqrcode",
                r#"cb({"errno":0,"sign":"fixture-sign"});"#,
            )
            .headers(200, &[("set-cookie", "initial=fixture")]),
            poll(r#"cb({"errno":1});"#),
            poll(r#"cb({"errno":0,"channel_v":"{\"status\":1}"});"#),
            poll(r#"cb({"errno":0,"channel_v":{"status":0,"v":"fixture-ticket"}});"#),
            step("/v3/login/main/qrbdusslogin", "")
                .sends_cookie("initial=fixture")
                .headers(
                    302,
                    &[
                        ("location", "https://pan.baidu.com/first"),
                        ("set-cookie", "BDUSS=fixture; HttpOnly"),
                        ("set-cookie", "PTOKEN=fixture; Secure"),
                    ],
                ),
            step("/first", "")
                .sends_cookie("BDUSS=fixture; PTOKEN=fixture; initial=fixture")
                .headers(
                    302,
                    &[
                        ("location", "/last"),
                        ("set-cookie", "STOKEN=fixture; Secure"),
                    ],
                ),
            step("/last", "{}")
                .sends_cookie("BDUSS=fixture; PTOKEN=fixture; STOKEN=fixture; initial=fixture")
                .headers(200, &[("set-cookie", "initial=; Max-Age=0")]),
        ],
        &[State::Pending, State::Scanned, State::Confirmed],
        &[("cookie", "BDUSS=fixture; PTOKEN=fixture; STOKEN=fixture")],
    )
    .await;
}

fn p115_start() -> Step {
    step(
        "/api/1.0/web/1.0/token/",
        r#"{"data":{"uid":"fixture-uid","time":42,"sign":"fixture-sign"}}"#,
    )
}

#[tokio::test]
async fn p115_waits_scans_confirms_and_handles_provider_cancellation() {
    let poll = |status| {
        step(
            "/get/status/",
            format!(r#"{{"data":{{"status":{status}}}}}"#),
        )
    };
    flow(
        PanId::P115,
        "https://115.com/scan/dg-",
        vec![
            p115_start(),
            poll(0),
            poll(1),
            poll(2),
            step(
                "/app/1.0/web/1.0/login/qrcode",
                r#"{"data":{"cookie":{"UID":"fixture","CID":"fixture","SEID":"fixture","KID":"fixture"}}}"#,
            ),
        ],
        &[State::Pending, State::Scanned, State::Confirmed],
        &[("cookie", "UID=fixture; CID=fixture; SEID=fixture; KID=fixture")],
    )
    .await;
    flow(
        PanId::P115,
        "https://115.com/scan/dg-",
        vec![p115_start(), poll(-1)],
        &[State::Cancelled],
        &[],
    )
    .await;
}

const TV_FIELDS: &[(&str, &str)] = &[
    ("access_token", "fixture-access"),
    ("session_key", "fixture-key"),
    ("session_secret", "fixture-secret"),
];

#[tokio::test]
async fn p189_confirms_with_tv_session_credentials() {
    let poll = |body| step("/family/manage/qrcodeLoginResult.action", body);
    flow(
        PanId::P189,
        "fixture-uuid",
        vec![
            step(
                "/family/manage/getQrCodeUUID.action",
                r#"{"uuid":"fixture-uuid"}"#,
            ),
            poll(r#"{"res_code":"QrCodeRollLoginFail"}"#),
            poll("<res_message>已扫码</res_message>"),
            poll(r#"{"accessToken":"fixture-access","refreshToken":"refresh"}"#),
            step(
                "/family/manage/loginFamilyMerge.action",
                r#"{"sessionKey":"fixture-key","sessionSecret":"fixture-secret","familySessionKey":"family","familySessionSecret":"family-secret"}"#,
            ),
        ],
        &[State::Pending, State::Scanned, State::Confirmed],
        &[TV_FIELDS,&[("family_session_key","family"),("family_session_secret","family-secret"),("refresh_token","refresh")]].concat(),
    )
    .await;
}

#[tokio::test]
async fn p189_accepts_all_three_manual_tv_session_fields() {
    let creds = PanCredentials::new(Arc::new(iris_model::MemorySecureStore::default()));
    let manager = PanAuthManager::new(
        AuthPlatform::Windows,
        creds.clone(),
        Arc::new(super::super::tests::QrFixture::default()),
    );
    let request = manager
        .open_pan_authorization(AuthEntry::Settings(PanId::P189))
        .unwrap();
    let attempt = manager
        .start_pan_authorization(request.request_id, AuthMethod::Manual)
        .await
        .unwrap();
    let fields = TV_FIELDS
        .iter()
        .map(|&(key, value)| (key.into(), value.into()))
        .collect();
    let result = manager
        .advance_pan_authorization(attempt.auth_attempt_id, AuthInput::Manual(fields))
        .await
        .unwrap();
    assert_eq!(result.state, AuthState::Authorized);
    assert_eq!(
        creds.load(PanId::P189).unwrap().fields.len(),
        TV_FIELDS.len()
    );
}

#[test]
fn rfc3174_sha1() {
    for (data, expected) in [
        (
            b"abc".as_slice(),
            "a9993e364706816aba3e25717850c26c9cd0d89d",
        ),
        (
            b"abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq",
            "84983e441c3bd26ebaae4aa1f95129e5e54670f1",
        ),
    ] {
        assert_eq!(hex::encode(sha1::digest(data)), expected);
    }
}

#[test]
fn rfc2202_hmac_sha1() {
    let oversized_key = sha1::hmac(
        &[0xaa; 80],
        b"Test Using Larger Than Block-Size Key - Hash Key First",
    );
    assert_eq!(
        hex::encode(sha1::hmac(&[0x0b; 20], b"Hi There")),
        "b617318655057264e28bc0b6fb378c8ef146be00"
    );
    assert_eq!(
        hex::encode(oversized_key),
        "aa4ae5e15272d00e95705637ce8a3b55ed402112"
    );
}

fn guangya_challenge() -> Step {
    Step {
        json_body: Some(json!({"scope": "user", "client_id": "aMe-8VSlkrbQXpUR"})),
        ..step("/v1/auth/device/code", GUANGYA_CHALLENGE)
    }
}

fn guangya_token(status: u16, response: &str) -> Step {
    Step {
        json_body: Some(json!({
            "grant_type": "urn:ietf:params:oauth:grant-type:device_code",
            "device_code": "fixture-code", "client_id": "aMe-8VSlkrbQXpUR",
        })),
        ..step("/v1/auth/token", response).headers(status, &[])
    }
}

const GUANGYA_CHALLENGE: &str = r#"{"device_code":"fixture-code","verification_uri_complete":"https://www.guangyapan.com/device?code=fixture"}"#;

#[tokio::test]
async fn guangya_device_code_polls_pending_slow_down_then_confirms_all_fields() {
    let script = Arc::new(Script(Mutex::new(
        [
            guangya_challenge(),
            guangya_token(200, r#"{"error":"authorization_pending"}"#),
            guangya_token(400, r#"{"error":"slow_down"}"#),
            guangya_token(403, "{}"),
            guangya_token(
                200,
                r#"{"access_token":"access","refresh_token":"refresh","sub":"user","kaiser_folder":"folder"}"#,
            ),
        ]
        .into(),
    )));
    let service = PanQrService::new(script.clone());
    let cancel = CancellationToken::new();
    let pan = PanId::Guangya;
    let start = service.start_device(pan, cancel.clone()).await.unwrap();
    assert!(
        matches!(start.challenge, AuthChallenge::Device { verification_uri, user_code }
        if verification_uri.as_str() == "https://www.guangyapan.com/device?code=fixture" && user_code == "GUANGYA")
    );
    assert_eq!(start.expires_in, Duration::from_secs(300));
    let poll = || service.poll(pan, &start.session_ref, cancel.clone());
    for seconds in [5, 10, 10] {
        assert!(
            matches!(poll().await.unwrap(), ProviderProgress::Pending { retry_after: Some(delay) }
            if delay == Duration::from_secs(seconds))
        );
    }
    let ProviderProgress::Confirmed(fields) = poll().await.unwrap() else {
        panic!("expected confirmation")
    };
    assert_eq!(
        fields,
        CredentialFields::from([
            ("access_token".into(), "access".into()),
            ("refresh_token".into(), "refresh".into()),
            ("token_type".into(), "Bearer".into()),
            ("sub".into(), "user".into()),
            ("kaiser_folder".into(), "folder".into()),
        ])
    );
    assert!(matches!(poll().await.unwrap(), ProviderProgress::Expired));
    assert!(script.0.lock().is_empty());
}

#[tokio::test]
async fn guangya_device_code_handles_expired_and_denied() {
    for (error, expected) in [
        ("expired_token", State::Expired),
        ("ACCESS_DENIED", State::Cancelled),
    ] {
        let script = Arc::new(Script(Mutex::new(
            [
                guangya_challenge(),
                guangya_token(403, &json!({"error": error}).to_string()),
            ]
            .into(),
        )));
        let service = PanQrService::new(script.clone());
        let cancel = CancellationToken::new();
        let pan = PanId::Guangya;
        let start = service.start_device(pan, cancel.clone()).await.unwrap();
        let poll = || service.poll(pan, &start.session_ref, cancel.clone());
        assert!(matches!(
            (expected, poll().await.unwrap()),
            (State::Expired, ProviderProgress::Expired)
                | (State::Cancelled, ProviderProgress::Cancelled)
        ));
        assert!(matches!(poll().await.unwrap(), ProviderProgress::Expired));
        assert!(script.0.lock().is_empty());
    }
}
