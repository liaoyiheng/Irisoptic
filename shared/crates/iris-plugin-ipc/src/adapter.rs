use std::collections::BTreeMap;
use std::sync::Arc;
use std::time::Duration;

use async_trait::async_trait;
use iris_model::{
    EpisodeItem, IrisError, MediaDetail, MediaKey, MediaPage, ResolveOutcome, SiteDescriptor,
    SiteHomeData,
};
use iris_parse::{parse_cms_json_detail, parse_cms_json_home, parse_cms_json_list};
use iris_source::{DEFAULT_VIP_FLAGS, SourceAdapter, parse_tvbox_player_content};
use serde_json::{Value, json};
use tokio_util::sync::CancellationToken;

use crate::client::PluginInvoker;
use crate::protocol::PluginOp;

/// Configuration binding a [`SiteDescriptor`] to an external plugin file and host client.
#[derive(Debug, Clone)]
pub struct IpcSpiderConfig {
    pub config_id: String,
    pub site: SiteDescriptor,
    pub plugin_path: String,
    pub class_name: Option<String>,
    pub request_timeout: Option<Duration>,
}

/// [`SourceAdapter`] backed by an external JAR or Python plugin host invoker.
pub struct IpcSpiderAdapter {
    config: IpcSpiderConfig,
    client: Arc<dyn PluginInvoker>,
}

impl IpcSpiderAdapter {
    pub fn new(config: IpcSpiderConfig, client: Arc<dyn PluginInvoker>) -> Self {
        Self { config, client }
    }

    pub fn client(&self) -> &Arc<dyn PluginInvoker> {
        &self.client
    }

    async fn invoke(
        &self,
        op: PluginOp,
        mut params: Value,
        cancel: CancellationToken,
    ) -> Result<String, IrisError> {
        if let Some(obj) = params.as_object_mut() {
            if !obj.contains_key("site_key") && !self.config.site.key.trim().is_empty() {
                obj.insert("site_key".to_string(), Value::String(self.config.site.key.clone()));
            }
        }
        self.client
            .call_data(
                op,
                Some(&self.config.plugin_path),
                self.config.class_name.as_deref(),
                self.config.site.ext.as_deref(),
                params,
                self.config.request_timeout,
                cancel,
            )
            .await
    }
}

#[async_trait]
impl SourceAdapter for IpcSpiderAdapter {
    fn site(&self) -> &SiteDescriptor {
        &self.config.site
    }

    async fn home(&self, cancel: CancellationToken) -> Result<SiteHomeData, IrisError> {
        let raw = self
            .invoke(
                PluginOp::Home,
                json!({ "filter": self.config.site.filterable }),
                cancel,
            )
            .await?;
        parse_cms_json_home(&self.config.config_id, &self.config.site.key, &raw)
    }

    async fn list(
        &self,
        category_id: &str,
        filters: &BTreeMap<String, String>,
        page: u32,
        cancel: CancellationToken,
    ) -> Result<MediaPage, IrisError> {
        let raw = self
            .invoke(
                PluginOp::List,
                json!({
                    "tid": category_id,
                    "pg": page.to_string(),
                    "filter": !filters.is_empty(),
                    "extend": filters,
                }),
                cancel,
            )
            .await?;
        parse_cms_json_list(&self.config.config_id, &self.config.site.key, &raw, page)
    }

    async fn search(
        &self,
        keyword: &str,
        page: u32,
        cancel: CancellationToken,
    ) -> Result<MediaPage, IrisError> {
        let raw = self
            .invoke(
                PluginOp::Search,
                json!({
                    "key": keyword,
                    "quick": false,
                    "pg": page.to_string(),
                }),
                cancel,
            )
            .await?;
        parse_cms_json_list(&self.config.config_id, &self.config.site.key, &raw, page)
    }

    async fn detail(&self, item_id: &str, cancel: CancellationToken) -> Result<MediaDetail, IrisError> {
        let raw = self
            .invoke(PluginOp::Detail, json!({ "ids": [item_id] }), cancel)
            .await?;
        parse_cms_json_detail(&self.config.config_id, &self.config.site.key, &raw)
    }

