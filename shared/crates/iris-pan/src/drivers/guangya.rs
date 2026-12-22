use std::time::Duration;

use iris_model::{CancellationToken, ErrorCode, HttpMethod, HttpRequest, HttpResponse};
use serde_json::{Value, json};

use crate::{
    credentials::CredentialFields,
    driver::{
        PanContext, PanDriver, PanEpisodeToken, PanError, PanPlayResolved, PanShareListOutcome,
        PanShareRef, PanVerifyOutcome, cred_str,
    },
};

const PAN_ID: &str = "guangya";
pub(crate) const CLIENT_ID: &str = "aMe-8VSlkrbQXpUR";
pub(crate) const TOKEN_URL: &str = "https://account.guangyapan.com/v1/auth/token";
const PROBE_URL: &str = "https://api.guangyapan.com/nd.bizuserres.s/v1/file/get_file_list";
const REFERER: &str = "https://www.guangyapan.com/";
const USER_AGENT: &str = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/147.0.0.0 Safari/537.36";
const FIELD_KEYS: [&str; 5] = [
    "access_token",
    "refresh_token",
    "token_type",
    "sub",
    "kaiser_folder",
];

pub struct GuangyaDriver;

#[async_trait::async_trait]
impl PanDriver for GuangyaDriver {
    fn id(&self) -> &'static str {
        PAN_ID
    }

    async fn verify_creds(&self, ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError> {
        let mut fields: CredentialFields = FIELD_KEYS
            .into_iter()
            .filter_map(|key| cred_str(ctx.creds, &[key]).map(|value| (key.into(), value.into())))
            .collect();
        let mut refreshed = false;
        if !fields.contains_key("access_token") {
            let refresh_token =
                fields
                    .get("refresh_token")
                    .ok_or_else(|| PanError::AuthRequired {
                        pan: PAN_ID.into(),
                        message: "请先授权光鸭网盘".into(),
                    })?;
            let updated = refresh_tokens(ctx, refresh_token).await?;
            fields.extend(updated);
            refreshed = true;
        }

        let mut status = probe(ctx, &fields).await?;
        if status == 401
            && !refreshed
            && let Some(refresh_token) = fields.get("refresh_token")
        {
            let updated = refresh_tokens(ctx, refresh_token).await?;
            fields.extend(updated);
            refreshed = true;
            status = probe(ctx, &fields).await?;
        }

        match status {
            200..=299 => {
                fields
                    .entry("token_type".into())
                    .or_insert_with(|| "Bearer".into());
                Ok(PanVerifyOutcome {
                    nickname: fields.get("sub").cloned(),
                    updated_creds: (refreshed || fields != *ctx.creds).then_some(fields),
                })
            }
            401 => Err(auth_expired()),
            _ => Err(network(format!("光鸭凭据校验失败 HTTP {status}"))),
        }
    }

    async fn expand_share(
        &self,
        _: &PanContext<'_>,
        _: &PanShareRef,
        _: Option<&str>,
    ) -> Result<PanShareListOutcome, PanError> {
        Err(unsupported())
    }

    async fn resolve_file(
        &self,
        _: &PanContext<'_>,
        _: &PanEpisodeToken,
    ) -> Result<PanPlayResolved, PanError> {
        Err(unsupported())
    }
}

pub(crate) fn json_request(url: &str, body: Value, cancel: &CancellationToken) -> HttpRequest {
    let mut request = request(HttpMethod::Post, url, cancel);
    request
        .headers
        .insert("Content-Type".into(), "application/json".into());
    request.body = Some(body.to_string().into());
    request
}

fn request(method: HttpMethod, url: &str, cancel: &CancellationToken) -> HttpRequest {
    let mut request = HttpRequest::new(method, url);
    request.cancel = cancel.clone();
    request.follow_redirects = false;
    request.timeout = Some(Duration::from_secs(15));
    request.headers.insert("Referer".into(), REFERER.into());
    request
        .headers
        .insert("User-Agent".into(), USER_AGENT.into());
    request
}

async fn send(ctx: &PanContext<'_>, request: HttpRequest) -> Result<HttpResponse, PanError> {
    tokio::select! {
        biased;
        _ = ctx.cancel.cancelled() => Err(PanError::Cancelled),
        result = ctx.fetcher.send(request) => result.map_err(|error| {
            if error.code == ErrorCode::Cancelled {
                PanError::Cancelled
            } else {
                network("光鸭网盘请求失败")
            }
        }),
    }
}

async fn probe(ctx: &PanContext<'_>, fields: &CredentialFields) -> Result<u16, PanError> {
    let mut request = request(HttpMethod::Get, PROBE_URL, &ctx.cancel);
    let token_type = fields.get("token_type").map_or("Bearer", String::as_str);
    request.headers.insert(
        "Authorization".into(),
        format!("{token_type} {}", fields["access_token"]),
    );
    Ok(send(ctx, request).await?.status)
}

async fn refresh_tokens(
    ctx: &PanContext<'_>,
    refresh_token: &str,
) -> Result<CredentialFields, PanError> {
    let request = json_request(
        TOKEN_URL,
        json!({
            "grant_type": "refresh_token", "refresh_token": refresh_token, "client_id": CLIENT_ID,
        }),
        &ctx.cancel,
    );
    let response = send(ctx, request).await?;
    if response.status == 401 {
        return Err(auth_expired());
    }
    let payload = serde_json::from_slice::<Value>(&response.body).ok();
    if payload.as_ref().and_then(|value| value["error"].as_str()) == Some("invalid_grant") {
        return Err(auth_expired());
    }
    if !(200..300).contains(&response.status) {
        return Err(network(format!(
            "光鸭凭据刷新失败 HTTP {}",
            response.status
        )));
    }
    payload
        .as_ref()
        .and_then(token_fields)
        .ok_or_else(|| network("光鸭凭据刷新响应缺少 Access Token"))
}

