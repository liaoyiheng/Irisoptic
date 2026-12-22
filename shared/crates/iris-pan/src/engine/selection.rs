use sha2::{Digest, Sha256};
use std::{
    collections::{BTreeMap, HashMap, HashSet, VecDeque},
    sync::Arc,
};

use iris_model::{
    CancellationToken, ErrorCode, HttpRequest, IrisError, MediaFormatHint, PanId, ProxyStreamKind,
    ProxyStreamSpec, ShareFileItem, ShareResolveOutcome, SourcePlayResult, SourcePlayStream,
};
use parking_lot::Mutex;
use tokio::sync::Mutex as AsyncMutex;
use uuid::Uuid;

use crate::{
    cleanup::{CopyKey, CopyLease, Transfer},
    credentials::AccountCredentials,
    detect::detect_share,
    driver::{PanDriver, PanEpisodeToken, PanShareFile, PanShareRef},
};

use super::{PanEngine, cancelled, pan_error};

pub struct PanSelection {
    engine: Arc<PanEngine>,
    cancel: CancellationToken,
    id: Uuid,
    resolved: AsyncMutex<HashMap<(ShareTarget, Option<String>), ResolvedFile>>,
    uncertain_transfers: Mutex<HashSet<String>>,
}

#[derive(Clone, Hash, PartialEq, Eq)]
struct ShareTarget {
    pan: PanId,
    share: String,
    passcode: Option<String>,
    file: String,
}

struct ResolvedFile {
    play: SourcePlayResult,
    copy: Option<CopyLease>,
    proxy_tasks: Vec<String>,
}

impl PanSelection {
    pub(super) fn new(engine: Arc<PanEngine>, cancel: CancellationToken) -> Self {
        Self {
            engine,
            cancel,
            id: Uuid::new_v4(),
            resolved: AsyncMutex::default(),
            uncertain_transfers: Mutex::default(),
        }
    }

    pub async fn resolve_detected(&self, raw: &str) -> Option<ShareResolveOutcome> {
        let target = detect_share(raw)?;
        Some(self.resolve_share(target.pan_id, raw, None, None).await)
    }

    pub async fn resolve_share(
        &self,
        pan: PanId,
        share_url: &str,
        file_id: Option<&str>,
        cursor: Option<&str>,
    ) -> ShareResolveOutcome {
        match self.resolve(pan, share_url, file_id, cursor).await {
            Ok(result) => result,
            Err(error) => ShareResolveOutcome::Error {
                error_code: error.code,
                pan,
                message: error.message,
            },
        }
    }

    pub async fn resolve_share_for_call(
        &self,
        pan: PanId,
        url: &str,
        file: Option<&str>,
        cursor: Option<&str>,
        cancel: CancellationToken,
    ) -> ShareResolveOutcome {
        tokio::select! {
            biased;
            _ = cancel.cancelled() => ShareResolveOutcome::Error { error_code: ErrorCode::Cancelled, pan, message: cancelled().message },
            outcome = self.resolve_share(pan, url, file, cursor) => outcome,
        }
    }

    pub fn lease_for_cast(&self, id: &CopyKey) -> Option<CopyLease> {
        self.engine.ledger.lease(id)
    }

    pub async fn temporary_copy_keys(&self) -> Vec<CopyKey> {
        self.resolved
            .lock()
            .await
            .values()
            .filter_map(|result| result.copy.as_ref().map(|lease| lease.key().clone()))
            .collect()
    }

    pub async fn close(&self) {
        self.cancel.cancel();
        let results = std::mem::take(&mut *self.resolved.lock().await);
        if let Some(proxy) = &self.engine.proxy {
            release_results(proxy.as_ref(), results.into_values()).await;
        }
    }

