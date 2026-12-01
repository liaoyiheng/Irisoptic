use std::collections::BTreeMap;
use std::sync::Arc;

use async_trait::async_trait;
use iris_model::{
    EpisodeItem, IrisError, MediaDetail, MediaKey, MediaPage, ResolveOutcome, SiteDescriptor,
    SiteHomeData,
};
use iris_net::HttpFetcher;
use iris_parse::{
    parse_cms_json_detail, parse_cms_json_home, parse_cms_json_list, resolve_relative_url,
};
use iris_source::SourceAdapter;
use serde_json::Value as JsonValue;
use tokio_util::sync::CancellationToken;

use crate::engine::{JsRuntimeConfig, JsSpiderEngine};
use crate::resolve::parse_spider_play_response;

/// `SourceAdapter` backed by a sandboxed QuickJS drpy-compatible JS spider script.
pub struct JsSpiderAdapter {
    config_id: String,
    site: SiteDescriptor,
    script_source: String,
    engine: JsSpiderEngine,
}

impl JsSpiderAdapter {
    pub fn new(
        config_id: impl Into<String>,
        site: SiteDescriptor,
        script_source: impl Into<String>,
        fetcher: Arc<dyn HttpFetcher>,
        config: JsRuntimeConfig,
    ) -> Self {
        Self {
            config_id: config_id.into(),
            site,
            script_source: script_source.into(),
            engine: JsSpiderEngine::new(fetcher, config),
        }
    }

    pub fn engine(&self) -> &JsSpiderEngine {
        &self.engine
    }

    fn resolved_ext(&self) -> String {
        let Some(raw) = self.site.ext.as_deref() else {
            return String::new();
        };
        let trimmed = raw.trim();
        if (trimmed.starts_with("./") || trimmed.starts_with("../") || trimmed.starts_with('/'))
            && !self.site.api.trim().is_empty()
        {
            resolve_relative_url(&self.site.api, trimmed)
        } else {
            raw.to_string()
        }
    }
}

#[async_trait]
impl SourceAdapter for JsSpiderAdapter {
    fn site(&self) -> &SiteDescriptor {
        &self.site
    }

    async fn home(&self, cancel: CancellationToken) -> Result<SiteHomeData, IrisError> {
        let ext = self.resolved_ext();
        let (raw, home_vod_raw) = self
            .engine
            .call_spider_home_with_context(
                &self.script_source,
                Some(&self.site.api),
                Some(&ext),
                vec![JsonValue::String(ext.clone())],
                cancel,
            )
            .await?;
        let mut home = parse_cms_json_home(&self.config_id, &self.site.key, &raw)?;
        if home.recommendations.is_empty() {
            if let Some(vod_raw) = home_vod_raw.as_deref().map(str::trim).filter(|s| !s.is_empty())
            {
                if let Ok(page) = parse_cms_json_list(&self.config_id, &self.site.key, vod_raw, 1) {
                    home.recommendations = page.items;
                }
            }
        }
        Ok(home)
    }

    async fn list(
        &self,
        category_id: &str,
        filters: &BTreeMap<String, String>,
        page: u32,
        cancel: CancellationToken,
    ) -> Result<MediaPage, IrisError> {
        let ext = self.resolved_ext();
        let extend_obj = filters
            .iter()
            .map(|(k, v)| (k.clone(), JsonValue::String(v.clone())))
            .collect();
        let raw = self
            .engine
            .call_spider_fn_with_context(
                &self.script_source,
                Some(&self.site.api),
                Some(&ext),
                "category",
                vec![
                    JsonValue::String(category_id.to_string()),
                    JsonValue::String(page.to_string()),
                    JsonValue::Bool(!filters.is_empty()),
                    JsonValue::Object(extend_obj),
                ],
                cancel,
            )
            .await?;
        parse_cms_json_list(&self.config_id, &self.site.key, &raw, page)
    }

    async fn search(
        &self,
        keyword: &str,
        page: u32,
        cancel: CancellationToken,
    ) -> Result<MediaPage, IrisError> {
        let ext = self.resolved_ext();
        let raw = self
            .engine
            .call_spider_fn_with_context(
                &self.script_source,
                Some(&self.site.api),
                Some(&ext),
                "search",
                vec![
                    JsonValue::String(keyword.to_string()),
                    JsonValue::Bool(self.site.quick_search),
                    JsonValue::Number(page.into()),
                ],
                cancel,
            )
            .await?;
        parse_cms_json_list(&self.config_id, &self.site.key, &raw, page)
    }

    async fn detail(
        &self,
        item_id: &str,
        cancel: CancellationToken,
    ) -> Result<MediaDetail, IrisError> {
        let ext = self.resolved_ext();
        let raw = self
            .engine
            .call_spider_fn_with_context(
                &self.script_source,
                Some(&self.site.api),
                Some(&ext),
                "detail",
                vec![JsonValue::String(item_id.to_string())],
                cancel,
            )
            .await?;
        parse_cms_json_detail(&self.config_id, &self.site.key, &raw)
    }

    async fn resolve(
        &self,
        media_key: MediaKey,
        line_key: &str,
        episode: &EpisodeItem,
        generation: u64,
        cancel: CancellationToken,
    ) -> Result<ResolveOutcome, IrisError> {
        let ext = self.resolved_ext();
        let raw = self
            .engine
            .call_spider_fn_with_context(
                &self.script_source,
                Some(&self.site.api),
                Some(&ext),
                "play",
                vec![
                    JsonValue::String(line_key.to_string()),
                    JsonValue::String(episode.token.clone()),
                    JsonValue::Array(
                        iris_source::DEFAULT_VIP_FLAGS
                            .iter()
                            .map(|flag| JsonValue::String((*flag).to_string()))
                            .collect(),
                    ),
                ],
                cancel,
            )
            .await?;
        parse_spider_play_response(&raw, media_key, line_key, episode, generation)
    }
}
