use std::collections::HashMap;

use iris_model::{ConfigCandidate, ConfigRecord, IrisError, SiteDescriptor, SourceProtocol};
use iris_parse::parse_config_document;
use iris_store::SiteOverride;
use tokio_util::sync::CancellationToken;

use crate::IrisCore;

const JAR_UNSUPPORTED_REASON: &str = "Android JAR/DEX Spider is not supported on this platform";

impl IrisCore {
    /// Parses and classifies a raw configuration document without persisting or executing any Spider.
    pub fn preview_config_text(
        &self,
        source_url: &str,
        raw_text: &str,
    ) -> Result<ConfigCandidate, IrisError> {
        let mut candidate = parse_config_document(source_url, raw_text)?;
        for site in &mut candidate.sites {
            self.apply_platform_site_support(site);
        }
        Ok(candidate)
    }

    /// Fetches a remote configuration document and classifies it without persisting or executing Spiders.
    pub async fn preview_config_url(&self, source_url: &str) -> Result<ConfigCandidate, IrisError> {
        let trimmed = source_url.trim();
        if trimmed.is_empty() {
            return Err(IrisError::InvalidInput(
                "source_url must not be empty".to_string(),
            ));
        }

        let raw_text = self
            .fetcher
            .get_text(trimmed, &[], CancellationToken::new())
            .await?;
        self.preview_config_text(trimmed, &raw_text)
    }

    /// Persists a parsed configuration candidate and marks it as the active configuration.
    pub fn activate_config(
        &self,
        id: String,
        name: String,
        candidate: ConfigCandidate,
        now_ms: i64,
    ) -> Result<ConfigRecord, IrisError> {
        if id.trim().is_empty() {
            return Err(IrisError::InvalidInput("config id cannot be empty".into()));
        }

        let record = ConfigRecord {
            id,
            name,
            source_url: candidate.source_url.clone(),
            kind: candidate.kind,
            active: true,
            updated_at_ms: now_ms,
            last_error: None,
        };
        self.store.upsert_config(&record, &candidate)?;
        Ok(record)
    }

    /// Lists all stored configuration records (active first, then newest).
    pub fn list_configs(&self) -> Result<Vec<ConfigRecord>, IrisError> {
        self.store.list_configs()
    }

    /// Switches the active configuration by ID.
    pub fn switch_active_config(&self, config_id: &str) -> Result<(), IrisError> {
        self.store.set_active_config(config_id)
    }

    /// Returns sites from the active configuration with persisted overrides and platform capability flags applied.
    pub fn active_sites(&self) -> Result<Vec<SiteDescriptor>, IrisError> {
        let Some((record, candidate)) = self.store.get_active_config()? else {
            return Ok(Vec::new());
        };
        let overrides = self.store.get_site_overrides(&record.id)?;
        Ok(self.merge_sites(candidate.sites, overrides))
    }

    /// Enables or disables a site in the currently active configuration.
    pub fn set_site_enabled(&self, site_key: &str, enabled: bool) -> Result<(), IrisError> {
        let trimmed_key = site_key.trim();
        if trimmed_key.is_empty() {
            return Err(IrisError::InvalidInput(
                "site_key cannot be empty".to_string(),
            ));
        }

        let Some((record, candidate)) = self.store.get_active_config()? else {
            return Err(IrisError::InvalidInput(
                "no active configuration".to_string(),
            ));
        };

        if !candidate.sites.iter().any(|s| s.key == trimmed_key) {
            return Err(IrisError::InvalidInput(format!(
                "site not found in active config: {trimmed_key}"
            )));
        }

        self.store.set_site_enabled(&record.id, trimmed_key, enabled)
    }

    pub(crate) fn merge_sites(
        &self,
        sites: Vec<SiteDescriptor>,
        overrides: Vec<SiteOverride>,
    ) -> Vec<SiteDescriptor> {
        let override_map: HashMap<String, SiteOverride> = overrides
            .into_iter()
            .map(|ov| (ov.site_key.clone(), ov))
            .collect();

        sites
            .into_iter()
            .map(|mut site| {
                if let Some(ov) = override_map.get(&site.key) {
                    site.enabled = ov.enabled;
                    if let Some(searchable) = ov.searchable {
                        site.searchable = searchable;
                    }
                    if let Some(quick_search) = ov.quick_search {
                        site.quick_search = quick_search;
                    }
                }
                self.apply_platform_site_support(&mut site);
                site
            })
            .collect()
    }

    pub(crate) fn apply_platform_site_support(&self, site: &mut SiteDescriptor) {
        if site.protocol == SourceProtocol::SpiderJar {
            if self.platform.supports_jar_spider() {
                site.support_reason = None;
            } else {
                site.support_reason = Some(JAR_UNSUPPORTED_REASON.to_string());
            }
        }
    }
}
