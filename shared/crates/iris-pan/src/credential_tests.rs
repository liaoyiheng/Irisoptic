use crate::{
    PanCredentials, PanEngine, PanTempCopyManager,
    capabilities::{ALL_PANS, capabilities, parse_pan_id},
    credentials::CredentialFields,
};
use iris_model::{
    CancellationToken, ErrorCode, HttpFetcher, HttpRequest, HttpResponse, IrisError,
    MemorySecureStore, PanAccountState, PanId,
};
use serde_json::{Value, json};
use std::sync::{Arc, Barrier};

#[test]
fn all_source_ids_and_native_fields() {
    let schemas = [
        ("quark", "cookie"),
        ("uc", "cookie"),
        ("aliyun", "refresh_token"),
        ("baidu", "cookie ukWhitelist"),
        ("p115", "cookie"),
        (
            "p189",
            "access_token session_key session_secret family_session_key family_session_secret refresh_token cookie",
        ),
        ("p123", "cookie"),
        ("p139", "device session cookie user"),
        ("thunder", "thunderCfg"),
        (
            "guangya",
            "access_token refresh_token token_type sub kaiser_folder",
        ),
    ];
    for (pan, (source, keys)) in ALL_PANS.into_iter().zip(schemas) {
        let caps = capabilities(pan);
        assert_eq!(caps.source_pan_id, source);
        assert_eq!(parse_pan_id(source), Some(pan));
        assert_eq!(parse_pan_id(pan.as_str()), Some(pan));
        assert_eq!(
            caps.fields
                .iter()
                .map(|f| f.key.as_str())
                .collect::<Vec<_>>(),
            keys.split_whitespace().collect::<Vec<_>>()
        );
        let has = |method: &str| caps.native_login_methods.iter().any(|m| m == method);
        assert!(has("manual") && !has("sms"));
        assert_eq!(has("password"), matches!(pan, PanId::P123 | PanId::Xunlei));
        assert_eq!(has("qr"), caps.supports_qr());
    }
    assert_eq!(parse_pan_id("direct"), None);
    assert_eq!(parse_pan_id("xunlei"), parse_pan_id("thunder"));
    for num in ["123", "115", "139", "189"] {
        assert_eq!(parse_pan_id(&format!("pan{num}")), parse_pan_id(num));
    }
}

fn store() -> PanCredentials {
    PanCredentials::new(Arc::new(MemorySecureStore::default()))
}

