mod rollback;
mod management;
#[cfg(test)]
mod rollback_tests;
#[cfg(test)]
mod fast_status_tests;

use std::{path::PathBuf, sync::Arc, time::Duration};

use iris_model::{
    CancellationToken, ErrorCode, HttpFetcher, HttpRequest, HttpResponse, IrisError, MediaKey,
    ProxyRegistryPort, RankedSearchHit, SearchOutcome, SiteSearchEvent, SourceSite,
};
use iris_source_pack::{
    ActivePack, InstallOutcome, SearchCoordinator, SearchHandle, SourcePackManager,
    fixture_pack::{FixturePack, SUBSCRIPTION},
    runtime::RuntimeHost,
};
use iris_store::SiteOverride;
use parking_lot::Mutex;
use serde::Deserialize;
use serde_json::{Value, json};
use tokio::sync::{Mutex as AsyncMutex, MutexGuard, watch};

use crate::{
    IrisCore, field,
    subscriptions::{SearchDelivery, SearchOutcomes, record_completed, site_event},
    unknown_method,
};

type Warmup = watch::Receiver<Result<(), IrisError>>;

pub(crate) struct SourcePacks {
    root: PathBuf,
    fingerprint_key: Vec<u8>,
    manager: Arc<AsyncMutex<SourcePackManager>>,
    warmup: Arc<Mutex<Option<Warmup>>>,
    host: RuntimeHost,
    http: Arc<dyn HttpFetcher>,
    preview: bool,
    search: SearchCoordinator,
    pending: Mutex<Option<PendingContinuation>>,
    active_search: Arc<Mutex<Option<(u64, CancellationToken)>>>,
    completed_search: Arc<AsyncMutex<Option<SearchHandle>>>,
    pub(crate) finished_outcomes: SearchOutcomes,
}

#[derive(Clone)]
pub(crate) enum PendingContinuation {
    SearchAfterPackInstall(SearchParams),
    ExpandShare(MediaKey),
    PlaySelectedFile(crate::vod::VodTarget),
}

#[derive(Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub(crate) struct SearchParams {
    query: String,
    site_keys: Option<Vec<String>>,
}

struct PackFetcher {
    upstream: Arc<dyn HttpFetcher>,
    fixture: FixturePack,
}

#[async_trait::async_trait]
impl HttpFetcher for PackFetcher {
    async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
        if request.resolved_url()?.host_str() == Some("fixture.example.invalid") {
            self.fixture.send(request).await
        } else {
            self.upstream.send(request).await
        }
    }
}

impl SourcePacks {
    pub(crate) fn new(
        root: PathBuf,
        fingerprint_key: Vec<u8>,
        http: Arc<dyn HttpFetcher>,
        proxy: Arc<dyn ProxyRegistryPort>,
        mut host: RuntimeHost,
        preview: bool,
    ) -> Self {
        host.http = Some(http.clone());
        host.proxy = Some(proxy);
        let http = Arc::new(PackFetcher {
            upstream: http,
            fixture: FixturePack::default(),
        });
        let manager =
            SourcePackManager::new(&root, fingerprint_key.clone(), http.clone(), host.clone());
        Self {
            root,
            fingerprint_key,
            manager: Arc::new(AsyncMutex::new(manager)),
            warmup: Arc::default(),
            host,
            http,
            preview,
            search: SearchCoordinator::new(128, Duration::from_secs(30)),
            pending: Mutex::default(),
            active_search: Arc::default(),
            completed_search: Arc::default(),
            finished_outcomes: SearchOutcomes::default(),
        }
    }

    pub(crate) fn cancel(&self, request_id: u64) {
        if let Some((id, cancel)) = &*self.active_search.lock()
            && *id == request_id
        {
            cancel.cancel();
        }
    }

    pub(crate) async fn active(&self) -> Result<Option<Arc<ActivePack>>, IrisError> {
        let manager = self.runtime_manager().await?;
        self.active_with(&manager).await
    }

    async fn active_with(
        &self,
        manager: &SourcePackManager,
    ) -> Result<Option<Arc<ActivePack>>, IrisError> {
        if let Some(pack) = manager.active() {
            return Ok(Some(pack));
        }
        let cancel = CancellationToken::new();
        let recovered = manager.recover(cancel.clone()).await?;
        if recovered.is_some() || !self.preview {
            return Ok(recovered);
        }
        if tokio::fs::try_exists(self.root.join("preview-disabled"))
            .await
            .unwrap_or(false)
        {
            return Ok(None);
        }
        manager
            .install(SUBSCRIPTION, cancel)
            .await
            .map(|result| Some(installed(result).0))
    }

