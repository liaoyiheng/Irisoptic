use std::collections::HashMap;
use std::future::Future;
use std::hash::Hash;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Weak};
use std::time::{Duration, Instant};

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

#[path = "bangumi_disk.rs"]
mod disk;
use disk::is_numeric_id;
pub(super) use disk::remove_disk_cache;

const PAGE_TTL: u64 = 300;
const DETAIL_TTL: u64 = 600;
const TABLE_CAPACITY: usize = 64;
const DISK_PAGE_TTL: u64 = 21_600;
const DISK_DETAIL_TTL: u64 = 3_600;
type TokenHash = [u8; 32];
type RefreshKey = (&'static str, TokenHash);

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

    fn lookup_page<K: Eq + Hash, V: Clone>(
        &mut self,
        key: &K,
        disk: Option<RefreshKey>,
        force_refresh: bool,
        table: fn(&mut BangumiCache) -> &mut CacheTable<K, V, PAGE_TTL>,
    ) -> (Option<V>, Option<DiskRead<V>>) {
        let hit = if force_refresh {
            if let Some(disk) = disk {
                self.refreshing.remove(&disk);
            }
            None
        } else {
            table(self).get(key)
        };
        let read = match (hit.is_none() && !force_refresh, self.dir.clone(), disk) {
            (true, Some(dir), Some(key)) => {
                Some((table(self).page_read(dir.clone(), key), dir, key))
            }
            _ => None,
        };
        (hit, read)
    }

    fn publish_refresh<K: Eq + Hash, V: Clone>(
        &mut self,
        disk: RefreshKey,
        running: &Arc<()>,
        version: &RequestVersion,
        table: fn(&mut BangumiCache) -> &mut CacheTable<K, V, PAGE_TTL>,
        key: K,
        page: &V,
    ) -> Option<PathBuf> {
        let current = self
            .refreshing
            .get(&disk)
            .is_some_and(|entry| entry.ptr_eq(&Arc::downgrade(running)));
        if !current || version.cancel.is_cancelled() {
            return None;
        }
        table(self).insert(key, page);
        self.dir.clone()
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

type DiskRead<V> = (Arc<PageRead<V>>, PathBuf, RefreshKey);
type PageRead<V> = tokio::sync::OnceCell<Option<(V, u64)>>;

pub(super) struct CacheTable<K, V, const TTL: u64> {
    reads: HashMap<(PathBuf, RefreshKey), Weak<PageRead<V>>>,
    entries: HashMap<K, (Instant, V)>,
}

impl<K, V, const TTL: u64> Default for CacheTable<K, V, TTL> {
    fn default() -> Self {
        Self {
            entries: HashMap::new(),
            reads: HashMap::new(),
        }
    }
}

impl<K: Eq + Hash, V: Clone, const TTL: u64> CacheTable<K, V, TTL> {
    // Concurrent cold readers must see the same snapshot even if the background
    // refresh publishes a fresh value before the second reader resumes.
    fn page_read(&mut self, dir: PathBuf, key: RefreshKey) -> Arc<PageRead<V>> {
        self.reads.retain(|_, cell| cell.strong_count() > 0);
        let slot = self.reads.entry((dir, key)).or_default();
        if let Some(cell) = slot.upgrade() {
            return cell;
        }
        let cell = Arc::new(PageRead::new());
        *slot = Arc::downgrade(&cell);
        cell
    }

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
        V: Clone + Serialize + DeserializeOwned + Send + Sync + 'static,
        Fut: Future<Output = Result<V, IrisError>> + Send + 'static,
    {
        let disk = file.map(|name| (name, version.config_hash(version.token_hash())));
        let (hit, read) = self.with_cache(&version, |cache| {
            cache.lookup_page(&key, disk, force_refresh, table)
        })?;
        if let Some(page) = hit {
            return Ok(page);
        }
        if let Some((cell, dir, disk_key)) = read
            && let Some((page, age)) = cell
                .get_or_init(|| disk::read(&dir, disk_key.0, disk_key.1, DISK_PAGE_TTL))
                .await
                .clone()
        {
            let hit = self.with_cache(&version, |cache| {
                if table(cache).get(&key).is_some() {
                    return Some((page, None));
                }
                if cache.dir.as_ref() != Some(&dir) {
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
                            let dir = cache
                                .lock()
                                .publish_refresh(disk, &running, &version, table, key, &page);
                            if let Some(dir) = dir {
                                disk::write(dir, disk.0.into(), disk.1, page, version.cancel).await;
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
            disk::write(dir, name.into(), hash, page.clone(), version.cancel.clone()).await;
            http::check_cancel(&version.cancel)?;
        }
        Ok(page)
    }

    pub(super) async fn cached_subject(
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
        let Some((detail, age)) = disk::read::<BangumiDetail>(
            &dir,
            &format!("subject_{id}.json"),
            version.config_hash(token_hash),
            DISK_DETAIL_TTL,
        )
        .await
        else {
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

    pub(super) async fn cache_subject(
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
        {
            disk::write(
                dir,
                format!("subject_{id}.json"),
                version.config_hash(token_hash),
                detail.clone(),
                version.cancel.clone(),
            )
            .await;
            http::check_cancel(&version.cancel)?;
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
