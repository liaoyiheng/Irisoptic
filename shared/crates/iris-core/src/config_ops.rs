use std::collections::HashMap;

use iris_model::{
    ConfigCandidate, ConfigRecord, IrisError, SiteDescriptor, SourcePackStatus, SourceProtocol,
};
use iris_parse::parse_config_document;
use iris_store::SiteOverride;
use serde::{Deserialize, Serialize};
use tokio_util::sync::CancellationToken;

use crate::IrisCore;

const JAR_UNSUPPORTED_REASON: &str = "Android JAR/DEX Spider is not supported on this platform";

/// Result of importing either a TVBox configuration or an `Irisoptic-Sources` manifest URL.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum ImportConfigOrPackResult {
    TvboxConfig {
        record: ConfigRecord,
        candidate: ConfigCandidate,
    },
    SourcePack {
        status: SourcePackStatus,
    },
}

impl IrisCore {
    /// Returns whether `raw_text` is an `Irisoptic-Sources` `manifest.json` object.
    pub fn is_source_pack_manifest_json(raw_text: &str) -> bool {
        let cleaned = raw_text.trim_start_matches('\u{feff}').trim();
        let Ok(serde_json::Value::Object(obj)) = serde_json::from_str::<serde_json::Value>(cleaned)
        else {
            return false;
        };
        obj.get("schemaVersion")
            .is_some_and(serde_json::Value::is_number)
            && obj
                .get("hostApiVersion")
                .is_some_and(serde_json::Value::is_number)
            && obj.get("bundle").is_some_and(serde_json::Value::is_object)
            && obj
                .get("sitesConfig")
                .is_some_and(serde_json::Value::is_object)
    }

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

    async fn fetch_config_text(&self, source_url: &str) -> Result<(String, String), IrisError> {
        let trimmed = source_url.trim();
        if trimmed.is_empty() {
            return Err(IrisError::InvalidInput(
                "source_url must not be empty".to_string(),
            ));
        }

        let (clean_url, pk_key) = iris_parse::split_pk_key(trimmed);
        let raw_bytes = self
            .fetcher
            .get_bytes(clean_url, &[], CancellationToken::new())
            .await?;
        let raw_text = match iris_parse::decode_tvbox_config_payload(&raw_bytes, pk_key) {
            Ok(decoded) => decoded,
            Err(_) => String::from_utf8(raw_bytes).map_err(|err| {
                IrisError::Parse(format!(
                    "configuration payload is neither valid UTF-8 nor supported encrypted TVBox JSON: {err}"
                ))
            })?,
        };
        Ok((trimmed.to_string(), raw_text))
    }

    /// Fetches a remote configuration document and classifies it without persisting or executing Spiders.
    pub async fn preview_config_url(&self, source_url: &str) -> Result<ConfigCandidate, IrisError> {
        let (trimmed, raw_text) = self.fetch_config_text(source_url).await?;
        self.preview_config_text(&trimmed, &raw_text)
    }

    /// Imports either an `Irisoptic-Sources` manifest URL or a TVBox configuration URL and activates it.
    pub async fn import_config_or_source_pack_url(
        &self,
        id: String,
        name: String,
        source_url: &str,
        now_ms: i64,
    ) -> Result<ImportConfigOrPackResult, IrisError> {
        let (trimmed, raw_text) = self.fetch_config_text(source_url).await?;
        if Self::is_source_pack_manifest_json(&raw_text) {
            let status = self.install_or_update_source_pack(&trimmed).await?;
            return Ok(ImportConfigOrPackResult::SourcePack { status });
        }
        let candidate = self.preview_config_text(&trimmed, &raw_text)?;
        let record = self.activate_config(id, name, candidate.clone(), now_ms)?;
        Ok(ImportConfigOrPackResult::TvboxConfig { record, candidate })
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
        self.invalidate_config_and_vod_caches();
        Ok(record)
    }

    /// Lists all stored configuration records (active first, then newest).
    pub fn list_configs(&self) -> Result<Vec<ConfigRecord>, IrisError> {
        self.store.list_configs()
    }

    /// Switches the active configuration by ID.
    pub fn switch_active_config(&self, config_id: &str) -> Result<(), IrisError> {
        self.store.set_active_config(config_id)?;
        self.invalidate_config_and_vod_caches();
        Ok(())
    }

    /// Returns sites from the active configuration and active source pack with persisted overrides applied.
    pub fn active_sites(&self) -> Result<Vec<SiteDescriptor>, IrisError> {
        Ok(self.load_active_config_snapshot()?.merged_sites.clone())
    }

    /// Enables or disables a site in the currently active configuration or source pack.
    pub fn set_site_enabled(&self, site_key: &str, enabled: bool) -> Result<(), IrisError> {
        let trimmed_key = site_key.trim();
        if trimmed_key.is_empty() {
            return Err(IrisError::InvalidInput(
                "site_key cannot be empty".to_string(),
            ));
        }

        let snap = self.load_active_config_snapshot()?;
        if let (Some(config_id), Some(candidate)) = (&snap.config_id, &snap.candidate) {
            if candidate.sites.iter().any(|s| s.key == trimmed_key) {
                self.store.set_site_enabled(config_id, trimmed_key, enabled)?;
                self.invalidate_config_and_vod_caches();
                return Ok(());
            }
            if self.has_source_pack_site(trimmed_key) {
                self.store.set_site_enabled(
                    crate::source_pack_adapter::SOURCE_PACK_CONFIG_ID,
                    trimmed_key,
                    enabled,
                )?;
                self.invalidate_config_and_vod_caches();
                return Ok(());
            }
            return Err(IrisError::InvalidInput(format!(
                "site not found in active config: {trimmed_key}"
            )));
        }

        if self.has_source_pack_site(trimmed_key) {
            self.store.set_site_enabled(
                crate::source_pack_adapter::SOURCE_PACK_CONFIG_ID,
                trimmed_key,
                enabled,
            )?;
            self.invalidate_config_and_vod_caches();
            return Ok(());
        }

        Err(IrisError::InvalidInput(
            "no active configuration".to_string(),
        ))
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
        match site.protocol {
            SourceProtocol::SpiderJar => {
                if self.platform.supports_jar_spider() || self.has_jar_host_configured() {
                    site.support_reason = None;
                } else {
                    site.support_reason = Some(JAR_UNSUPPORTED_REASON.to_string());
                }
            }
            SourceProtocol::SpiderJs => {
                #[cfg(feature = "js-runtime")]
                {
                    site.support_reason = None;
                }
                #[cfg(not(feature = "js-runtime"))]
                {
                    site.support_reason =
                        Some("JS spider runtime is disabled in this build".to_string());
                }
            }
            SourceProtocol::SpiderPython => {
                if self.has_py_host_configured() {
                    site.support_reason = None;
                }
            }
            _ => {}
        }
    }
}
