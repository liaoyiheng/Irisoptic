#[cfg(feature = "js-runtime")]
use std::collections::BTreeMap;
use std::sync::{Arc, Mutex};

#[cfg(feature = "js-runtime")]
use iris_plugin_ipc::async_trait;
#[cfg(feature = "js-runtime")]
use iris_model::{
    EpisodeItem, MediaDetail, MediaKey, MediaPage, ResolveOutcome, SiteHomeData,
    SourcePackDetailOutcome, SourcePackPlayOutcome,
};
use iris_model::{
    IrisError, PanNotice, SiteDescriptor, SourcePackSiteDescriptor, SourceProtocol,
};
#[cfg(feature = "js-runtime")]
use iris_script::source_pack::SourcePackRuntime;
#[cfg(feature = "js-runtime")]
use iris_source::SourceAdapter;
#[cfg(feature = "js-runtime")]
use tokio_util::sync::CancellationToken;

use crate::IrisCore;
use crate::SecureStore;
use crate::source_pack_ops::SourcePackState;

pub(crate) const SOURCE_PACK_CONFIG_ID: &str = "source-pack";
pub(crate) const SOURCE_PACK_API_PREFIX: &str = "iris_pack:";

/// Returns `true` if `site` routes to the active `SourcePackRuntime`.
pub(crate) fn is_source_pack_site(site: &SiteDescriptor) -> bool {
    site.protocol == SourceProtocol::IrisNative
        && site.api.trim().starts_with(SOURCE_PACK_API_PREFIX)
}

/// Converts a source-pack site entry into a standard `SiteDescriptor` for unified routing.
pub(crate) fn source_pack_site_to_descriptor(site: &SourcePackSiteDescriptor) -> SiteDescriptor {
    #[cfg(feature = "js-runtime")]
    let support_reason = None;
    #[cfg(not(feature = "js-runtime"))]
    let support_reason = Some("JS runtime is disabled in this build".to_string());

    let mut meta = site.iris_meta.clone();
    if let Some(play_cap) = site.capabilities.as_ref().and_then(|caps| caps.play) {
        meta.play_capability = Some(play_cap);
    }

    SiteDescriptor {
        key: site.key.clone(),
        name: site.name.clone(),
        raw_type: 3,
        protocol: SourceProtocol::IrisNative,
        api: format!("{SOURCE_PACK_API_PREFIX}{}", site.key),
        play_url: None,
        ext: serde_json::to_string(&meta).ok(),
        searchable: site.searchable,
        quick_search: site.quick_search,
        filterable: site.filterable,
        changeable: true,
        enabled: site.iris_meta.enabled,
        support_reason,
        jar: None,
        player_type: None,
        timeout_sec: None,
        click: None,
    }
}

/// Formats a `PanNotice` into a reason string guaranteed to retain its error code.
pub(crate) fn format_pan_notice_reason(notice: &PanNotice) -> String {
    let code = notice.error_code.as_str();
    let msg = notice.message.trim();
    if msg.is_empty() {
        code.to_string()
    } else if msg.contains(code) {
        msg.to_string()
    } else {
        format!("{code}: {msg}")
    }
}

/// `SourceAdapter` implementation backed by a loaded `SourcePackRuntime`.
#[cfg(feature = "js-runtime")]
pub(crate) struct SourcePackAdapter {
    site: SiteDescriptor,
    runtime: SourcePackRuntime,
}

#[cfg(feature = "js-runtime")]
impl SourcePackAdapter {
    pub(crate) fn new(site: SiteDescriptor, runtime: SourcePackRuntime) -> Self {
        Self { site, runtime }
    }

    pub(crate) async fn detail_rich(
        &self,
        item_id: &str,
        cancel: CancellationToken,
    ) -> Result<SourcePackDetailOutcome, IrisError> {
        let empty_creds = BTreeMap::new();
        let mut outcome = self
            .runtime
            .detail(&self.site.key, &[item_id.to_string()], &empty_creds, cancel)
            .await?;
        if outcome.detail.media_key.item_id.is_empty() && !item_id.trim().is_empty() {
            outcome.detail.media_key.item_id = item_id.to_string();
        }
        Ok(outcome)
    }

