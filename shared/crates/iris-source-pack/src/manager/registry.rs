use std::{
    fs,
    path::Path,
    sync::Arc,
    time::{SystemTime, UNIX_EPOCH},
};

use iris_model::{CancellationToken, ErrorCode, IrisError, SourcePackManifest};
use serde::{Deserialize, Serialize};

use super::{ACTIVE, ActivePack, ConfigIdResolver, Current, PACK_RECORD, Record, SourcePackManager};
use super::persistence::{json_bytes, publish_metadata, read_json, storage};
use crate::manifest::verification;

pub(super) const REGISTRY: &str = "packs.json";
pub(super) const PREVIOUS: &str = "previous.json";

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "type", rename_all = "camelCase")]
pub enum PackSource {
    Subscription { url: String, etag: Option<String> },
    LocalImport { origin_path: String },
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct InstalledPackSummary {
    pub pack_id: String,
    pub name: String,
    pub version: String,
    pub source: PackSource,
    pub manifest: SourcePackManifest,
    pub bundle_path: String,
    pub sites_path: String,
    pub installed_at: u64,
    pub last_checked_at: Option<u64>,
    pub auto_update: bool,
    pub is_active: bool,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum UpdateStatus {
    UpToDate,
    UpdateAvailable { version: String },
    Updated { previous_version: String, new_version: String },
    SkippedLocal,
    Failed { message: String },
}

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
pub(super) struct Entry {
    pub(super) summary: InstalledPackSummary,
    pub(super) record: Record,
}

#[derive(Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub(super) struct Registry {
    #[serde(default)]
    pub(super) entries: Vec<Entry>,
    #[serde(default)]
    previous_active: Option<String>,
    #[serde(default)]
    verified_pack: Option<String>,
    #[serde(default)]
    initialized: bool,
    #[serde(default)]
    active_directory: Option<String>,
}

impl Registry {
    pub(super) fn entry(&self, pack_id: &str) -> Result<&Entry, IrisError> {
        self.entries.iter().find(|entry| entry.summary.pack_id == pack_id)
            .ok_or_else(|| verification("指定的源包未安装"))
    }

    pub(super) fn upsert(&mut self, mut entry: Entry) {
        let prior = self.entries.iter_mut().find(|old| old.summary.pack_id == entry.summary.pack_id);
        if let Some(prior) = prior {
            entry.summary.is_active = prior.summary.is_active;
            *prior = entry;
        } else {
            self.entries.push(entry);
        }
    }

    fn set_active(&mut self, active: Option<&Record>) {
        self.active_directory = active.map(|record| record.directory.clone());
        for entry in &mut self.entries {
            entry.summary.is_active = active.is_some_and(|record| record.identity.pack_id == entry.summary.pack_id);
        }
    }
}

impl SourcePackManager {
    pub fn list_packs(&self) -> Result<Vec<InstalledPackSummary>, IrisError> {
        Ok(self.load_registry()?.entries.into_iter().map(|entry| entry.summary).collect())
    }

    pub async fn switch_active(
        &self,
        pack_id: &str,
        cancel: CancellationToken,
    ) -> Result<Arc<ActivePack>, IrisError> {
        let _operation = self.enter(&cancel).await?;
        let mut registry = self.load_registry()?;
        let entry = registry.entry(pack_id)?.clone();
        let pack = self.load_pack(&entry.record, cancel.clone()).await?;
        registry.upsert(entry.clone());
        self.activate(registry, entry.record, pack.clone(), &cancel)?;
        Ok(pack)
    }

