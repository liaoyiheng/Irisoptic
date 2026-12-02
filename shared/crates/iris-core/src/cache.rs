use std::collections::{BTreeMap, HashMap};
use std::sync::Arc;
use std::time::{Duration, Instant};

use iris_model::{
    ConfigCandidate, IrisError, MediaPage, SiteDescriptor, SiteHomeData, SourcePackDetailOutcome,
};

use crate::IrisCore;
use crate::source_pack_adapter::SOURCE_PACK_CONFIG_ID;

const SITE_HOME_CACHE_TTL: Duration = Duration::from_secs(5 * 60);
const SITE_HOME_CACHE_MAX_ENTRIES: usize = 32;

const SITE_LIST_CACHE_TTL: Duration = Duration::from_secs(2 * 60);
const SITE_LIST_CACHE_MAX_ENTRIES: usize = 64;

const SITE_DETAIL_CACHE_TTL: Duration = Duration::from_secs(3 * 60);
const SITE_DETAIL_CACHE_MAX_ENTRIES: usize = 64;

pub(crate) type SiteListCacheKey = (String, String, BTreeMap<String, String>, u32);
pub(crate) type SiteDetailCacheKey = (String, String);

/// Pre-merged active configuration, source-pack sites, and O(1) site index cached in memory.
#[derive(Debug, Clone)]
pub(crate) struct ActiveConfigSnapshot {
    pub config_id: Option<String>,
    pub candidate: Option<Arc<ConfigCandidate>>,
    pub source_pack_installed: bool,
    pub config_sites: Vec<SiteDescriptor>,
    pub merged_sites: Vec<SiteDescriptor>,
    pub site_index: HashMap<String, CachedSiteEntry>,
}

#[derive(Debug, Clone)]
pub(crate) struct CachedSiteEntry {
    pub config_id: String,
    pub site: SiteDescriptor,
    pub spider_spec: Option<String>,
}

#[derive(Default)]
pub(crate) struct ActiveConfigCache {
    generation: u64,
    snapshot: Option<Arc<ActiveConfigSnapshot>>,
}

impl ActiveConfigCache {
    fn put_if_gen(&mut self, expected_gen: u64, snapshot: Arc<ActiveConfigSnapshot>) {
        if self.generation == expected_gen {
            self.snapshot = Some(snapshot);
        }
    }

    pub(crate) fn invalidate(&mut self) {
        self.generation = self.generation.wrapping_add(1);
        self.snapshot = None;
    }
}

struct TtlCacheEntry<V> {
    value: V,
    cached_at: Instant,
    last_used_seq: u64,
}

/// Bounded in-memory cache with per-entry TTL, LRU eviction, and generation-guarded writes.
pub(crate) struct TtlCache<K, V> {
    entries: HashMap<K, TtlCacheEntry<V>>,
    ttl: Duration,
    max_entries: usize,
    generation: u64,
    access_seq: u64,
}

impl<K, V> TtlCache<K, V>
where
    K: Eq + std::hash::Hash + Clone,
    V: Clone,
{
    pub(crate) fn new(ttl: Duration, max_entries: usize) -> Self {
        Self {
            entries: HashMap::new(),
            ttl,
            max_entries,
            generation: 0,
            access_seq: 0,
        }
    }

    fn next_seq(&mut self) -> u64 {
        self.access_seq = self.access_seq.wrapping_add(1);
        self.access_seq
    }

    pub(crate) fn get(&mut self, key: &K, now: Instant) -> (Option<V>, u64) {
        let is_fresh = self
            .entries
            .get(key)
            .is_some_and(|entry| now.saturating_duration_since(entry.cached_at) < self.ttl);
        if is_fresh {
            let seq = self.next_seq();
            if let Some(entry) = self.entries.get_mut(key) {
                entry.last_used_seq = seq;
                return (Some(entry.value.clone()), self.generation);
            }
        } else {
            self.entries.remove(key);
        }
        (None, self.generation)
    }

    pub(crate) fn insert_if_gen(
        &mut self,
        key: K,
        value: V,
        now: Instant,
        expected_gen: u64,
    ) {
        if self.generation != expected_gen || self.max_entries == 0 {
            return;
        }
        let ttl = self.ttl;
        self.entries
            .retain(|_, entry| now.saturating_duration_since(entry.cached_at) < ttl);
        if !self.entries.contains_key(&key) && self.entries.len() >= self.max_entries {
            if let Some(lru_key) = self
                .entries
                .iter()
                .min_by_key(|(_, entry)| entry.last_used_seq)
                .map(|(k, _)| k.clone())
            {
                self.entries.remove(&lru_key);
            }
        }
        let seq = self.next_seq();
        self.entries.insert(
            key,
            TtlCacheEntry {
                value,
                cached_at: now,
                last_used_seq: seq,
            },
        );
    }

    pub(crate) fn clear(&mut self) {
        self.generation = self.generation.wrapping_add(1);
        self.entries.clear();
    }

    #[cfg(test)]
    pub(crate) fn len(&self) -> usize {
        self.entries.len()
    }
}

