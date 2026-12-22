mod backend;
mod native_rpc;
use native_rpc::pan_id;

use backend::{LivePanAuthBackend, account_value, auth_request_value};
use std::{sync::Arc, time::Instant};

use iris_model::{
    CancellationToken, Clock, ErrorCode, HttpFetcher, IrisError, MediaKey,
    PanAuthRequirement, PanId, SecureStore,
};
use iris_pan::{
    PanAuthManager, PanCredentials, PanEngine, PanQrService, PanTempCopyManager,
    auth::{
        AuthChallenge, AuthEntry, AuthInput, AuthSnapshot, AuthState, Continuation,
        PlaybackContinuation, PlaybackRequirement,
    },
    capabilities::{ALL_PANS, AuthPlatform, capabilities},
};
use iris_source_pack::runtime::{HostPlatform, RuntimeHost};
use parking_lot::Mutex;
use serde_json::{Value, json};
use uuid::Uuid;

use crate::{
    IrisCore, encode, error_value, field, pan_host::CorePanHost, sources::PendingContinuation,
    unknown_method, vod::VodTarget,
};

pub(crate) struct PanServices {
    vod: std::sync::Weak<tokio::sync::Mutex<crate::vod::VodState>>,
    proxy: crate::vod::SharedProxy,
    pub(crate) engine: PanEngine,
    auth: PanAuthManager,
    pending: Mutex<Option<PendingAuth>>,
    preview: bool,
}

#[derive(Clone)]
struct PendingAuth {
    id: Uuid,
    epoch: u64,
    requirement: PanAuthRequirement,
    continuation: PendingContinuation,
}

impl PanServices {
    pub(crate) fn new(
        vod: std::sync::Weak<tokio::sync::Mutex<crate::vod::VodState>>,
        http: Arc<dyn HttpFetcher>,
        secrets: Arc<dyn SecureStore>,
        proxy: crate::vod::SharedProxy,
        preview: bool,
    ) -> Self {
        let creds = PanCredentials::new(secrets);
        let qr = PanQrService::new(http.clone());
        let engine =
            PanEngine::new(http, creds.clone(), PanTempCopyManager::default());
        let platform = if cfg!(target_os = "android") {
            AuthPlatform::Android
        } else {
            AuthPlatform::Windows
        };
        let auth = PanAuthManager::new(
            platform,
            creds,
            Arc::new(LivePanAuthBackend {
                engine: engine.clone(),
                qr,
                preview,
            }),
        );
        Self {
            engine,
            proxy,
            vod,
            auth,
            pending: Mutex::default(),
            preview,
        }
    }

    pub(crate) fn runtime_host(&self, events: tokio::sync::broadcast::Sender<String>) -> RuntimeHost {
        RuntimeHost {
            version: env!("CARGO_PKG_VERSION").into(),
            platform: if cfg!(target_os = "android") {
                HostPlatform::Android
            } else {
                HostPlatform::Windows
            },
            http: None,
            proxy: None,
            pan: Some(Arc::new(CorePanHost {
                engine: Arc::new(self.engine.clone()),
                proxy: self.proxy.clone(),
                vod: self.vod.clone(),
                events,
                preview: self.preview,
            })),
        }
    }
}

impl IrisCore {
    pub(crate) async fn source_detail_call(&self, key: &MediaKey, password: Option<&str>) -> Result<Value, IrisError> {
        let (pack, detail, share) = match self.vod_detail(key, password, CancellationToken::new()).await {
            Err(e) if e.code == ErrorCode::SharePasswordRequired =>
                return Ok(crate::vod::password_prompt(key,None,e.details.as_ref().and_then(|v| v["pan"].as_str()))),
            other => other?,
        };
        let mut result = json!({"detail":detail});
        let detected = share.as_deref().and_then(iris_pan::detect_share);
        self.cache_vod_detail(pack.identity.config_id.clone(), detail, share)
            .await;
        if result["detail"]["pan"] != "direct" && let Some(share) = detected {
            let pan = share.pan_id;
            let account = self.pan.engine.credentials().load(pan)?;
            if account.account_ref.is_none() && !capabilities(pan).may_resolve_public_shares {
                let requirement = PanAuthRequirement {
                    pan,
                    account_ref: None,
                    error: IrisError::new(
                        ErrorCode::PanAuthRequired,
                        "Cloud share requires authorization",
                    ),
                };
                let epoch = self.vod_epoch().await;
                let id = Uuid::new_v4();
                *self.pan.pending.lock() = Some(PendingAuth {
                    id,
                    epoch,
                    requirement: requirement.clone(),
                    continuation: PendingContinuation::ExpandShare(key.clone()),
                });
                result["authRequirement"] = auth_requirement(id, requirement, "expand_share");
            }
        }
        Ok(result)
    }