    pub async fn rollback_to_previous(&self, cancel: CancellationToken) -> Result<Arc<ActivePack>, IrisError> {
        let _operation = self.enter(&cancel).await?;
        let mut registry = self.load_registry()?;
        let record = match self.read_previous_record()? {
            Some(record) => record,
            None => {
                let previous = registry.previous_active.as_deref().ok_or_else(no_previous)?;
                registry.entry(previous)?.record.clone()
            }
        };
        if self.read_active_record()?.as_ref() == Some(&record) {
            return Err(no_previous());
        }
        let pack = self.load_pack(&record, cancel.clone()).await?;
        let present = registry.entry(&record.identity.pack_id).ok();
        if present.is_none_or(|entry| entry.record != record) {
            registry.upsert(entry_for_record(record.clone(), None, false, &self.root));
        }
        self.activate(registry, record, pack.clone(), &cancel)?;
        Ok(pack)
    }

    pub async fn rollback_active(&self, cancel: CancellationToken) -> Result<Arc<ActivePack>, IrisError> {
        self.rollback_to_previous(cancel).await
    }

    pub fn mark_verified(&self, pack_id: &str) -> Result<(), IrisError> {
        let _operation = self.operation.try_lock().map_err(|_| operation_in_progress())?;
        let mut registry = self.load_registry()?;
        registry.entry(pack_id)?;
        registry.verified_pack = Some(pack_id.to_owned());
        self.save_registry(registry, None)
    }

    pub fn remove_pack(&self, pack_id: &str) -> Result<(), IrisError> {
        let _operation = self.operation.try_lock().map_err(|_| operation_in_progress())?;
        let mut registry = self.load_registry()?;
        let Ok(entry) = registry.entry(pack_id).cloned() else {
            return Ok(());
        };
        entry.record.validate()?;
        let active = self.read_active_record()?;
        let removed_active = active.as_ref().filter(|record| record.identity.pack_id == pack_id);
        let previous = self.read_previous_record()?;
        let removed_previous = previous.as_ref().filter(|record| record.identity.pack_id == pack_id);
        registry.entries.retain(|entry| entry.summary.pack_id != pack_id);
        if registry.previous_active.as_deref() == Some(pack_id) {
            registry.previous_active = None;
        }
        if registry.verified_pack.as_deref() == Some(pack_id) {
            registry.verified_pack = None;
        }
        // Null pointers preserve atomicity across the same metadata paths as activation.
        let mut writes = Vec::new();
        if removed_previous.is_some() {
            writes.push((PREVIOUS, json_bytes(&Option::<Record>::None)?));
        }
        if removed_active.is_some() {
            registry.set_active(None);
        }
        registry.initialized = true;
        writes.push((REGISTRY, json_bytes(&registry)?));
        if removed_active.is_some() {
            writes.push((ACTIVE, json_bytes(&Option::<Record>::None)?));
        }
        publish_metadata(&self.root, writes, None)?;
        if removed_active.is_some() {
            *self.active.write() = None;
        }
        for record in [Some(&entry.record), removed_active, removed_previous].into_iter().flatten() {
            if registry.entries.iter().any(|entry| entry.record.directory == record.directory) {
                continue;
            }
            if let Err(error) = fs::remove_dir_all(self.root.join(&record.directory)) {
                if error.kind() != std::io::ErrorKind::NotFound {
                    tracing::warn!(kind = ?error.kind(), "failed to remove unused source pack files");
                }
            }
        }
        Ok(())
    }

    pub(super) fn activate(
        &self,
        mut registry: Registry,
        record: Record,
        pack: Arc<ActivePack>,
        cancel: &CancellationToken,
    ) -> Result<(), IrisError> {
        let previous = self.read_active_record()?;
        let mut writes = Vec::new();
        if let Some(previous) = previous.filter(|old| old != &record) {
            registry.previous_active = Some(previous.identity.pack_id.clone());
            writes.push((PREVIOUS, json_bytes(&previous)?));
        }
        registry.set_active(Some(&record));
        registry.initialized = true;
        writes.push((REGISTRY, json_bytes(&registry)?));
        // The active pointer commits the change after the artifacts and registry are durable.
        writes.push((ACTIVE, json_bytes(&record)?));
        publish_metadata(&self.root, writes, Some(cancel))?;
        *self.active.write() = Some(Current { record, pack });
        Ok(())
    }