    pub(crate) async fn resolve_rich(
        &self,
        media_key: MediaKey,
        line_key: &str,
        episode: &EpisodeItem,
        generation: u64,
        cancel: CancellationToken,
    ) -> Result<SourcePackPlayOutcome, IrisError> {
        let empty_creds = BTreeMap::new();
        let mut play_outcome = self
            .runtime
            .play(&self.site.key, line_key, &episode.token, &empty_creds, cancel)
            .await?;

        if let ResolveOutcome::Direct(ref mut req) = play_outcome.outcome {
            req.media_key = media_key;
            req.episode_key = episode.key.clone();
            req.line_key = line_key.to_string();
            req.request_generation = generation;
        }

        Ok(play_outcome)
    }
}

#[cfg(feature = "js-runtime")]
#[async_trait]
impl SourceAdapter for SourcePackAdapter {
    fn site(&self) -> &SiteDescriptor {
        &self.site
    }

    async fn home(&self, cancel: CancellationToken) -> Result<SiteHomeData, IrisError> {
        self.runtime
            .home(&self.site.key, self.site.filterable, cancel)
            .await
    }

    async fn list(
        &self,
        category_id: &str,
        filters: &BTreeMap<String, String>,
        page: u32,
        cancel: CancellationToken,
    ) -> Result<MediaPage, IrisError> {
        self.runtime
            .category(
                &self.site.key,
                category_id,
                page,
                !filters.is_empty(),
                filters,
                cancel,
            )
            .await
    }

    async fn search(
        &self,
        keyword: &str,
        page: u32,
        cancel: CancellationToken,
    ) -> Result<MediaPage, IrisError> {
        self.runtime
            .search(&self.site.key, keyword, page, self.site.quick_search, cancel)
            .await
    }

    async fn detail(&self, item_id: &str, cancel: CancellationToken) -> Result<MediaDetail, IrisError> {
        let outcome = self.detail_rich(item_id, cancel).await?;
        if outcome.detail.title.is_empty() && outcome.detail.lines.is_empty() {
            if let Some(notice) = outcome.pan_notice {
                return Err(IrisError::NotSupported(format_pan_notice_reason(&notice)));
            }
        }
        Ok(outcome.detail)
    }

    async fn resolve(
        &self,
        media_key: MediaKey,
        line_key: &str,
        episode: &EpisodeItem,
        generation: u64,
        cancel: CancellationToken,
    ) -> Result<ResolveOutcome, IrisError> {
        let outcome = self
            .resolve_rich(media_key, line_key, episode, generation, cancel)
            .await?;
        if let (Some(notice), ResolveOutcome::Unsupported { .. }) =
            (&outcome.pan_notice, &outcome.outcome)
        {
            return Ok(ResolveOutcome::Unsupported {
                reason: format_pan_notice_reason(notice),
            });
        }
        Ok(outcome.outcome)
    }
}

#[cfg(feature = "js-runtime")]
pub(crate) fn build_source_pack_adapter_with_deps(
    source_pack: &Mutex<SourcePackState>,
    _secure_store: Arc<dyn SecureStore>,
    site: SiteDescriptor,
) -> Result<Arc<SourcePackAdapter>, IrisError> {
    let runtime = source_pack
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
        .runtime
        .clone()
        .ok_or_else(|| {
            IrisError::InvalidInput(format!(
                "source pack runtime is not loaded for site '{}'",
                site.key
            ))
        })?;
    Ok(Arc::new(SourcePackAdapter::new(site, runtime)))
}

#[cfg(not(feature = "js-runtime"))]
pub(crate) fn build_source_pack_adapter_with_deps(
    _source_pack: &Mutex<SourcePackState>,
    _secure_store: Arc<dyn SecureStore>,
    site: SiteDescriptor,
) -> Result<Arc<dyn iris_source::SourceAdapter>, IrisError> {
    let _ = site;
    Err(IrisError::NotSupported(
        "js-runtime feature is disabled".to_string(),
    ))
}

impl IrisCore {
    pub(crate) fn active_source_pack_sites(&self) -> Result<Vec<SiteDescriptor>, IrisError> {
        let raw_sites: Vec<SiteDescriptor> = {
            let guard = self
                .source_pack
                .lock()
                .unwrap_or_else(|poisoned| poisoned.into_inner());
            guard
                .sites
                .iter()
                .map(source_pack_site_to_descriptor)
                .collect()
        };
        if raw_sites.is_empty() {
            return Ok(Vec::new());
        }
        let overrides = self.store.get_site_overrides(SOURCE_PACK_CONFIG_ID)?;
        Ok(self.merge_sites(raw_sites, overrides))
    }

    pub(crate) fn has_source_pack_site(&self, site_key: &str) -> bool {
        let guard = self
            .source_pack
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        guard.sites.iter().any(|s| s.key == site_key)
    }
}
