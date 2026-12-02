use std::collections::BTreeMap;
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use iris_model::{
    EpisodeItem, IrisError, MediaDetail, MediaKey, MediaPage, ParseEntry, PlayLine, ResolveOutcome,
    SiteDescriptor, SiteHomeData, SiteSearchStatus, SourcePackDetailOutcome, SourcePackPlayOutcome,
};
use iris_net::HttpFetcher;
use iris_parse::{match_episode_across_lines, normalize_episode_name};
use iris_source::SourceAdapter;
use tokio::sync::Semaphore;
use tokio::task::JoinSet;
use tokio_util::sync::CancellationToken;

#[path = "play_parser.rs"]
mod play_parser;

use crate::plugin_ops::{PluginHostState, build_source_adapter_with_deps};
#[cfg(feature = "js-runtime")]
use crate::source_pack_adapter::build_source_pack_adapter_with_deps;
use crate::source_pack_adapter::{
    SOURCE_PACK_CONFIG_ID, format_pan_notice_reason, is_source_pack_site,
};
use crate::source_pack_ops::SourcePackState;
use crate::{IrisCore, SecureStore};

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
        let trimmed = site_key.trim();
        if trimmed == iris_source::TMDB_SITE_KEY {
            return Ok(iris_source::tmdb_catalog_home());
        }

        let cache_key = trimmed.to_string();
        let cache_gen = {
            let mut guard = self.lock_vod_cache()?;
            let (hit, current_gen) = guard.home.get(&cache_key, Instant::now());
            if let Some(cached) = hit {
                return Ok(cached);
            }
            current_gen
        };

        let cancel = CancellationToken::new();
        let adapter = self.build_active_adapter(trimmed, cancel.clone()).await?;
        let data = adapter.home(cancel).await?;

        self.lock_vod_cache()?
            .home
            .insert_if_gen(cache_key, data.clone(), Instant::now(), cache_gen);
        Ok(data)
    }

    /// Fetches a paginated category listing with optional filter key-value pairs.
    pub async fn site_list(
        &self,
        site_key: &str,
        category_id: &str,
        filters: &BTreeMap<String, String>,
        page: u32,
    ) -> Result<MediaPage, IrisError> {
        let trimmed = site_key.trim();
        let cache_key = (
            trimmed.to_string(),
            category_id.to_string(),
            filters.clone(),
            page,
        );
        let cache_gen = {
            let mut guard = self.lock_vod_cache()?;
            let (hit, current_gen) = guard.list.get(&cache_key, Instant::now());
            if let Some(cached) = hit {
                return Ok(cached);
            }
            current_gen
        };

        let cancel = CancellationToken::new();
        let page_data = if trimmed == iris_source::TMDB_SITE_KEY {
            let tmdb_cfg = self.get_tmdb_config()?;
            iris_source::fetch_tmdb_catalog(
                self.fetcher.as_ref(),
                &tmdb_cfg,
                category_id,
                filters,
                page,
                cancel,
            )
            .await?
        } else {
            let adapter = self.build_active_adapter(trimmed, cancel.clone()).await?;
            adapter.list(category_id, filters, page, cancel).await?
        };

        self.lock_vod_cache()?
            .list
            .insert_if_gen(cache_key, page_data.clone(), Instant::now(), cache_gen);
        Ok(page_data)
    }

    /// Fetches full media details and parsed play lines for an item on a site.
    pub async fn site_detail(
        &self,
        site_key: &str,
        item_id: &str,
    ) -> Result<MediaDetail, IrisError> {
        let outcome = self.site_detail_rich(site_key, item_id).await?;
        if outcome.detail.title.is_empty() && outcome.detail.lines.is_empty() {
            if let Some(notice) = outcome.pan_notice {
                return Err(IrisError::NotSupported(format_pan_notice_reason(&notice)));
            }
        }
        Ok(outcome.detail)
    }

    /// Fetches media details together with an optional structured cloud-drive notice.
    pub async fn site_detail_rich(
        &self,
        site_key: &str,
        item_id: &str,
    ) -> Result<SourcePackDetailOutcome, IrisError> {
        let trimmed = site_key.trim();
        let cache_key = (trimmed.to_string(), item_id.to_string());
        let cache_gen = {
            let mut guard = self.lock_vod_cache()?;
            let (hit, current_gen) = guard.detail_rich.get(&cache_key, Instant::now());
            if let Some(cached) = hit {
                return Ok(cached);
            }
            current_gen
        };

        let cancel = CancellationToken::new();
        let (config_id, site, spider_spec, _parses, _flags) = self.resolve_active_site(trimmed)?;
        let outcome = if is_source_pack_site(&site) {
            #[cfg(feature = "js-runtime")]
            {
                let adapter = build_source_pack_adapter_with_deps(
                    &self.source_pack,
                    Arc::clone(&self.secure_store),
                    site,
                )?;
                adapter.detail_rich(item_id, cancel.clone()).await?
            }
            #[cfg(not(feature = "js-runtime"))]
            {
                let _ = (item_id, cancel);
                return Err(IrisError::NotSupported(
                    "js-runtime feature is disabled".to_string(),
                ));
            }
        } else {
            let adapter = self
                .build_source_adapter(config_id, site, spider_spec.as_deref(), cancel.clone())
                .await?;
            let mut detail = adapter.detail(item_id, cancel.clone()).await?;
            if detail.media_key.item_id.is_empty() {
                detail.media_key.item_id = item_id.to_string();
            }
            SourcePackDetailOutcome {
                detail,
                pan_notice: None,
            }
        };

        let expanded = self.expand_pan_detail(outcome, cancel).await?;
        if expanded.pan_notice.is_none() {
            self.lock_vod_cache()?.detail_rich.insert_if_gen(
                cache_key,
                expanded.clone(),
                Instant::now(),
                cache_gen,
            );
        }
        Ok(expanded)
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

    /// Searches all enabled, searchable sites with bounded concurrency and per-site timeout,
    /// invoking `on_site_done` immediately as each site finishes.
    pub async fn search_active_sites_streaming<F>(
        &self,
        keyword: &str,
        now_ms: i64,
        mut on_site_done: F,
    ) -> Result<Vec<(SiteDescriptor, SiteSearchStatus)>, IrisError>
    where
        F: FnMut(SiteDescriptor, SiteSearchStatus),
    {
        let entries = self
            .search_active_sites_streaming_timed(keyword, now_ms, |site, status, _| {
                on_site_done(site, status);
            })
            .await?;
        Ok(entries
            .into_iter()
            .map(|(site, status, _)| (site, status))
            .collect())
    }

    /// Streams each site's status and elapsed milliseconds from adapter setup through search.
    /// Timing starts after acquiring a concurrency permit. Sites cancelled while queued have no timing.
    pub async fn search_active_sites_streaming_timed<F>(
        &self,
        keyword: &str,
        now_ms: i64,
        on_site_done: F,
    ) -> Result<Vec<(SiteDescriptor, SiteSearchStatus, Option<u64>)>, IrisError>
    where
        F: FnMut(SiteDescriptor, SiteSearchStatus, Option<u64>),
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
    ) -> Result<Vec<(SiteDescriptor, SiteSearchStatus, Option<u64>)>, IrisError>
    where
        F: FnMut(SiteDescriptor, SiteSearchStatus, Option<u64>),
    {
        let trimmed = keyword.trim();
        if trimmed.is_empty() {
            return Err(IrisError::InvalidInput(
                "search keyword cannot be empty".to_string(),
            ));
        }

        self.store.record_search_keyword(trimmed, now_ms)?;

        let snap = self.load_active_config_snapshot()?;
        let (default_config_id, spider_spec) = match (&snap.config_id, &snap.candidate) {
            (Some(id), Some(candidate)) => (id.clone(), candidate.spider.clone()),
            _ => (SOURCE_PACK_CONFIG_ID.to_string(), None),
        };
        let sites: Vec<SiteDescriptor> = snap
            .merged_sites
            .iter()
            .filter(|site| site.enabled && site.searchable)
            .cloned()
            .collect();

        if sites.is_empty() {
            return Ok(Vec::new());
        }

        let cancel = self.replace_search_cancel()?;
        let semaphore = Arc::new(Semaphore::new(max_concurrency.max(1)));
        let mut results = vec![None; sites.len()];
        let mut join_set = JoinSet::new();

        for (idx, site) in sites.into_iter().enumerate() {
            let kw = trimmed.to_string();
            let token = cancel.clone();
            let sem = semaphore.clone();
            let fetcher = Arc::clone(&self.fetcher);
            let plugin_hosts = Arc::clone(&self.plugin_hosts);
            let source_pack = Arc::clone(&self.source_pack);
            let secure_store = Arc::clone(&self.secure_store);
            let config_id = if is_source_pack_site(&site) {
                SOURCE_PACK_CONFIG_ID.to_string()
            } else {
                default_config_id.clone()
            };
            let spider = spider_spec.clone();
            join_set.spawn(run_site_search_task(
                idx,
                config_id,
                site,
                spider,
                fetcher,
                plugin_hosts,
                source_pack,
                secure_store,
                kw,
                sem,
                token,
                site_timeout,
            ));
        }

        while let Some(joined) = join_set.join_next().await {
            match joined {
                Ok((idx, site, status, elapsed_ms)) => {
                    on_site_done(site.clone(), status.clone(), elapsed_ms);
                    results[idx] = Some((site, status, elapsed_ms));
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
        let rich = self
            .resolve_episode_rich(site_key, item_id, line_key, episode)
            .await?;
        if let (Some(notice), ResolveOutcome::Unsupported { reason }) =
            (rich.pan_notice, &rich.outcome)
        {
            let code = notice.error_code.as_str();
            let preserved = if reason.contains(code) {
                reason.clone()
            } else if reason.trim().is_empty() {
                code.to_string()
            } else {
                format!("{code}: {reason}")
            };
            return Ok(ResolveOutcome::Unsupported { reason: preserved });
        }
        Ok(rich.outcome)
    }

    /// Resolves a single episode with optional selectable quality options and structured cloud-drive notices.
    pub async fn resolve_episode_rich(
        &self,
        site_key: &str,
        item_id: &str,
        line_key: &str,
        episode: &EpisodeItem,
    ) -> Result<SourcePackPlayOutcome, IrisError> {
        let generation = self.next_generation();
        let cancel = self.replace_resolve_cancel()?;

        let (config_id, site, spider_spec, parses, config_flags) =
            self.resolve_active_site(site_key)?;
        let media_key = MediaKey {
            config_id: config_id.clone(),
            site_key: site.key.clone(),
            item_id: item_id.to_string(),
        };

        let mut play_outcome = if let Some(pan_play) = self
            .try_resolve_pan_episode(&media_key, line_key, episode, generation, cancel.clone())
            .await?
        {
            pan_play
        } else if is_source_pack_site(&site) {
            #[cfg(feature = "js-runtime")]
            {
                let adapter = build_source_pack_adapter_with_deps(
                    &self.source_pack,
                    Arc::clone(&self.secure_store),
                    site,
                )?;
                adapter
                    .resolve_rich(media_key.clone(), line_key, episode, generation, cancel.clone())
                    .await?
            }
            #[cfg(not(feature = "js-runtime"))]
            {
                let _ = (line_key, episode, generation, cancel);
                return Err(IrisError::NotSupported(
                    "js-runtime feature is disabled".to_string(),
                ));
            }
        } else {
            let adapter = self
                .build_source_adapter(config_id, site, spider_spec.as_deref(), cancel.clone())
                .await?;
            let outcome = adapter
                .resolve(
                    media_key.clone(),
                    line_key,
                    episode,
                    generation,
                    cancel.clone(),
                )
                .await?;
            SourcePackPlayOutcome {
                outcome,
                quality_options: Vec::new(),
                pan_notice: None,
                pan: None,
            }
        };

        if cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }

        if let ResolveOutcome::NeedsParser {
            ref mut raw_url,
            ref mut headers,
        } = play_outcome.outcome
        {
            let (clean_url, inline_headers) = iris_source::split_tvbox_inline_headers(raw_url);
            if !clean_url.is_empty() {
                *raw_url = clean_url;
                iris_source::merge_headers(headers, inline_headers);
            }
            if raw_url.starts_with("http://") || raw_url.starts_with("https://") {
                let resolved = play_parser::resolve_needs_parser(
                    Arc::clone(&self.fetcher),
                    raw_url,
                    headers,
                    &parses,
                    line_key,
                    &config_flags,
                    cancel.clone(),
                )
                .await;
                if cancel.is_cancelled() {
                    return Err(IrisError::Cancelled);
                }
                if let Some(parsed) = resolved {
                    let format_hint = parsed
                        .format_hint_override
                        .clone()
                        .or_else(|| iris_source::infer_format_hint(&parsed.url));
                    play_outcome.outcome = ResolveOutcome::Direct(iris_model::PlayRequest {
                        media_key: media_key.clone(),
                        episode_key: episode.key.clone(),
                        line_key: line_key.to_string(),
                        format_hint,
                        url: parsed.url,
                        headers: parsed.headers,
                        subtitles: parsed.subtitles,
                        start_position_ms: 0,
                        request_generation: generation,
                        danmaku_url: parsed.danmaku_url,
                        format_hint_override: parsed.format_hint_override,
                    });
                }
            }
        }

        if let ResolveOutcome::Direct(ref mut req) = play_outcome.outcome {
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

        Ok(play_outcome)
    }

    /// Matches an episode on `target_line` by normalized episode name (never blindly by index).
    pub fn match_episode_for_line<'a>(
        &self,
        target_line: &'a PlayLine,
        current_episode_name: &str,
    ) -> Option<&'a EpisodeItem> {
        match_episode_across_lines(target_line, current_episode_name)
    }

    pub(crate) fn lock_vod_cache(
        &self,
    ) -> Result<std::sync::MutexGuard<'_, crate::cache::VodResponseCache>, IrisError> {
        self.vod_cache
            .lock()
            .map_err(|e| IrisError::Internal(format!("vod cache mutex poisoned: {e}")))
    }

    fn resolve_active_site(
        &self,
        site_key: &str,
    ) -> Result<(String, SiteDescriptor, Option<String>, Vec<ParseEntry>, Vec<String>), IrisError> {
        let trimmed = site_key.trim();
        if trimmed.is_empty() {
            return Err(IrisError::InvalidInput(
                "site_key cannot be empty".to_string(),
            ));
        }

        let snap = self.load_active_config_snapshot()?;
        if let Some(entry) = snap.site_index.get(trimmed) {
            if !entry.site.enabled {
                return Err(IrisError::InvalidInput(format!(
                    "site '{}' is disabled",
                    entry.site.key
                )));
            }
            let (parses, flags) = match &snap.candidate {
                Some(candidate) => (candidate.parses.clone(), candidate.flags.clone()),
                None => (Vec::new(), Vec::new()),
            };
            return Ok((
                entry.config_id.clone(),
                entry.site.clone(),
                entry.spider_spec.clone(),
                parses,
                flags,
            ));
        }

        if snap.candidate.is_none() && !snap.source_pack_installed {
            return Err(IrisError::InvalidInput(
                "no active configuration".to_string(),
            ));
        }

        Err(IrisError::InvalidInput(format!(
            "site not found in active config: {trimmed}"
        )))
    }

    async fn build_active_adapter(
        &self,
        site_key: &str,
        cancel: CancellationToken,
    ) -> Result<Arc<dyn SourceAdapter>, IrisError> {
        let (config_id, site, spider_spec, _parses, _flags) = self.resolve_active_site(site_key)?;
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
        IrisError::NotSupported(detail) => {
            let trimmed = detail.trim();
            if trimmed.is_empty() {
                SiteSearchStatus::Failed("unsupported protocol".to_string())
            } else {
                SiteSearchStatus::Failed(trimmed.to_string())
            }
        }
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
    source_pack: Arc<Mutex<SourcePackState>>,
    secure_store: Arc<dyn SecureStore>,
    keyword: String,
    semaphore: Arc<Semaphore>,
    cancel: CancellationToken,
    site_timeout: Duration,
) -> (usize, SiteDescriptor, SiteSearchStatus, Option<u64>) {
    if cancel.is_cancelled() {
        return (idx, site, SiteSearchStatus::Cancelled, None);
    }

    let _permit = tokio::select! {
        biased;
        _ = cancel.cancelled() => return (idx, site, SiteSearchStatus::Cancelled, None),
        permit = semaphore.acquire_owned() => match permit {
            Ok(p) => p,
            Err(_) => return (idx, site, SiteSearchStatus::Cancelled, None),
        },
    };

    let started = Instant::now();
    let site_cancel = cancel.child_token();
    let status = match tokio::time::timeout(site_timeout, async {
        let adapter = match build_source_adapter_with_deps(
            fetcher,
            plugin_hosts,
            source_pack,
            secure_store,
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
    let elapsed_ms = started.elapsed().as_millis() as u64;
    (idx, site, status, Some(elapsed_ms))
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
    async fn builtin_tmdb_site_home_and_site_list_work_without_active_config() {
        use std::sync::atomic::{AtomicUsize, Ordering};

        use iris_model::{IrisError, TmdbConfig};

        let hits = Arc::new(AtomicUsize::new(0));
        let hits_clone = Arc::clone(&hits);
        let fetcher = MockRouterFetcher::new(move |url| {
            hits_clone.fetch_add(1, Ordering::SeqCst);
            assert!(url.contains("/discover/movie"));
            assert!(url.contains("sort_by=vote_average.desc"));
            Ok(r#"{"page":1,"total_pages":3,"results":[{"id":550,"title":"搏击俱乐部","poster_path":"/pB8BM7pdSp6B6Ih7QZ4DrQ3PmJK.jpg","backdrop_path":"/fCayJrkfRaCRCTh8GqN30f8oyQF.jpg","release_date":"1999-10-15","vote_average":8.4,"genre_ids":[18]}]}"#.to_string())
        });
        let store = Arc::new(IrisStore::open_in_memory().expect("open store"));
        let core = IrisCore::with_dependencies(
            store,
            fetcher,
            TestPlatform::desktop(),
            Arc::new(MemorySecureStore::default()),
        );

        let home = core.site_home("tmdb").await.expect("tmdb site_home");
        assert_eq!(home.categories.len(), 5);
        assert_eq!(home.categories[0].id, "movie");
        assert_eq!(home.categories[4].id, "variety");
        assert!(home.recommendations.is_empty());
        assert_eq!(home.filters.get("movie").map(Vec::len), Some(4));

        let mut filters = BTreeMap::new();
        filters.insert("sort".to_string(), "vote_average.desc".to_string());

        let missing_err = core
            .site_list("tmdb", "movie", &filters, 1)
            .await
            .expect_err("missing TMDB key should fail");
        assert!(matches!(
            &missing_err,
            IrisError::InvalidInput(msg) if msg.starts_with(iris_source::TMDB_KEY_MISSING_PREFIX)
        ));
        assert_eq!(hits.load(Ordering::SeqCst), 0);

        core.set_tmdb_config(TmdbConfig {
            api_key: "test-tmdb-key".to_string(),
            ..Default::default()
        })
        .expect("set tmdb config");

        let page = core
            .site_list("tmdb", "movie", &filters, 1)
            .await
            .expect("tmdb site_list");
        assert_eq!(hits.load(Ordering::SeqCst), 1);
        assert_eq!(page.items.len(), 1);
        assert_eq!(page.items[0].media_key.config_id, "builtin-tmdb");
        assert_eq!(page.items[0].media_key.site_key, "tmdb");
        assert_eq!(page.items[0].media_key.item_id, "movie:550");
        assert_eq!(
            page.items[0].poster_url.as_deref(),
            Some("https://image.tmdb.org/t/p/w780/pB8BM7pdSp6B6Ih7QZ4DrQ3PmJK.jpg")
        );

        // Second call hits vod_cache; updating TMDB config clears vod_cache.
        let _ = core
            .site_list("tmdb", "movie", &filters, 1)
            .await
            .expect("tmdb site_list cached");
        assert_eq!(hits.load(Ordering::SeqCst), 1);

        core.set_tmdb_config(TmdbConfig {
            api_key: "test-tmdb-key-2".to_string(),
            image_base_url: "https://img-proxy.example/t/p".to_string(),
            ..Default::default()
        })
        .expect("update tmdb config");

        let refreshed = core
            .site_list("tmdb", "movie", &filters, 1)
            .await
            .expect("tmdb site_list refreshed");
        assert_eq!(hits.load(Ordering::SeqCst), 2);
        assert_eq!(
            refreshed.items[0].poster_url.as_deref(),
            Some("https://img-proxy.example/t/p/w780/pB8BM7pdSp6B6Ih7QZ4DrQ3PmJK.jpg")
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
            jar: None,
            player_type: None,
            timeout_sec: None,
            click: None,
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
            jar: None,
            player_type: None,
            timeout_sec: None,
            click: None,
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
            flags: Vec::new(),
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
                |site, status, _| {
                    arrival_order.push((site.key, matches!(status, SiteSearchStatus::Results(_))));
                },
            )
            .await
            .expect("streaming search");

        assert_eq!(results.len(), 2);
        let slow_elapsed_ms = results
            .iter()
            .find(|(site, _, _)| site.key == "slow_js")
            .and_then(|(_, _, elapsed_ms)| *elapsed_ms)
            .expect("slow site timing");
        assert!(slow_elapsed_ms >= 250);
        assert_eq!(
            arrival_order.first().map(|(k, ok)| (k.as_str(), *ok)),
            Some(("fast_cms", true)),
            "fast CMS site should finish before slow JS spider adapter init"
        );
    }
}
