use std::time::{Duration, Instant};

use iris_model::{
    HomeRecommendMode, IrisError, TmdbCollectionDetail, TmdbConfig, TmdbDetail, TmdbHomeFeed,
    TmdbSeasonDetail, TmdbTestResult,
};
use iris_source::{
    TMDB_DEFAULT_LANGUAGE, TMDB_DEFAULT_REGION, fetch_tmdb_collection_detail, fetch_tmdb_detail,
    fetch_tmdb_home_feed, fetch_tmdb_season_detail,
};
use tokio_util::sync::CancellationToken;

use crate::IrisCore;
use crate::cache::TtlCache;

pub const HOME_RECOMMEND_MODE_SETTING_KEY: &str = "home_recommend_mode";
pub const TMDB_API_KEY_SECRET_KEY: &str = "tmdb_api_key";
pub const TMDB_REGION_SETTING_KEY: &str = "tmdb_region";
pub const TMDB_LANGUAGE_SETTING_KEY: &str = "tmdb_language";
pub const TMDB_API_BASE_URL_SETTING_KEY: &str = "tmdb_api_base_url";
pub const TMDB_IMAGE_BASE_URL_SETTING_KEY: &str = "tmdb_image_base_url";

const TMDB_CACHE_TTL: Duration = Duration::from_secs(30 * 60);
const TMDB_DETAIL_CACHE_MAX_ENTRIES: usize = 64;
const TMDB_SEASON_CACHE_MAX_ENTRIES: usize = 64;
const TMDB_COLLECTION_CACHE_MAX_ENTRIES: usize = 32;

/// In-memory 30-minute TTL caches for TMDB home feed, detail, season, and collection payloads.
pub(crate) struct TmdbCache {
    pub home_feed: TtlCache<(), TmdbHomeFeed>,
    pub detail: TtlCache<(String, u64), TmdbDetail>,
    pub season_detail: TtlCache<(u64, u32), TmdbSeasonDetail>,
    pub collection_detail: TtlCache<u64, TmdbCollectionDetail>,
}

impl Default for TmdbCache {
    fn default() -> Self {
        Self {
            home_feed: TtlCache::new(TMDB_CACHE_TTL, 1),
            detail: TtlCache::new(TMDB_CACHE_TTL, TMDB_DETAIL_CACHE_MAX_ENTRIES),
            season_detail: TtlCache::new(TMDB_CACHE_TTL, TMDB_SEASON_CACHE_MAX_ENTRIES),
            collection_detail: TtlCache::new(TMDB_CACHE_TTL, TMDB_COLLECTION_CACHE_MAX_ENTRIES),
        }
    }
}

impl TmdbCache {
    pub(crate) fn clear_all(&mut self) {
        self.home_feed.clear();
        self.detail.clear();
        self.season_detail.clear();
        self.collection_detail.clear();
    }
}

fn normalize_stored_region(raw: &str) -> String {
    let upper = raw.trim().to_ascii_uppercase();
    if upper.is_empty() || upper == "ALL" {
        String::new()
    } else {
        upper
    }
}

fn normalize_stored_language(raw: &str) -> String {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        TMDB_DEFAULT_LANGUAGE.to_string()
    } else {
        trimmed.to_string()
    }
}

fn normalize_base_url(raw: &str) -> String {
    raw.trim().trim_end_matches('/').to_string()
}

fn normalize_media_type(media_type: &str) -> Result<&'static str, IrisError> {
    match media_type.trim().to_ascii_lowercase().as_str() {
        "movie" => Ok("movie"),
        "tv" => Ok("tv"),
        other => Err(IrisError::InvalidInput(format!(
            "unsupported TMDB media_type '{other}', expected 'movie' or 'tv'"
        ))),
    }
}

