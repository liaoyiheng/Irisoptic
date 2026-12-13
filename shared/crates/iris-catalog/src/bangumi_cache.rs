use std::collections::HashMap;
use std::fs;
use std::future::Future;
use std::hash::Hash;
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::{
    Arc, Weak,
    atomic::{AtomicU64, Ordering},
};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

use chrono::Utc;
use iris_model::{CatalogKind, IrisError};
use serde::{Deserialize, Serialize, de::DeserializeOwned};
use sha2::{Digest, Sha256};

use super::parse::parse_calendar;
use super::{
    BangumiCalendar, BangumiClient, BangumiDetail, BangumiEntityDetail, BangumiPage, BrowseFilter,
    RequestVersion, calendar_weekday,
};
use crate::http;

const PAGE_TTL: u64 = 300;
const DETAIL_TTL: u64 = 600;
const TABLE_CAPACITY: usize = 64;
const DISK_PAGE_TTL: u64 = 21_600;
const DISK_DETAIL_TTL: u64 = 3_600;
const DISK_DETAIL_CAPACITY: usize = 24;
static TEMP_FILE_SEQUENCE: AtomicU64 = AtomicU64::new(0);
type TokenHash = [u8; 32];
type RefreshKey = (&'static str, TokenHash);

#[derive(Serialize, Deserialize)]
struct DiskEntry<T> {
    saved_at_unix_secs: u64,
    config_hash: [u8; 32],
    value: T,
}

#[derive(Deserialize)]
struct DiskHeader {
    config_hash: [u8; 32],
}

#[derive(Default)]
pub(super) struct BangumiCache {
    pub calendar: CacheTable<TokenHash, BangumiCalendar, PAGE_TTL>,
    pub browse: CacheTable<(TokenHash, BrowseFilter, u32, u32), BangumiPage, PAGE_TTL>,
    pub search: CacheTable<(TokenHash, String, u32, u32), BangumiPage, PAGE_TTL>,
    pub subjects: CacheTable<(TokenHash, String), BangumiDetail, DETAIL_TTL>,
    pub entities: CacheTable<(TokenHash, CatalogKind, String), BangumiEntityDetail, DETAIL_TTL>,
    dir: Option<PathBuf>,
    refreshing: HashMap<RefreshKey, Weak<()>>,
}

impl BangumiCache {
    pub fn clear_memory(&mut self) -> Option<PathBuf> {
        let dir = self.dir.clone();
        *self = Self {
            dir: dir.clone(),
            ..Self::default()
        };
        dir
    }

    fn start_refresh(
        &mut self,
        key: RefreshKey,
    ) -> Option<(tokio::runtime::Handle, RefreshKey, Arc<()>)> {
        let runtime = tokio::runtime::Handle::try_current().ok()?;
        self.refreshing
            .retain(|_, active| active.strong_count() > 0);
        if self.refreshing.contains_key(&key) {
            return None;
        }
        let active = Arc::new(());
        self.refreshing.insert(key, Arc::downgrade(&active));
        Some((runtime, key, active))
    }
}

pub(super) fn remove_disk_cache(dir: &Path, keep_config_hash: Option<[u8; 32]>) {
    for entry in directory_entries(dir) {
        if !is_cache_file(&entry.file_name().to_string_lossy()) {
            continue;
        }
        let path = entry.path();
        if let Some(keep) = keep_config_hash
            && fs::read(&path)
                .ok()
                .and_then(|bytes| serde_json::from_slice::<DiskHeader>(&bytes).ok())
                .is_some_and(|header| header.config_hash == keep)
        {
            continue;
        }
        let _ = fs::remove_file(path);
    }
}

pub(super) fn config_hash_for(config: &super::BangumiConfig, token: Option<&str>) -> [u8; 32] {
    let token_hash: TokenHash = Sha256::digest(token.unwrap_or_default()).into();
    let mut hash = Sha256::new();
    hash.update(config.api_base.as_bytes());
    hash.update(b"\0");
    hash.update(config.image_base.as_deref().unwrap_or_default().as_bytes());
    hash.update(b"\0");
    hash.update(hex::encode(token_hash));
    hash.finalize().into()
}

fn read_disk<T: DeserializeOwned>(
    dir: &Path,
    name: &str,
    config_hash: [u8; 32],
    ttl: u64,
) -> Option<(T, u64)> {
    let bytes = fs::read(dir.join(name)).ok()?;
    let entry: DiskEntry<T> = serde_json::from_slice(&bytes).ok()?;
    let age = unix_seconds()?.checked_sub(entry.saved_at_unix_secs)?;
    (entry.config_hash == config_hash && age <= ttl).then_some((entry.value, age))
}

fn write_disk<T: Serialize>(
    dir: &Path,
    name: &str,
    config_hash: [u8; 32],
    value: &T,
) -> Option<()> {
    let entry = DiskEntry {
        saved_at_unix_secs: unix_seconds()?,
        config_hash,
        value,
    };
    let bytes = serde_json::to_vec(&entry).ok()?;
    fs::create_dir_all(dir).ok()?;
    let seq = TEMP_FILE_SEQUENCE.fetch_add(1, Ordering::Relaxed);
    let temp = dir.join(format!("{name}.tmp.{}.{seq}", std::process::id()));
    let mut file = fs::OpenOptions::new()
        .write(true)
        .create_new(true)
        .open(&temp)
        .ok()?;
    let written = file.write_all(&bytes);
    drop(file);
    let result = written.and_then(|()| fs::rename(&temp, dir.join(name)));
    if result.is_err() {
        let _ = fs::remove_file(temp);
    }
    result.ok()
}

fn unix_seconds() -> Option<u64> {
    Some(SystemTime::now().duration_since(UNIX_EPOCH).ok()?.as_secs())
}

fn directory_entries(dir: &Path) -> impl Iterator<Item = fs::DirEntry> {
    fs::read_dir(dir)
        .into_iter()
        .flatten()
        .filter_map(Result::ok)
}

fn is_subject_file(name: &str) -> bool {
    name.strip_prefix("subject_")
        .and_then(|id| id.strip_suffix(".json"))
        .is_some_and(is_numeric_id)
}

fn is_numeric_id(id: &str) -> bool {
    !id.is_empty() && id.bytes().all(|byte| byte.is_ascii_digit())
}

fn is_cache_file(name: &str) -> bool {
    matches!(
        name,
        "calendar.json" | "browse_default.json" | "browse_rank.json"
    ) || is_subject_file(name)
}

fn prune_subjects(dir: &Path) {
    let mut subjects: Vec<_> = directory_entries(dir)
        .filter(|entry| is_subject_file(&entry.file_name().to_string_lossy()))
        .map(|entry| {
            let modified = entry
                .metadata()
                .and_then(|metadata| metadata.modified())
                .ok();
            (modified, entry.path())
        })
        .collect();
    subjects.sort_unstable();
    let excess = subjects.len().saturating_sub(DISK_DETAIL_CAPACITY);
    for (_, path) in subjects.into_iter().take(excess) {
        let _ = fs::remove_file(path);
    }
}

fn browse_file(filter: &BrowseFilter, offset: u32, limit: u32) -> Option<&'static str> {
    if filter.tag.is_some()
        || filter.year.is_some()
        || filter.season.is_some()
        || offset != 0
        || limit != 20
    {
        return None;
    }
    match filter.sort.as_deref() {
        None => Some("browse_default.json"),
        Some("rank") => Some("browse_rank.json"),
        _ => None,
    }
}

