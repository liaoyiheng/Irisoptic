use std::collections::HashMap;
use std::time::{Duration, Instant};

use iris_model::{HomeRecommendMode, IrisError, MediaPage};
use iris_source::{fetch_douban_subjects, normalize_douban_category};
use tokio_util::sync::CancellationToken;

use crate::IrisCore;

pub const HOME_RECOMMEND_MODE_SETTING_KEY: &str = "home_recommend_mode";
const DOUBAN_CACHE_TTL: Duration = Duration::from_secs(30 * 60);

struct CachedDoubanPage {
    page: MediaPage,
    cached_at: Instant,
}

pub(crate) struct DoubanCache {
    entries: HashMap<(String, u32), CachedDoubanPage>,
    ttl: Duration,
}

impl Default for DoubanCache {
    fn default() -> Self {
        Self {
            entries: HashMap::new(),
            ttl: DOUBAN_CACHE_TTL,
        }
    }
}

impl DoubanCache {
    fn get(&mut self, key: &(String, u32), now: Instant) -> Option<MediaPage> {
        let is_fresh = self
            .entries
            .get(key)
            .is_some_and(|entry| now.saturating_duration_since(entry.cached_at) < self.ttl);
        if is_fresh {
            self.entries.get(key).map(|entry| entry.page.clone())
        } else {
            self.entries.remove(key);
            None
        }
    }

    fn insert(&mut self, key: (String, u32), page: MediaPage, now: Instant) {
        let ttl = self.ttl;
        self.entries
            .retain(|_, entry| now.saturating_duration_since(entry.cached_at) < ttl);
        self.entries.insert(
            key,
            CachedDoubanPage {
                page,
                cached_at: now,
            },
        );
    }

    #[cfg(test)]
    pub(crate) fn set_ttl(&mut self, ttl: Duration) {
        self.ttl = ttl;
    }
}

impl IrisCore {
    /// Fetches Douban recommendations with an in-memory 30-minute TTL cache per `(category, page)`.
    pub async fn douban_recommendations(
        &self,
        category: &str,
        page: u32,
    ) -> Result<MediaPage, IrisError> {
        let normalized = normalize_douban_category(category)?;
        let page_num = page.max(1);
        let cache_key = (normalized.to_string(), page_num);
        let now = Instant::now();

        {
            let mut guard = self
                .douban_cache
                .lock()
                .map_err(|e| IrisError::Internal(format!("douban cache mutex poisoned: {e}")))?;
            if let Some(cached) = guard.get(&cache_key, now) {
                return Ok(cached);
            }
        }

        let cancel = CancellationToken::new();
        let fetched =
            fetch_douban_subjects(self.fetcher.as_ref(), normalized, page_num, cancel).await?;

        if !fetched.items.is_empty() {
            let mut guard = self
                .douban_cache
                .lock()
                .map_err(|e| IrisError::Internal(format!("douban cache mutex poisoned: {e}")))?;
            guard.insert(cache_key, fetched.clone(), Instant::now());
        }

        Ok(fetched)
    }

    /// Reads the persisted `home_recommend_mode` setting, defaulting to `"douban"`.
    pub fn get_home_recommend_mode(&self) -> Result<String, IrisError> {
        match self.store.get_setting(HOME_RECOMMEND_MODE_SETTING_KEY)? {
            Some(raw) => match HomeRecommendMode::parse(&raw) {
                Ok(mode) => Ok(mode.as_str().to_string()),
                Err(_) => Ok(HomeRecommendMode::default().as_str().to_string()),
            },
            None => Ok(HomeRecommendMode::default().as_str().to_string()),
        }
    }

    /// Validates and persists `home_recommend_mode` (`"douban"`, `"site"`, or `"off"`).
    pub fn set_home_recommend_mode(&self, mode: &str) -> Result<(), IrisError> {
        let parsed = HomeRecommendMode::parse(mode)?;
        self.store
            .set_setting(HOME_RECOMMEND_MODE_SETTING_KEY, parsed.as_str())
    }
}

#[cfg(test)]
mod tests {
    use std::sync::Arc;
    use std::sync::atomic::{AtomicUsize, Ordering};
    use std::time::Duration;

    use iris_model::IrisError;
    use iris_store::IrisStore;

    use crate::tests::{MemorySecureStore, MockRouterFetcher, TestPlatform};
    use crate::IrisCore;

    #[test]
    fn home_recommend_mode_defaults_persists_and_rejects_invalid() {
        let core = IrisCore::new(TestPlatform::desktop(), Arc::new(MemorySecureStore::default()));
        assert_eq!(core.get_home_recommend_mode().expect("default mode"), "douban");

        core.set_home_recommend_mode("SITE")
            .expect("set site mode");
        assert_eq!(core.get_home_recommend_mode().expect("site mode"), "site");

        core.set_home_recommend_mode("off").expect("set off mode");
        assert_eq!(core.get_home_recommend_mode().expect("off mode"), "off");

        let err = core
            .set_home_recommend_mode("invalid_mode")
            .expect_err("invalid mode should fail");
        assert!(matches!(err, IrisError::InvalidInput(_)));
        assert_eq!(core.get_home_recommend_mode().expect("unchanged mode"), "off");
    }

    #[tokio::test]
    async fn douban_recommendations_uses_ttl_cache_and_refreshes_after_expiry() {
        let hits = Arc::new(AtomicUsize::new(0));
        let hits_clone = hits.clone();
        let fetcher = MockRouterFetcher::new(move |_url| {
            let n = hits_clone.fetch_add(1, Ordering::SeqCst) + 1;
            Ok(format!(
                r#"{{"subjects":[{{"id":"id-{n}","title":"热门电影{n}","rate":"8.8","cover":"https://img/{n}.jpg"}}]}}"#
            ))
        });

        let store = Arc::new(IrisStore::open_in_memory().expect("open store"));
        let core = IrisCore::with_dependencies(
            store,
            fetcher,
            TestPlatform::desktop(),
            Arc::new(MemorySecureStore::default()),
        );

        let first = core
            .douban_recommendations("movie", 1)
            .await
            .expect("first fetch");
        assert_eq!(hits.load(Ordering::SeqCst), 1);
        assert_eq!(first.items[0].media_key.site_key, "douban");
        assert_eq!(first.items[0].media_key.config_id, "builtin-douban");
        assert_eq!(first.items[0].media_key.item_id, "id-1");

        // Second call within TTL hits cache without calling fetcher.
        let second = core
            .douban_recommendations("MOVIE", 1)
            .await
            .expect("cached fetch");
        assert_eq!(hits.load(Ordering::SeqCst), 1);
        assert_eq!(second.items[0].media_key.item_id, "id-1");

        // Expire cache and verify refresh.
        core.douban_cache
            .lock()
            .expect("lock")
            .set_ttl(Duration::from_millis(1));
        tokio::time::sleep(Duration::from_millis(10)).await;

        let third = core
            .douban_recommendations("movie", 1)
            .await
            .expect("refreshed fetch");
        assert_eq!(hits.load(Ordering::SeqCst), 2);
        assert_eq!(third.items[0].media_key.item_id, "id-2");
    }
}
