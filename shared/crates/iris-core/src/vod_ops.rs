use std::collections::BTreeMap;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use iris_model::{
    EpisodeItem, IrisError, MediaDetail, MediaKey, MediaPage, ParseEntry, PlayLine, ResolveOutcome,
    SiteDescriptor, SiteHomeData, SiteSearchStatus,
};
use iris_net::HttpFetcher;
use iris_parse::{match_episode_across_lines, normalize_episode_name};
use iris_source::SourceAdapter;
use tokio::sync::Semaphore;
use tokio::task::JoinSet;
use tokio_util::sync::CancellationToken;

#[path = "play_parser.rs"]
mod play_parser;

use crate::IrisCore;
use crate::plugin_ops::{PluginHostState, build_source_adapter_with_deps};

const SEARCH_MAX_CONCURRENCY: usize = 8;
const SEARCH_SITE_TIMEOUT: Duration = Duration::from_secs(30);

impl IrisCore {
    /// Parses a JSON object string into a filter key-value map; empty input returns an empty map.
    pub fn parse_filter_map_json(raw_json: &str) -> Result<BTreeMap<String, String>, IrisError> {
        let trimmed = raw_json.trim();
        if trimmed.is_empty() {
            return Ok(BTreeMap::new());
        }
        serde_json::from_str::<BTreeMap<String, String>>(trimmed)
            .map_err(|err| IrisError::InvalidInput(format!("invalid filters_json: {err}")))
    }

    /// Fetches home categories, filters, and recommendations for a site in the active config.
    pub async fn site_home(&self, site_key: &str) -> Result<SiteHomeData, IrisError> {
        if site_key.trim() == iris_source::DOUBAN_SITE_KEY {
            return Ok(iris_source::douban_catalog_home());
        }
        let cancel = CancellationToken::new();
        let adapter = self.build_active_adapter(site_key, cancel.clone()).await?;
        adapter.home(cancel).await
    }

    /// Fetches a paginated category listing with optional filter key-value pairs.
    pub async fn site_list(
        &self,
        site_key: &str,
        category_id: &str,
        filters: &BTreeMap<String, String>,
        page: u32,
    ) -> Result<MediaPage, IrisError> {
        let cancel = CancellationToken::new();
        if site_key.trim() == iris_source::DOUBAN_SITE_KEY {
            return iris_source::fetch_douban_catalog(
                self.fetcher.as_ref(),
                category_id,
                filters,
                page,
                cancel,
            )
            .await;
        }
        let adapter = self.build_active_adapter(site_key, cancel.clone()).await?;
        adapter.list(category_id, filters, page, cancel).await
    }

    /// Fetches full media details and parsed play lines for an item on a site.
    pub async fn site_detail(
        &self,
        site_key: &str,
        item_id: &str,
    ) -> Result<MediaDetail, IrisError> {
        let cancel = CancellationToken::new();
        let adapter = self.build_active_adapter(site_key, cancel.clone()).await?;
        let mut detail = adapter.detail(item_id, cancel).await?;
        if detail.media_key.item_id.is_empty() {
            detail.media_key.item_id = item_id.to_string();
        }
        Ok(detail)
    }

    /// Searches a single site in the active configuration.
    pub async fn search_site(
        &self,
        site_key: &str,
        keyword: &str,
        page: u32,
    ) -> Result<MediaPage, IrisError> {
        let cancel = CancellationToken::new();
        let adapter = self.build_active_adapter(site_key, cancel.clone()).await?;
        adapter.search(keyword, page, cancel).await
    }

    /// Records the search keyword and searches all enabled, searchable sites with bounded concurrency
    /// and per-site timeout.
    /// Unsupported protocols return `SiteSearchStatus::Failed("unsupported protocol")` without blocking other sites.
    pub async fn search_active_sites(
        &self,
        keyword: &str,
        now_ms: i64,
    ) -> Result<Vec<(SiteDescriptor, SiteSearchStatus)>, IrisError> {
        self.search_active_sites_streaming(keyword, now_ms, |_, _| {})
            .await
    }