pub(super) struct CacheTable<K, V, const TTL: u64> {
    entries: HashMap<K, (Instant, V)>,
}

impl<K, V, const TTL: u64> Default for CacheTable<K, V, TTL> {
    fn default() -> Self {
        Self {
            entries: HashMap::new(),
        }
    }
}

impl<K: Eq + Hash, V: Clone, const TTL: u64> CacheTable<K, V, TTL> {
    pub fn get(&self, key: &K) -> Option<V> {
        let (expires, value) = self.entries.get(key)?;
        (*expires > Instant::now()).then(|| value.clone())
    }

    pub fn insert(&mut self, key: K, value: &V) {
        self.insert_for(key, value, TTL);
    }

    fn insert_for(&mut self, key: K, value: &V, ttl: u64) {
        let now = Instant::now();
        if self.entries.len() == TABLE_CAPACITY && !self.entries.contains_key(&key) {
            self.entries.retain(|_, (expires, _)| *expires > now);
            if self.entries.len() == TABLE_CAPACITY {
                self.entries.clear();
            }
        }
        self.entries
            .insert(key, (now + Duration::from_secs(ttl), value.clone()));
    }
}

impl RequestVersion {
    pub(super) fn token_hash(&self) -> TokenHash {
        Sha256::digest(self.access_token.as_deref().unwrap_or_default()).into()
    }