/// Short-TTL bounded caches for `site_home`, `site_list`, and `site_detail_rich`.
pub(crate) struct VodResponseCache {
    pub home: TtlCache<String, SiteHomeData>,
    pub list: TtlCache<SiteListCacheKey, MediaPage>,
    pub detail_rich: TtlCache<SiteDetailCacheKey, SourcePackDetailOutcome>,
}

impl Default for VodResponseCache {
    fn default() -> Self {
        Self {
            home: TtlCache::new(SITE_HOME_CACHE_TTL, SITE_HOME_CACHE_MAX_ENTRIES),
            list: TtlCache::new(SITE_LIST_CACHE_TTL, SITE_LIST_CACHE_MAX_ENTRIES),
            detail_rich: TtlCache::new(SITE_DETAIL_CACHE_TTL, SITE_DETAIL_CACHE_MAX_ENTRIES),
        }
    }
}

impl VodResponseCache {
    pub(crate) fn clear_all(&mut self) {
        self.home.clear();
        self.list.clear();
        self.detail_rich.clear();
    }
}

impl IrisCore {
    pub(crate) fn load_active_config_snapshot(
        &self,
    ) -> Result<Arc<ActiveConfigSnapshot>, IrisError> {
        let generation = {
            let guard = self
                .active_config_cache
                .lock()
                .map_err(|e| IrisError::Internal(format!("active config cache poisoned: {e}")))?;
            if let Some(snap) = &guard.snapshot {
                return Ok(Arc::clone(snap));
            }
            guard.generation
        };

        let active_cfg = self.store.get_active_config()?;
        let pack_sites = self.active_source_pack_sites()?;
        let source_pack_installed = self.source_pack_status().installed;

        let (config_id, candidate, config_sites) = match active_cfg {
            Some((record, cand)) => {
                let overrides = self.store.get_site_overrides(&record.id)?;
                let merged_cfg_sites = self.merge_sites(cand.sites.clone(), overrides);
                (Some(record.id), Some(Arc::new(cand)), merged_cfg_sites)
            }
            None => (None, None, Vec::new()),
        };

        let mut site_index = HashMap::with_capacity(config_sites.len() + pack_sites.len());
        if let (Some(cfg_id), Some(cand)) = (&config_id, &candidate) {
            for site in &config_sites {
                site_index
                    .entry(site.key.clone())
                    .or_insert_with(|| CachedSiteEntry {
                        config_id: cfg_id.clone(),
                        site: site.clone(),
                        spider_spec: cand.spider.clone(),
                    });
            }
        }

        let mut merged_sites = config_sites.clone();
        for site in pack_sites {
            if !site_index.contains_key(&site.key) {
                site_index.insert(
                    site.key.clone(),
                    CachedSiteEntry {
                        config_id: SOURCE_PACK_CONFIG_ID.to_string(),
                        site: site.clone(),
                        spider_spec: None,
                    },
                );
            }
            if !merged_sites.iter().any(|existing| existing.key == site.key) {
                merged_sites.push(site);
            }
        }

        let snapshot = Arc::new(ActiveConfigSnapshot {
            config_id,
            candidate,
            source_pack_installed,
            config_sites,
            merged_sites,
            site_index,
        });

        let mut guard = self
            .active_config_cache
            .lock()
            .map_err(|e| IrisError::Internal(format!("active config cache poisoned: {e}")))?;
        guard.put_if_gen(generation, Arc::clone(&snapshot));
        Ok(snapshot)
    }

    pub(crate) fn invalidate_config_and_vod_caches(&self) {
        let mut cfg_guard = self
            .active_config_cache
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        cfg_guard.invalidate();
        drop(cfg_guard);

        let mut vod_guard = self
            .vod_cache
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        vod_guard.clear_all();
    }

    pub(crate) fn invalidate_detail_cache(&self) {
        let mut vod_guard = self
            .vod_cache
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        vod_guard.detail_rich.clear();
    }
}

#[cfg(test)]
mod tests {
    use std::sync::atomic::{AtomicUsize, Ordering};

    use iris_model::{ConfigDocumentKind, SourceProtocol};
    use iris_store::IrisStore;

    use super::*;
    use crate::tests::{MemorySecureStore, MockRouterFetcher, TestPlatform};

