#[cfg(feature = "js-runtime")]
use std::path::PathBuf;
#[cfg(feature = "js-runtime")]
use std::sync::Arc;

use iris_model::{
    IrisError, SourcePackBenchmarkReport, SourcePackSiteDescriptor, SourcePackStatus,
};
#[cfg(feature = "js-runtime")]
use iris_model::SourcePackManifest;
#[cfg(feature = "js-runtime")]
use iris_net::StreamProxyRegistrar;
#[cfg(feature = "js-runtime")]
use iris_script::source_pack::{SourcePackHostConfig, SourcePackRuntime};
#[cfg(feature = "js-runtime")]
use tokio_util::sync::CancellationToken;

#[cfg(feature = "js-runtime")]
#[path = "source_pack_bench.rs"]
mod bench;
#[path = "source_pack_storage.rs"]
pub(crate) mod storage;

use crate::IrisCore;
use storage::{clear_persisted_state, default_uninstalled_status, read_persisted_state};
#[cfg(feature = "js-runtime")]
use storage::{
    SourcePackVersionPointer, build_installed_status, extract_header_ignore_case,
    fetch_verified_sites_bytes, load_or_fetch_bundle_bytes, now_epoch_ms, pack_version_dir,
    persist_activated_pointer, promote_staged_dir, read_pack_files_from_dir,
    send_checked_rich_get, stage_pack_files, update_not_modified_timestamp,
    validate_manifest_basics, write_persisted_state,
};

/// In-memory active source-pack runtime and status state held by `IrisCore`.
pub(crate) struct SourcePackState {
    pub status: SourcePackStatus,
    #[cfg(feature = "js-runtime")]
    pub etag: Option<String>,
    #[cfg(feature = "js-runtime")]
    pub bundle_sha256: Option<String>,
    #[cfg(feature = "js-runtime")]
    pub active_dir: Option<PathBuf>,
    pub sites: Vec<SourcePackSiteDescriptor>,
    #[cfg(feature = "js-runtime")]
    pub runtime: Option<SourcePackRuntime>,
}

impl Default for SourcePackState {
    fn default() -> Self {
        Self {
            status: default_uninstalled_status(),
            #[cfg(feature = "js-runtime")]
            etag: None,
            #[cfg(feature = "js-runtime")]
            bundle_sha256: None,
            #[cfg(feature = "js-runtime")]
            active_dir: None,
            sites: Vec::new(),
            #[cfg(feature = "js-runtime")]
            runtime: None,
        }
    }
}

impl IrisCore {
    /// Highest `hostApiVersion` supported by this `iris-core` host.
    pub const SUPPORTED_SOURCE_PACK_HOST_API_VERSION: u32 = 1;