    async fn resolve(
        &self,
        pan: PanId,
        share_url: &str,
        file_id: Option<&str>,
        cursor: Option<&str>,
    ) -> Result<ShareResolveOutcome, IrisError> {
        if self.cancel.is_cancelled() {
            return Err(cancelled());
        }
        let info = detect_share(share_url)
            .filter(|info| info.pan_id == pan)
            .ok_or_else(|| IrisError::invalid_input("网盘分享与请求网盘不一致"))?;
        if file_id
            .zip(info.file_id.as_deref())
            .is_some_and(|(selected, token)| selected != token)
        {
            return Err(IrisError::invalid_input("分享令牌与所选文件不一致"));
        }
        let share = PanShareRef {
            pan: native_id(pan),
            share_id: info.share_id,
            pwd: info.passcode,
            raw_url: info.raw_url,
        };
        let account = self.engine.credentials.load(pan)?;
        let driver = self.engine.driver(pan)?;
        let Some(file) = file_id.or(info.file_id.as_deref()) else {
            return self.list_files(driver, pan, &share, &account, cursor).await;
        };
        let target = ShareTarget {
            pan,
            share: share.share_id.clone(),
            passcode: share.pwd.clone(),
            file: file.to_owned(),
        };
        let mut resolved = tokio::select! {
            biased;
            _ = self.cancel.cancelled() => return Err(cancelled()),
            resolved = self.resolved.lock() => resolved,
        };
        let cache_key = (target, account.account_ref.clone());
        if let Some(result) = resolved.get(&cache_key) {
            self.engine
                .finish_request(pan, &account, None, &self.cancel)?;
            return Ok(ShareResolveOutcome::Media {
                play: result.play.clone(),
            });
        }
        let result = self
            .resolve_file(driver, pan, &share, &account, file, cursor)
            .await?;
        let play = result.play.clone();
        resolved.insert(cache_key, result);
        Ok(ShareResolveOutcome::Media { play })
    }

    async fn list_files(
        &self,
        driver: &dyn PanDriver,
        pan: PanId,
        share: &PanShareRef,
        account: &AccountCredentials,
        cursor: Option<&str>,
    ) -> Result<ShareResolveOutcome, IrisError> {
        let ctx = self.engine.context(account, self.cancel.clone());
        let listed = driver
            .expand_share(&ctx, share, cursor)
            .await
            .map_err(pan_error)?;
        self.engine
            .finish_request(pan, account, listed.updated_creds, &self.cancel)?;
        let items = listed
            .files
            .into_iter()
            .filter(|file| !file.is_dir)
            .map(|file| ShareFileItem {
                file_id: file.fid,
                name: file.name,
            })
            .collect();
        Ok(ShareResolveOutcome::Files {
            items,
            next_cursor: listed.next_cursor,
        })
    }

    async fn resolve_file(
        &self,
        driver: &dyn PanDriver,
        pan: PanId,
        share: &PanShareRef,
        account: &AccountCredentials,
        file_id: &str,
        cursor: Option<&str>,
    ) -> Result<ResolvedFile, IrisError> {
        let current = self.engine.credentials.load(pan)?;
        if current.account_ref != account.account_ref {
            return Err(cancelled());
        }
        let (current, file) = self
            .locate_file(driver, pan, share, current, file_id, cursor)
            .await?;
        let mut ctx = self.engine.context(&current, self.cancel.clone());
        let lease = Mutex::new(None);
        let request_key = transfer_key(self.id, &share.share_id, file_id);
        ctx.transfer = current.account_ref.as_deref().map(|account| Transfer {
            ledger: &self.engine.ledger,
            pan,
            account,
            request: &request_key,
            file: file_id,
            lease: &lease,
            uncertain: &self.uncertain_transfers,
        });
        let token = episode_token(share, file);
        let result = match driver.resolve_file(&ctx, &token).await {
            Err(error @ crate::driver::PanError::QuotaFull { .. })
                if current.account_ref.is_some()
                    && error.message() != crate::drivers::VIP_QUOTA =>
            {
                let removed = self
                    .engine
                    .clean_account_copies(pan, &current, self.cancel.clone())
                    .await?;
                if removed == 0 {
                    return Err(pan_error(error));
                }
                driver.resolve_file(&ctx, &token).await.map_err(pan_error)?
            }
            result => result.map_err(pan_error)?,
        };
        self.engine
            .finish_request(pan, &current, result.updated_creds, &self.cancel)?;
        let (play, proxy_tasks) = self.play_result(result.streams).await?;
        let resolved = ResolvedFile {
            play,
            copy: lease.into_inner(),
            proxy_tasks,
        };
        if self.cancel.is_cancelled() {
            if let Some(proxy) = &self.engine.proxy {
                release_results(proxy.as_ref(), [resolved]).await;
            }
            return Err(cancelled());
        }
        Ok(resolved)
    }

