use super::{AccountCredentials, PanEngine, cancelled, pan_error};
use crate::drivers::{p123, xunlei_auth::XunleiAuth};
use iris_model::{CancellationToken, IrisError, PanAccountState, PanAccountSummary, PanId};

#[derive(Debug, serde::Serialize)]
#[serde(rename_all = "camelCase")]
pub struct PanSmsSendResult {
    pub session_id: Option<String>,
    pub captcha_required: Option<bool>,
    pub captcha_image: Option<String>,
    pub captcha_url: Option<String>,
    pub message: Option<String>,
}

impl PanEngine {
    pub async fn login_password(
        &self,
        pan: PanId,
        account: &str,
        password: &str,
        cancel: CancellationToken,
    ) -> Result<PanAccountSummary, IrisError> {
        if cancel.is_cancelled() {
            return Err(cancelled());
        }
        let account = account.trim();
        if account.is_empty() || password.trim().is_empty() {
            return Err(IrisError::invalid_input("请输入账号和密码"));
        }
        let revision = self.credentials.load(pan)?.credential_revision;
        let mut draft = AccountCredentials::default();
        let (key, value, label) = match pan {
            PanId::P123 => {
                let token =
                    p123::login_token(&self.context(&draft, cancel.clone()), account, password)
                        .await
                        .map_err(pan_error)?;
                ("cookie", token, None)
            }
            PanId::Xunlei => {
                draft.fields.insert("username".into(), account.into());
                draft.fields.insert("password".into(), password.into());
                let ctx = self.context(&draft, cancel.clone());
                let auth = XunleiAuth::init(&ctx).await.map_err(pan_error)?;
                let cfg = auth
                    .updated_creds()
                    .await
                    .and_then(|mut m| m.remove("thunderCfg"))
                    .ok_or_else(|| IrisError::invalid_input("迅雷未返回登录凭据"))?;
                ("thunderCfg", cfg, auth.nickname().await)
            }
            _ => return Err(IrisError::invalid_input("该网盘不支持账号密码登录")),
        };
        if cancel.is_cancelled() {
            return Err(cancelled());
        }
        // A new login replaces the whole account. A concurrent logout or refresh wins.
        let account_ref = self
            .credentials
            .replace(pan, revision, [(key.into(), value)].into())?
            .and_then(|c| c.account_ref)
            .ok_or_else(cancelled)?;
        Ok(PanAccountSummary {
            pan,
            account_ref,
            label: label.unwrap_or_default(),
            state: PanAccountState::Ready,
            verified_at_ms: Some(crate::driver::now_millis() as i64),
        })
    }

    pub async fn sms_send(
        &self,
        pan: PanId,
        _phone: &str,
        _captcha_token: Option<&str>,
        _captcha_code: Option<&str>,
        cancel: CancellationToken,
    ) -> Result<PanSmsSendResult, IrisError> {
        Err(sms_unavailable(pan, cancel))
    }

    pub async fn sms_verify(
        &self,
        pan: PanId,
        _phone: &str,
        _code: &str,
        _session_id: Option<&str>,
        _device_id: Option<&str>,
        cancel: CancellationToken,
    ) -> Result<PanAccountSummary, IrisError> {
        Err(sms_unavailable(pan, cancel))
    }
}

fn sms_unavailable(pan: PanId, cancel: CancellationToken) -> IrisError {
    if cancel.is_cancelled() {
        return cancelled();
    }
    IrisError::invalid_input(match pan {
        PanId::P139 => "移动云盘缺少上游短信发送和校验协议，请粘贴 p139.session JSON",
        PanId::Xunlei => "迅雷缺少上游短信发送和校验协议，请使用账号密码登录或粘贴 thunderCfg JSON",
        _ => "该网盘不支持短信登录",
    })
}
