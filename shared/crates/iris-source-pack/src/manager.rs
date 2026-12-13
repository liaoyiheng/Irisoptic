use std::{
    fs,
    io::Write,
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

const ACTIVE: &str = "active.json";
// Keep in sync with the private parsing limit in manifest.rs.
const MAX_MANIFEST_DOWNLOAD_BYTES: usize = 256 * 1024 + 1;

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

pub struct SourcePackManager {
    root: PathBuf,
    fingerprint_key: Vec<u8>,
    fetcher: Arc<dyn HttpFetcher>,
    host: RuntimeHost,
    active: RwLock<Option<Current>>,
    operation: Mutex<()>,
}

struct Current {
    record: Record,
    pack: Arc<ActivePack>,
}

#[derive(Clone, Serialize, Deserialize)]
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
        }
    }

    pub fn active(&self) -> Option<Arc<ActivePack>> {
        self.active
            .read()
            .as_ref()
            .map(|current| current.pack.clone())
    }

    pub async fn recover(
        &self,
        cancel: CancellationToken,
    ) -> Result<Option<Arc<ActivePack>>, IrisError> {
        let _operation = self.enter(&cancel).await?;
        self.recover_current(cancel).await
    }

    pub async fn install(
        &self,
        subscription: &str,
        cancel: CancellationToken,
    ) -> Result<InstallOutcome, IrisError> {
        let _operation = self.enter(&cancel).await?;
        let canonical = HttpRequest::get(subscription).resolved_url()?;
        let fingerprint = subscription_fingerprint(&self.fingerprint_key, canonical.as_str())?;
        if self.active.read().is_none() {
            self.recover_current(cancel.clone()).await?;
        }
        let etag = self.active.read().as_ref().and_then(|active| {
            (active.record.identity.subscription_fingerprint == fingerprint)
                .then(|| active.record.etag.clone())
                .flatten()
        });
        let response = self
            .fetch(
                &canonical,
                etag.as_deref(),
                MAX_MANIFEST_DOWNLOAD_BYTES,
                &cancel,
            )
            .await?;
        if response.status == 304 {
            if etag.is_some() {
                return self.reuse_active(&canonical, &cancel);
            }
            return Err(verification(
                "订阅返回 304，但当前 URL 没有可复用的已验证源包",
            ));
        }
        let response = success(response, "源包清单下载失败")?;
        let base = match response.final_url.as_deref() {
            Some(final_url) => HttpRequest::get(final_url).resolved_url()?,
            None => canonical.clone(),
        };
        let manifest = PackManifest::parse(&response.body, &base, &self.host.capabilities())?;
        let etag = response
            .headers
            .get("etag")
            .and_then(|value| value.to_str().ok())
            .filter(|value| !value.is_empty())
            .map(str::to_owned);
        let (bundle, sites) = tokio::try_join!(
            self.resource(
                &manifest.bundle_url,
                "bundle.js 下载失败",
                MAX_BUNDLE_BYTES + 1,
                &cancel,
            ),
            self.resource(
                &manifest.sites_url,
                "sites.json 下载失败",
                MAX_SITES_BYTES + 1,
                &cancel,
            ),
        )?;
        manifest.verify_artifacts(&bundle.body, &sites.body)?;
        let id = identity(&manifest.manifest, fingerprint.to_vec());
        let pack = self
            .stage_and_activate(
                id,
                manifest.manifest,
                etag,
                canonical.as_str().to_owned(),
                &bundle.body,
                &sites.body,
                cancel,
            )
            .await?;
        Ok(InstallOutcome::Installed(pack))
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
            self.persist_active(&record, cancel)?;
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
        let path = self.root.join(ACTIVE);
        let raw = match fs::read(path) {
            Ok(data) => data,
            Err(error) if error.kind() == std::io::ErrorKind::NotFound => return Ok(None),
            Err(error) => return Err(storage(error)),
        };
        let record: Record =
            serde_json::from_slice(&raw).map_err(|_| verification("源包活动记录损坏"))?;
        if !safe_path_segment(&record.directory) {
            return Err(verification("源包活动目录无效"));
        }
        let expected = identity(
            &record.manifest,
            record.identity.subscription_fingerprint.clone(),
        );
        if expected != record.identity {
            return Err(verification("源包活动记录的谱系不匹配"));
        }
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
        let directory = self.root.join(&record.directory);
        let bundle = fs::read(directory.join("bundle.js")).map_err(storage)?;
        let sites = fs::read(directory.join("sites.json")).map_err(storage)?;
        verify_artifacts(&record.manifest, &bundle, &sites)?;
        let pack = self.trial(&record, &bundle, &sites, cancel).await?;
        *self.active.write() = Some(Current {
            record,
            pack: pack.clone(),
        });
        Ok(Some(pack))
    }

    async fn stage_and_activate(
        &self,
        identity: VodPackIdentity,
        manifest: SourcePackManifest,
        etag: Option<String>,
        subscription_url: String,
        bundle: &[u8],
        sites: &[u8],
        cancel: CancellationToken,
    ) -> Result<Arc<ActivePack>, IrisError> {
        fs::create_dir_all(&self.root).map_err(storage)?;
        let stage = tempfile::Builder::new()
            .prefix("pack-")
            .tempdir_in(&self.root)
            .map_err(storage)?;
        write_file(&stage.path().join("bundle.js"), bundle)?;
        write_file(&stage.path().join("sites.json"), sites)?;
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
            etag,
            subscription_url: Some(subscription_url),
        };
        let pack = self.trial(&record, bundle, sites, cancel.clone()).await?;
        let mut active = self.active.write();
        self.persist_active(&record, &cancel)?;
        let _published_directory = stage.keep();
        *active = Some(Current {
            record,
            pack: pack.clone(),
        });
        Ok(pack)
    }

    fn persist_active(&self, record: &Record, cancel: &CancellationToken) -> Result<(), IrisError> {
        let metadata =
            serde_json::to_vec(record).map_err(|_| verification("活动源包记录无法保存"))?;
        let mut pointer = tempfile::NamedTempFile::new_in(&self.root).map_err(storage)?;
        pointer
            .write_all(&metadata)
            .and_then(|_| pointer.as_file().sync_all())
            .map_err(storage)?;
        if cancel.is_cancelled() {
            return Err(cancelled());
        }
        pointer
            .persist(self.root.join(ACTIVE))
            .map_err(|error| storage(error.error))?;
        Ok(())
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
        success(self.fetch(url, None, max_body_bytes, cancel).await?, error)
    }

    async fn fetch(
        &self,
        url: &Url,
        etag: Option<&str>,
        max_body_bytes: usize,
        cancel: &CancellationToken,
    ) -> Result<HttpResponse, IrisError> {
        let mut request = HttpRequest::get(url.as_str());
        request.max_body_bytes = Some(max_body_bytes);
        request.cancel = cancel.child_token();
        let _guard = request.cancel.clone().drop_guard();
        request.timeout = Some(Duration::from_secs(20));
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

fn identity(manifest: &SourcePackManifest, fingerprint: Vec<u8>) -> VodPackIdentity {
    let mut hash = Sha256::new();
    hash.update(b"iris-source-pack-lineage\0");
    hash.update(manifest.pack_id.as_bytes());
    hash.update(b"\0");
    hash.update(&fingerprint);
    let mut bytes = [0; 16];
    bytes.copy_from_slice(&hash.finalize()[..16]);
    let id = uuid::Builder::from_custom_bytes(bytes).into_uuid();
    VodPackIdentity {
        config_id: format!("pack:{id}"),
        pack_id: manifest.pack_id.clone(),
        subscription_fingerprint: fingerprint,
        pack_name: manifest.name.clone(),
    }
}

fn success(response: HttpResponse, message: &str) -> Result<HttpResponse, IrisError> {
    match response.status {
        200 => Ok(response),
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

fn write_file(path: &Path, data: &[u8]) -> Result<(), IrisError> {
    let mut file = fs::File::create(path).map_err(storage)?;
    file.write_all(data)
        .and_then(|_| file.sync_all())
        .map_err(storage)
}

fn storage(error: std::io::Error) -> IrisError {
    IrisError::new(
        ErrorCode::Storage,
        format!("源包文件操作失败 ({:?})", error.kind()),
    )
}
fn cancelled() -> IrisError {
    IrisError::new(ErrorCode::Cancelled, "源包安装已取消")
}