    async fn locate_file(
        &self,
        driver: &dyn PanDriver,
        pan: PanId,
        share: &PanShareRef,
        mut account: AccountCredentials,
        file_id: &str,
        cursor: Option<&str>,
    ) -> Result<(AccountCredentials, PanShareFile), IrisError> {
        let mut pages = VecDeque::from([cursor.map(str::to_owned)]);
        let mut visited = HashSet::new();
        while let Some(cursor) = pages.pop_front() {
            if !visited.insert(cursor.clone()) {
                continue;
            }
            if visited.len() > 50 {
                break;
            }
            let ctx = self.engine.context(&account, self.cancel.clone());
            let listed = driver
                .expand_share(&ctx, share, cursor.as_deref())
                .await
                .map_err(pan_error)?;
            let account_ref = account.account_ref.clone();
            self.engine
                .finish_request(pan, &account, listed.updated_creds, &self.cancel)?;
            account = self.engine.credentials.load(pan)?;
            if account_ref != account.account_ref {
                return Err(cancelled());
            }
            if let Some(next) = listed.next_cursor {
                pages.push_front(Some(next));
            }
            for file in listed.files {
                if file.is_dir {
                    pages.push_back(Some(file.fid));
                } else if file.fid == file_id {
                    return Ok((account, file));
                }
            }
        }
        Err(IrisError::new(
            ErrorCode::ShareInvalid,
            "分享中找不到所选文件",
        ))
    }

    async fn play_result(
        &self,
        streams: Vec<crate::driver::PanResolvedStream>,
    ) -> Result<(SourcePlayResult, Vec<String>), IrisError> {
        let mut options = Vec::new();
        let mut tasks = Vec::new();
        for stream in streams.into_iter().take(8) {
            let Some(url) = HttpRequest::get(&stream.url).resolved_url().ok() else {
                continue;
            };
            let format = stream
                .format
                .as_deref()
                .and_then(|value| {
                    serde_json::from_value(serde_json::Value::String(value.into())).ok()
                })
                .unwrap_or(MediaFormatHint::Auto);
            let engine_uri = if stream.needs_proxy || !stream.headers.is_empty() {
                let Some(proxy) = &self.engine.proxy else {
                    continue;
                };
                let spec =
                    pan_stream_spec(url, stream.headers, format, stream.ttl_seconds, self.id);
                match proxy.register_stream(spec).await {
                    Ok(handle) => {
                        tasks.push(handle.task_id);
                        handle.engine_uri
                    }
                    Err(error) => {
                        tracing::warn!(code = error.as_wire_code(), "网盘媒体任务注册失败");
                        continue;
                    }
                }
            } else {
                url.to_string()
            };
            options.push(SourcePlayStream {
                quality: stream.quality,
                label: stream.label,
                url: engine_uri,
                format: stream.format,
                needs_header: false, // Proxy already owns upstream headers.
                adaptive: stream.adaptive,
            });
        }
        let first = options
            .first()
            .ok_or_else(|| IrisError::new(ErrorCode::SiteUnavailable, "没有可用的网盘媒体地址"))?;
        Ok((
            SourcePlayResult {
                parse: 0,
                url: first.url.clone(),
                format: first.format.clone(),
                needs_proxy: false,
                header: BTreeMap::new(),
                streams: options,
            },
            tasks,
        ))
    }
}