    /// Use the host's persisted identity when installing a known pack.
    pub fn set_config_id_resolver(&mut self, resolver: Arc<ConfigIdResolver>) {
        self.config_id_resolver = Some(resolver);
    }

    fn resolve_config_id(&self, pack_id: &str) -> Result<Option<String>, IrisError> {
        match &self.config_id_resolver {
            Some(resolve) => Ok(resolve(pack_id)?.filter(|id| !id.trim().is_empty())),
            None => Ok(None),
        }
    }

    pub(super) fn install_etag(&self, fingerprint: &[u8; 32]) -> Result<Option<String>, IrisError> {
        let active = self.active.read();
        let Some(record) = active.as_ref().map(|current| &current.record)
            .filter(|record| record.identity.subscription_fingerprint == fingerprint)
        else {
            return Ok(None);
        };
        // Request the manifest again when a 304 would keep the old cache identity.
        if record.etag.is_some() && self.resolve_config_id(&record.identity.pack_id)?
            .is_some_and(|id| id != record.identity.config_id)
        {
            return Ok(None);
        }
        Ok(record.etag.clone())
    }

    pub(super) fn existing_config_id(
        &self,
        registry: &Registry,
        pack_id: &str,
        supplied: Option<&str>,
    ) -> Result<Option<String>, IrisError> {
        if let Some(id) = self.resolve_config_id(pack_id)? {
            return Ok(Some(id));
        }
        let active = self.read_active_record()?;
        let registered = registry.entry(pack_id).ok().map(|entry| &entry.record);
        Ok(active.as_ref().filter(|record| record.identity.pack_id == pack_id)
            .into_iter()
            .chain(registered)
            .map(|record| record.identity.config_id.as_str())
            .chain(supplied)
            .find(|id| !id.trim().is_empty())
            .map(str::to_owned))
    }

    pub(super) fn load_registry(&self) -> Result<Registry, IrisError> {
        self.reconciled_registry(self.read_registry()?)
    }

    pub(super) fn repair_registry(&self) -> Result<(), IrisError> {
        let stored = self.read_registry()?;
        let repaired = self.reconciled_registry(stored.clone())?;
        if repaired != stored {
            self.save_registry(repaired, None)?;
        }
        Ok(())
    }

    fn read_registry(&self) -> Result<Registry, IrisError> {
        Ok(read_json::<Option<Registry>>(&self.root.join(REGISTRY), "源包注册表损坏")?
            .flatten().unwrap_or_default())
    }

    fn reconciled_registry(&self, mut registry: Registry) -> Result<Registry, IrisError> {
        let active = self.read_active_record()?;
        let scan = registry.entries.is_empty() && (!registry.initialized || active.is_some());
        if let Some(record) = active.as_ref() {
            if registry.entry(&record.identity.pack_id).is_err()
                || registry.active_directory.as_ref().is_some_and(|path| path != &record.directory)
            {
                registry.upsert(entry_for_record(record.clone(), None, true, &self.root));
            }
        }
        if scan {
            for record in self.recoverable_records()? {
                if registry.entry(&record.identity.pack_id).is_err() {
                    registry.upsert(entry_for_record(record, None, false, &self.root));
                }
            }
        }
        registry.set_active(active.as_ref());
        Ok(registry)
    }

    fn recoverable_records(&self) -> Result<Vec<Record>, IrisError> {
        let mut records = self.read_previous_record().unwrap_or_else(|error| {
            tracing::warn!(code = ?error.code, "failed to recover previous source pack record");
            None
        }).filter(|record| record.read_artifacts(&self.root).is_ok()).into_iter().collect::<Vec<_>>();
        let mut paths = pack_directories(&self.root, |name| name.starts_with("pack-"))?;
        for pack in pack_directories(&self.root.join("packs"), |_| true)? {
            paths.extend(pack_directories(&pack, |_| true)?);
            paths.push(pack);
        }
        for path in paths {
            let Ok(Some(record)) = self.read_record(&path.join(PACK_RECORD)) else {
                continue;
            };
            if self.root.join(&record.directory) == path && record.read_artifacts(&self.root).is_ok() {
                records.push(record);
            }
        }
        Ok(records)
    }

