use std::{collections::BTreeMap, sync::Arc};

use iris_model::{
    CancellationToken, ErrorCode, MediaFormatHint, PanId, ShareResolveOutcome, SourcePlayResult,
};
use iris_pan::{PanEngine, capabilities::ALL_PANS, credentials::CredentialFields};
use iris_source_pack::{PanHost, PanResolveRequest, fixture_pack::SHARE};

pub(super) struct CorePanHost {
    pub(super) engine: Arc<PanEngine>,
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
                        format: MediaFormatHint::Hls,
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
        self.engine
            .resolve_share(
                request.pan,
                &request.share_url,
                request.file_id.as_deref(),
                request.cursor.as_deref(),
                cancel,
            )
            .await
    }

    fn get_pan_creds(&self, pan: PanId) -> Option<CredentialFields> {
        let fields = self.engine.credentials().load(pan).ok()?.fields;
        (!fields.is_empty()).then_some(fields)
    }

    fn save_pan_creds(&self, pan: PanId, incoming: CredentialFields) {
        let credentials = self.engine.credentials();
        let Ok(mut account) = credentials.load(pan) else {
            return;
        };
        if account.account_ref.is_some() {
            account
                .fields
                .extend(incoming.into_iter().filter(|(_, value)| !value.is_empty()));
            let _ = credentials.refresh(pan, account.credential_revision, account.fields);
        }
    }

    fn all_pan_creds(&self) -> BTreeMap<String, CredentialFields> {
        let mut credentials = BTreeMap::new();
        for pan in ALL_PANS {
            let Some(fields) = self.get_pan_creds(pan) else {
                continue;
            };
            let alias = match pan {
                PanId::P115 => Some("p115"),
                PanId::P189 => Some("p189"),
                PanId::P123 => Some("p123"),
                PanId::P139 => Some("p139"),
                PanId::Xunlei => Some("thunder"),
                _ => None,
            };
            if let Some(alias) = alias {
                credentials.insert(alias.into(), fields.clone());
            }
            credentials.insert(pan.as_str().into(), fields);
        }
        credentials
    }
}

pub(crate) fn empty_play_outcome(
    credentials: &iris_pan::PanCredentials,
    raw: &serde_json::Value,
    line_hint: &str,
) -> Option<Result<serde_json::Value, iris_model::IrisError>> {
    if raw.get("error_code").is_some()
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

fn infer_pan(text: &str) -> Option<PanId> {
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
        if keys.iter().any(|k| lower.contains(k)) {
            return Some(pan);
        }
    }
    None
}
