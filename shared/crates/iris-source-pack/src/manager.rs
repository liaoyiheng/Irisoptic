use std::{
    fs,
    path::{Path, PathBuf},
    sync::Arc,
    time::Duration,
};

use iris_model::{
    CancellationToken, ErrorCode, HttpFetcher, HttpRequest, HttpResponse, IrisError,
    SourcePackManifest, SourceSite, VodPackIdentity, subscription_fingerprint,
};
use parking_lot::RwLock;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use tokio::sync::Mutex;
use url::Url;

use crate::{
    manifest::{
        MAX_BUNDLE_BYTES, MAX_SITES_BYTES, PackManifest, safe_path_segment, verification,
        verify_artifacts,
    },
    runtime::{RuntimeHost, SourcePackRuntime},
};

mod management;
#[path = "manager/migration.rs"]
mod migration;
#[path = "manager/persistence.rs"]
mod persistence;
#[path = "manager/registry.rs"]
mod registry;
#[cfg(test)]
mod tests;

pub use migration::migrate_legacy_root;
pub use registry::{InstalledPackSummary, PackSource, UpdateStatus};

use persistence::{json_bytes, storage, write_file};
use registry::{Registry, entry_for_record};

const ACTIVE: &str = "active.json";
const PACK_RECORD: &str = "record.json";
const MAX_MANIFEST_DOWNLOAD_BYTES: usize = crate::manifest::MAX_MANIFEST_BYTES + 1;
/// Total deadline for a subscription manifest request.
pub const MANIFEST_TIMEOUT_MS: u64 = 30_000;
/// Total deadline for each bundle.js or sites.json download.
pub const ARTIFACT_TIMEOUT_MS: u64 = 120_000;

#[derive(Clone)]
pub struct ActivePack {
    pub identity: VodPackIdentity,
    pub manifest: SourcePackManifest,
    pub subscription_url: Option<String>,
    pub sites: Arc<[SourceSite]>,
    pub runtime: SourcePackRuntime,
}

#[derive(Clone)]
pub enum InstallOutcome {
    Installed(Arc<ActivePack>),
    NotModified(Arc<ActivePack>),
}

type ConfigIdResolver = dyn Fn(&str) -> Result<Option<String>, IrisError> + Send + Sync;

pub struct SourcePackManager {
    root: PathBuf,
    fingerprint_key: Vec<u8>,
    fetcher: Arc<dyn HttpFetcher>,
    host: RuntimeHost,
    active: RwLock<Option<Current>>,
    operation: Mutex<()>,
    config_id_resolver: Option<Arc<ConfigIdResolver>>,
}

struct Current {
    record: Record,
    pack: Arc<ActivePack>,
}

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
struct Record {
    identity: VodPackIdentity,
    manifest: SourcePackManifest,
    directory: String,
    etag: Option<String>,
    #[serde(default)]
    subscription_url: Option<String>,
}

impl SourcePackManager {
    pub fn new(
        root: impl Into<PathBuf>,
        fingerprint_key: Vec<u8>,
        fetcher: Arc<dyn HttpFetcher>,
        host: RuntimeHost,
    ) -> Self {
        Self {
            root: root.into(),
            fingerprint_key,
            fetcher,
            host,
            active: RwLock::new(None),
            operation: Mutex::new(()),
            config_id_resolver: None,
        }
    }

    pub fn active(&self) -> Option<Arc<ActivePack>> {
        self.active.read().as_ref().map(|current| current.pack.clone())
    }

    /// Registration only. Never reconcile the registry or load pack artifacts here.
    pub fn has_registered_pack_fast(&self) -> Result<bool, IrisError> {
        if self.active.read().is_some() {
            return Ok(true);
        }
        match self.read_active_pointer()? {
            Some(pointer) => Ok(pointer.is_some()),
            None => Ok(self.registered_active_record()?.is_some()),
        }
    }

    pub async fn recover(
        &self,
        cancel: CancellationToken,
    ) -> Result<Option<Arc<ActivePack>>, IrisError> {
        let _operation = self.enter(&cancel).await?;
        let pack = if self.read_active_pointer()?.is_none()
            && let Some(record) = self.registered_active_record()?
        {
            let pack = self.load_pack(&record, cancel.clone()).await?;
            persistence::publish_metadata(&self.root, vec![(ACTIVE, json_bytes(&record)?)], Some(&cancel))?;
            *self.active.write() = Some(Current { record, pack: pack.clone() });
            Some(pack)
        } else {
            self.recover_current(cancel).await?
        };
        self.repair_registry()?;
        Ok(pack)
    }

