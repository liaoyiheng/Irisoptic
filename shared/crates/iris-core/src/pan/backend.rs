use iris_model::{
    CancellationToken, ErrorCode, IrisError, PanAccountState, PanAccountSummary, PanId,
};
use iris_pan::{
    PanEngine, PanQrService,
    auth::{
        AuthEntry, AuthRequest, PanAuthBackend, PkceStart, ProviderInput, ProviderProgress,
        ProviderStart,
    },
    capabilities::{
        AuthMethod, AuthPlatform, PanCapabilities, capabilities, manual_hint, web_login_url,
    },
    credentials::CredentialFields,
};
use serde_json::{Value, json};

pub(super) struct LivePanAuthBackend {
    pub(super) engine: PanEngine,
    pub(super) qr: PanQrService,
    pub(super) preview: bool,
}

#[async_trait::async_trait]
impl PanAuthBackend for LivePanAuthBackend {
    fn available(&self, _: AuthPlatform, entry: &AuthEntry, method: AuthMethod) -> bool {
        match method {
            AuthMethod::Manual => true,
            AuthMethod::ProviderQr => !self.preview && capabilities(entry.pan()).supports_qr(),
            AuthMethod::DeviceCode => {
                !self.preview && capabilities(entry.pan()).supports_device_code()
            }
            _ => false,
        }
    }

    async fn begin(
        &self,
        pan: PanId,
        method: AuthMethod,
        _: Option<PkceStart>,
        cancel: CancellationToken,
    ) -> Result<ProviderStart, IrisError> {
        match method {
            AuthMethod::ProviderQr => self.qr.start(pan, cancel).await,
            AuthMethod::DeviceCode => self.qr.start_device(pan, cancel).await,
            _ => Err(unavailable()),
        }
    }

    async fn advance(
        &self,
        pan: PanId,
        method: AuthMethod,
        session_ref: &str,
        input: ProviderInput,
        cancel: CancellationToken,
    ) -> Result<ProviderProgress, IrisError> {
        if matches!(
            (method, input),
            (
                AuthMethod::ProviderQr | AuthMethod::DeviceCode,
                ProviderInput::Poll
            )
        ) {
            return self.qr.poll(pan, session_ref, cancel).await;
        }
        Err(unavailable())
    }

    async fn verify(
        &self,
        pan: PanId,
        fields: CredentialFields,
        cancel: CancellationToken,
    ) -> Result<CredentialFields, IrisError> {
        if self.preview
            && pan == PanId::Quark
            && fields
                .get("cookie")
                .is_some_and(|value| value == "fixture-cookie")
        {
            return Ok(fields);
        }
        self.engine.verify_draft(pan, fields, cancel).await
    }
}

fn unavailable() -> IrisError {
    IrisError::new(
        ErrorCode::NotConfigured,
        "Cloud provider authorization flow is unavailable",
    )
}

pub(super) fn auth_request_value(request: AuthRequest, purpose: &str) -> Value {
    let caps = capabilities(request.pan);
    let methods: Vec<_> = request
        .methods
        .into_iter()
        .map(|method| method_descriptor(&caps, method))
        .collect();
    json!({
        "requestId": request.request_id,
        "panId": request.pan,
        "providerName": caps.name,
        "webLoginUrl": web_login_url(request.pan),
        "manualHint": manual_hint(request.pan),
        "purpose": purpose,
        "accountState": if request.configured { "ready" } else { "missing" },
        "methods": methods,
    })
}

fn method_descriptor(caps: &PanCapabilities, method: AuthMethod) -> Value {
    let (label, description) = match method {
        AuthMethod::ProviderQr => (
            "扫码登录",
            format!("使用{} App 扫码登录，移动端可直接跳转打开", caps.name),
        ),
        AuthMethod::Manual => {
            let label = match caps.pan {
                PanId::P123 | PanId::Xunlei => "账号密码 / 手动凭据",
                _ => "手动填写 Cookie / 凭据",
            };
            (label, manual_hint(caps.pan).into())
        }
        AuthMethod::BrowserOauth => ("浏览器授权", "在浏览器中登录并完成授权".into()),
        AuthMethod::DeviceCode => (
            "扫码 / 设备码登录",
            format!("使用{}扫码或打开验证链接完成授权", caps.name),
        ),
    };
    json!({"id": method, "name": label, "label": label, "description": description})
}

pub(super) fn account_value(pan: PanId, account_ref: Option<String>) -> Value {
    let caps = capabilities(pan);
    let state = if account_ref.is_some() {
        PanAccountState::Ready
    } else {
        PanAccountState::Missing
    };
    let mut value = json!(PanAccountSummary {
        pan,
        account_ref: account_ref.unwrap_or_default(),
        label: caps.name.into(),
        state,
        verified_at_ms: None,
    });
    value["panId"] = json!(pan.as_str());
    value["sourcePanId"] = json!(pan.source_pan_id());
    value["webLoginUrl"] = json!(web_login_url(pan));
    value["supportsQr"] = json!(caps.supports_qr() || caps.supports_device_code());
    value["manualHint"] = json!(manual_hint(pan));
    value
}
