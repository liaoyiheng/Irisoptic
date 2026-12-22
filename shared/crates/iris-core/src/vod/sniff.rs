use super::*;
use crate::media_delivery::MediaPolicy;
use axum::http::{HeaderName, HeaderValue};
use iris_model::HttpHeaders;
use std::collections::HashSet;

#[cfg(test)]
mod tests;

pub(super) struct Pending {
    generation: u64,
    needs_proxy: bool,
    registering: bool,
}

impl Pending {
    pub(super) fn new(generation: u64, needs_proxy: bool) -> Self {
        Self {
            generation,
            needs_proxy,
            registering: false,
        }
    }
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct Callback {
    request_id: u64,
    load_token: String,
    #[serde(flatten)]
    outcome: Outcome,
}

#[derive(Deserialize)]
#[serde(tag = "outcome", rename_all = "lowercase", deny_unknown_fields)]
enum Outcome {
    Success {
        url: String,
        format: String,
        headers: HttpHeaders,
    },
    Failed {},
    Cancelled {},
}

fn invalid() -> IrisError {
    IrisError::invalid_input("Invalid media confirmation")
}

impl Callback {
    fn parse(params: &Value) -> Result<Self, IrisError> {
        let input: Self = serde_json::from_value(params.clone()).map_err(|_| invalid())?;
        if input.load_token.trim().is_empty() || input.load_token.len() > 256 {
            return Err(invalid());
        }
        if let Outcome::Success {
            url,
            format,
            headers,
        } = &input.outcome
        {
            if !matches!(format.as_str(), "hls" | "mp4")
                || url.len() > 16384
                || url
                    .chars()
                    .any(|c| c.is_control() || c.is_whitespace() || c == '\\')
                || !url
                    .split_once("://")
                    .is_some_and(|(_, rest)| !rest.starts_with('/'))
            {
                return Err(invalid());
            }
            let parsed = HttpRequest::get(url).resolved_url()?;
            if parsed.port() == Some(0)
                || parsed.path().starts_with("/proxy/stream/")
                    && (parsed.domain() == Some("localhost")
                        || parsed.host_str().is_some_and(|host| {
                            host.trim_matches(['[', ']'])
                                .parse::<std::net::IpAddr>()
                                .is_ok_and(|ip| ip.is_loopback())
                        }))
            {
                return Err(invalid());
            }
            validate_headers(headers)?;
        }
        Ok(input)
    }

    fn matches(&self, state: &VodState) -> bool {
        state.player.state().request_id == self.request_id
            && state.attempt.as_ref().is_some_and(|a| {
                a.request_id == self.request_id
                    && !a.cancel.is_cancelled()
                    && a.load_token.as_ref() == Some(&self.load_token)
            })
    }
}

fn validate_headers(headers: &HttpHeaders) -> Result<(), IrisError> {
    if headers.len() > 64 {
        return Err(invalid());
    }
    let mut names = HashSet::new();
    let mut bytes = 0;
    for (name, value) in headers {
        bytes += name.len() + value.len();
        if bytes > 32768 || name.len() > 256 || value.len() > 16384 {
            return Err(invalid());
        }
        let name = HeaderName::from_bytes(name.as_bytes()).map_err(|_| invalid())?;
        if matches!(
            name.as_str(),
            "host"
                | "connection"
                | "transfer-encoding"
                | "content-length"
                | "upgrade"
                | "te"
                | "trailer"
                | "proxy-authorization"
                | "proxy-connection"
                | "keep-alive"
        ) || !names.insert(name)
            || HeaderValue::from_str(value).is_err()
        {
            return Err(invalid());
        }
    }
    Ok(())
}

fn ignored() -> Value {
    json!({"outcome":"ignored"})
}

// Registration has no public owner until the same pending attempt accepts it.
// An aborted call must release its provisional task even while another selection
// owns the VOD mutex. The detached cleanup never borrows IrisCore.
struct Claim<'a> {
    core: &'a IrisCore,
    runtime: tokio::runtime::Handle,
    input: Callback,
    task: Option<String>,
    armed: bool,
}

impl Drop for Claim<'_> {
    fn drop(&mut self) {
        if !self.armed {
            return;
        }
        let task = self.task.take();
        let proxy = self.core.proxy.clone();
        let vod = self.core.vod.clone();
        let store = self.core.store.clone();
        let id = self.input.request_id;
        let token = std::mem::take(&mut self.input.load_token);
        self.runtime.spawn(async move {
            if let Some(task) = task {
                let _ = proxy.release_stream(&task).await;
            }
            let mut state = vod.lock().await;
            if state.sniff.as_ref().is_some_and(|s| s.registering)
                && state
                    .attempt
                    .as_ref()
                    .is_some_and(|a| a.request_id == id && a.load_token.as_ref() == Some(&token))
                && let Some(old) = state.attempt.take()
            {
                old.cancel.cancel();
                state.sniff = None;
                state.next = None;
                state.player.stop();
                state.selected = None;
                let _ = store.cancel_vod_attempt(&old.media_key, &token);
            }
        });
    }
}