fn pan_stream_spec(
    url: url::Url,
    headers: Vec<crate::driver::HeaderEntry>,
    format_hint: MediaFormatHint,
    ttl_seconds: u64,
    id: Uuid,
) -> ProxyStreamSpec {
    ProxyStreamSpec {
        allowed_domains: iris_model::source_redirect_allowed_domains(&url, true),
        upstream_url: url.into(),
        headers: headers
            .into_iter()
            .map(|entry| (entry.name, entry.value))
            .collect(),
        kind: ProxyStreamKind::Pan,
        format_hint,
        ttl_ms: ttl_seconds.saturating_mul(1000),
        request_id: id.as_u64_pair().0,
    }
}

#[test]
fn pan_proxy_specs_allow_only_the_providers_cdn_group() {
    for (host, cdn) in [
        ("pan.baidu.com", "*.baidupcs.com"),
        ("drive-pc.quark.cn", "*.quark.cn"),
        ("drive.uc.cn", "*.uc.cn"),
        ("115.com", "*.115cdn.net"),
        ("www.alipan.com", "*.aliyundrive.net"),
        ("cloud.189.cn", "*.ctyunxs.cn"),
        ("www.123pan.com", "*.cjjd19.com"),
        ("yun.139.com", "*.139.com"),
        ("pan.xunlei.com", "*.xunlei.com"),
    ] {
        let url = url::Url::parse(&format!("https://{host}/media")).unwrap();
        let spec = pan_stream_spec(url, Vec::new(), MediaFormatHint::Auto, 45, Uuid::nil());
        assert!(
            spec.allowed_domains.iter().any(|domain| domain == cdn),
            "{host}"
        );
        assert_eq!(
            spec.allowed_domains.iter().any(|d| d == "*.baidupcs.com"),
            host == "pan.baidu.com"
        );
    }
}

impl Drop for PanSelection {
    fn drop(&mut self) {
        self.cancel.cancel();
        let results = std::mem::take(self.resolved.get_mut());
        if !results.is_empty()
            && let Some(proxy) = self.engine.proxy.clone()
            && let Ok(runtime) = tokio::runtime::Handle::try_current()
        {
            runtime.spawn(async move {
                release_results(proxy.as_ref(), results.into_values()).await;
            });
        }
    }
}

async fn release_results(
    proxy: &dyn iris_model::ProxyRegistryPort,
    results: impl IntoIterator<Item = ResolvedFile>,
) {
    for result in results {
        for id in &result.proxy_tasks {
            if let Err(error) = proxy.release_stream(id).await {
                tracing::warn!(code = error.as_wire_code(), "网盘媒体任务释放失败");
            }
        }
    }
}

fn transfer_key(id: Uuid, share_id: &str, file: &str) -> String {
    let mut hash = Sha256::new();
    hash.update(id.as_bytes());
    hash.update((share_id.len() as u64).to_be_bytes());
    hash.update(share_id.as_bytes());
    hash.update(file.as_bytes());
    hex::encode(hash.finalize())
}

fn episode_token(share: &PanShareRef, file: PanShareFile) -> PanEpisodeToken {
    PanEpisodeToken {
        pan: share.pan.clone(),
        share_id: share.share_id.clone(),
        pwd: share.pwd.clone(),
        fid: Some(file.fid),
        name: Some(file.name),
        size: file.size,
        fid_token: file.fid_token,
        pdir_fid: file.pdir_fid,
        extra: file.extra,
    }
}

fn native_id(pan: PanId) -> String {
    let id = pan.as_str();
    if id.starts_with(|c: char| c.is_ascii_digit()) {
        format!("p{id}")
    } else {
        id.into()
    }
}