#[test]
fn merge_creates_unbound_account_and_replaces_whole_json() {
    let store = store();
    let pan = PanId::P139;
    let patch = |key: &str, value: &str| {
        store
            .merge_non_empty(pan, &[(key.into(), value.into())].into())
            .unwrap()
    };
    assert!(!patch("device", "  "));
    assert!(patch("device", r#"{"old":1}"#));
    let first = store.load(pan).unwrap();
    assert!(first.account_ref.is_some());
    let replacement = r#" { "new": 2 } "#;
    assert!(patch("device", replacement));
    assert!(!patch("device", ""));
    assert!(
        store
            .merge_non_empty(
                pan,
                &[("device".into(), "  ".into()), ("user".into(), "u".into())].into()
            )
            .unwrap()
    );
    assert!(
        store
            .refresh(pan, first.credential_revision, first.fields)
            .unwrap()
            .is_none()
    );
    let last = store.load(pan).unwrap();
    assert_eq!(last.fields["device"], replacement);
    assert_eq!(last.account_ref, first.account_ref);
    assert_eq!(last.credential_revision, 3);
}

#[test]
fn eight_concurrent_writers_keep_every_field_and_revision() {
    let store = store();
    let barrier = Barrier::new(8);
    let pan = PanId::Xunlei;
    std::thread::scope(|scope| {
        for i in 0..8 {
            let store = store.clone();
            let barrier = &barrier;
            scope.spawn(move || {
                barrier.wait();
                assert!(
                    store
                        .merge_non_empty(pan, &[(i.to_string(), i.to_string())].into())
                        .unwrap()
                );
            });
        }
    });
    let saved = store.load(pan).unwrap();
    assert_eq!(saved.credential_revision, 8);
    for i in 0..8 {
        assert_eq!(saved.fields[&i.to_string()], i.to_string());
    }
}

struct LoginFixture(bool);
#[async_trait::async_trait]
impl HttpFetcher for LoginFixture {
    async fn send(&self, req: HttpRequest) -> Result<HttpResponse, IrisError> {
        let url = req.resolved_url()?;
        let body: Value = serde_json::from_slice(req.body.as_ref().unwrap()).unwrap();
        let response = match url.as_str() {
            "https://login.123pan.com/api/user/sign_in" => {
                assert_eq!(body["passport"], "fixture");
                assert_eq!(body["password"], "secret");
                json!({"code":200,"data":{"token":"fixture-token"}})
            }
            "https://xluser-ssl.xunlei.com/xluser.core.login/v3/login" => {
                assert_eq!(body["userName"], "fixture");
                assert_eq!(body["passWord"], "secret");
                assert!(!body["devicesign"].as_str().unwrap().is_empty());
                json!({"sessionID":"sid","nickName":"fixture-user","userID":"uid"})
            }
            "https://xluser-ssl.xunlei.com/v1/shield/captcha/init" => {
                assert_eq!(body["action"], "POST:/v1/auth/signin/token");
                if self.0 {
                    json!({"url":"https://example.invalid/private"})
                } else {
                    json!({"captcha_token":"shield"})
                }
            }
            "https://xluser-ssl.xunlei.com/v1/auth/signin/token" => {
                assert!(!self.0);
                assert_eq!(body["signin_token"], "sid");
                assert!(
                    req.headers
                        .iter()
                        .any(|(k, v)| k == "x-captcha-token" && v == "shield")
                );
                json!({"access_token":"at","refresh_token":"rt","expires_in":3600,"token_type":"Bearer"})
            }
            _ => panic!("unexpected network request"),
        };
        Ok(HttpResponse::new(200, response.to_string()))
    }
}

fn engine(challenge: bool) -> PanEngine {
    PanEngine::new(
        Arc::new(LoginFixture(challenge)),
        store(),
        PanTempCopyManager::default(),
    )
}

#[tokio::test]
async fn password_login_stores_only_provider_credentials() {
    let engine = engine(false);
    for pan in [PanId::P123, PanId::Xunlei] {
        let summary = engine
            .login_password(pan, "fixture", "secret", CancellationToken::new())
            .await
            .unwrap();
        let saved = engine.credentials().load(pan).unwrap();
        assert_eq!(summary.state, PanAccountState::Ready);
        assert_eq!(saved.account_ref, Some(summary.account_ref));
        assert_eq!(saved.fields.len(), 1);
        if pan == PanId::P123 {
            assert_eq!(saved.fields["cookie"], "fixture-token");
            continue;
        }
        assert_eq!(summary.label, "fixture-user");
        let cfg: Value = serde_json::from_str(&saved.fields["thunderCfg"]).unwrap();
        for key in [
            "deviceId",
            "deviceSign",
            "peerId",
            "accessToken",
            "refreshToken",
            "tokenType",
            "userId",
            "captchaToken",
            "authVersion",
            "authPackage",
            "authClientId",
        ] {
            assert!(!cfg[key].as_str().unwrap().is_empty(), "{key}");
        }
        assert!(cfg["expireTime"].as_u64().unwrap() > crate::driver::now_millis() as u64);
        assert_eq!(cfg["accessToken"], "at");
        assert_eq!(cfg["refreshToken"], "rt");
        assert_eq!(cfg["captchaToken"], "shield");
        assert_eq!(cfg["userId"], "uid");
        assert!(!cfg.to_string().contains("secret"));
    }
}

#[tokio::test]
async fn challenge_never_commits_or_exposes_verification_url() {
    let engine = engine(true);
    let err = engine
        .login_password(PanId::Xunlei, "fixture", "secret", CancellationToken::new())
        .await
        .unwrap_err();
    assert!(err.message.contains("人机验证") && !err.message.contains("private"));
    assert!(
        engine
            .credentials()
            .load(PanId::Xunlei)
            .unwrap()
            .fields
            .is_empty()
    );
}

struct NoHttp;
#[async_trait::async_trait]
impl HttpFetcher for NoHttp {
    async fn send(&self, _: HttpRequest) -> Result<HttpResponse, IrisError> {
        panic!("unsupported method called HTTP")
    }
}

#[tokio::test]
async fn unsupported_login_does_not_send_or_save() {
    let engine = PanEngine::new(Arc::new(NoHttp), store(), PanTempCopyManager::default());
    for pan in [PanId::P139, PanId::Xunlei] {
        let cancel = CancellationToken::new();
        let send = engine
            .sms_send(pan, "phone", None, None, cancel.clone())
            .await
            .unwrap_err();
        let verify = engine
            .sms_verify(pan, "phone", "123", None, None, cancel)
            .await
            .unwrap_err();
        for err in [send, verify] {
            assert_eq!(err.code, ErrorCode::InvalidInput);
            assert!(
                err.message.contains("短信")
                    && err.message.contains(if pan == PanId::P139 {
                        "p139.session"
                    } else {
                        "thunderCfg"
                    })
            );
        }
        assert_eq!(
            engine.credentials().load(pan).unwrap().fields,
            CredentialFields::new()
        );
    }
    let err = engine
        .login_password(PanId::Uc, "user", "pass", CancellationToken::new())
        .await
        .unwrap_err();
    assert_eq!(err.code, ErrorCode::InvalidInput);
}

struct ConcurrentUpdate(PanCredentials);
#[async_trait::async_trait]
impl HttpFetcher for ConcurrentUpdate {
    async fn send(&self, _: HttpRequest) -> Result<HttpResponse, IrisError> {
        self.0
            .merge_non_empty(PanId::P123, &[("cookie".into(), "newer".into())].into())?;
        Ok(HttpResponse::new(
            200,
            r#"{"code":200,"data":{"token":"late"}}"#,
        ))
    }
}

#[tokio::test]
async fn late_login_cannot_replace_a_newer_source_update() {
    let store = store();
    let engine = PanEngine::new(
        Arc::new(ConcurrentUpdate(store.clone())),
        store.clone(),
        PanTempCopyManager::default(),
    );
    let error = engine
        .login_password(PanId::P123, "fixture", "secret", CancellationToken::new())
        .await
        .unwrap_err();
    assert_eq!(error.code, ErrorCode::Cancelled);
    assert_eq!(store.load(PanId::P123).unwrap().fields["cookie"], "newer");
}

struct VerifyFixture;
#[async_trait::async_trait]
impl HttpFetcher for VerifyFixture {
    async fn send(&self, req: HttpRequest) -> Result<HttpResponse, IrisError> {
        let header = |key: &str| {
            req.headers
                .iter()
                .find(|(k, _)| k.eq_ignore_ascii_case(key))
                .unwrap()
                .1
                .as_str()
        };
        match req.resolved_url()?.path() {
            "/user/disk/quota/detail" => {
                assert_eq!(header("Authorization"), "Bearer session");
                assert_eq!(header("User-Agent"), "fixture-agent");
                assert_eq!(header("x-DeviceInfo"), "fixture-device");
            }
            "/api/user/sign_in" => return LoginFixture(false).send(req).await,
            "/b/api/user/info" => assert_eq!(header("Authorization"), "Bearer fixture-token"),
            _ => panic!("unexpected verification request"),
        }
        Ok(HttpResponse::new(
            200,
            r#"{"code":0,"data":{"nickname":"fixture"}}"#,
        ))
    }
}

#[tokio::test]
async fn driver_reads_device_session_and_password_json() {
    let engine = PanEngine::new(
        Arc::new(VerifyFixture),
        store(),
        PanTempCopyManager::default(),
    );
    let fields = CredentialFields::from([
        (
            "session".into(),
            r#"{"authorization":"Bearer session","account":"user"}"#.into(),
        ),
        (
            "device".into(),
            r#"{"deviceInfo":"fixture-device","userAgent":"fixture-agent"}"#.into(),
        ),
        ("authorization".into(), "legacy".into()),
    ]);
    assert_eq!(
        engine
            .verify_draft(PanId::P139, fields.clone(), CancellationToken::new())
            .await
            .unwrap(),
        fields
    );
    let login = CredentialFields::from([(
        "cookie".into(),
        r#"{"passport":"fixture","password":"secret"}"#.into(),
    )]);
    let updated = engine
        .verify_draft(PanId::P123, login, CancellationToken::new())
        .await
        .unwrap();
    assert_eq!(
        updated,
        CredentialFields::from([("cookie".into(), "fixture-token".into())])
    );
}