impl IrisCore {
    pub(super) async fn sniff_result(&self, params: &Value) -> Result<Value, IrisError> {
        let input = Callback::parse(params)?;
        let mut state = self.vod.lock().await;
        if !input.matches(&state) {
            return Ok(ignored());
        }
        let Some(pending) = state
            .sniff
            .as_mut()
            .filter(|s| !s.registering && self.is_current_playback_generation(s.generation))
        else {
            return Ok(ignored());
        };
        let play = match &input.outcome {
            Outcome::Success {
                url,
                format,
                headers,
            } => SourcePlayResult {
                parse: 0,
                url: url.clone(),
                format: Some(format.clone()),
                header: headers.clone(),
                needs_proxy: pending.needs_proxy,
                streams: Vec::new(),
            },
            Outcome::Cancelled {} => {
                self.end_sniff(&mut state, None).await?;
                return Ok(json!({"outcome":"cancelled"}));
            }
            Outcome::Failed {} => {
                self.end_sniff(&mut state, Some(ErrorCode::DecodeFailed))
                    .await?;
                return Ok(json!({"outcome":"failed"}));
            }
        };
        let runtime = tokio::runtime::Handle::try_current()
            .map_err(|_| IrisError::new(ErrorCode::Internal, "Playback runtime unavailable"))?;
        pending.registering = true;
        let target = state.selected.clone().ok_or_else(cancelled)?;
        let cancel = state.attempt.as_ref().ok_or_else(cancelled)?.cancel.clone();
        drop(state);

        let mut claim = Claim {
            core: self,
            runtime,
            input,
            task: None,
            armed: true,
        };
        let result = tokio::select! {
            biased;
            _ = cancel.cancelled() => {
                claim.armed = false;
                return Ok(ignored());
            }
            result = self.media_request_with(claim.input.request_id, PlaybackScene::Vod,
                target.media_key.safe_storage_hash(), play, MediaPolicy::Sniffed,
                |spec| self.register_media(spec)) => result,
        };
        if let Ok(request) = &result {
            claim.task.clone_from(&request.proxy_task_id);
            #[cfg(test)]
            tests::after_register(request).await;
        }
        self.finish_sniff(claim, target, result).await
    }

    async fn finish_sniff(
        &self,
        mut claim: Claim<'_>,
        target: VodTarget,
        result: Result<PlayRequest, IrisError>,
    ) -> Result<Value, IrisError> {
        let mut state = self.vod.lock().await;
        if !claim.input.matches(&state)
            || !state
                .sniff
                .as_ref()
                .is_some_and(|s| s.registering && self.is_current_playback_generation(s.generation))
        {
            drop(state);
            if let Some(task) = &claim.task {
                self.proxy.release_stream(task).await?;
            }
            claim.armed = false;
            return Ok(ignored());
        }
        let request = match result {
            Ok(request) => request,
            Err(error) => {
                self.end_sniff(&mut state, Some(error.code)).await?;
                claim.armed = false;
                return Err(error);
            }
        };
        log_playback(request.request_id, request.proxy_task_id.as_deref(), "sniff ready");
        let play = encode(PlayRequest {
            media_key: Some(target.media_key),
            line_key: Some(target.line_key),
            episode_key: Some(target.episode_key),
            start_position_ms: target.start_position_ms.unwrap_or(0),
            ..request
        })?;
        state.attempt.as_mut().ok_or_else(cancelled)?.proxy_task = claim.task.take();
        state.sniff = None;
        claim.armed = false;
        Ok(json!({"outcome":"media","loadToken":claim.input.load_token,
            "state":state.player.state(),"playRequest":play}))
    }

    pub(super) async fn end_sniff(
        &self,
        state: &mut VodState,
        failure: Option<ErrorCode>,
    ) -> Result<(), IrisError> {
        state.next = None;
        if let Some(error_code) = failure {
            state.player.apply(PlaybackInput::Failed {
                request_id: state.player.state().request_id,
                error_code,
            });
        } else {
            state.player.stop();
            state.selected = None;
        }
        self.release_vod(state, false).await
    }
}