    async fn resolve(
        &self,
        media_key: MediaKey,
        line_key: &str,
        episode: &EpisodeItem,
        generation: u64,
        cancel: CancellationToken,
    ) -> Result<ResolveOutcome, IrisError> {
        let raw = self
            .invoke(
                PluginOp::Play,
                json!({
                    "flag": line_key,
                    "id": episode.token,
                    "vipFlags": DEFAULT_VIP_FLAGS,
                }),
                cancel,
            )
            .await?;
        parse_plugin_play_response(&raw, media_key, line_key, episode, generation)
    }
}

fn parse_plugin_play_response(
    raw: &str,
    media_key: MediaKey,
    line_key: &str,
    episode: &EpisodeItem,
    generation: u64,
) -> Result<ResolveOutcome, IrisError> {
    parse_tvbox_player_content(
        raw,
        "plugin play",
        media_key,
        line_key,
        episode,
        generation,
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_key() -> MediaKey {
        MediaKey {
            config_id: "cfg-ipc".to_string(),
            site_key: "site-ipc".to_string(),
            item_id: "vod-1".to_string(),
        }
    }

    fn sample_ep() -> EpisodeItem {
        EpisodeItem {
            key: "L1#1".to_string(),
            name: "第1集".to_string(),
            token: "tok-1".to_string(),
        }
    }

    #[test]
    fn plugin_play_response_supports_play_url_jx_inline_headers_and_fongmi_array() {
        let raw_inline = r#"{
            "parse": 0,
            "url": ["1080P", "https://cdn.test.local/ep1.m3u8@Referer=https://inline.test/@User-Agent=InlineUA"],
            "headers": {"Referer": "https://explicit.test/"},
            "subs": "https://cdn.test.local/ep1.vtt"
        }"#;
        let outcome =
            parse_plugin_play_response(raw_inline, sample_key(), "L1", &sample_ep(), 4)
                .expect("ok");
        match outcome {
            ResolveOutcome::Direct(req) => {
                assert_eq!(req.url, "https://cdn.test.local/ep1.m3u8");
                assert_eq!(req.headers.len(), 2);
                assert!(
                    req.headers
                        .iter()
                        .any(|h| h.name == "Referer" && h.value == "https://explicit.test/")
                );
                assert!(
                    req.headers
                        .iter()
                        .any(|h| h.name == "User-Agent" && h.value == "InlineUA")
                );
                assert_eq!(req.subtitles.len(), 1);
            }
            other => panic!("expected Direct, got {other:?}"),
        }

        let raw_play_url = r#"{
            "parse": 0,
            "playUrl": "https://jx.test.local/api?url=",
            "url": "https://v.qq.com/x/cover/demo.html"
        }"#;
        let outcome =
            parse_plugin_play_response(raw_play_url, sample_key(), "L1", &sample_ep(), 5)
                .expect("ok");
        assert!(matches!(
            outcome,
            ResolveOutcome::NeedsParser { ref raw_url, .. }
                if raw_url == "https://jx.test.local/api?url=https%3A%2F%2Fv.qq.com%2Fx%2Fcover%2Fdemo.html"
        ));

        let raw_jx = r#"{
            "parse": 0,
            "jx": 1,
            "url": "https://v.iqiyi.com/v_123.html"
        }"#;
        let outcome =
            parse_plugin_play_response(raw_jx, sample_key(), "L1", &sample_ep(), 6).expect("ok");
        assert!(matches!(
            outcome,
            ResolveOutcome::NeedsParser { ref raw_url, .. }
                if raw_url == "https://v.iqiyi.com/v_123.html"
        ));
    }

    #[test]
    fn default_vip_flags_contains_standard_tvbox_platforms() {
        assert!(DEFAULT_VIP_FLAGS.contains(&"youku"));
        assert!(DEFAULT_VIP_FLAGS.contains(&"qq"));
        assert!(DEFAULT_VIP_FLAGS.contains(&"iqiyi"));
        assert!(DEFAULT_VIP_FLAGS.contains(&"leshi"));
        assert_eq!(DEFAULT_VIP_FLAGS.len(), 17);
    }
}