    pub async fn install(
        &self,
        subscription: &str,
        cancel: CancellationToken,
    ) -> Result<InstallOutcome, IrisError> {
        self.install_with_config_id(subscription, None, cancel).await
    }

    /// Install a subscription using the supplied config ID if the pack has no registered lineage.
    pub async fn install_with_config_id(
        &self,
        subscription: &str,
        existing_config_id: Option<&str>,
        cancel: CancellationToken,
    ) -> Result<InstallOutcome, IrisError> {
        let _operation = self.enter(&cancel).await?;
        let canonical = HttpRequest::get(subscription).resolved_url()?;
        let fingerprint = subscription_fingerprint(&self.fingerprint_key, canonical.as_str())?;
        if self.active.read().is_none()
            && let Err(error) = self.recover_current(cancel.clone()).await
        {
            if error.code == ErrorCode::Cancelled { return Err(error); }
            // A broken cache cannot supply an ETag. Allow a fully verified replacement.
            tracing::warn!(code = ?error.code, "installing without cached source pack");
        }
        let etag = self.install_etag(&fingerprint)?;
        let response = self.fetch_manifest(&canonical, etag.as_deref(), &cancel).await?;
        if response.status == 304 {
            if etag.is_some() {
                return self.reuse_active(&canonical, &cancel);
            }
            return Err(verification(
                "订阅返回 304，但当前 URL 没有可复用的已验证源包",
            ));
        }
        let (manifest, etag) = self.parse_manifest(response, &canonical)?;
        let (bundle, sites) = self.download_artifacts(&manifest, &cancel).await?;
        let registry = self.load_registry()?;
        let id = identity(
            &manifest.manifest,
            fingerprint.to_vec(),
            self.existing_config_id(&registry, &manifest.manifest.pack_id, existing_config_id)?,
        );
        let (stage, mut record) = self.stage_pack(id, manifest.manifest)?;
        record.etag = etag;
        record.subscription_url = Some(canonical.as_str().to_owned());
        let pack = self
            .publish_candidate(registry, stage, record, (&bundle.body, &sites.body), None, true, cancel)
            .await?;
        Ok(InstallOutcome::Installed(pack))
    }

    fn parse_manifest(
        &self,
        response: HttpResponse,
        canonical: &Url,
    ) -> Result<(PackManifest, Option<String>), IrisError> {
        let response = success(response, "源包清单下载失败")?;
        let base = match response.final_url.as_deref() {
            Some(final_url) => HttpRequest::get(final_url).resolved_url()?,
            None => canonical.clone(),
        };
        let manifest = PackManifest::parse(&response.body, &base, &self.host.capabilities())?;
        let etag = response.headers.get("etag")
            .and_then(|value| value.to_str().ok())
            .filter(|value| !value.is_empty())
            .map(str::to_owned);
        Ok((manifest, etag))
    }

    async fn download_artifacts(
        &self,
        manifest: &PackManifest,
        cancel: &CancellationToken,
    ) -> Result<(HttpResponse, HttpResponse), IrisError> {
        let (bundle, sites) = tokio::try_join!(
            self.resource(&manifest.bundle_url, "bundle.js 下载失败", MAX_BUNDLE_BYTES + 1, cancel),
            self.resource(&manifest.sites_url, "sites.json 下载失败", MAX_SITES_BYTES + 1, cancel),
        )?;
        manifest.verify_artifacts(&bundle.body, &sites.body)?;
        Ok((bundle, sites))
    }

    fn reuse_active(
        &self,
        canonical: &Url,
        cancel: &CancellationToken,
    ) -> Result<InstallOutcome, IrisError> {
        let mut active = self.active.write();
        let current = active.as_mut().expect("active record supplied the ETag");
        if current.record.subscription_url.is_none() {
            let mut record = current.record.clone();
            record.subscription_url = Some(canonical.as_str().to_owned());
            let mut registry = self.load_registry()?;
            let mut writes = Vec::new();
            if registry.entry(&record.identity.pack_id).is_ok_and(|entry| entry.record == current.record) {
                registry.upsert(entry_for_record(record.clone(), None, true, &self.root));
                writes.push((registry::REGISTRY, json_bytes(&registry)?));
            }
            writes.push((ACTIVE, json_bytes(&record)?));
            persistence::publish_metadata(&self.root, writes, Some(cancel))?;
            Arc::make_mut(&mut current.pack).subscription_url = record.subscription_url.clone();
            current.record = record;
        }
        Ok(InstallOutcome::NotModified(current.pack.clone()))
    }

