use crate::vod::{SharedProxy, cancelled};
use iris_media_proxy::{ProxyRefreshTarget, ProxyStreamOptions};
use iris_model::{
    CancellationToken, ErrorCode, HttpRequest, IrisError, ProxyRegistryPort, ProxyStreamKind,
    ProxyStreamSpec, ProxyStreamStats, ProxyTaskHandle, ShareResolveOutcome,
};
use iris_pan::PanEngine;
use iris_source_pack::PanResolveRequest;
use parking_lot::Mutex;
use std::{collections::HashMap, sync::Arc};
use uuid::Uuid;

// PanEngine normally registers header-bearing streams immediately. Stage them locally
// until the quality is known, so renewal never creates a second loopback task.
#[derive(Default)]
struct PendingStreams(Mutex<HashMap<String, ProxyStreamSpec>>);

#[async_trait::async_trait]
impl ProxyRegistryPort for PendingStreams {
    async fn register_stream(&self, spec: ProxyStreamSpec) -> Result<ProxyTaskHandle, IrisError> {
        let task_id = Uuid::new_v4().to_string();
        self.0.lock().insert(task_id.clone(), spec);
        Ok(ProxyTaskHandle {
            engine_uri: task_id.clone(),
            task_id,
            expires_at_ms: 0,
        })
    }
    async fn release_stream(&self, id: &str) -> Result<(), IrisError> {
        self.0.lock().remove(id);
        Ok(())
    }
    async fn get_stream_stats(&self, _: &str) -> Result<ProxyStreamStats, IrisError> {
        Err(unavailable())
    }
    async fn register_lan_relay(&self, _: &str) -> Result<ProxyTaskHandle, IrisError> {
        Err(unavailable())
    }
}

fn unavailable() -> IrisError {
    IrisError::new(ErrorCode::SiteUnavailable, "Cloud stream unavailable")
}

impl PendingStreams {
    fn take(&self, uri: &str, format: Option<&str>) -> Result<ProxyStreamSpec, IrisError> {
        if let Some(spec) = self.0.lock().remove(uri) {
            return Ok(spec);
        }
        let url = HttpRequest::get(uri).resolved_url()?;
        Ok(ProxyStreamSpec {
            allowed_domains: iris_model::source_redirect_allowed_domains(&url, true),
            upstream_url: url.into(),
            headers: Default::default(),
            kind: ProxyStreamKind::Pan,
            format_hint: crate::media_delivery::source_format(format),
            ttl_ms: 0,
            request_id: 0,
        })
    }
}

#[derive(Clone)]
struct FileRequest {
    engine: PanEngine,
    request: PanResolveRequest,
    cancel: CancellationToken,
    account: Option<String>,
}

impl FileRequest {
    async fn fetch(&self, pending: Arc<PendingStreams>) -> ShareResolveOutcome {
        let r = &self.request;
        self.engine
            .clone()
            .with_proxy(pending)
            .resolve_share(
                r.pan,
                &r.share_url,
                r.file_id.as_deref(),
                r.cursor.as_deref(),
                self.cancel.clone(),
            )
            .await
    }

    fn options(&self, id: u64, quality: String) -> ProxyStreamOptions {
        let file = self.clone();
        ProxyStreamOptions {
            request_id: Some(id.to_string()),
            refresh_callback: Some(Arc::new(move || {
                let file = file.clone();
                let quality = quality.clone();
                Box::pin(async move {
                    if file.cancel.is_cancelled()
                        || file
                            .engine
                            .credentials()
                            .load(file.request.pan)?
                            .account_ref
                            != file.account
                    {
                        return Err(cancelled());
                    }
                    let pending = Arc::new(PendingStreams::default());
                    let ShareResolveOutcome::Media { play } = file.fetch(pending.clone()).await
                    else {
                        return Err(unavailable());
                    };
                    let stream = play
                        .streams
                        .iter()
                        .find(|s| s.quality == quality)
                        .ok_or_else(unavailable)?;
                    let spec = pending.take(&stream.url, stream.format.as_deref())?;
                    Ok(ProxyRefreshTarget {
                        upstream_url: spec.upstream_url,
                        headers: spec.headers,
                    })
                })
            })),
        }
    }
}