    /// Returns the current in-memory source-pack status snapshot.
    pub fn source_pack_status(&self) -> SourcePackStatus {
        self.source_pack
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner())
            .status
            .clone()
    }

    /// Uninstalls the active source pack from memory and persisted pointers while keeping pan credentials.
    pub fn uninstall_source_pack(&self) -> Result<(), IrisError> {
        clear_persisted_state(&self.store)?;
        let mut guard = self
            .source_pack
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        *guard = SourcePackState::default();
        drop(guard);
        self.invalidate_config_and_vod_caches();
        Ok(())
    }

    /// Checks for updates using the currently configured manifest URL, or returns uninstalled status.
    pub async fn check_source_pack_update(&self) -> Result<SourcePackStatus, IrisError> {
        let manifest_url = {
            let guard = self
                .source_pack
                .lock()
                .unwrap_or_else(|poisoned| poisoned.into_inner());
            let current = guard.status.manifest_url.trim().to_string();
            if !current.is_empty() {
                Some(current)
            } else {
                None
            }
        };

        let manifest_url = match manifest_url {
            Some(url) => url,
            None => match read_persisted_state(&self.store)?
                .current
                .map(|c| c.manifest_url)
                .filter(|u| !u.trim().is_empty())
            {
                Some(url) => url,
                None => return Ok(self.source_pack_status()),
            },
        };

        self.install_or_update_source_pack(&manifest_url).await
    }

    /// Installs or updates the active source pack from `manifest_url` with ETag, SHA-256, and rollback support.
    pub async fn install_or_update_source_pack(
        &self,
        manifest_url: &str,
    ) -> Result<SourcePackStatus, IrisError> {
        #[cfg(not(feature = "js-runtime"))]
        {
            let _ = manifest_url;
            Err(IrisError::NotSupported(
                "js-runtime feature is disabled".to_string(),
            ))
        }
        #[cfg(feature = "js-runtime")]
        {
            self.install_or_update_source_pack_impl(manifest_url).await
        }
    }

    /// Restores the persisted cached source pack from disk on startup, rolling back to `previous` on failure.
    pub async fn restore_cached_source_pack(&self) -> Result<SourcePackStatus, IrisError> {
        #[cfg(not(feature = "js-runtime"))]
        {
            Err(IrisError::NotSupported(
                "js-runtime feature is disabled".to_string(),
            ))
        }
        #[cfg(feature = "js-runtime")]
        {
            self.restore_cached_source_pack_impl().await
        }
    }

    /// Benchmarks concurrent search across all enabled, searchable source-pack sites with optional cancellation.
    pub async fn benchmark_source_pack_search(
        &self,
        keyword: &str,
        max_concurrency: usize,
        cancel_after_ms: Option<u64>,
    ) -> Result<SourcePackBenchmarkReport, IrisError> {
        #[cfg(not(feature = "js-runtime"))]
        {
            let _ = (keyword, max_concurrency, cancel_after_ms);
            Err(IrisError::NotSupported(
                "js-runtime feature is disabled".to_string(),
            ))
        }
        #[cfg(feature = "js-runtime")]
        {
            self.benchmark_source_pack_search_impl(keyword, max_concurrency, cancel_after_ms)
                .await
        }
    }
}

#[cfg(feature = "js-runtime")]
impl IrisCore {
    async fn install_or_update_source_pack_impl(
        &self,
        manifest_url: &str,
    ) -> Result<SourcePackStatus, IrisError> {
        let trimmed_url = manifest_url.trim();
        if !trimmed_url.starts_with("http://") && !trimmed_url.starts_with("https://") {
            return Err(IrisError::InvalidInput(
                "manifest_url must start with http:// or https://".to_string(),
            ));
        }

        match self.try_install_or_update_source_pack(trimmed_url).await {
            Ok(status) => Ok(status),
            Err(err) => {
                self.record_source_pack_error(&err);
                Err(err)
            }
        }
    }