impl IrisCore {
    fn lock_tmdb_cache(&self) -> Result<std::sync::MutexGuard<'_, TmdbCache>, IrisError> {
        self.tmdb_cache
            .lock()
            .map_err(|e| IrisError::Internal(format!("tmdb cache mutex poisoned: {e}")))
    }

    /// Reads the persisted TMDB configuration (API key from `SecureStore`, preferences from SQLite).
    pub fn get_tmdb_config(&self) -> Result<TmdbConfig, IrisError> {
        let api_key = self
            .secure_store
            .get(TMDB_API_KEY_SECRET_KEY)?
            .unwrap_or_default()
            .trim()
            .to_string();
        let region = match self.store.get_setting(TMDB_REGION_SETTING_KEY)? {
            Some(raw) => normalize_stored_region(&raw),
            None => TMDB_DEFAULT_REGION.to_string(),
        };
        let language = match self.store.get_setting(TMDB_LANGUAGE_SETTING_KEY)? {
            Some(raw) => normalize_stored_language(&raw),
            None => TMDB_DEFAULT_LANGUAGE.to_string(),
        };
        let api_base_url = self
            .store
            .get_setting(TMDB_API_BASE_URL_SETTING_KEY)?
            .map(|raw| normalize_base_url(&raw))
            .unwrap_or_default();
        let image_base_url = self
            .store
            .get_setting(TMDB_IMAGE_BASE_URL_SETTING_KEY)?
            .map(|raw| normalize_base_url(&raw))
            .unwrap_or_default();

        Ok(TmdbConfig {
            api_key,
            region,
            language,
            api_base_url,
            image_base_url,
        })
    }

    /// Normalizes and persists TMDB configuration, then clears TMDB and VOD caches.
    pub fn set_tmdb_config(&self, config: TmdbConfig) -> Result<(), IrisError> {
        let api_key = config.api_key.trim();
        if api_key.is_empty() {
            self.secure_store.delete(TMDB_API_KEY_SECRET_KEY)?;
        } else {
            self.secure_store.set(TMDB_API_KEY_SECRET_KEY, api_key)?;
        }

        let region = normalize_stored_region(&config.region);
        let language = normalize_stored_language(&config.language);
        let api_base_url = normalize_base_url(&config.api_base_url);
        let image_base_url = normalize_base_url(&config.image_base_url);

        self.store.set_setting(TMDB_REGION_SETTING_KEY, &region)?;
        self.store
            .set_setting(TMDB_LANGUAGE_SETTING_KEY, &language)?;
        self.store
            .set_setting(TMDB_API_BASE_URL_SETTING_KEY, &api_base_url)?;
        self.store
            .set_setting(TMDB_IMAGE_BASE_URL_SETTING_KEY, &image_base_url)?;

        self.lock_tmdb_cache()?.clear_all();
        self.lock_vod_cache()?.clear_all();
        Ok(())
    }

    /// Tests TMDB `/configuration` connectivity using the supplied override or saved configuration.
    pub async fn test_tmdb_connection(
        &self,
        config: Option<TmdbConfig>,
    ) -> Result<TmdbTestResult, IrisError> {
        let effective = match config {
            Some(cfg) => cfg,
            None => self.get_tmdb_config()?,
        };
        let cancel = CancellationToken::new();
        iris_source::test_tmdb_connection(self.fetcher.as_ref(), &effective, cancel).await
    }

    async fn cached_tmdb_fetch<K, V, S, F, Fut>(
        &self,
        key: K,
        select_cache: S,
        fetch: F,
    ) -> Result<V, IrisError>
    where
        K: Eq + std::hash::Hash + Clone,
        V: Clone,
        S: Fn(&mut TmdbCache) -> &mut TtlCache<K, V>,
        F: FnOnce(TmdbConfig, CancellationToken) -> Fut,
        Fut: std::future::Future<Output = Result<V, IrisError>>,
    {
        let cache_gen = {
            let mut guard = self.lock_tmdb_cache()?;
            let (hit, current_gen) = select_cache(&mut guard).get(&key, Instant::now());
            if let Some(cached) = hit {
                return Ok(cached);
            }
            current_gen
        };

        let config = self.get_tmdb_config()?;
        let fetched = fetch(config, CancellationToken::new()).await?;

        let mut guard = self.lock_tmdb_cache()?;
        select_cache(&mut guard).insert_if_gen(key, fetched.clone(), Instant::now(), cache_gen);
        Ok(fetched)
    }

    /// Fetches the multi-section TMDB home feed with an in-memory 30-minute TTL cache.
    pub async fn tmdb_home_feed(&self) -> Result<TmdbHomeFeed, IrisError> {
        let fetcher = self.fetcher.as_ref();
        self.cached_tmdb_fetch(
            (),
            |cache| &mut cache.home_feed,
            |config, cancel| async move { fetch_tmdb_home_feed(fetcher, &config, cancel).await },
        )
        .await
    }

    /// Fetches full TMDB movie or TV detail with an in-memory 30-minute TTL cache.
    pub async fn tmdb_detail(
        &self,
        media_type: &str,
        tmdb_id: u64,
    ) -> Result<TmdbDetail, IrisError> {
        let norm_type = normalize_media_type(media_type)?;
        let fetcher = self.fetcher.as_ref();
        self.cached_tmdb_fetch(
            (norm_type.to_string(), tmdb_id),
            |cache| &mut cache.detail,
            |config, cancel| async move {
                fetch_tmdb_detail(fetcher, &config, norm_type, tmdb_id, cancel).await
            },
        )
        .await
    }

    /// Fetches full episode list and metadata for a TV season with an in-memory 30-minute TTL cache.
    pub async fn tmdb_season_detail(
        &self,
        series_id: u64,
        season_number: u32,
    ) -> Result<TmdbSeasonDetail, IrisError> {
        let fetcher = self.fetcher.as_ref();
        self.cached_tmdb_fetch(
            (series_id, season_number),
            |cache| &mut cache.season_detail,
            |config, cancel| async move {
                fetch_tmdb_season_detail(fetcher, &config, series_id, season_number, cancel).await
            },
        )
        .await
    }

    /// Fetches a TMDB movie collection with an in-memory 30-minute TTL cache.
    pub async fn tmdb_collection_detail(
        &self,
        collection_id: u64,
    ) -> Result<TmdbCollectionDetail, IrisError> {
        let fetcher = self.fetcher.as_ref();
        self.cached_tmdb_fetch(
            collection_id,
            |cache| &mut cache.collection_detail,
            |config, cancel| async move {
                fetch_tmdb_collection_detail(fetcher, &config, collection_id, cancel).await
            },
        )
        .await
    }

    pub async fn tmdb_home_feed_json(&self) -> Result<String, IrisError> {
        let feed = self.tmdb_home_feed().await?;
        serde_json::to_string(&feed)
            .map_err(|e| IrisError::Internal(format!("serialize tmdb home feed: {e}")))
    }

    pub async fn tmdb_detail_json(&self, media_type: &str, tmdb_id: u64) -> Result<String, IrisError> {
        let detail = self.tmdb_detail(media_type, tmdb_id).await?;
        serde_json::to_string(&detail)
            .map_err(|e| IrisError::Internal(format!("serialize tmdb detail: {e}")))
    }

    pub async fn tmdb_season_detail_json(
        &self,
        series_id: u64,
        season_number: u32,
    ) -> Result<String, IrisError> {
        let season = self.tmdb_season_detail(series_id, season_number).await?;
        serde_json::to_string(&season)
            .map_err(|e| IrisError::Internal(format!("serialize tmdb season detail: {e}")))
    }

    pub async fn tmdb_collection_detail_json(&self, collection_id: u64) -> Result<String, IrisError> {
        let collection = self.tmdb_collection_detail(collection_id).await?;
        serde_json::to_string(&collection)
            .map_err(|e| IrisError::Internal(format!("serialize tmdb collection detail: {e}")))
    }

    /// Reads the persisted `home_recommend_mode` setting, defaulting to `"tmdb"` and migrating legacy values.
    pub fn get_home_recommend_mode(&self) -> Result<String, IrisError> {
        match self.store.get_setting(HOME_RECOMMEND_MODE_SETTING_KEY)? {
            Some(raw) => match HomeRecommendMode::parse(&raw) {
                Ok(mode) => Ok(mode.as_str().to_string()),
                Err(_) => Ok(HomeRecommendMode::default().as_str().to_string()),
            },
            None => Ok(HomeRecommendMode::default().as_str().to_string()),
        }
    }

    /// Validates and persists `home_recommend_mode` (`"tmdb"` or `"off"`, plus legacy `"douban"`/`"site"`).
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

    use iris_model::{IrisError, TmdbConfig};
    use iris_store::IrisStore;

    use super::{
        HOME_RECOMMEND_MODE_SETTING_KEY, TMDB_API_KEY_SECRET_KEY, TMDB_REGION_SETTING_KEY,
    };
    use crate::tests::{MemorySecureStore, MockRouterFetcher, TestPlatform};
    use crate::{IrisCore, SecureStore};

    #[test]
    fn tmdb_config_persists_with_secure_store_isolation_and_normalization() {
        let store = Arc::new(IrisStore::open_in_memory().expect("open store"));
        let secure_store = Arc::new(MemorySecureStore::default());
        let core = IrisCore::with_dependencies(
            Arc::clone(&store),
            MockRouterFetcher::new(|_| Ok("{}".to_string())),
            TestPlatform::desktop(),
            Arc::clone(&secure_store) as Arc<dyn SecureStore>,
        );

        let initial = core.get_tmdb_config().expect("default tmdb config");
        assert_eq!(initial, TmdbConfig::default());

        core.set_tmdb_config(TmdbConfig {
            api_key: "  v3-secret-key  ".to_string(),
            region: " all ".to_string(),
            language: " en-US ".to_string(),
            api_base_url: " https://tmdb-proxy.example/3/// ".to_string(),
            image_base_url: " https://img-proxy.example/t/p/ ".to_string(),
        })
        .expect("set tmdb config");

        // API key is isolated in SecureStore and absent from SQLite settings.
        assert_eq!(
            secure_store.get(TMDB_API_KEY_SECRET_KEY).unwrap().as_deref(),
            Some("v3-secret-key")
        );
        assert_eq!(store.get_setting(TMDB_API_KEY_SECRET_KEY).unwrap(), None);
        assert_eq!(store.get_setting(TMDB_REGION_SETTING_KEY).unwrap().as_deref(), Some(""));

        let loaded = core.get_tmdb_config().expect("loaded config");
        assert_eq!(loaded.api_key, "v3-secret-key");
        assert_eq!(loaded.region, "");
        assert_eq!(loaded.language, "en-US");
        assert_eq!(loaded.api_base_url, "https://tmdb-proxy.example/3");
        assert_eq!(loaded.image_base_url, "https://img-proxy.example/t/p");

        // Empty api_key deletes the secret and lowercase region normalizes to uppercase.
        core.set_tmdb_config(TmdbConfig {
            api_key: "   ".to_string(),
            region: " jp ".to_string(),
            language: String::new(),
            api_base_url: String::new(),
            image_base_url: String::new(),
        })
        .expect("clear key");

        assert_eq!(secure_store.get(TMDB_API_KEY_SECRET_KEY).unwrap(), None);
        let cleared = core.get_tmdb_config().expect("cleared config");
        assert_eq!(cleared.api_key, "");
        assert_eq!(cleared.region, "JP");
        assert_eq!(cleared.language, "zh-CN");
    }

    #[test]
    fn home_recommend_mode_defaults_migrates_legacy_and_rejects_invalid() {
        let core = IrisCore::new(TestPlatform::desktop(), Arc::new(MemorySecureStore::default()));
        assert_eq!(core.get_home_recommend_mode().expect("default mode"), "tmdb");

        for legacy in ["douban", "site"] {
            core.set_setting(HOME_RECOMMEND_MODE_SETTING_KEY, legacy).unwrap();
            assert_eq!(core.get_home_recommend_mode().unwrap(), "tmdb");
        }
        core.set_home_recommend_mode("SITE").expect("set site alias");
        assert_eq!(core.get_home_recommend_mode().unwrap(), "tmdb");

        core.set_home_recommend_mode("off").expect("set off mode");
        assert_eq!(core.get_home_recommend_mode().unwrap(), "off");

        let err = core.set_home_recommend_mode("invalid_mode").unwrap_err();
        assert!(matches!(err, IrisError::InvalidInput(_)));
        assert_eq!(core.get_home_recommend_mode().unwrap(), "off");
    }

    #[tokio::test]
    async fn tmdb_methods_use_ttl_cache_and_invalidate_on_set_tmdb_config() {
        let hits = Arc::new(AtomicUsize::new(0));
        let hits_clone = Arc::clone(&hits);
        let fetcher = MockRouterFetcher::new(move |url| {
            hits_clone.fetch_add(1, Ordering::SeqCst);
            if url.contains("/configuration") {
                return Ok(r#"{"images":{"base_url":"https://image.tmdb.org/t/p/"}}"#.to_string());
            }
            if url.contains("/trending/all/week")
                || url.contains("/movie/now_playing")
                || url.contains("/tv/on_the_air")
                || url.contains("/movie/top_rated")
                || url.contains("/movie/upcoming")
            {
                return Ok(r#"{"page":1,"total_pages":1,"results":[{"id":550,"media_type":"movie","title":"搏击俱乐部","poster_path":"/p.jpg","backdrop_path":"/b.jpg","release_date":"1999-10-15","vote_average":8.4,"genre_ids":[18]}]}"#.to_string());
            }
            if url.contains("/tv/1399/season/1") {
                return Ok(r#"{"season_number":1,"name":"第 1 季","overview":"简介","air_date":"2011-04-17","poster_path":"/s1.jpg","vote_average":8.5,"episodes":[{"episode_number":1,"season_number":1,"name":"凛冬将至","overview":"开篇","air_date":"2011-04-17","runtime":62,"still_path":"/ep1.jpg","vote_average":8.2,"episode_type":"standard","crew":[],"guest_stars":[]}]}"#.to_string());
            }
            if url.contains("/collection/10") {
                return Ok(r#"{"id":10,"name":"星球大战系列","overview":"合集","poster_path":"/c.jpg","backdrop_path":"/cb.jpg","parts":[{"id":11,"title":"新希望","release_date":"1977-05-25","vote_average":8.2,"genre_ids":[12]}]}"#.to_string());
            }
            if url.contains("/movie/550") {
                return Ok(r#"{"id":550,"title":"搏击俱乐部","original_title":"Fight Club","overview":"规则","poster_path":"/p.jpg","backdrop_path":"/b.jpg","release_date":"1999-10-15","vote_average":8.4,"vote_count":1000,"status":"Released","genres":[{"id":18,"name":"剧情"}]}"#.to_string());
            }
            Ok("{}".to_string())
        });

        let core = IrisCore::with_dependencies(
            Arc::new(IrisStore::open_in_memory().expect("open store")),
            fetcher,
            TestPlatform::desktop(),
            Arc::new(MemorySecureStore::default()),
        );

        // Unsaved override test_tmdb_connection works even before saving config.
        let override_res = core
            .test_tmdb_connection(Some(TmdbConfig {
                api_key: "temp-key".to_string(),
                ..Default::default()
            }))
            .await
            .expect("test override");
        assert!(override_res.ok);
        assert_eq!(hits.load(Ordering::SeqCst), 1);

        // Save config and verify all 4 cached endpoints hit cache on second call.
        core.set_tmdb_config(TmdbConfig {
            api_key: "saved-key".to_string(),
            ..Default::default()
        })
        .expect("save config");

        let feed1 = core.tmdb_home_feed().await.expect("home feed 1");
        assert_eq!(feed1.trending.len(), 1);
        let after_feed1 = hits.load(Ordering::SeqCst);
        let feed2 = core.tmdb_home_feed().await.expect("home feed 2");
        assert_eq!(feed2.trending.len(), 1);
        assert_eq!(hits.load(Ordering::SeqCst), after_feed1);

        let d1 = core.tmdb_detail("movie", 550).await.expect("detail 1");
        assert_eq!(d1.title, "搏击俱乐部");
        let after_d1 = hits.load(Ordering::SeqCst);
        let d2 = core.tmdb_detail("MOVIE", 550).await.expect("detail 2");
        assert_eq!(d2.tmdb_id, 550);
        assert_eq!(hits.load(Ordering::SeqCst), after_d1);

        let s1 = core.tmdb_season_detail(1399, 1).await.expect("season 1");
        assert_eq!(s1.episodes.len(), 1);
        let after_s1 = hits.load(Ordering::SeqCst);
        let s2 = core.tmdb_season_detail(1399, 1).await.expect("season 2");
        assert_eq!(s2.name, "第 1 季");
        assert_eq!(hits.load(Ordering::SeqCst), after_s1);

        let c1 = core.tmdb_collection_detail(10).await.expect("collection 1");
        assert_eq!(c1.parts.len(), 1);
        let after_c1 = hits.load(Ordering::SeqCst);
        let c2 = core.tmdb_collection_detail(10).await.expect("collection 2");
        assert_eq!(c2.name, "星球大战系列");
        assert_eq!(hits.load(Ordering::SeqCst), after_c1);

        // Updating TMDB config invalidates all TMDB caches immediately.
        core.set_tmdb_config(TmdbConfig {
            api_key: "saved-key-2".to_string(),
            language: "en-US".to_string(),
            ..Default::default()
        })
        .expect("update config");

        let _ = core.tmdb_home_feed().await.expect("home feed refreshed");
        assert!(hits.load(Ordering::SeqCst) > after_c1);

        let before_d_refresh = hits.load(Ordering::SeqCst);
        let _ = core.tmdb_detail("movie", 550).await.expect("detail refreshed");
        assert_eq!(hits.load(Ordering::SeqCst), before_d_refresh + 1);

        let _ = core.tmdb_season_detail(1399, 1).await.expect("season refreshed");
        assert_eq!(hits.load(Ordering::SeqCst), before_d_refresh + 2);

        let _ = core
            .tmdb_collection_detail(10)
            .await
            .expect("collection refreshed");
        assert_eq!(hits.load(Ordering::SeqCst), before_d_refresh + 3);
    }
}