    pub(crate) async fn pan_play_outcome(
        &self,
        raw: Value,
        target: &VodTarget,
        epoch: u64,
    ) -> Result<Value, IrisError> {
        let code = field::<Option<ErrorCode>>(&raw, "error_code")?.unwrap_or(ErrorCode::Protocol);
        let pan = raw
            .get("pan")
            .filter(|v| !v.is_null())
            .and_then(Value::as_str).and_then(PanId::parse_alias);
        if code == ErrorCode::SharePasswordRequired {
            return Ok(crate::vod::password_prompt(&target.media_key,Some(target), raw["pan"].as_str()));
        }
        let detail = raw["message"]
            .as_str()
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .unwrap_or("Cloud source resolution failed");
        match raw["kind"].as_str() {
            Some("files") => Ok(
                json!({"outcome":"fileChoices","files":raw["items"],"nextCursor":raw["nextCursor"]}),
            ),
            Some("error")
                if matches!(code, ErrorCode::PanAuthRequired | ErrorCode::PanAuthExpired)
                    && pan.is_some() =>
            {
                let requirement = PanAuthRequirement {
                    pan: pan.expect("checked above"),
                    account_ref: None,
                    error: IrisError::new(code, detail),
                };
                let id = Uuid::new_v4();
                if self.vod_epoch().await != epoch {
                    return Err(IrisError::new(
                        ErrorCode::Cancelled,
                        "Playback was replaced",
                    ));
                }
                *self.pan.pending.lock() = Some(PendingAuth {
                    id,
                    epoch,
                    requirement: requirement.clone(),
                    continuation: PendingContinuation::PlaySelectedFile(target.clone()),
                });
                Ok(
                    json!({"outcome":"needsAuth","authRequirement":auth_requirement(id, requirement, "resolve_episode")}),
                )
            }
            Some("error") => {
                Ok(json!({"outcome":"failure","error":error_value(IrisError::new(code, detail))}))
            }
            _ => Err(IrisError::new(
                ErrorCode::Protocol,
                "Invalid cloud playback outcome",
            )),
        }
    }

    pub(crate) async fn pan_call(&self, method: &str, params: &Value) -> Result<Value, IrisError> {
        let manager = &self.pan.auth;
        match method {
            "pan.capabilities" => self.pan_capabilities().await,
            "pan.accounts" => {
                let accounts = ALL_PANS
                    .into_iter()
                    .map(|pan| {
                        let account = self.pan.engine.credentials().load(pan)?;
                        Ok(account_value(pan, account.account_ref))
                    })
                    .collect::<Result<Vec<_>, IrisError>>()?;
                Ok(json!({"accounts":accounts}))
            }
            "pan.verify" | "pan.verify_account" => self.verify_pan(pan_id(params)?).await,
            "pan.login_password" | "pan.sms_send" | "pan.sms_verify" => self.login_pan(method, params).await,
            "pan.delete_creds" => {
                let pan = pan_id(params)?;
                manager.clear_credentials(pan)?;
                crate::pan_host::auth_changed(&self.events, pan);
                Ok(json!({"deleted":true}))
            }
            "pan.open_auth" => self.open_pan_auth(params).await,
            "pan.start_auth" => {
                let snapshot = manager
                    .start_pan_authorization(
                        field(params, "requestId")?,
                        field(params, "methodId")?,
                    )
                    .await?;
                Ok(self.auth_snapshot(snapshot))
            }
            "pan.advance_auth" => self.advance_pan_auth(params).await,
            "pan.cancel_auth" => {
                manager.cancel_pan_authorization(field(params, "authAttemptId")?);
                Ok(json!({"cancelled":true}))
            }
            "pan.cleanup_temp_copies" => {
                let selected = (!params["panId"].is_null()).then(|| pan_id(params)).transpose()?;
                if let Some(pan) = selected && let Some(result) = self.delegate_cleanup(pan).await? {
                    return Ok(result);
                }
                let mut deleted = 0;
                let mut failed = 0;
                for pan in ALL_PANS
                    .into_iter()
                    .filter(|pan| selected.is_none_or(|wanted| *pan == wanted))
                {
                    if !capabilities(pan).supports_cleanup
                        || self
                            .pan
                            .engine
                            .credentials()
                            .load(pan)?
                            .account_ref
                            .is_none()
                    {
                        continue;
                    }
                    match self
                        .pan
                        .engine
                        .clean_temporary_copies(pan, CancellationToken::new())
                        .await
                    {
                        Ok(count) => deleted += count,
                        Err(_) => failed += 1,
                    }
                }
                Ok(json!({"sourceDelegated":false,"deletedCount":deleted,"skippedActiveCount":0,"failedCount":failed}))
            }
            _ => Err(unknown_method()),
        }
    }

