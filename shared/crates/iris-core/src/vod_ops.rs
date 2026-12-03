use std::collections::BTreeMap;
use std::sync::Arc;
use std::time::Instant;

use iris_model::{
    EpisodeItem, IrisError, MediaDetail, MediaPage, ParseEntry, PlayLine, SiteDescriptor,
    SiteHomeData, SourcePackDetailOutcome,
};
use iris_parse::match_episode_across_lines;
use iris_source::SourceAdapter;
use tokio_util::sync::CancellationToken;

use crate::site_meta_ops::{
    apply_site_pic_referer_to_detail, apply_site_pic_referer_to_home,
    apply_site_pic_referer_to_page,
};
#[cfg(feature = "js-runtime")]
use crate::source_pack_adapter::build_source_pack_adapter_with_deps;
use crate::source_pack_adapter::{format_pan_notice_reason, is_source_pack_site};
use crate::IrisCore;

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
        let mut data = adapter.home(cancel).await?;
        apply_site_pic_referer_to_home(&mut data, adapter.site());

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
            let mut page_res = adapter.list(category_id, filters, page, cancel).await?;
            apply_site_pic_referer_to_page(&mut page_res, adapter.site());
            page_res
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
        let site_for_meta = site.clone();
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

        let mut expanded = self.expand_pan_detail(outcome, cancel).await?;
        apply_site_pic_referer_to_detail(&mut expanded.detail, &site_for_meta);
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
        let mut page_data = adapter.search(keyword, page, cancel).await?;
        apply_site_pic_referer_to_page(&mut page_data, adapter.site());
        Ok(page_data)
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

    pub(crate) fn resolve_active_site(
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

    pub(crate) fn replace_resolve_cancel(&self) -> Result<CancellationToken, IrisError> {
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

    pub(crate) fn replace_search_cancel(&self) -> Result<CancellationToken, IrisError> {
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