    fn config_hash(&self, _token_hash: TokenHash) -> [u8; 32] {
        config_hash_for(&self.config, self.access_token.as_deref())
    }
}

impl BangumiClient {
    pub fn set_cache_dir(&self, dir: PathBuf) {
        let mut cache = self.cache.lock();
        if cache.dir.as_ref() != Some(&dir) {
            cache.dir = Some(dir);
            cache.refreshing.clear();
        }
    }

    pub async fn calendar_with_options(
        &self,
        force_refresh: bool,
    ) -> Result<BangumiCalendar, IrisError> {
        let version = self.request_version()?;
        let key = version.token_hash();
        let mut calendar = self
            .cached_page(
                version,
                key,
                Some("calendar.json"),
                force_refresh,
                |cache| &mut cache.calendar,
                |version| async move {
                    let request = iris_model::HttpRequest::get(format!(
                        "{}/calendar",
                        version.config.api_base
                    ));
                    let raw = version.request(request).await?;
                    parse_calendar(raw, &version.config)
                },
            )
            .await?;
        calendar.today_weekday = calendar_weekday(Utc::now());
        Ok(calendar)
    }

    pub async fn browse_subjects_with_options(
        &self,
        filter: &BrowseFilter,
        offset: u32,
        limit: u32,
        force_refresh: bool,
    ) -> Result<BangumiPage, IrisError> {
        let version = self.request_version()?;
        let key = (
            version.token_hash(),
            filter.clone(),
            offset,
            limit.clamp(1, 50),
        );
        let file = browse_file(filter, offset, limit);
        let filter = filter.clone();
        self.cached_page(
            version,
            key,
            file,
            force_refresh,
            |cache| &mut cache.browse,
            move |version| async move { version.fetch_browse(&filter, offset, limit).await },
        )
        .await
    }