    async fn enter<'a>(
        &'a self,
        cancel: &CancellationToken,
    ) -> Result<tokio::sync::MutexGuard<'a, ()>, IrisError> {
        tokio::select! {
            biased;
            _ = cancel.cancelled() => Err(cancelled()),
            operation = self.operation.lock() => Ok(operation),
        }
    }

    async fn recover_current(
        &self,
        cancel: CancellationToken,
    ) -> Result<Option<Arc<ActivePack>>, IrisError> {
        if let Some(record) = self.read_active_record()? {
            let pack = self.load_pack(&record, cancel).await?;
            *self.active.write() = Some(Current { record, pack: pack.clone() });
            Ok(Some(pack))
        } else {
            *self.active.write() = None;
            Ok(None)
        }
    }

    async fn load_pack(
        &self,
        record: &Record,
        cancel: CancellationToken,
    ) -> Result<Arc<ActivePack>, IrisError> {
        record.validate()?;
        let capabilities = self.host.capabilities();
        if record
            .manifest
            .requires
            .iter()
            .any(|name| !capabilities.contains(&name.as_str()))
        {
            return Err(IrisError::new(
                ErrorCode::PackIncompatible,
                "已安装源包要求当前宿主未提供的能力",
            ));
        }
        let (bundle, sites) = record.read_artifacts(&self.root)?;
        self.trial(record, &bundle, &sites, cancel).await
    }

    fn stage_pack(
        &self,
        identity: VodPackIdentity,
        manifest: SourcePackManifest,
    ) -> Result<(tempfile::TempDir, Record), IrisError> {
        fs::create_dir_all(&self.root).map_err(storage)?;
        let stage = tempfile::Builder::new()
            .prefix("pack-")
            .tempdir_in(&self.root)
            .map_err(storage)?;
        let directory = stage
            .path()
            .file_name()
            .and_then(|name| name.to_str())
            .ok_or_else(|| verification("暂存源包路径无效"))?
            .to_owned();
        let record = Record {
            identity,
            manifest,
            directory,
            etag: None,
            subscription_url: None,
        };
        Ok((stage, record))
    }

    async fn publish_candidate(
        &self,
        mut registry: Registry,
        stage: tempfile::TempDir,
        record: Record,
        (bundle, sites): (&[u8], &[u8]),
        local_path: Option<String>,
        activate: bool,
        cancel: CancellationToken,
    ) -> Result<Arc<ActivePack>, IrisError> {
        let pack = self.trial(&record, bundle, sites, cancel.clone()).await?;
        if cancel.is_cancelled() {
            return Err(cancelled());
        }
        write_file(&stage.path().join("bundle.js"), bundle)?;
        write_file(&stage.path().join("sites.json"), sites)?;
        write_file(&stage.path().join(PACK_RECORD), &json_bytes(&record)?)?;
        let mut entry = entry_for_record(record.clone(), local_path, false, &self.root);
        if let Ok(previous) = registry.entry(&record.identity.pack_id)
            && matches!((&previous.summary.source, &entry.summary.source),
                (PackSource::Subscription { .. }, PackSource::Subscription { .. }))
        {
            entry.summary.auto_update = previous.summary.auto_update;
            entry.summary.last_checked_at = Some(registry::now());
        }
        registry.upsert(entry);
        if activate {
            self.activate(registry, record, pack.clone(), &cancel)?;
        } else {
            self.save_registry(registry, Some(&cancel))?;
        }
        stage.keep();
        Ok(pack)
    }

    async fn trial(
        &self,
        record: &Record,
        bundle: &[u8],
        sites: &[u8],
        cancel: CancellationToken,
    ) -> Result<Arc<ActivePack>, IrisError> {
        let runtime = SourcePackRuntime::new(bundle, sites, self.host.clone())?;
        let sites = runtime.get_sites(cancel).await?;
        Ok(Arc::new(ActivePack {
            identity: record.identity.clone(),
            manifest: record.manifest.clone(),
            subscription_url: record.subscription_url.clone(),
            sites: sites.into(),
            runtime,
        }))
    }

    async fn resource(
        &self,
        url: &Url,
        error: &str,
        max_body_bytes: usize,
        cancel: &CancellationToken,
    ) -> Result<HttpResponse, IrisError> {
        let response = self.fetch(url, None, max_body_bytes, ARTIFACT_TIMEOUT_MS, cancel).await?;
        success(response, error)
    }

    async fn fetch_manifest(
        &self,
        url: &Url,
        etag: Option<&str>,
        cancel: &CancellationToken,
    ) -> Result<HttpResponse, IrisError> {
        self.fetch(url, etag, MAX_MANIFEST_DOWNLOAD_BYTES, MANIFEST_TIMEOUT_MS, cancel)
            .await
    }

    async fn fetch(
        &self,
        url: &Url,
        etag: Option<&str>,
        max_body_bytes: usize,
        timeout_ms: u64,
        cancel: &CancellationToken,
    ) -> Result<HttpResponse, IrisError> {
        let mut request = HttpRequest::get(url.as_str());
        request.max_body_bytes = Some(max_body_bytes);
        request.cancel = cancel.child_token();
        let _guard = request.cancel.clone().drop_guard();
        request.timeout = Some(Duration::from_millis(timeout_ms));
        if let Some(etag) = etag {
            request.headers.insert("If-None-Match".into(), etag.into());
        }
        tokio::select! {
            biased;
            _ = cancel.cancelled() => Err(cancelled()),
            result = self.fetcher.send(request) => result,
        }
    }
}

