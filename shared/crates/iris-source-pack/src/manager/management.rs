use std::{
    fs::File,
    io::Read,
    path::Path,
    sync::Arc,
};

use iris_model::{CancellationToken, HttpRequest, IrisError};

use super::{ActivePack, PackSource, SourcePackManager, UpdateStatus, identity, storage};
use crate::manifest::{
    MAX_BUNDLE_BYTES, MAX_MANIFEST_BYTES, MAX_SITES_BYTES, parse_manifest, validate_manifest,
    verification, verify_artifacts,
};

impl SourcePackManager {
    pub async fn import_local(
        &self,
        path: impl AsRef<Path>,
        activate: bool,
        cancel: CancellationToken,
    ) -> Result<Arc<ActivePack>, IrisError> {
        self.import_local_with_config_id(path, activate, None, cancel).await
    }

    /// Import a folder or manifest using the supplied config ID if no lineage is registered.
    pub async fn import_local_with_config_id(
        &self,
        path: impl AsRef<Path>,
        activate: bool,
        existing_config_id: Option<&str>,
        cancel: CancellationToken,
    ) -> Result<Arc<ActivePack>, IrisError> {
        let _operation = self.enter(&cancel).await?;
        let path = path.as_ref();
        let manifest_path = if path.is_dir() { path.join("manifest.json") } else { path.to_owned() };
        let manifest_path = manifest_path.canonicalize().map_err(storage)?;
        let directory = manifest_path.parent().ok_or_else(|| verification("本地源包清单路径无效"))?;
        let manifest = parse_manifest(&read_limited(&manifest_path, MAX_MANIFEST_BYTES)?)?;
        validate_manifest(&manifest, &self.host.capabilities())?;
        let bundle = local_artifact(directory, &manifest.bundle.url, MAX_BUNDLE_BYTES)?;
        let sites = local_artifact(directory, &manifest.sites_config.url, MAX_SITES_BYTES)?;
        verify_artifacts(&manifest, &bundle, &sites)?;
        let registry = self.load_registry()?;
        let config_id = self.existing_config_id(&registry, &manifest.pack_id, existing_config_id)?;
        let (stage, record) = self.stage_pack(identity(&manifest, Vec::new(), config_id), manifest)?;
        let origin = Some(manifest_path.to_string_lossy().into_owned());
        self.publish_candidate(registry, stage, record, (&bundle, &sites), origin, activate, cancel)
            .await
    }

    /// Check the registered subscription and install a newer verified release when offered.
    pub async fn check_update(&self, pack_id: &str, cancel: CancellationToken) -> UpdateStatus {
        self.update_subscription(pack_id, cancel).await.unwrap_or_else(|error| {
            UpdateStatus::Failed { message: error.message }
        })
    }

    async fn update_subscription(
        &self,
        pack_id: &str,
        cancel: CancellationToken,
    ) -> Result<UpdateStatus, IrisError> {
        let _operation = self.enter(&cancel).await?;
        let registry = self.load_registry()?;
        let entry = registry.entry(pack_id)?;
        let PackSource::Subscription { url, etag } = &entry.summary.source else {
            return Ok(UpdateStatus::SkippedLocal);
        };
        let canonical = HttpRequest::get(url).resolved_url()?;
        let response = self.fetch_manifest(&canonical, etag.as_deref(), &cancel).await?;
        if response.status == 304 {
            return if etag.is_some() { Ok(UpdateStatus::UpToDate) }
                else { Err(verification("订阅返回 304，但没有可复用的已验证源包")) };
        }
        let (manifest, etag) = self.parse_manifest(response, &canonical)?;
        if manifest.manifest.pack_id != pack_id {
            return Err(verification("源包清单 ID 与已安装源包不匹配"));
        }
        let previous_version = entry.record.manifest.version.clone();
        let new_version = manifest.manifest.version.clone();
        if previous_version == new_version {
            return Ok(UpdateStatus::UpToDate);
        }
        let (bundle, sites) = self.download_artifacts(&manifest, &cancel).await?;
        let config_id = self.existing_config_id(&registry, pack_id, None)?;
        let fingerprint = entry.record.identity.subscription_fingerprint.clone();
        let activate = entry.summary.is_active;
        let (stage, mut record) = self.stage_pack(identity(&manifest.manifest, fingerprint, config_id), manifest.manifest)?;
        record.etag = etag;
        record.subscription_url = Some(canonical.into());
        self.publish_candidate(registry, stage, record, (&bundle.body, &sites.body), None, activate, cancel)
            .await?;
        Ok(UpdateStatus::Updated { previous_version, new_version })
    }
}

fn read_limited(path: &Path, limit: usize) -> Result<Vec<u8>, IrisError> {
    let mut bytes = Vec::new();
    File::open(path).map_err(storage)?.take((limit + 1) as u64)
        .read_to_end(&mut bytes).map_err(storage)?;
    if bytes.len() > limit {
        return Err(verification("本地源包文件超出大小限制"));
    }
    Ok(bytes)
}

fn local_artifact(root: &Path, relative: &str, limit: usize) -> Result<Vec<u8>, IrisError> {
    let path = Path::new(relative);
    if relative.trim().is_empty() || path.has_root() {
        return Err(verification("本地源包资源路径无效"));
    }
    let path = root.join(path).canonicalize().map_err(storage)?;
    if !path.starts_with(root) || !path.is_file() {
        return Err(verification("本地源包资源必须是包内文件"));
    }
    read_limited(&path, limit)
}