    fn new_manager(&self) -> SourcePackManager {
        SourcePackManager::new(
            &self.root, self.fingerprint_key.clone(), self.http.clone(), self.host.clone(),
        )
    }

    pub fn has_registered_pack_fast(&self) -> Result<bool, IrisError> {
        let registered = match self.manager.try_lock() {
            Ok(manager) => manager.has_registered_pack_fast()?,
            Err(_) => self.new_manager().has_registered_pack_fast()?,
        };
        Ok(registered || (self.preview && !self.root.join("preview-disabled").exists()))
    }

    pub(super) fn prewarm(&self) {
        let Ok(handle) = tokio::runtime::Handle::try_current() else {
            return;
        };
        let Ok(manager) = self.manager.clone().try_lock_owned() else {
            return;
        };
        if self.warmup.lock().is_some() || manager.active().is_some()
            || !matches!(manager.has_registered_pack_fast(), Ok(true))
        {
            return;
        }
        // Reserve the manager before scheduling so even the first RPC joins this recovery.
        let (done, waiting) = watch::channel(Ok(()));
        let warmup = self.warmup.clone();
        *warmup.lock() = Some(waiting);
        tokio::spawn(async move {
            tokio::task::yield_now().await;
            let result = tokio::task::spawn_blocking(move || {
                handle.block_on(manager.recover(CancellationToken::new())).map(|_| ())
            })
            .await
            .unwrap_or_else(|_| Err(crate::internal_error()));
            warmup.lock().take();
            let _ = done.send(result);
        });
    }

    async fn runtime_manager(&self) -> Result<MutexGuard<'_, SourcePackManager>, IrisError> {
        let warmup = self.warmup.lock().clone();
        if let Some(mut result) = warmup
            && result.changed().await.is_ok()
        {
            result.borrow().clone()?;
        }
        Ok(self.manager.lock().await)
    }

    async fn uninstall(&self) -> Result<(), IrisError> {
        let mut manager = self.manager.lock().await;
        if self.preview {
            tokio::fs::create_dir_all(&self.root)
                .await
                .map_err(pack_storage)?;
            tokio::fs::write(self.root.join("preview-disabled"), b"")
                .await
                .map_err(pack_storage)?;
        }
        // A missing pointer would restore the previous active entry from packs.json.
        if tokio::fs::try_exists(&self.root).await.map_err(pack_storage)? {
            tokio::fs::write(self.root.join("active.json"), b"null").await.map_err(pack_storage)?;
        }
        *manager = self.new_manager();
        if let Some((_, cancel)) = self.active_search.lock().take() {
            cancel.cancel();
        }
        self.completed_search.lock().await.take();
        Ok(())
    }
}