    /// Searches all enabled, searchable sites with bounded concurrency (max 6) and per-site timeout (8s),
    /// invoking `on_site_done` immediately as each site finishes.
    pub async fn search_active_sites_streaming<F>(
        &self,
        keyword: &str,
        now_ms: i64,
        on_site_done: F,
    ) -> Result<Vec<(SiteDescriptor, SiteSearchStatus)>, IrisError>
    where
        F: FnMut(SiteDescriptor, SiteSearchStatus),
    {
        self.search_active_sites_streaming_with_options(
            keyword,
            now_ms,
            SEARCH_MAX_CONCURRENCY,
            SEARCH_SITE_TIMEOUT,
            on_site_done,
        )
        .await
    }

    pub(crate) async fn search_active_sites_streaming_with_options<F>(
        &self,
        keyword: &str,
        now_ms: i64,
        max_concurrency: usize,
        site_timeout: Duration,
        mut on_site_done: F,
    ) -> Result<Vec<(SiteDescriptor, SiteSearchStatus)>, IrisError>
    where
        F: FnMut(SiteDescriptor, SiteSearchStatus),
    {
        let trimmed = keyword.trim();
        if trimmed.is_empty() {
            return Err(IrisError::InvalidInput(
                "search keyword cannot be empty".to_string(),
            ));
        }

        self.store.record_search_keyword(trimmed, now_ms)?;

        let Some((record, candidate)) = self.store.get_active_config()? else {
            return Ok(Vec::new());
        };
        let spider_spec = candidate.spider.clone();
        let overrides = self.store.get_site_overrides(&record.id)?;
        let sites: Vec<SiteDescriptor> = self
            .merge_sites(candidate.sites, overrides)
            .into_iter()
            .filter(|site| site.enabled && site.searchable)
            .collect();

        if sites.is_empty() {
            return Ok(Vec::new());
        }

        let cancel = self.replace_search_cancel()?;
        let semaphore = Arc::new(Semaphore::new(max_concurrency.max(1)));
        let mut results: Vec<Option<(SiteDescriptor, SiteSearchStatus)>> =
            vec![None; sites.len()];
        let mut join_set = JoinSet::new();

        for (idx, site) in sites.into_iter().enumerate() {
            let kw = trimmed.to_string();
            let token = cancel.clone();
            let sem = semaphore.clone();
            let fetcher = Arc::clone(&self.fetcher);
            let plugin_hosts = Arc::clone(&self.plugin_hosts);
            let config_id = record.id.clone();
            let spider = spider_spec.clone();
            join_set.spawn(run_site_search_task(
                idx,
                config_id,
                site,
                spider,
                fetcher,
                plugin_hosts,
                kw,
                sem,
                token,
                site_timeout,
            ));
        }

        while let Some(joined) = join_set.join_next().await {
            match joined {
                Ok((idx, site, status)) => {
                    on_site_done(site.clone(), status.clone());
                    results[idx] = Some((site, status));
                }
                Err(err) => {
                    tracing::warn!(error = %err, "search task panicked or was aborted");
                }
            }
        }

        Ok(results.into_iter().flatten().collect())
    }

    /// Resolves a single episode to a playback outcome, incrementing generation, cancelling any previous
    /// in-flight resolve task, and injecting saved resume `start_position_ms` when matching watch history exists.
    pub async fn resolve_episode(
        &self,
        site_key: &str,
        item_id: &str,
        line_key: &str,
        episode: &EpisodeItem,
    ) -> Result<ResolveOutcome, IrisError> {
        let generation = self.next_generation();
        let cancel = self.replace_resolve_cancel()?;

        let (config_id, site, spider_spec, parses) = self.resolve_active_site(site_key)?;
        let media_key = MediaKey {
            config_id: config_id.clone(),
            site_key: site.key.clone(),
            item_id: item_id.to_string(),
        };

        let adapter = self
            .build_source_adapter(config_id, site, spider_spec.as_deref(), cancel.clone())
            .await?;
        let mut outcome = adapter
            .resolve(
                media_key.clone(),
                line_key,
                episode,
                generation,
                cancel.clone(),
            )
            .await?;

        if cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }

        if let ResolveOutcome::NeedsParser { ref mut raw_url, ref mut headers } = outcome {
            let (clean_url, inline_headers) = iris_source::split_tvbox_inline_headers(raw_url);
            if !clean_url.is_empty() {
                *raw_url = clean_url;
                iris_source::merge_headers(headers, inline_headers);
            }
            if raw_url.starts_with("http://") || raw_url.starts_with("https://") {
                let resolved = play_parser::resolve_needs_parser(
                    self.fetcher.as_ref(), raw_url, headers, &parses, cancel.clone(),
                ).await;
                if cancel.is_cancelled() {
                    return Err(IrisError::Cancelled);
                }
                if let Some((direct_url, direct_headers)) = resolved {
                    outcome = ResolveOutcome::Direct(iris_model::PlayRequest {
                        media_key: media_key.clone(),
                        episode_key: episode.key.clone(),
                        line_key: line_key.to_string(),
                        format_hint: iris_source::infer_format_hint(&direct_url),
                        url: direct_url,
                        headers: direct_headers,
                        subtitles: Vec::new(),
                        start_position_ms: 0,
                        request_generation: generation,
                    });
                }
            }
        }

        if let ResolveOutcome::Direct(ref mut req) = outcome {
            let (clean_url, inline_headers) = iris_source::split_tvbox_inline_headers(&req.url);
            if !clean_url.is_empty() {
                if clean_url != req.url {
                    req.url = clean_url;
                    req.format_hint = iris_source::infer_format_hint(&req.url);
                }
                iris_source::merge_headers(&mut req.headers, inline_headers);
            }
            if let Some(history) = self.store.get_watch_history(&media_key)?
                && matches_history_episode(&history.episode_key, &history.episode_name, episode)
            {
                req.start_position_ms = history.position_ms;
            }
        }

        Ok(outcome)
    }

    /// Matches an episode on `target_line` by normalized episode name (never blindly by index).
    pub fn match_episode_for_line<'a>(
        &self,
        target_line: &'a PlayLine,
        current_episode_name: &str,
    ) -> Option<&'a EpisodeItem> {
        match_episode_across_lines(target_line, current_episode_name)
    }

    fn resolve_active_site(
        &self,
        site_key: &str,
    ) -> Result<(String, SiteDescriptor, Option<String>, Vec<ParseEntry>), IrisError> {
        let trimmed = site_key.trim();
        if trimmed.is_empty() {
            return Err(IrisError::InvalidInput(
                "site_key cannot be empty".to_string(),
            ));
        }

        let Some((record, candidate)) = self.store.get_active_config()? else {
            return Err(IrisError::InvalidInput(
                "no active configuration".to_string(),
            ));
        };
        let spider_spec = candidate.spider.clone();
        let parses = candidate.parses;
        let overrides = self.store.get_site_overrides(&record.id)?;
        let site = self
            .merge_sites(candidate.sites, overrides)
            .into_iter()
            .find(|s| s.key == trimmed)
            .ok_or_else(|| {
                IrisError::InvalidInput(format!("site not found in active config: {trimmed}"))
            })?;

        if !site.enabled {
            return Err(IrisError::InvalidInput(format!(
                "site '{}' is disabled",
                site.key
            )));
        }

        Ok((record.id, site, spider_spec, parses))
    }

    async fn build_active_adapter(
        &self,
        site_key: &str,
        cancel: CancellationToken,
    ) -> Result<Arc<dyn SourceAdapter>, IrisError> {
        let (config_id, site, spider_spec, _parses) = self.resolve_active_site(site_key)?;
        self.build_source_adapter(config_id, site, spider_spec.as_deref(), cancel)
            .await
    }

    fn replace_resolve_cancel(&self) -> Result<CancellationToken, IrisError> {
        let cancel = CancellationToken::new();
        let mut guard = self
            .active_resolve_cancel
            .lock()
            .map_err(|e| IrisError::Internal(format!("resolve cancel mutex poisoned: {e}")))?;
        if let Some(prev) = guard.replace(cancel.clone()) {
            prev.cancel();
        }
        Ok(cancel)
    }

    fn replace_search_cancel(&self) -> Result<CancellationToken, IrisError> {
        let cancel = CancellationToken::new();
        let mut guard = self
            .active_search_cancel
            .lock()
            .map_err(|e| IrisError::Internal(format!("search cancel mutex poisoned: {e}")))?;
        if let Some(prev) = guard.replace(cancel.clone()) {
            prev.cancel();
        }
        Ok(cancel)
    }
}

