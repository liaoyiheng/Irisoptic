use super::{Attempt, AuthChallenge, AuthInput, Pkce, ProviderInput, ProviderStart, expired};
use crate::{
    capabilities::{AuthMethod, capabilities},
    credentials::CredentialFields,
};
use base64::{Engine as _, engine::general_purpose::URL_SAFE_NO_PAD};
use iris_model::{IrisError, PanId};
use sha2::{Digest, Sha256};
use url::Url;

pub(super) enum Operation {
    Verify(CredentialFields),
    Provider(String, ProviderInput),
}

pub(super) fn bind_input(attempt: &mut Attempt, input: AuthInput) -> Result<Operation, IrisError> {
    let pan = attempt.snapshot.pan;
    match (attempt.method, input) {
        (AuthMethod::Manual, AuthInput::Manual(fields)) => {
            validate_manual(pan, &fields)?;
            Ok(Operation::Verify(fields))
        }
        (AuthMethod::ProviderQr | AuthMethod::DeviceCode, AuthInput::Poll) => {
            if let Some(fields) = &attempt.qr_fields {
                return Ok(Operation::Verify(fields.clone()));
            }
            let provider = attempt.provider.as_ref().ok_or_else(expired)?;
            Ok(Operation::Provider(
                provider.session_ref.clone(),
                ProviderInput::Poll,
            ))
        }
        (
            AuthMethod::BrowserOauth,
            AuthInput::BrowserCallback {
                pan: callback_pan,
                url,
            },
        ) if pan == callback_pan => {
            let provider = attempt.provider.as_ref().ok_or_else(expired)?;
            let pkce = attempt.pkce.as_ref().ok_or_else(expired)?;
            let code = validate_callback(&url, provider, &pkce.state)?;
            let verifier = attempt
                .pkce
                .take()
                .expect("validated PKCE session")
                .verifier;
            Ok(Operation::Provider(
                provider.session_ref.clone(),
                ProviderInput::BrowserCode { code, verifier },
            ))
        }
        _ => Err(IrisError::invalid_input("授权输入与当前盘或方法不匹配")),
    }
}

fn validate_callback(
    url: &Url,
    provider: &ProviderStart,
    state: &str,
) -> Result<String, IrisError> {
    let mut base = url.clone();
    base.set_query(None);
    let allowed = provider
        .callback
        .as_ref()
        .is_some_and(|registered| *registered == base);
    let query: Vec<_> = url.query_pairs().collect();
    if query.iter().filter(|(name, _)| name == "iss").count() > 1 {
        return Err(IrisError::invalid_input("授权回调包含重复的发行方"));
    }
    let value = |key| {
        let mut values = query
            .iter()
            .filter_map(|(name, value)| (name == key).then_some(value.as_ref()));
        values.next().filter(|_| values.next().is_none())
    };
    if !allowed
        || value("state") != Some(state)
        || value("iss") != provider.issuer.as_deref()
        || query.iter().any(|(name, _)| name == "error")
    {
        return Err(IrisError::invalid_input("授权回调校验失败"));
    }
    value("code")
        .filter(|code| !code.is_empty())
        .map(str::to_owned)
        .ok_or_else(|| IrisError::invalid_input("授权回调缺少唯一授权码"))
}

fn validate_manual(pan: PanId, values: &CredentialFields) -> Result<(), IrisError> {
    let schema = capabilities(pan).fields;
    let present = |key: &str| {
        values
            .get(key)
            .is_some_and(|value| !value.trim().is_empty())
    };
    let shape_ok = values.iter().all(|(key, value)| {
        schema.iter().any(|field| field.key == *key)
            && if (matches!(key.as_str(), "session" | "device" | "thunderCfg")
                || (pan == PanId::P123 && key == "cookie" && value.trim_start().starts_with('{')))
                && !value.trim().is_empty()
            {
                serde_json::from_str::<serde_json::Value>(value).is_ok_and(|v| v.is_object())
            } else {
                !value.contains(['\r', '\n', '\0'])
            }
    }) && schema
        .iter()
        .filter(|field| field.required)
        .all(|field| present(&field.key));
    let combination_ok = match pan {
        PanId::P189 => {
            present("cookie")
                || (present("access_token") && present("session_key") && present("session_secret"))
        }
        PanId::P139 => present("session") || present("cookie"),
        _ => true,
    };
    if shape_ok && combination_ok {
        Ok(())
    } else {
        Err(IrisError::invalid_input("网盘凭据字段或组合无效"))
    }
}

pub(super) fn random_secret() -> String {
    URL_SAFE_NO_PAD.encode(rand::random::<[u8; 32]>())
}
pub(super) fn validate_challenge(
    method: AuthMethod,
    start: &ProviderStart,
    pkce: Option<&Pkce>,
) -> Result<(), IrisError> {
    let valid = match (method, &start.challenge) {
        (AuthMethod::ProviderQr, AuthChallenge::Qr { scan_url }) => !scan_url.trim().is_empty(),
        (
            AuthMethod::DeviceCode,
            AuthChallenge::Device {
                verification_uri,
                user_code,
            },
        ) => {
            verification_uri.scheme() == "https"
                && verification_uri.host().is_some()
                && !user_code.trim().is_empty()
        }
        (AuthMethod::BrowserOauth, AuthChallenge::Browser { launch_url }) => pkce
            .zip(start.callback.as_ref())
            .is_some_and(|(pkce, callback)| valid_browser_challenge(launch_url, callback, pkce)),
        _ => false,
    };
    if valid && !start.session_ref.is_empty() && !start.expires_in.is_zero() {
        Ok(())
    } else {
        Err(IrisError::invalid_input("厂商授权挑战与方法不匹配"))
    }
}

fn valid_browser_challenge(launch: &Url, callback: &Url, pkce: &Pkce) -> bool {
    let secure =
        |url: &Url| url.host().is_some() && url.username().is_empty() && url.password().is_none();
    let callback_allowed = callback.scheme() == "https"
        || (callback.scheme() == "http"
            && matches!(callback.host(), Some(url::Host::Ipv4(ip)) if ip.is_loopback())
            || callback.scheme() == "http"
                && matches!(callback.host(), Some(url::Host::Ipv6(ip)) if ip.is_loopback()));
    if launch.scheme() != "https"
        || !secure(launch)
        || !secure(callback)
        || !callback_allowed
        || callback.fragment().is_some()
        || callback.query().is_some()
    {
        return false;
    }
    let check = |key: &str, value: &str| {
        let mut values = launch
            .query_pairs()
            .filter_map(|(name, value)| (name == key).then_some(value));
        values.next().is_some_and(|item| item == value) && values.next().is_none()
    };
    let challenge = URL_SAFE_NO_PAD.encode(Sha256::digest(pkce.verifier.as_bytes()));
    check("state", &pkce.state)
        && check("code_challenge", &challenge)
        && check("code_challenge_method", "S256")
        && check("redirect_uri", callback.as_str())
}