    async fn try_install_or_update_source_pack(
        &self,
        trimmed_url: &str,
    ) -> Result<SourcePackStatus, IrisError> {
        let (is_installed, prev_url, prev_etag, prev_bundle_sha, prev_dir) = {
            let guard = self
                .source_pack
                .lock()
                .unwrap_or_else(|poisoned| poisoned.into_inner());
            (
                guard.status.installed,
                guard.status.manifest_url.clone(),
                guard.etag.clone(),
                guard.bundle_sha256.clone(),
                guard.active_dir.clone(),
            )
        };

        let mut req_headers = Vec::new();
        if is_installed && prev_url == trimmed_url {
            if let Some(etag) = prev_etag.as_deref() {
                req_headers.push(iris_model::HeaderEntry {
                    name: "If-None-Match".to_string(),
                    value: etag.to_string(),
                });
            }
        }

        let cancel = CancellationToken::new();
        let manifest_resp = send_checked_rich_get(
            self.fetcher.as_ref(),
            trimmed_url,
            req_headers,
            Some(2 * 1024 * 1024),
            true,
            cancel.clone(),
        )
        .await?;

        if manifest_resp.status == 304 {
            return self.handle_not_modified_manifest(is_installed, trimmed_url);
        }

        let new_etag = extract_header_ignore_case(&manifest_resp.headers, "etag");
        let manifest: SourcePackManifest = serde_json::from_slice(&manifest_resp.body)
            .map_err(|e| IrisError::Parse(format!("invalid source pack manifest JSON: {e}")))?;
        validate_manifest_basics(&manifest, Self::SUPPORTED_SOURCE_PACK_HOST_API_VERSION)?;

        let bundle_url = iris_parse::resolve_relative_url(trimmed_url, &manifest.bundle.url);
        let sites_url = iris_parse::resolve_relative_url(trimmed_url, &manifest.sites_config.url);
        let expected_bundle_sha = manifest.bundle.sha256.trim().to_ascii_lowercase();

        let bundle_bytes = load_or_fetch_bundle_bytes(
            self.fetcher.as_ref(),
            &bundle_url,
            &expected_bundle_sha,
            manifest.bundle.size,
            prev_bundle_sha.as_deref(),
            prev_dir.as_deref(),
            cancel.clone(),
        )
        .await?;

        let bundle_js = String::from_utf8(bundle_bytes.clone())
            .map_err(|e| IrisError::Parse(format!("bundle.js is not valid UTF-8: {e}")))?;
        let (sites_bytes, sites_json) = fetch_verified_sites_bytes(
            self.fetcher.as_ref(),
            &sites_url,
            &manifest.sites_config.sha256,
            cancel,
        )
        .await?;

        let cache_root = self.source_pack_cache_root();
        let staged_dir = stage_pack_files(
            &cache_root,
            &manifest.pack_id,
            &manifest.version,
            &manifest_resp.body,
            &bundle_bytes,
            &sites_bytes,
        )?;

        let (runtime, sites) = match self.boot_and_verify_runtime(&bundle_js, &sites_json).await {
            Ok(pair) => pair,
            Err(err) => {
                let _ = std::fs::remove_dir_all(&staged_dir);
                return Err(err);
            }
        };

        let target_dir = pack_version_dir(&cache_root, &manifest.pack_id, &manifest.version);
        if let Err(err) = promote_staged_dir(&staged_dir, &target_dir) {
            let _ = std::fs::remove_dir_all(&staged_dir);
            return Err(err);
        }

        let updated_at_ms = now_epoch_ms();
        persist_activated_pointer(
            &self.store,
            SourcePackVersionPointer {
                pack_id: manifest.pack_id.clone(),
                version: manifest.version.clone(),
                dir: target_dir.to_string_lossy().into_owned(),
                manifest_url: trimmed_url.to_string(),
                etag: new_etag.clone(),
                bundle_sha256: expected_bundle_sha.clone(),
                sites_version: manifest.sites_config.version.clone(),
                updated_at_ms,
            },
        )?;

        Ok(self.commit_active_runtime(
            &manifest,
            trimmed_url,
            new_etag,
            expected_bundle_sha,
            target_dir,
            sites,
            runtime,
            updated_at_ms,
            None,
        ))
    }

    async fn restore_cached_source_pack_impl(&self) -> Result<SourcePackStatus, IrisError> {
        let mut persisted = read_persisted_state(&self.store)?;
        let Some(current) = persisted.current.clone() else {
            return Ok(self.source_pack_status());
        };

        match self.load_runtime_from_pointer(&current, None).await {
            Ok(status) => Ok(status),
            Err(current_err) => {
                let Some(previous) = persisted.previous.clone() else {
                    self.record_source_pack_error(&current_err);
                    return Err(current_err);
                };

                tracing::warn!(
                    failed_version = %current.version,
                    fallback_version = %previous.version,
                    error = %current_err,
                    "cached source pack failed to load; rolling back to previous version"
                );
                let note = format!(
                    "rolled back from {} to {} after load failure: {}",
                    current.version, previous.version, current_err
                );
                match self.load_runtime_from_pointer(&previous, Some(note)).await {
                    Ok(status) => {
                        persisted.current = Some(previous);
                        persisted.previous = None;
                        write_persisted_state(&self.store, &persisted)?;
                        Ok(status)
                    }
                    Err(prev_err) => {
                        self.record_source_pack_error(&prev_err);
                        Err(prev_err)
                    }
                }
            }
        }
    }

