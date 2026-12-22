use std::{collections::BTreeMap, sync::Arc};

use iris_model::{
    CancellationToken, ErrorCode, IrisError, PanId, ShareResolveOutcome, SourcePlayResult,
};
use iris_pan::{PanEngine, capabilities::ALL_PANS, credentials::CredentialFields};
use iris_source_pack::{PanHost, PanResolveRequest, fixture_pack::SHARE};

pub(super) struct CorePanHost {
    pub(super) engine: Arc<PanEngine>,
    pub(super) proxy: crate::vod::SharedProxy,
    pub(super) vod: std::sync::Weak<tokio::sync::Mutex<crate::vod::VodState>>,
    pub(super) events: tokio::sync::broadcast::Sender<String>,
    pub(super) preview: bool,
}

#[async_trait::async_trait]
impl PanHost for CorePanHost {
    async fn resolve_share(
        &self,
        request: PanResolveRequest,
        cancel: CancellationToken,
    ) -> ShareResolveOutcome {
        if self.preview && request.share_url == SHARE {
            if self.get_pan_creds(request.pan).is_some()
                && let Some(id @ ("E01" | "E02")) = request.file_id.as_deref()
            {
                return ShareResolveOutcome::Media {
                    play: SourcePlayResult {
                        parse: 0,
                        url: format!("https://media.example.invalid/{id}.m3u8"),
                        format: Some("hls".into()),
                        needs_proxy: false,
                        header: Default::default(),
                        streams: Vec::new(),
                    },
                };
            }
            return ShareResolveOutcome::Error {
                error_code: ErrorCode::PanAuthRequired,
                pan: request.pan,
                message: "Fixture cloud account requires credentials".into(),
            };
        }
        let request_pan = request.pan;
        let context = match self.vod.upgrade() {
            Some(vod) => vod.lock().await.pan_context(),
            None => None,
        };
        match context {
            Some((id, playback, resume)) if !cancel.is_cancelled() => {
                let resolved = crate::pan_proxy::resolve(&self.engine, &self.proxy, request, id, playback, resume);
                tokio::select! {
                    result = resolved => result,
                    _ = cancel.cancelled() => ShareResolveOutcome::Error {
                        pan: request_pan, error_code: ErrorCode::Cancelled, message: "Cancelled".into(),
                    }
                }
            }
            _ => self.engine.as_ref().clone().with_proxy(self.proxy.clone()).resolve_share(
                request.pan, &request.share_url, request.file_id.as_deref(), request.cursor.as_deref(), cancel,
            ).await,
        }
    }

    fn get_pan_creds(&self, pan: PanId) -> Option<CredentialFields> {
        let fields = self.engine.credentials().load(pan).ok()?.fields;
        (!fields.is_empty()).then_some(fields)
    }

    fn save_pan_creds(&self, pan: PanId, fields: CredentialFields) -> Result<bool, IrisError> {
        let changed = self.engine.credentials().merge_non_empty(pan, &fields)?;
        if changed {
            auth_changed(&self.events, pan);
        }
        Ok(changed)
    }

    fn all_pan_creds(&self) -> BTreeMap<String, CredentialFields> {
        ALL_PANS.into_iter().filter_map(|pan| {
            Some((pan.source_pan_id().to_owned(), self.get_pan_creds(pan)?))
        }).collect()
    }
}

pub(super) fn auth_changed(events: &tokio::sync::broadcast::Sender<String>, pan: PanId) {
    // Broadcast enqueues without awaiting subscribers, after the credential lock is released.
    let _ = events.send(serde_json::json!({
        "kind":"pan_auth_changed","panId":pan.as_str(),"sourcePanId":pan.source_pan_id()
    }).to_string());
}