    pub(super) fn read_active_record(&self) -> Result<Option<Record>, IrisError> {
        Ok(self.read_active_pointer()?.flatten())
    }

    pub(super) fn read_active_pointer(&self) -> Result<Option<Option<Record>>, IrisError> {
        let pointer = read_json::<Option<Record>>(&self.root.join(ACTIVE), "源包活动记录损坏")?;
        if let Some(Some(record)) = &pointer {
            record.validate()?;
        }
        Ok(pointer)
    }

    pub(super) fn registered_active_record(&self) -> Result<Option<Record>, IrisError> {
        let registry = self.read_registry()?;
        Ok(registry.entries.into_iter().find(|entry| {
            entry.summary.is_active && registry.active_directory.as_ref()
                .is_none_or(|directory| directory == &entry.record.directory)
        }).map(|entry| entry.record))
    }

    fn read_previous_record(&self) -> Result<Option<Record>, IrisError> {
        self.read_record(&self.root.join(PREVIOUS))
    }

    fn read_record(&self, path: &Path) -> Result<Option<Record>, IrisError> {
        let record = read_json::<Option<Record>>(path, "源包活动记录损坏")?.flatten();
        if let Some(record) = &record {
            record.validate()?;
        }
        Ok(record)
    }

    pub(super) fn save_registry(&self, mut registry: Registry, cancel: Option<&CancellationToken>) -> Result<(), IrisError> {
        registry.initialized = true;
        fs::create_dir_all(&self.root).map_err(storage)?;
        publish_metadata(&self.root, vec![(REGISTRY, json_bytes(&registry)?)], cancel)
    }
}

fn pack_directories(root: &Path, include: impl Fn(&str) -> bool) -> Result<Vec<std::path::PathBuf>, IrisError> {
    let entries = match fs::read_dir(root) {
        Ok(entries) => entries,
        Err(error) if error.kind() == std::io::ErrorKind::NotFound => return Ok(Vec::new()),
        Err(error) => return Err(storage(error)),
    };
    let mut paths = Vec::new();
    for entry in entries {
        let entry = entry.map_err(storage)?;
        if entry.file_type().map_err(storage)?.is_dir() && entry.file_name().to_str().is_some_and(&include) {
            paths.push(entry.path());
        }
    }
    paths.sort();
    Ok(paths)
}

pub(super) fn now() -> u64 {
    SystemTime::now().duration_since(UNIX_EPOCH).unwrap_or_default().as_secs()
}

pub(super) fn entry_for_record(record: Record, local_path: Option<String>, active: bool, root: &Path) -> Entry {
    let source = match &record.subscription_url {
        Some(url) => PackSource::Subscription { url: url.clone(), etag: record.etag.clone() },
        None => PackSource::LocalImport { origin_path: local_path.unwrap_or_default() },
    };
    let base = root.join(&record.directory);
    Entry {
        summary: InstalledPackSummary {
            pack_id: record.manifest.pack_id.clone(),
            name: record.manifest.name.clone(),
            version: record.manifest.version.clone(),
            source,
            manifest: record.manifest.clone(),
            bundle_path: base.join("bundle.js").to_string_lossy().into_owned(),
            sites_path: base.join("sites.json").to_string_lossy().into_owned(),
            installed_at: now(),
            last_checked_at: None,
            auto_update: record.subscription_url.is_some(),
            is_active: active,
        },
        record,
    }
}

fn no_previous() -> IrisError {
    verification("没有可回滚的源包")
}

fn operation_in_progress() -> IrisError {
    IrisError::new(ErrorCode::Storage, "另一项源包操作正在进行").retryable(true)
}