fn map_adapter_init_error(err: IrisError) -> SiteSearchStatus {
    match err {
        IrisError::NotSupported(_) => SiteSearchStatus::Failed("unsupported protocol".to_string()),
        IrisError::Cancelled => SiteSearchStatus::Cancelled,
        other => SiteSearchStatus::Failed(other.to_string()),
    }
}

#[allow(clippy::too_many_arguments)]
async fn run_site_search_task(
    idx: usize,
    config_id: String,
    site: SiteDescriptor,
    spider_spec: Option<String>,
    fetcher: Arc<dyn HttpFetcher>,
    plugin_hosts: Arc<Mutex<PluginHostState>>,
    keyword: String,
    semaphore: Arc<Semaphore>,
    cancel: CancellationToken,
    site_timeout: Duration,
) -> (usize, SiteDescriptor, SiteSearchStatus) {
    if cancel.is_cancelled() {
        return (idx, site, SiteSearchStatus::Cancelled);
    }

    let _permit = tokio::select! {
        biased;
        _ = cancel.cancelled() => return (idx, site, SiteSearchStatus::Cancelled),
        permit = semaphore.acquire_owned() => match permit {
            Ok(p) => p,
            Err(_) => return (idx, site, SiteSearchStatus::Cancelled),
        },
    };

    let site_cancel = cancel.child_token();
    let status = match tokio::time::timeout(site_timeout, async {
        let adapter = match build_source_adapter_with_deps(
            fetcher,
            plugin_hosts,
            config_id,
            site.clone(),
            spider_spec,
            site_cancel.clone(),
        )
        .await
        {
            Ok(adapter) => adapter,
            Err(err) => return map_adapter_init_error(err),
        };
        match adapter.search(&keyword, 1, site_cancel.clone()).await {
            Ok(page) if page.items.is_empty() => SiteSearchStatus::Empty,
            Ok(page) => SiteSearchStatus::Results(page),
            Err(IrisError::Cancelled) => SiteSearchStatus::Cancelled,
            Err(err) => SiteSearchStatus::Failed(err.to_string()),
        }
    })
    .await
    {
        Ok(status) => status,
        Err(_) => {
            site_cancel.cancel();
            let label = if site_timeout.as_secs() > 0 {
                format!("search timed out after {}s", site_timeout.as_secs())
            } else {
                format!("search timed out after {}ms", site_timeout.as_millis())
            };
            SiteSearchStatus::Failed(label)
        }
    };
    (idx, site, status)
}

fn matches_history_episode(
    history_episode_key: &str,
    history_episode_name: &str,
    episode: &EpisodeItem,
) -> bool {
    if history_episode_key == episode.key {
        return true;
    }
    let hist_norm = normalize_episode_name(history_episode_name);
    !hist_norm.is_empty() && hist_norm == normalize_episode_name(&episode.name)
}

#[cfg(test)]
mod tests {
    use std::collections::BTreeMap;
    use std::sync::Arc;

    use iris_store::IrisStore;

    use crate::IrisCore;
    use crate::tests::{MemorySecureStore, MockRouterFetcher, TestPlatform};