impl Record {
    fn validate(&self) -> Result<(), IrisError> {
        if !safe_record_directory(&self.directory) {
            return Err(verification("源包活动目录无效"));
        }
        if self.identity.config_id.trim().is_empty()
            || self.identity.pack_id != self.manifest.pack_id
            || self.identity.pack_name != self.manifest.name
        {
            return Err(verification("源包活动记录的谱系不匹配"));
        }
        Ok(())
    }

    fn read_artifacts(&self, root: &Path) -> Result<(Vec<u8>, Vec<u8>), IrisError> {
        let directory = root.join(&self.directory);
        let bundle = fs::read(directory.join("bundle.js")).map_err(storage)?;
        let sites = fs::read(directory.join("sites.json")).map_err(storage)?;
        verify_artifacts(&self.manifest, &bundle, &sites)?;
        Ok((bundle, sites))
    }
}

fn safe_record_directory(directory: &str) -> bool {
    let path = Path::new(directory);
    !directory.is_empty()
        && !path.is_absolute()
        && path.components().all(|component| match component {
            std::path::Component::Normal(segment) => segment
                .to_str()
                .is_some_and(safe_path_segment),
            _ => false,
        })
}

fn identity(
    manifest: &SourcePackManifest,
    fingerprint: Vec<u8>,
    existing_config_id: Option<String>,
) -> VodPackIdentity {
    VodPackIdentity {
        config_id: existing_config_id.unwrap_or_else(|| new_config_id(&manifest.pack_id)),
        pack_id: manifest.pack_id.clone(),
        subscription_fingerprint: fingerprint,
        pack_name: manifest.name.clone(),
    }
}

fn new_config_id(pack_id: &str) -> String {
    let mut hash = Sha256::new();
    hash.update(b"iris-source-pack-lineage\0");
    hash.update(pack_id.as_bytes());
    hash.update(b"\0");
    let mut bytes = [0; 16];
    bytes.copy_from_slice(&hash.finalize()[..16]);
    let id = uuid::Builder::from_custom_bytes(bytes).into_uuid();
    format!("pack:{id}")
}

fn success(response: HttpResponse, message: &str) -> Result<HttpResponse, IrisError> {
    match response.status {
        200 if !response.truncated => Ok(response),
        200 => Err(verification("源包下载内容超出大小限制")),
        429 | 500..=599 => Err(IrisError::new(
            ErrorCode::Network,
            format!("{message} (HTTP {})", response.status),
        )
        .retryable(true)),
        status => Err(IrisError::new(
            ErrorCode::PackVerificationFailed,
            format!("{message} (HTTP {status})"),
        )),
    }
}

fn cancelled() -> IrisError {
    IrisError::new(ErrorCode::Cancelled, "源包安装已取消")
}