    async fn open_pan_auth(&self, params: &Value) -> Result<Value, IrisError> {
        let purpose = field::<String>(params, "entry")?;
        let entry = match purpose.as_str() {
            "settings" => AuthEntry::Settings(pan_id(params)?),
            "playback" => {
                let id: Uuid = field(params, "requirementId")?;
                let epoch = self.vod_epoch().await;
                let pending = self
                    .pan
                    .pending
                    .lock()
                    .as_ref()
                    .filter(|entry| entry.id == id && entry.epoch == epoch)
                    .cloned()
                    .ok_or_else(|| {
                        IrisError::new(ErrorCode::Cancelled, "Playback authorization expired")
                    })?;
                let continuation = match pending.continuation {
                    PendingContinuation::PlaySelectedFile(target) => PlaybackContinuation {
                        media_key: target.media_key,
                        line_key: target.line_key,
                        episode_key: Some(target.episode_key),
                        episode_token: target.episode_token,
                        file_id: target.file_id,
                        position_ms: target.start_position_ms.unwrap_or(0),
                        selection_epoch: epoch,
                    },
                    PendingContinuation::ExpandShare(media_key) => PlaybackContinuation {
                        media_key,
                        line_key: String::new(),
                        episode_key: None,
                        episode_token: String::new(),
                        file_id: None,
                        position_ms: 0,
                        selection_epoch: epoch,
                    },
                    _ => {
                        return Err(IrisError::new(
                            ErrorCode::Cancelled,
                            "Playback authorization expired",
                        ));
                    }
                };
                AuthEntry::Playback(PlaybackRequirement {
                    requirement: pending.requirement,
                    continuation,
                })
            }
            _ => return Err(IrisError::invalid_input("Unknown authorization entry")),
        };
        let request = self.pan.auth.open_pan_authorization(entry)?;
        Ok(auth_request_value(request, &purpose))
    }

    async fn advance_pan_auth(&self, params: &Value) -> Result<Value, IrisError> {
        let id = field(params, "authAttemptId")?;
        let input = &params["input"];
        let input = match input["type"].as_str() {
            Some("manual") => AuthInput::Manual(field(input, "fields")?),
            Some("poll") => AuthInput::Poll,
            Some("browserCallback") => AuthInput::BrowserCallback {
                pan: pan_id(input)?,
                url: url::Url::parse(&field::<String>(input, "url")?)
                    .map_err(|_| IrisError::invalid_input("Invalid browser callback"))?,
            },
            _ => return Err(IrisError::invalid_input("Invalid authorization input")),
        };
        let snapshot = self.pan.auth.advance_pan_authorization(id, input).await?;
        let authorized = snapshot.state == AuthState::Authorized;
        if authorized { crate::pan_host::auth_changed(&self.events, snapshot.pan); }
        let mut result = self.auth_snapshot(snapshot);
        if authorized {
            let epoch = self.vod_epoch().await;
            match self.pan.auth.take_continuation_once(id, epoch)? {
                Continuation::None => (),
                Continuation::Stale => result["continuationResult"] = json!("stale"),
                Continuation::Once(continuation) => {
                    let pending = {
                        let mut pending = self.pan.pending.lock();
                        let matches = pending.as_ref().is_some_and(|pending| {
                            pending.epoch == continuation.selection_epoch
                                && match &pending.continuation {
                                    PendingContinuation::PlaySelectedFile(target) => {
                                        target.media_key == continuation.media_key
                                            && target.line_key == continuation.line_key
                                            && Some(&target.episode_key)
                                                == continuation.episode_key.as_ref()
                                            && target.episode_token == continuation.episode_token
                                            && target.file_id == continuation.file_id
                                    }
                                    PendingContinuation::ExpandShare(key) => {
                                        *key == continuation.media_key
                                            && continuation.episode_key.is_none()
                                    }
                                    _ => false,
                                }
                        });
                        if matches { pending.take() } else { None }
                    };
                    self.complete_pan_continuation(
                        &mut result,
                        pending.map(|entry| entry.continuation),
                        epoch,
                    )
                    .await?;
                }
            }
        }
        Ok(result)
    }