    #[test]
    fn ttl_cache_enforces_ttl_bounds_and_generation_guard() {
        let mut cache = TtlCache::new(Duration::from_secs(60), 2);
        let t0 = Instant::now();
        let (_, g0) = cache.get(&"a", t0);
        cache.insert_if_gen("a", 1, t0, g0);
        cache.insert_if_gen("b", 2, t0, g0);
        // Touch "a" so "b" becomes LRU.
        assert_eq!(cache.get(&"a", t0 + Duration::from_secs(1)).0, Some(1));
        cache.insert_if_gen("c", 3, t0 + Duration::from_secs(2), g0);
        assert_eq!(cache.len(), 2);
        assert_eq!(cache.get(&"b", t0 + Duration::from_secs(2)).0, None);
        assert_eq!(cache.get(&"a", t0 + Duration::from_secs(2)).0, Some(1));

        // Expired entry is evicted.
        assert_eq!(cache.get(&"a", t0 + Duration::from_secs(61)).0, None);

        // Stale generation write is ignored after clear().
        let (_, old_gen) = cache.get(&"x", t0);
        cache.clear();
        cache.insert_if_gen("x", 99, t0, old_gen);
        assert_eq!(cache.get(&"x", t0).0, None);
    }

    #[tokio::test]
    async fn active_config_and_vod_caches_hit_and_invalidate_properly() {
        let home_calls = Arc::new(AtomicUsize::new(0));
        let detail_calls = Arc::new(AtomicUsize::new(0));
        let h_calls = Arc::clone(&home_calls);
        let d_calls = Arc::clone(&detail_calls);

        let fetcher = MockRouterFetcher::new(move |url| {
            if url.contains("ac=detail") {
                d_calls.fetch_add(1, Ordering::SeqCst);
                Ok(r#"{"list":[{"vod_id":"1","vod_name":"测试片","vod_play_from":"line1","vod_play_url":"第1集$https://example.invalid/1.m3u8"}]}"#.to_string())
            } else {
                h_calls.fetch_add(1, Ordering::SeqCst);
                Ok(r#"{"class":[{"type_id":"1","type_name":"电影"}],"list":[]}"#.to_string())
            }
        });

        let core = IrisCore::with_dependencies(
            Arc::new(IrisStore::open_in_memory().unwrap()),
            fetcher,
            TestPlatform::desktop(),
            Arc::new(MemorySecureStore::default()),
        );

        let site = SiteDescriptor {
            key: "cms1".into(),
            name: "CMS 1".into(),
            raw_type: 1,
            protocol: SourceProtocol::CmsJson,
            api: "https://example.invalid/api.php/provide/vod/".into(),
            play_url: None,
            ext: None,
            searchable: true,
            quick_search: true,
            filterable: true,
            changeable: true,
            enabled: true,
            support_reason: None,
            jar: None,
            player_type: None,
            timeout_sec: None,
            click: None,
        };
        let cand = ConfigCandidate {
            source_url: "https://example.invalid/cfg.json".into(),
            kind: ConfigDocumentKind::TvboxConfig,
            repos: Vec::new(),
            sites: vec![site],
            parses: Vec::new(),
            lives: Vec::new(),
            spider: None,
            wallpaper: None,
            warnings: Vec::new(),
            flags: Vec::new(),
        };
        core.activate_config("c1".into(), "C1".into(), cand.clone(), 1_000)
            .unwrap();

        let _ = core.site_home("cms1").await.unwrap();
        let _ = core.site_home("cms1").await.unwrap();
        assert_eq!(home_calls.load(Ordering::SeqCst), 1);

        // Switching/re-activating config invalidates active_config + vod_cache.
        core.activate_config("c2".into(), "C2".into(), cand, 2_000)
            .unwrap();
        let _ = core.site_home("cms1").await.unwrap();
        assert_eq!(home_calls.load(Ordering::SeqCst), 2);

        // set_site_enabled invalidates active_config_cache immediately.
        core.set_site_enabled("cms1", false).unwrap();
        assert!(core.site_home("cms1").await.is_err());
        core.set_site_enabled("cms1", true).unwrap();

        // site_detail_rich hits cache, and pan cred update invalidates it.
        let _ = core.site_detail_rich("cms1", "1").await.unwrap();
        let _ = core.site_detail_rich("cms1", "1").await.unwrap();
        assert_eq!(detail_calls.load(Ordering::SeqCst), 1);

        core.save_pan_creds(
            "quark",
            &BTreeMap::from([("cookie".to_string(), "c=1".to_string())]),
        )
        .unwrap();
        let _ = core.site_detail_rich("cms1", "1").await.unwrap();
        assert_eq!(detail_calls.load(Ordering::SeqCst), 2);
    }
}