    async fn cached_page<K, V, Fut>(
        &self,
        version: RequestVersion,
        key: K,
        file: Option<&'static str>,
        force_refresh: bool,
        table: fn(&mut BangumiCache) -> &mut CacheTable<K, V, PAGE_TTL>,
        fetch: impl FnOnce(RequestVersion) -> Fut + Send + 'static,
    ) -> Result<V, IrisError>
    where
        K: Eq + Hash + Clone + Send + 'static,
        V: Clone + Serialize + DeserializeOwned + Send + 'static,
        Fut: Future<Output = Result<V, IrisError>> + Send + 'static,
    {
        let disk = file.map(|name| (name, version.config_hash(version.token_hash())));
        let (hit, dir) = self.with_cache(&version, |cache| {
            let hit = if force_refresh {
                if let Some(disk) = disk {
                    cache.refreshing.remove(&disk);
                }
                None
            } else {
                table(cache).get(&key)
            };
            (hit, cache.dir.clone())
        })?;
        if let Some(page) = hit {
            return Ok(page);
        }
        let disk_hit = (!force_refresh)
            .then(|| {
                let (name, hash) = disk?;
                let (page, age) = read_disk(dir.as_deref()?, name, hash, DISK_PAGE_TTL)?;
                Some((page, age, (name, hash)))
            })
            .flatten();
        if let Some((page, age, disk_key)) = disk_hit {
            let hit = self.with_cache(&version, |cache| {
                if let Some(page) = table(cache).get(&key) {
                    return Some((page, None));
                }
                if cache.dir != dir {
                    return None;
                }
                table(cache).insert_for(key.clone(), &page, PAGE_TTL.min(DISK_PAGE_TTL - age));
                let refresh = (age > PAGE_TTL)
                    .then(|| cache.start_refresh(disk_key))
                    .flatten();
                Some((page, refresh))
            })?;
            if let Some((page, refresh)) = hit {
                if let Some((runtime, disk, running)) = refresh {
                    let cache = self.cache.clone();
                    runtime.spawn(async move {
                        if let Ok(page) = fetch(version.clone()).await {
                            let dir = {
                                let mut cache = cache.lock();
                                let current = cache
                                    .refreshing
                                    .get(&disk)
                                    .is_some_and(|entry| entry.ptr_eq(&Arc::downgrade(&running)));
                                if !current || version.cancel.is_cancelled() {
                                    return;
                                }
                                table(&mut cache).insert(key, &page);
                                cache.dir.clone()
                            };
                            if let Some(dir) = dir {
                                write_disk(&dir, disk.0, disk.1, &page);
                            }
                        }
                    });
                }
                return Ok(page);
            }
        }
        let page = fetch(version.clone()).await?;
        let dir = self.with_cache(&version, |cache| {
            table(cache).insert(key, &page);
            if let Some(disk) = disk {
                cache.refreshing.remove(&disk);
            }
            cache.dir.clone()
        })?;
        if let (Some(dir), Some((name, hash))) = (dir, disk) {
            write_disk(&dir, name, hash, &page);
        }
        Ok(page)
    }

    pub(super) fn cached_subject(
        &self,
        version: &RequestVersion,
        id: &str,
    ) -> Result<Option<BangumiDetail>, IrisError> {
        let token_hash = version.token_hash();
        let key = (token_hash, id.to_owned());
        let (hit, dir) = self.with_cache(version, |cache| {
            (cache.subjects.get(&key), cache.dir.clone())
        })?;
        if hit.is_some() || !is_numeric_id(id) {
            return Ok(hit);
        }
        let Some(dir) = dir else {
            return Ok(None);
        };
        let Some((detail, age)) = read_disk::<BangumiDetail>(
            &dir,
            &format!("subject_{id}.json"),
            version.config_hash(token_hash),
            DISK_DETAIL_TTL,
        ) else {
            return Ok(None);
        };
        if !detail.relation_errors.is_empty() || detail.detail.item.key.id != id {
            return Ok(None);
        }
        self.with_cache(version, |cache| {
            if let Some(current) = cache.subjects.get(&key) {
                return Some(current);
            }
            if cache.dir.as_deref() != Some(dir.as_path()) {
                return None;
            }
            cache
                .subjects
                .insert_for(key, &detail, DETAIL_TTL.min(DISK_DETAIL_TTL - age));
            Some(detail)
        })
    }

    pub(super) fn cache_subject(
        &self,
        version: &RequestVersion,
        id: &str,
        detail: &BangumiDetail,
    ) -> Result<(), IrisError> {
        let token_hash = version.token_hash();
        let dir = self.with_cache(version, |cache| {
            if !detail.relation_errors.is_empty() {
                return None;
            }
            cache.subjects.insert((token_hash, id.to_owned()), detail);
            cache.dir.clone()
        })?;
        if let Some(dir) = dir
            && is_numeric_id(id)
            && write_disk(
                &dir,
                &format!("subject_{id}.json"),
                version.config_hash(token_hash),
                detail,
            )
            .is_some()
        {
            prune_subjects(&dir);
        }
        Ok(())
    }

    pub(super) fn with_cache<T>(
        &self,
        version: &RequestVersion,
        access: impl FnOnce(&mut BangumiCache) -> T,
    ) -> Result<T, IrisError> {
        let mut cache = self.cache.lock();
        http::check_cancel(&version.cancel)?;
        Ok(access(&mut cache))
    }
}

#[cfg(test)]
#[path = "bangumi_cache_tests.rs"]
mod tests;