    async fn load_runtime_from_pointer(
        &self,
        ptr: &SourcePackVersionPointer,
        warning_note: Option<String>,
    ) -> Result<SourcePackStatus, IrisError> {
        let dir = PathBuf::from(&ptr.dir);
        let (manifest, bundle_js, sites_json) = read_pack_files_from_dir(&dir)?;
        validate_manifest_basics(&manifest, Self::SUPPORTED_SOURCE_PACK_HOST_API_VERSION)?;
        let (runtime, sites) = self.boot_and_verify_runtime(&bundle_js, &sites_json).await?;
        let bundle_sha = manifest.bundle.sha256.trim().to_ascii_lowercase();
        let status = self.commit_active_runtime(
            &manifest,
            &ptr.manifest_url,
            ptr.etag.clone(),
            bundle_sha,
            dir,
            sites,
            runtime,
            ptr.updated_at_ms,
            warning_note,
        );
        Ok(status)
    }

    fn handle_not_modified_manifest(
        &self,
        is_installed: bool,
        manifest_url: &str,
    ) -> Result<SourcePackStatus, IrisError> {
        if !is_installed {
            return Err(IrisError::Network(
                "received 304 Not Modified without an installed source pack".to_string(),
            ));
        }
        let updated_at_ms = now_epoch_ms();
        update_not_modified_timestamp(&self.store, manifest_url, updated_at_ms);
        let mut guard = self
            .source_pack
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        guard.status.updated_at_ms = updated_at_ms;
        guard.status.last_error = None;
        Ok(guard.status.clone())
    }

    async fn boot_and_verify_runtime(
        &self,
        bundle_js: &str,
        sites_json: &str,
    ) -> Result<(SourcePackRuntime, Vec<SourcePackSiteDescriptor>), IrisError> {
        let host_config = SourcePackHostConfig {
            host_version: self.core_version(),
            platform: self.platform.platform_name(),
            ..SourcePackHostConfig::default()
        };
        let stream_proxy: Arc<dyn StreamProxyRegistrar> = self.stream_proxy.clone();
        let runtime = SourcePackRuntime::load(
            bundle_js,
            sites_json,
            host_config,
            Arc::clone(&self.fetcher),
            stream_proxy,
        )
        .await?;
        let sites = runtime.get_sites(CancellationToken::new()).await?;
        Ok((runtime, sites))
    }

    #[allow(clippy::too_many_arguments)]
    fn commit_active_runtime(
        &self,
        manifest: &SourcePackManifest,
        manifest_url: &str,
        etag: Option<String>,
        bundle_sha256: String,
        active_dir: PathBuf,
        sites: Vec<SourcePackSiteDescriptor>,
        runtime: SourcePackRuntime,
        updated_at_ms: i64,
        last_error: Option<String>,
    ) -> SourcePackStatus {
        let status = build_installed_status(
            manifest,
            manifest_url,
            &self.core_version(),
            &sites,
            updated_at_ms,
            last_error,
        );

        let mut guard = self
            .source_pack
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        guard.status = status.clone();
        guard.etag = etag;
        guard.bundle_sha256 = Some(bundle_sha256);
        guard.active_dir = Some(active_dir);
        guard.sites = sites;
        guard.runtime = Some(runtime);
        drop(guard);
        self.invalidate_config_and_vod_caches();
        status
    }

    fn source_pack_cache_root(&self) -> PathBuf {
        self.plugin_host_config()
            .cache_dir
            .unwrap_or_else(|| std::env::temp_dir().join("irisoptic_source_packs"))
    }

    fn record_source_pack_error(&self, err: &IrisError) {
        let mut guard = self
            .source_pack
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        guard.status.last_error = Some(err.to_string());
    }

    pub(crate) fn current_source_pack_runtime(&self) -> Result<SourcePackRuntime, IrisError> {
        self.source_pack
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner())
            .runtime
            .clone()
            .ok_or_else(|| IrisError::InvalidInput("no source pack is installed".to_string()))
    }
}