pub(crate) fn empty_play_outcome(
    credentials: &iris_pan::PanCredentials,
    raw: &serde_json::Value,
    line_hint: &str,
) -> Option<Result<serde_json::Value, iris_model::IrisError>> {
    if raw["pan"] == "direct" || raw.get("error_code").is_some()
        || !raw["url"].as_str().unwrap_or_default().trim().is_empty()
        || raw["url"].is_array()
    {
        return None;
    }
    let message = raw["message"].as_str().map(str::trim).unwrap_or_default();
    let pan = raw["pan"]
        .as_str()
        .and_then(infer_pan)
        .or_else(|| infer_pan(message))
        .or_else(|| infer_pan(line_hint));
    if let Some(pan) = pan {
        let lower = message.to_ascii_lowercase();
        let auth_hint = [
            "cookie",
            "token",
            "登录",
            "授权",
            "凭据",
            "凭证",
            "未配置",
            "过期",
            "失效",
        ]
        .iter()
        .any(|k| lower.contains(k));
        let logged_in = credentials
            .load(pan)
            .ok()
            .and_then(|a| a.account_ref)
            .is_some();
        if !logged_in || auth_hint {
            let code = if logged_in {
                ErrorCode::PanAuthExpired
            } else {
                ErrorCode::PanAuthRequired
            };
            return Some(Ok(serde_json::json!({
                "kind": "error", "error_code": code, "pan": pan, "message": message
            })));
        }
    }
    (!message.is_empty()).then(|| {
        Err(iris_model::IrisError::new(
            ErrorCode::SiteUnavailable,
            message,
        ))
    })
}

pub(crate) fn auth_outcome(raw: &serde_json::Value, hint: &str) -> Option<serde_json::Value> {
    if raw["pan"] == "direct" { return None; }
    let code = raw["error_code"].as_str()?;
    if !matches!(code, "PAN_AUTH_REQUIRED" | "PAN_AUTH_EXPIRED") {
        return None;
    }
    let message = raw["message"].as_str().unwrap_or_default();
    let pan = [raw["pan"].as_str().unwrap_or_default(), message, hint]
        .into_iter()
        .find_map(|text| match pan_matches(text).as_slice() {
            [] => None,
            [one] => Some(Some(*one)),
            _ => Some(None),
        }).flatten();
    Some(serde_json::json!({
        "kind":"error", "pan":pan,
        "error_code": if pan.is_some() { code } else { "PAN_AUTH_REQUIRED" },
        "message":crate::user_error::clean_source_reason(message)
    }))
}

fn infer_pan(text: &str) -> Option<PanId> {
    match pan_matches(text).as_slice() {
        [one] => Some(*one),
        _ => None,
    }
}

fn pan_matches(text: &str) -> Vec<PanId> {
    if let Some(pan) = PanId::parse_alias(text) { return vec![pan]; }
    let mut matches = Vec::new();
    let lower = text.to_ascii_lowercase();
    for (keys, pan) in [
        (&["quark", "夸克"][..], PanId::Quark),
        (&["baidu", "百度"][..], PanId::Baidu),
        (&["uc", "优视"][..], PanId::Uc),
        (&["aliyun", "alipan", "阿里"][..], PanId::Aliyun),
        (&["115"][..], PanId::P115),
        (&["189", "天翼"][..], PanId::P189),
        (&["123"][..], PanId::P123),
        (&["139", "移动"][..], PanId::P139),
        (&["xunlei", "thunder", "迅雷"][..], PanId::Xunlei),
        (&["guangya", "光鸭"][..], PanId::Guangya),
    ] {
        if keys.iter().any(|k| lower.match_indices(k).any(|(start, _)| {
            if *k != "uc" && !k.as_bytes()[0].is_ascii_digit() {
                return true;
            }
            let adjacent = |c: char| if *k == "uc" { c.is_ascii_alphabetic() } else { c.is_ascii_digit() };
            !lower[..start].ends_with(adjacent) && !lower[start + k.len()..].starts_with(adjacent)
        })) {
            matches.push(pan);
        }
    }
    matches
}

pub(crate) async fn play_source(
    pack: &iris_source_pack::ActivePack,
    target: &crate::vod::VodTarget,
    share: Option<String>,
    episode_token: &str,
    password: Option<&str>,
    cancel: iris_model::CancellationToken,
) -> Result<serde_json::Value, iris_model::IrisError> {
    let scope = share.and_then(|url| {
        iris_pan::detect_share(&url).map(|share| iris_source_pack::PanScope {
            pan: share.pan_id,
            share_url: url,
            file_id: target
                .file_id
                .clone()
                .filter(|id| !id.trim().is_empty())
                .or_else(|| Some(episode_token.to_owned())),
        })
    });
    // Share packs may forward the play argument as the file ID in irisHost.pan.resolveShare.
    let play_token = scope
        .as_ref()
        .and_then(|scope| scope.file_id.clone())
        .unwrap_or_else(|| episode_token.to_owned());
    pack
        .runtime
        .play(
            &target.media_key.site_key,
            &target.line_key,
            &play_token,
            scope,
            password,
            cancel,
        )
        .await
}