    async fn complete_pan_continuation(
        &self,
        result: &mut Value,
        continuation: Option<PendingContinuation>,
        epoch: u64,
    ) -> Result<(), IrisError> {
        let status = match continuation {
            Some(PendingContinuation::PlaySelectedFile(target)) => {
                match self.resolve_episode_at(target, Some(epoch)).await {
                    Ok(play) if play["outcome"] == "media" => {
                        result["playRequest"] = play["playRequest"].clone();
                        result["loadToken"] = play["loadToken"].clone();
                        "resolved"
                    }
                    Ok(play) if play["outcome"] == "fileChoices" => {
                        result["files"] = play["files"].clone();
                        "select_episode"
                    }
                    Err(error) if error.code == ErrorCode::Cancelled => "stale",
                    _ => "retryable_failure",
                }
            }
            Some(PendingContinuation::ExpandShare(key)) => {
                match self.vod_detail(&key, None, CancellationToken::new()).await {
                    Ok((pack, detail, share)) => {
                        result["detail"] = encode(&detail)?;
                        self.cache_vod_detail(pack.identity.config_id.clone(), detail, share)
                            .await;
                        "select_episode"
                    }
                    Err(_) => "retryable_failure",
                }
            }
            _ => "stale",
        };
        result["continuationResult"] = json!(status);
        Ok(())
    }

    fn auth_snapshot(&self, snapshot: AuthSnapshot) -> Value {
        let state = match snapshot.state {
            AuthState::AwaitingUser => "awaitingUser",
            AuthState::AwaitingConfirmation => "awaitingConfirmation",
            AuthState::Verifying => "verifying",
            AuthState::Authorized => "authorized",
            AuthState::Cancelled => "cancelled",
            AuthState::Expired => "expired",
        };
        let challenge = snapshot.challenge.map(|challenge| match challenge {
            AuthChallenge::Manual { fields } => json!({"type":"manual","fields":fields}),
            AuthChallenge::Qr { scan_url } => json!({"type":"qr","scanUrl":scan_url}),
            AuthChallenge::Browser { launch_url } => {
                json!({"type":"browser","launchUrl":launch_url})
            }
            AuthChallenge::Device {
                verification_uri,
                user_code,
            } => json!({"type":"device","verificationUri":verification_uri,"userCode":user_code}),
        });
        let remaining_ms = snapshot
            .expires_at
            .saturating_duration_since(Instant::now())
            .as_millis() as i64;
        json!({"authAttemptId":snapshot.auth_attempt_id,"panId":snapshot.pan,"state":state,"challenge":challenge,"expiresAtMs":self.clock.now_ms() + remaining_ms,"retryAfterMs":snapshot.retry_after.map(|delay|delay.as_millis() as u64),"continuationResult":"none"})
    }
}

fn auth_requirement(id: Uuid, requirement: PanAuthRequirement, operation: &str) -> Value {
    let reason = if requirement.error.code == ErrorCode::PanAuthRequired {
        "missing_credentials"
    } else {
        "credentials_expired"
    };
    json!({"requirementId":id,"panId":requirement.pan,"reason":reason,"operation":operation,"error":error_value(requirement.error)})
}

#[cfg(test)]
#[path = "pan_tests.rs"]
mod outcome_tests;
#[cfg(test)]
mod v13_tests;