impl IrisCore {
    async fn pack_manager_for_install(&self) -> tokio::sync::MutexGuard<'_, SourcePackManager> {
        let mut manager = self.packs.manager.lock().await;
        let store = self.store.clone();
        manager.set_config_id_resolver(Arc::new(move |pack_id| store.find_vod_pack_config_id(pack_id)));
        manager
    }

    pub(crate) async fn source_pack_call(
        &self,
        method: &str,
        params: &Value,
    ) -> Result<Value, IrisError> {
        if method == "sources.search" {
            return self.sources_search(params).await;
        }
        if matches!(method, "source_pack.retry_site_search" | "sources.retry_site") {
            let request_id = field::<u64>(params, "requestId")?;
            let site_key = field::<String>(params, "siteKey")?;
            return self.retry_site(request_id, &site_key).await;
        }
        if method.starts_with("sources.") {
            return self.sources_management_call(method, params).await;
        }
        match method {
            "source_pack.status" => match self.packs.active().await? {
                Some(pack) => self.pack_status(&pack),
                None => Ok(
                    json!({"installed":false,"siteCount":0,"sites":[],"subscriptionUrl":null,"canCheckUpdate":false}),
                ),
            },
            "source_pack.install_or_update" | "source_pack.check_update" => {
                let check = method == "source_pack.check_update";
                let supplied = params.get("subscriptionUrl").and_then(Value::as_str);
                if !check && let Some(url) = supplied.map(str::trim).filter(|s| !s.is_empty()) {
                    return self.install_pack(url, false).await;
                }
                let pack = self.packs.active().await?;
                let url = pack.as_ref().and_then(|p| p.subscription_url.as_deref());
                match url.filter(|u| !u.is_empty() && *u != SUBSCRIPTION) {
                    Some(url) => self.install_pack(url, false).await,
                    None if !check => Err(IrisError::invalid_input("请输入源包订阅地址")),
                    None if pack.is_none() => Err(pack_required()),
                    None => Err(IrisError::new(
                        ErrorCode::NotConfigured,
                        "当前源包未记录订阅地址，请先输入一次订阅地址",
                    )),
                }
            }
            "source_pack.install_fixture" => self.install_pack(SUBSCRIPTION, true).await,
            "source_pack.rollback" => {
                let pack = self.packs.rollback().await?;
                Ok(json!({"status":self.pack_status(&pack)?,"rolledBack":true}))
            }
            "source_pack.uninstall" => {
                self.packs.uninstall().await?;
                Ok(json!({"installed":false}))
            }
            "source_pack.list_sites" => {
                let pack = self.packs.active().await?;
                let sites = pack
                    .map(|pack| self.pack_sites(&pack))
                    .transpose()?
                    .unwrap_or_default();
                Ok(json!({"sites":sites}))
            }
            "source_pack.set_site_enabled" => self.set_site_enabled(params).await,
            "source_pack.search_sync" => self.sources_search(params).await,
            "source_pack.site_detail" => self.source_detail_call(&field(params, "mediaKey")?, field::<Option<String>>(params,"sharePassword")?.as_deref()).await,
            "source_pack.resolve_episode" => {
                self.resolve_with_password(
                    serde_json::from_value(params.clone())
                        .map_err(|_| IrisError::invalid_input("Invalid VOD target"))?,
                    None, field::<Option<String>>(params,"sharePassword")?.as_deref(),
                )
                .await
            }
            _ => Err(unknown_method()),
        }
    }

    async fn set_site_enabled(&self, params: &Value) -> Result<Value, IrisError> {
        let config_id = field(params, "configId")?;
        let site_key = field(params, "siteKey")?;
        let pack = self.packs.active().await?.ok_or_else(pack_required)?;
        if pack.identity.config_id != config_id
            || !pack.sites.iter().any(|site| site.key == site_key)
        {
            return Err(IrisError::invalid_input("Unknown source site"));
        }
        self.store.set_site_override(&SiteOverride {
            config_id,
            site_key,
            enabled: field(params, "enabled")?,
            searchable: None,
            quick_search: None,
        })?;
        Ok(json!({"saved":true}))
    }

    pub(crate) fn pack_sites(&self, pack: &ActivePack) -> Result<Vec<SourceSite>, IrisError> {
        let overrides = self.store.list_site_overrides(&pack.identity.config_id)?;
        let mut sites = pack.sites.to_vec();
        for site in &mut sites {
            if let Some(settings) = overrides
                .iter()
                .find(|settings| settings.site_key == site.key)
            {
                site.iris_meta.enabled = settings.enabled;
                site.searchable = settings.searchable.unwrap_or(site.searchable);
                site.quick_search = settings.quick_search.unwrap_or(site.quick_search);
            }
        }
        Ok(sites)
    }

    pub async fn start_source_search_stream(&self, params_json: &str) -> Result<u64, IrisError> {
        let value = serde_json::from_str(params_json)
            .map_err(|_| IrisError::invalid_input("Invalid source search parameters"))?;
        self.launch_search(parse_search(value)?).await
    }

    pub fn cancel_request(&self, request_id: u64) {
        self.packs.cancel(request_id);
    }

    async fn launch_search(&self, params: SearchParams) -> Result<u64, IrisError> {
        let (handle, cancel) = self.submit_search(&params).await?;
        Ok(self.spawn_search(handle, cancel))
    }

    fn spawn_search(&self, handle: SearchHandle, cancel: CancellationToken) -> u64 {
        let request_id = handle.request_id();
        tokio::spawn(self.collect_search(handle, cancel, false));
        request_id
    }

    async fn submit_search(
        &self,
        params: &SearchParams,
    ) -> Result<(SearchHandle, CancellationToken), IrisError> {
        let manager = self.packs.runtime_manager().await?;
        let Some(pack) = self.packs.active_with(&manager).await? else {
            *self.packs.pending.lock() =
                Some(PendingContinuation::SearchAfterPackInstall(params.clone()));
            return Err(pack_required());
        };
        self.submit_with_pack(params, pack)
    }

    fn submit_with_pack(
        &self,
        params: &SearchParams,
        pack: Arc<ActivePack>,
    ) -> Result<(SearchHandle, CancellationToken), IrisError> {
        let mut sites = self.pack_sites(&pack)?;
        if let Some(keys) = &params.site_keys {
            sites.retain(|site| keys.contains(&site.key));
        }
        let mut active = self.packs.active_search.lock();
        let handle = self.packs.search.submit_with_adapter(
            pack.identity.clone(),
            &sites,
            pack,
            params.query.clone(),
            false,
        );
        let cancel = CancellationToken::new();
        if let Some((_, previous)) = active.replace((handle.request_id(), cancel.clone())) {
            previous.cancel();
        }
        Ok((handle, cancel))
    }

    fn collect_search(
        &self,
        handle: SearchHandle,
        cancel: CancellationToken,
        include_hits: bool,
    ) -> impl Future<Output = (Vec<Value>, Vec<RankedSearchHit>, SearchOutcome)> + Send + 'static + use<>
    {
        SearchDelivery {
            events: self.events.clone(),
            completed: self.packs.completed_search.clone(),
            active: self.packs.active_search.clone(),
            outcomes: self.packs.finished_outcomes.clone(),
        }
        .collect(handle, cancel, include_hits)
    }

    async fn retry_site(&self, request_id: u64, site_key: &str) -> Result<Value, IrisError> {
        let cancel = CancellationToken::new();
        let mut handle = {
            // Let rollback and uninstall cancel a retry while it owns the handle.
            let _manager = self.packs.manager.lock().await;
            let mut completed = self.packs.completed_search.lock().await;
            let mut active = self.packs.active_search.lock();
            if active.as_ref().is_some_and(|(id, token)| {
                *id == request_id && !token.is_cancelled()
            }) && self.packs.search.retry_site(request_id, site_key)
            {
                return Ok(json!({"requestId":request_id,"siteKey":site_key,"scheduled":true}));
            }
            if !completed.as_ref().is_some_and(|handle| {
                handle.request_id() == request_id && handle.retry_site(site_key)
            }) {
                return Err(IrisError::invalid_input(
                    "Source search is no longer retryable",
                ));
            }
            *active = Some((request_id, cancel.clone()));
            completed.take().expect("validated search handle")
        };
        let result = loop {
            let Some(event) = cancel.run_until_cancelled(handle.recv()).await.flatten() else {
                break Err(IrisError::new(
                    ErrorCode::Cancelled,
                    "Source search superseded",
                ));
            };
            if matches!(&event, SiteSearchEvent::SiteFinished { site_key: site, .. } if site == site_key)
            {
                break site_event(event).map(|event| json!({"event":event}));
            }
        };
        record_completed(
            &self.packs.completed_search,
            &self.packs.active_search,
            handle,
            true,
        )
        .await;
        result
    }
}

