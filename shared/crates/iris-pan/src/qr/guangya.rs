use std::time::Duration;

use iris_model::{CancellationToken, ErrorCode, HttpFetcher, IrisError};
use serde_json::{Value, json};
use url::Url;

use super::http::{json as fetch_json, nonempty, protocol, send};
use crate::{
    auth::ProviderProgress,
    drivers::guangya::{CLIENT_ID, TOKEN_URL, json_request, token_fields},
};

const DEVICE_URL: &str = "https://account.guangyapan.com/v1/auth/device/code";
const DEVICE_ERROR: &str = "光鸭二维码获取失败";
pub(super) const INITIAL_INTERVAL_SECS: u64 = 5;

pub(super) async fn start(
    http: &dyn HttpFetcher,
    cancel: &CancellationToken,
) -> Result<(Url, String, String), IrisError> {
    let request = json_request(
        DEVICE_URL,
        json!({"scope": "user", "client_id": CLIENT_ID}),
        cancel,
    );
    let response = fetch_json(http, request)
        .await
        .map_err(|error| IrisError::new(error.code, DEVICE_ERROR).retryable(error.retryable))?;
    let device_code = nonempty(&response["device_code"]).ok_or_else(|| protocol(DEVICE_ERROR))?;
    let verification_uri = nonempty(&response["verification_uri_complete"])
        .filter(|value| value.starts_with("https://"))
        .and_then(|value| Url::parse(value).ok())
        .filter(|url| {
            url.scheme() == "https"
                && url.host().is_some()
                && url.username().is_empty()
                && url.password().is_none()
        })
        .ok_or_else(|| protocol(DEVICE_ERROR))?;
    let user_code = nonempty(&response["user_code"]).unwrap_or("GUANGYA");
    Ok((verification_uri, user_code.into(), device_code.into()))
}

pub(super) async fn poll(
    http: &dyn HttpFetcher,
    device_code: &str,
    interval_secs: u64,
    cancel: &CancellationToken,
) -> Result<ProviderProgress, IrisError> {
    let request = json_request(
        TOKEN_URL,
        json!({
            "grant_type": "urn:ietf:params:oauth:grant-type:device_code",
            "device_code": device_code,
            "client_id": CLIENT_ID,
        }),
        cancel,
    );
    let response = send(http, request).await?;
    let payload: Value = match serde_json::from_slice(&response.body) {
        Ok(payload) => payload,
        Err(_) if response.status >= 500 => {
            return Err(IrisError::new(
                ErrorCode::Network,
                format!("光鸭设备授权请求失败 HTTP {}", response.status),
            )
            .retryable(true));
        }
        Err(_) => Value::Null,
    };
    if let Some(mut fields) = token_fields(&payload) {
        fields
            .entry("token_type".into())
            .or_insert_with(|| "Bearer".into());
        return Ok(ProviderProgress::Confirmed(fields));
    }
    let next_interval = match nonempty(&payload["error"])
        .map(str::to_ascii_lowercase)
        .as_deref()
    {
        Some("expired_token") => return Ok(ProviderProgress::Expired),
        Some("access_denied") => return Ok(ProviderProgress::Cancelled),
        Some("slow_down") => (interval_secs + 5).min(30),
        Some("authorization_pending") | None => interval_secs,
        Some(_) => {
            return Err(IrisError::new(
                ErrorCode::UpstreamRejected,
                "光鸭设备授权请求被拒绝",
            ));
        }
    };
    Ok(ProviderProgress::Pending {
        retry_after: Some(Duration::from_secs(next_interval)),
    })
}