pub(crate) async fn resolve(
    engine: &PanEngine,
    proxy: &SharedProxy,
    request: PanResolveRequest,
    id: u64,
    cancel: CancellationToken,
    resume: bool,
) -> ShareResolveOutcome {
    let pan = request.pan;
    let failure = |error: IrisError| ShareResolveOutcome::Error {
        pan,
        error_code: error.code,
        message: error.message,
    };
    let account = match engine.credentials().load(pan) {
        Ok(account) => account.account_ref,
        Err(error) => return failure(error),
    };
    let mut file = FileRequest {
        engine: engine.clone(),
        request,
        cancel,
        account,
    };
    let pending = Arc::new(PendingStreams::default());
    let outcome = file.fetch(pending.clone()).await;
    if resume
        && file.request.file_id.is_some()
        && matches!(
            outcome,
            ShareResolveOutcome::Error {
                error_code: ErrorCode::ShareInvalid | ErrorCode::InvalidInput,
                ..
            }
        )
    {
        file.request.file_id = None;
        if let Some(mut token) = iris_pan::driver::decode_pan_token(&file.request.share_url) {
            token.fid = None;
            file.request.share_url = iris_pan::driver::encode_pan_token(&token);
        }
        return match file.fetch(pending).await {
            choices @ ShareResolveOutcome::Files { .. } => choices,
            _ => outcome,
        };
    }
    let ShareResolveOutcome::Media { mut play } = outcome else {
        return outcome;
    };
    for stream in &mut play.streams {
        if file.cancel.is_cancelled() {
            return failure(cancelled());
        }
        let mut spec = match pending.take(&stream.url, stream.format.as_deref()) {
            Ok(spec) => spec,
            Err(error) => return failure(error),
        };
        spec.request_id = id;
        let options = file.options(id, stream.quality.clone());
        let handle = match proxy.register_stream_with_options(spec, options).await {
            Ok(handle) => handle,
            Err(error) => return failure(error),
        };
        stream.url = handle.engine_uri;
        let proxy = Arc::downgrade(proxy);
        let cancel = file.cancel.clone();
        tokio::spawn(async move {
            cancel.cancelled().await;
            if let Some(proxy) = proxy.upgrade() {
                let _ = proxy.release_stream(&handle.task_id).await;
            }
        });
    }
    let Some(first) = play.streams.first() else {
        return failure(unavailable());
    };
    play.url.clone_from(&first.url);
    ShareResolveOutcome::Media { play }
}

#[cfg(test)]
mod tests {
    use super::*;
    use iris_model::{MemorySecureStore, PanId};
    use iris_net::MockHttpFetcher;
    use iris_pan::{PanCredentials, PanTempCopyManager};

    #[tokio::test]
    async fn options_use_playback_request_and_cancel_with_attempt() {
        let file = FileRequest {
            engine: PanEngine::new(
                Arc::new(MockHttpFetcher::new()),
                PanCredentials::new(Arc::new(MemorySecureStore::default())),
                PanTempCopyManager::default(),
            ),
            request: PanResolveRequest {
                pan: PanId::Quark,
                share_url: iris_source_pack::fixture_pack::SHARE.into(),
                file_id: Some("42".into()),
                cursor: None,
            },
            cancel: CancellationToken::new(),
            account: None,
        };
        let options = file.options(123, "original".into());
        assert_eq!(options.request_id.as_deref(), Some("123"));
        let renew = options.refresh_callback.unwrap();
        file.cancel.cancel();
        assert!(matches!(renew().await, Err(error) if error.code == ErrorCode::Cancelled));
    }
}