pub(crate) fn token_fields(payload: &Value) -> Option<CredentialFields> {
    let fields: CredentialFields = FIELD_KEYS
        .into_iter()
        .filter_map(|key| {
            let value = payload[key].as_str()?.trim();
            (!value.is_empty()).then(|| (key.into(), value.into()))
        })
        .collect();
    fields.contains_key("access_token").then_some(fields)
}

fn auth_expired() -> PanError {
    PanError::AuthExpired {
        pan: PAN_ID.into(),
        message: "光鸭凭据已过期，请重新授权".into(),
    }
}

fn network(message: impl Into<String>) -> PanError {
    PanError::Network {
        pan: PAN_ID.into(),
        message: message.into(),
    }
}

fn unsupported() -> PanError {
    PanError::Unsupported {
        pan: PAN_ID.into(),
        message: "光鸭网盘资源由源包直接解析".into(),
    }
}

#[cfg(test)]
mod tests {
    use std::collections::VecDeque;

    use iris_model::{HttpFetcher, IrisError};
    use parking_lot::Mutex;

    use super::*;

    enum Step {
        Probe {
            authorization: &'static str,
            status: u16,
        },
        Refresh {
            token: &'static str,
            response: Value,
        },
    }

    struct Script(Mutex<VecDeque<Step>>);

    #[async_trait::async_trait]
    impl HttpFetcher for Script {
        async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
            assert!(!request.follow_redirects);
            assert_eq!(request.headers["User-Agent"], USER_AGENT);
            assert_eq!(request.headers["Referer"], REFERER);
            match self
                .0
                .lock()
                .pop_front()
                .expect("unexpected Guangya request")
            {
                Step::Probe {
                    authorization,
                    status,
                } => {
                    assert!(matches!(request.method, HttpMethod::Get));
                    assert_eq!(request.url, PROBE_URL);
                    assert_eq!(request.headers["Authorization"], authorization);
                    Ok(HttpResponse::new(status, ""))
                }
                Step::Refresh { token, response } => {
                    assert!(matches!(request.method, HttpMethod::Post));
                    assert_eq!(request.url, TOKEN_URL);
                    assert_eq!(request.headers["Content-Type"], "application/json");
                    let body: Value =
                        serde_json::from_slice(request.body.as_ref().unwrap()).unwrap();
                    assert_eq!(
                        body,
                        json!({"grant_type": "refresh_token", "refresh_token": token, "client_id": CLIENT_ID})
                    );
                    Ok(HttpResponse::new(200, response.to_string()))
                }
            }
        }
    }

    async fn verify(
        input: &[(&str, &str)],
        steps: impl Into<VecDeque<Step>>,
    ) -> Result<PanVerifyOutcome, PanError> {
        let script = Script(Mutex::new(steps.into()));
        let creds = input
            .iter()
            .map(|&(key, value)| (key.into(), value.into()))
            .collect();
        let result = GuangyaDriver
            .verify_creds(&PanContext {
                fetcher: &script,
                creds: &creds,
                cancel: CancellationToken::new(),
                transfer: None,
            })
            .await;
        assert!(script.0.lock().is_empty());
        result
    }

    #[tokio::test]
    async fn verify_creds_accepts_valid_access_token_and_returns_sub() {
        let result = verify(
            &[
                ("access_token", "fixture-access"),
                ("token_type", "Bearer"),
                ("sub", "fixture-user"),
            ],
            [Step::Probe {
                authorization: "Bearer fixture-access",
                status: 200,
            }],
        )
        .await
        .unwrap();
        assert_eq!(result.nickname.as_deref(), Some("fixture-user"));
        assert_eq!(result.updated_creds, None);
    }

    #[tokio::test]
    async fn verify_creds_refreshes_rotated_token_on_401_and_returns_updated_creds() {
        let result = verify(
            &[
                ("access_token", " old-access "),
                ("refresh_token", "old-refresh"),
                ("kaiser_folder", "folder"),
                ("sub", "fixture-user"),
            ],
            [
                Step::Probe {
                    authorization: "Bearer old-access",
                    status: 401,
                },
                Step::Refresh {
                    token: "old-refresh",
                    response: json!({
                        "access_token": "new-access", "refresh_token": "new-refresh", "sub": " ",
                    }),
                },
                Step::Probe {
                    authorization: "Bearer new-access",
                    status: 200,
                },
            ],
        )
        .await
        .unwrap();
        assert_eq!(result.nickname.as_deref(), Some("fixture-user"));
        assert_eq!(
            result.updated_creds.unwrap(),
            CredentialFields::from([
                ("access_token".into(), "new-access".into()),
                ("refresh_token".into(), "new-refresh".into()),
                ("kaiser_folder".into(), "folder".into()),
                ("token_type".into(), "Bearer".into()),
                ("sub".into(), "fixture-user".into()),
            ])
        );
    }

    #[tokio::test]
    async fn verify_creds_returns_auth_expired_when_401_without_refresh_token() {
        let result = verify(
            &[("access_token", "fixture-access")],
            [Step::Probe {
                authorization: "Bearer fixture-access",
                status: 401,
            }],
        )
        .await;
        assert!(matches!(result, Err(PanError::AuthExpired { pan, .. }) if pan == "guangya"));
    }
}