fn update_status_value(status: iris_source_pack::UpdateStatus) -> Value {
    match status {
        iris_source_pack::UpdateStatus::UpToDate => json!({"state":"upToDate"}),
        iris_source_pack::UpdateStatus::UpdateAvailable { version } => json!({"state":"updateAvailable","version":version}),
        iris_source_pack::UpdateStatus::Updated { previous_version, new_version } => json!({"state":"updated","previousVersion":previous_version,"newVersion":new_version}),
        iris_source_pack::UpdateStatus::SkippedLocal => json!({"state":"skippedLocal"}),
        iris_source_pack::UpdateStatus::Failed { .. } => json!({"state":"failed","message":"源包更新检查或试启失败"}),
    }
}

fn parse_search(value: Value) -> Result<SearchParams, IrisError> {
    let params: SearchParams = serde_json::from_value(value)
        .map_err(|_| IrisError::invalid_input("Invalid source search parameters"))?;
    if params.query.trim().is_empty() {
        return Err(IrisError::invalid_input("Source search requires a title"));
    }
    Ok(params)
}

fn installed(outcome: InstallOutcome) -> (Arc<ActivePack>, bool) {
    match outcome {
        InstallOutcome::Installed(pack) => (pack, false),
        InstallOutcome::NotModified(pack) => (pack, true),
    }
}

fn pack_storage(_: std::io::Error) -> IrisError {
    IrisError::new(ErrorCode::Storage, "Cannot update installed source pack")
}

pub(crate) fn pack_required() -> IrisError {
    IrisError::new(
        ErrorCode::NotConfigured,
        "Install a source pack before searching",
    )
}
