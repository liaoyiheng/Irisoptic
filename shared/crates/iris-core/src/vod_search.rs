use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use iris_model::{IrisError, SiteDescriptor, SiteSearchStatus};
use iris_net::HttpFetcher;
use tokio::sync::Semaphore;
use tokio::task::JoinSet;
use tokio_util::sync::CancellationToken;

use crate::plugin_ops::{PluginHostState, build_source_adapter_with_deps};
use crate::site_meta_ops::{
    apply_site_pic_referer_to_page, is_site_unplayable, site_search_sort_rank,
};
use crate::source_pack_adapter::{SOURCE_PACK_CONFIG_ID, is_source_pack_site};
use crate::source_pack_ops::SourcePackState;
use crate::{IrisCore, SecureStore};

/// `0` means launch all active searchable sites concurrently (bounded only by `SEARCH_HARD_CONCURRENCY_CAP`).
const SEARCH_MAX_CONCURRENCY: usize = 0;
const SEARCH_HARD_CONCURRENCY_CAP: usize = 256;
const SEARCH_SITE_TIMEOUT: Duration = Duration::from_secs(30);

impl IrisCore {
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
        let mut sites: Vec<SiteDescriptor> = snap
            .merged_sites
            .iter()
            .filter(|site| site.enabled && site.searchable && !is_site_unplayable(site))
            .cloned()
            .collect();
        sites.sort_by_key(site_search_sort_rank);

        if sites.is_empty() {
            return Ok(Vec::new());
        }

        let cancel = self.replace_search_cancel()?;
        let effective_concurrency = if max_concurrency == 0 {
            sites.len().clamp(1, SEARCH_HARD_CONCURRENCY_CAP)
        } else {
            max_concurrency.clamp(1, SEARCH_HARD_CONCURRENCY_CAP)
        };
        let semaphore = Arc::new(Semaphore::new(effective_concurrency));
        let mut results = vec![None; sites.len()];
        let mut join_set = JoinSet::new();

        for (idx, site) in sites.into_iter().enumerate() {
            let config_id = if is_source_pack_site(&site) {
                SOURCE_PACK_CONFIG_ID.to_string()
            } else {
                default_config_id.clone()
            };
            join_set.spawn(run_site_search_task(SiteSearchTaskInput {
                idx,
                config_id,
                site,
                spider_spec: spider_spec.clone(),
                fetcher: Arc::clone(&self.fetcher),
                plugin_hosts: Arc::clone(&self.plugin_hosts),
                source_pack: Arc::clone(&self.source_pack),
                secure_store: Arc::clone(&self.secure_store),
                keyword: trimmed.to_string(),
                semaphore: semaphore.clone(),
                cancel: cancel.clone(),
                site_timeout,
            }));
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
}

struct SiteSearchTaskInput {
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

async fn run_site_search_task(
    input: SiteSearchTaskInput,
) -> (usize, SiteDescriptor, SiteSearchStatus, Option<u64>) {
    let SiteSearchTaskInput {
        idx,
        config_id,
        site,
        spider_spec,
        fetcher,
        plugin_hosts,
        source_pack,
        secure_store,
        keyword,
        semaphore,
        cancel,
        site_timeout,
    } = input;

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
            Ok(mut page) => {
                apply_site_pic_referer_to_page(&mut page, &site);
                SiteSearchStatus::Results(page)
            }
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