    #[tokio::test]
    async fn builtin_douban_site_home_and_site_list_work_without_active_config() {
        let fetcher = MockRouterFetcher::new(|url| {
            assert!(url.contains("/j/new_search_subjects"));
            assert!(url.contains("tags=%E7%94%B5%E5%BD%B1"));
            assert!(url.contains("sort=S"));
            Ok(r#"{"data":[{"id":"1292052","title":"肖申克的救赎","rate":"9.7","cover":"https://img2.doubanio.com/view/photo/s_ratio_poster/public/p480747492.jpg"}]}"#.to_string())
        });
        let store = Arc::new(IrisStore::open_in_memory().expect("open store"));
        let core = IrisCore::with_dependencies(
            store,
            fetcher,
            TestPlatform::desktop(),
            Arc::new(MemorySecureStore::default()),
        );

        let home = core.site_home("douban").await.expect("douban site_home");
        assert_eq!(home.categories.len(), 6);
        assert_eq!(home.categories[0].id, "movie");
        assert_eq!(home.categories[5].id, "short_drama");
        assert!(home.recommendations.is_empty());
        assert_eq!(home.filters.get("movie").map(Vec::len), Some(4));

        let mut filters = BTreeMap::new();
        filters.insert("sort".to_string(), "S".to_string());
        let page = core
            .site_list("douban", "movie", &filters, 1)
            .await
            .expect("douban site_list");
        assert_eq!(page.items.len(), 1);
        assert_eq!(page.items[0].media_key.config_id, "builtin-douban");
        assert_eq!(page.items[0].media_key.site_key, "douban");
        assert_eq!(
            page.items[0].poster_url.as_deref(),
            Some("https://img2.doubanio.com/view/photo/l/public/p480747492.jpg")
        );
    }

    #[tokio::test]
    async fn streaming_search_does_not_block_fast_site_behind_slow_adapter_init() {
        use std::time::Duration;

        use iris_model::{
            ConfigCandidate, ConfigDocumentKind, HeaderEntry, IrisError, SiteDescriptor,
            SiteSearchStatus, SourceProtocol,
        };
        use iris_net::{BoxFuture, HttpFetcher};
        use tokio_util::sync::CancellationToken;

        struct SlowJsFastCmsFetcher;

        impl HttpFetcher for SlowJsFastCmsFetcher {
            fn get_text<'a>(
                &'a self,
                url: &'a str,
                _headers: &'a [HeaderEntry],
                cancel: CancellationToken,
            ) -> BoxFuture<'a, Result<String, IrisError>> {
                Box::pin(async move {
                    if url.contains("slow.js") {
                        tokio::select! {
                            _ = cancel.cancelled() => return Err(IrisError::Cancelled),
                            _ = tokio::time::sleep(Duration::from_millis(250)) => {}
                        }
                        return Ok(
                            r#"function search(wd) { return JSON.stringify({ list: [] }); }"#
                                .to_string(),
                        );
                    }
                    if url.contains("fast-cms.example.invalid") {
                        return Ok(
                            r#"{"list":[{"vod_id":"fast-1","vod_name":"极速命中"}]}"#.to_string(),
                        );
                    }
                    Err(IrisError::Network(format!("unexpected url: {url}")))
                })
            }
        }

        let store = Arc::new(IrisStore::open_in_memory().expect("open store"));
        let core = IrisCore::with_dependencies(
            store,
            Arc::new(SlowJsFastCmsFetcher),
            TestPlatform::desktop(),
            Arc::new(MemorySecureStore::default()),
        );
        let slow_site = SiteDescriptor {
            key: "slow_js".to_string(),
            name: "Slow JS".to_string(),
            raw_type: 3,
            protocol: SourceProtocol::SpiderJs,
            api: "https://cdn.example.invalid/slow.js".to_string(),
            play_url: None,
            ext: None,
            searchable: true,
            quick_search: true,
            filterable: false,
            changeable: true,
            enabled: true,
            support_reason: None,
        };
        let fast_site = SiteDescriptor {
            key: "fast_cms".to_string(),
            name: "Fast CMS".to_string(),
            raw_type: 1,
            protocol: SourceProtocol::CmsJson,
            api: "https://fast-cms.example.invalid/api.php/provide/vod".to_string(),
            play_url: None,
            ext: None,
            searchable: true,
            quick_search: true,
            filterable: false,
            changeable: true,
            enabled: true,
            support_reason: None,
        };
        let candidate = ConfigCandidate {
            source_url: "https://cfg.example.invalid/mixed.json".to_string(),
            kind: ConfigDocumentKind::TvboxConfig,
            repos: Vec::new(),
            sites: vec![slow_site, fast_site],
            parses: Vec::new(),
            lives: Vec::new(),
            spider: None,
            wallpaper: None,
            warnings: Vec::new(),
        };
        core.activate_config(
            "cfg-mixed".to_string(),
            "Mixed".to_string(),
            candidate,
            1_000,
        )
        .expect("activate mixed config");

        let mut arrival_order = Vec::new();
        let results = core
            .search_active_sites_streaming_with_options(
                "极速",
                2_000,
                4,
                Duration::from_secs(5),
                |site, status| {
                    arrival_order.push((site.key, matches!(status, SiteSearchStatus::Results(_))));
                },
            )
            .await
            .expect("streaming search");

        assert_eq!(results.len(), 2);
        assert_eq!(
            arrival_order.first().map(|(k, ok)| (k.as_str(), *ok)),
            Some(("fast_cms", true)),
            "fast CMS site should finish before slow JS spider adapter init"
        );
    }
}
