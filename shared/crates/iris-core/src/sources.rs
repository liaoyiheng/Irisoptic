mod rollback;
#[cfg(test)]
mod rollback_tests;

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
use tokio::sync::Mutex as AsyncMutex;

use crate::{
    IrisCore, field,
    subscriptions::{SearchOutcomes, publish_search_outcome, site_event},
    unknown_method,
};

pub(crate) struct SourcePacks {
    root: PathBuf,
    fingerprint_key: Vec<u8>,
    manager: AsyncMutex<SourcePackManager>,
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
            manager: AsyncMutex::new(manager),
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
        let manager = self.manager.lock().await;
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

    pub(crate) async fn status(&self) -> Result<bool, IrisError> {
        Ok(self.active().await?.is_some())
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
        match tokio::fs::remove_file(self.root.join("active.json")).await {
            Ok(()) => (),
            Err(error) if error.kind() == std::io::ErrorKind::NotFound => (),
            Err(error) => return Err(pack_storage(error)),
        }
        *manager = SourcePackManager::new(
            &self.root,
            self.fingerprint_key.clone(),
            self.http.clone(),
            self.host.clone(),
        );
        if let Some((_, cancel)) = self.active_search.lock().take() {
            cancel.cancel();
        }
        self.completed_search.lock().await.take();
        Ok(())
    }
}

impl IrisCore {
    pub(crate) async fn source_pack_call(
        &self,
        method: &str,
        params: &Value,
    ) -> Result<Value, IrisError> {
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
            "source_pack.set_site_enabled" => {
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
            "source_pack.search_sync" => {
                let params = parse_search(params.clone())?;
                let (handle, cancel) = self.submit_search(&params).await?;
                let request_id = handle.request_id();
                let (events, hits, outcome) = self.collect_search(handle, cancel, true).await;
                Ok(
                    json!({"requestId":request_id,"rawQuery":params.query,"siteResults":events,"rankedHits":hits,"outcome":outcome}),
                )
            }
            "source_pack.retry_site_search" => {
                let request_id = field::<u64>(params, "requestId")?;
                let site_key = field::<String>(params, "siteKey")?;
                self.retry_site(request_id, &site_key).await
            }
            "source_pack.site_detail" => self.source_detail_call(&field(params, "mediaKey")?).await,
            "source_pack.resolve_episode" => {
                self.resolve_episode(
                    serde_json::from_value(params.clone())
                        .map_err(|_| IrisError::invalid_input("Invalid VOD target"))?,
                )
                .await
            }
            _ => Err(unknown_method()),
        }
    }

    async fn install_pack(&self, url: &str, fixture: bool) -> Result<Value, IrisError> {
        let manager = self.packs.manager.lock().await;
        let previous = self.packs.read_active_pointer()?;
        let (pack, unchanged) = installed(manager.install(url, CancellationToken::new()).await?);
        if !unchanged && let Some(previous) = previous {
            self.packs.save_previous_pointer(&previous)?;
        }
        let pending = self.packs.pending.lock().take();
        let mut result = json!({"status":self.pack_status(&pack)?});
        if !fixture {
            result["unchanged304"] = json!(unchanged);
            result["updated"] = json!(!unchanged);
        }
        if let Some(PendingContinuation::SearchAfterPackInstall(params)) = pending {
            let (handle, cancel) = self.submit_with_pack(&params, pack)?;
            let request_id = self.spawn_search(handle, cancel);
            result["pendingContinuation"] =
                json!({"kind":"SearchAfterPackInstall","requestId":request_id});
        } else if !fixture {
            result["pendingContinuation"] = json!({"kind":"ReturnToCatalog"});
        }
        Ok(result)
    }

    fn pack_status(&self, pack: &ActivePack) -> Result<Value, IrisError> {
        let sites = self.pack_sites(pack)?;
        let saved = pack
            .subscription_url
            .as_deref()
            .filter(|u| !u.is_empty() && *u != SUBSCRIPTION);
        Ok(
            json!({"installed":true,"packId":pack.manifest.pack_id,"name":pack.manifest.name,"version":pack.manifest.version,"configId":pack.identity.config_id,"siteCount":sites.len(),"sites":sites,"subscriptionUrl":saved,"canCheckUpdate":saved.is_some()}),
        )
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
        let manager = self.packs.manager.lock().await;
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
        mut handle: SearchHandle,
        cancel: CancellationToken,
        include_hits: bool,
    ) -> impl Future<Output = (Vec<Value>, Vec<RankedSearchHit>, SearchOutcome)> + Send + 'static + use<>
    {
        let events = self.events.clone();
        let completed = self.packs.completed_search.clone();
        let active = self.packs.active_search.clone();
        let outcomes = self.packs.finished_outcomes.clone();
        async move {
            let id = handle.request_id();
            let mut results = Vec::new();
            let outcome = loop {
                tokio::select! {
                    biased;
                    _ = cancel.cancelled() => { handle.cancel(); break SearchOutcome::Cancelled; }
                    event = handle.recv() => match event {
                        Some(SiteSearchEvent::SearchFinished { outcome, .. }) => break outcome,
                        Some(event) => if let Ok(event) = site_event(event) {
                            let _ = events.send(json!({"kind":"search_site_finished","requestId":id,"event":event}).to_string());
                            results.push(event);
                        },
                        None => break SearchOutcome::Cancelled,
                    },
                }
            };
            let hits = if include_hits {
                handle.hits()
            } else {
                Vec::new()
            };
            record_completed(&completed, &active, handle, false).await;
            publish_search_outcome(&events, &outcomes, id, &outcome);
            (results, hits, outcome)
        }
    }

    async fn retry_site(&self, request_id: u64, site_key: &str) -> Result<Value, IrisError> {
        let cancel = CancellationToken::new();
        let mut handle = {
            // Let rollback and uninstall cancel a retry while it owns the handle.
            let _manager = self.packs.manager.lock().await;
            let mut completed = self.packs.completed_search.lock().await;
            let mut active = self.packs.active_search.lock();
            if !completed.as_ref().is_some_and(|handle| {
                handle.request_id() == request_id && handle.retry_failed(Some(site_key))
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

async fn record_completed(
    completed: &AsyncMutex<Option<SearchHandle>>,
    active: &Mutex<Option<(u64, CancellationToken)>>,
    handle: SearchHandle,
    retry: bool,
) {
    let mut completed = completed.lock().await;
    let mut active = active.lock();
    if active
        .as_ref()
        .is_some_and(|(id, _)| *id == handle.request_id())
    {
        active.take();
        if !retry || (completed.is_none() && handle.is_current()) {
            *completed = Some(handle);
        }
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
