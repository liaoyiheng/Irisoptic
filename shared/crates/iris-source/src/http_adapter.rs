use std::collections::BTreeMap;
use std::sync::Arc;

use async_trait::async_trait;
use iris_model::{
    EpisodeItem, IrisError, MediaDetail, MediaKey, MediaPage, ResolveOutcome, SiteDescriptor,
    SiteHomeData, SourceProtocol,
};
use iris_net::HttpFetcher;
use iris_parse::{
    parse_cms_json_detail, parse_cms_json_home, parse_cms_json_list, parse_cms_xml_detail,
    parse_cms_xml_home, parse_cms_xml_list,
};
use tokio_util::sync::CancellationToken;

use crate::SourceAdapter;
use crate::resolve::{parse_type4_resolve_response, resolve_cms_token};
use crate::url_builder::{
    build_detail_url, build_home_url, build_list_url, build_search_url, build_type4_resolve_url,
};

/// HTTP-backed VOD source adapter supporting `CmsXml`, `CmsJson`, and `Type4Http`.
pub struct HttpSourceAdapter {
    config_id: String,
    site: SiteDescriptor,
    fetcher: Arc<dyn HttpFetcher>,
}

impl HttpSourceAdapter {
    /// Creates an `HttpSourceAdapter` for a supported HTTP VOD site protocol.
    pub fn new(
        config_id: impl Into<String>,
        site: SiteDescriptor,
        fetcher: Arc<dyn HttpFetcher>,
    ) -> Result<Self, IrisError> {
        match site.protocol {
            SourceProtocol::CmsXml | SourceProtocol::CmsJson | SourceProtocol::Type4Http => Ok(Self {
                config_id: config_id.into(),
                site,
                fetcher,
            }),
            other => Err(IrisError::NotSupported(format!(
                "site '{}' uses unsupported HTTP adapter protocol {:?}",
                site.key, other
            ))),
        }
    }
}

#[async_trait]
impl SourceAdapter for HttpSourceAdapter {
    fn site(&self) -> &SiteDescriptor {
        &self.site
    }

    async fn home(&self, cancel: CancellationToken) -> Result<SiteHomeData, IrisError> {
        let url = build_home_url(&self.site)?;
        let body = self.fetcher.get_text(&url, &[], cancel).await?;
        match self.site.protocol {
            SourceProtocol::CmsXml => parse_cms_xml_home(&self.config_id, &self.site.key, &body),
            SourceProtocol::CmsJson | SourceProtocol::Type4Http => {
                parse_cms_json_home(&self.config_id, &self.site.key, &body)
            }
            other => Err(IrisError::NotSupported(format!(
                "unsupported protocol {other:?}"
            ))),
        }
    }

    async fn list(
        &self,
        category_id: &str,
        filters: &BTreeMap<String, String>,
        page: u32,
        cancel: CancellationToken,
    ) -> Result<MediaPage, IrisError> {
        let url = build_list_url(&self.site, category_id, filters, page)?;
        let body = self.fetcher.get_text(&url, &[], cancel).await?;
        match self.site.protocol {
            SourceProtocol::CmsXml => {
                parse_cms_xml_list(&self.config_id, &self.site.key, &body, page)
            }
            SourceProtocol::CmsJson | SourceProtocol::Type4Http => {
                parse_cms_json_list(&self.config_id, &self.site.key, &body, page)
            }
            other => Err(IrisError::NotSupported(format!(
                "unsupported protocol {other:?}"
            ))),
        }
    }

    async fn search(
        &self,
        keyword: &str,
        page: u32,
        cancel: CancellationToken,
    ) -> Result<MediaPage, IrisError> {
        let url = build_search_url(&self.site, keyword, page)?;
        let body = self.fetcher.get_text(&url, &[], cancel).await?;
        match self.site.protocol {
            SourceProtocol::CmsXml => {
                parse_cms_xml_list(&self.config_id, &self.site.key, &body, page)
            }
            SourceProtocol::CmsJson | SourceProtocol::Type4Http => {
                parse_cms_json_list(&self.config_id, &self.site.key, &body, page)
            }
            other => Err(IrisError::NotSupported(format!(
                "unsupported protocol {other:?}"
            ))),
        }
    }

    async fn detail(
        &self,
        item_id: &str,
        cancel: CancellationToken,
    ) -> Result<MediaDetail, IrisError> {
        let url = build_detail_url(&self.site, item_id)?;
        let body = self.fetcher.get_text(&url, &[], cancel).await?;
        match self.site.protocol {
            SourceProtocol::CmsXml => parse_cms_xml_detail(&self.config_id, &self.site.key, &body),
            SourceProtocol::CmsJson | SourceProtocol::Type4Http => {
                parse_cms_json_detail(&self.config_id, &self.site.key, &body)
            }
            other => Err(IrisError::NotSupported(format!(
                "unsupported protocol {other:?}"
            ))),
        }
    }

    async fn resolve(
        &self,
        media_key: MediaKey,
        line_key: &str,
        episode: &EpisodeItem,
        generation: u64,
        cancel: CancellationToken,
    ) -> Result<ResolveOutcome, IrisError> {
        if cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }

        match self.site.protocol {
            SourceProtocol::CmsXml | SourceProtocol::CmsJson => Ok(resolve_cms_token(
                self.site.play_url.as_deref(),
                media_key,
                line_key,
                episode,
                generation,
            )),
            SourceProtocol::Type4Http => {
                let url = build_type4_resolve_url(&self.site, &episode.token, line_key)?;
                let body = self.fetcher.get_text(&url, &[], cancel).await?;
                parse_type4_resolve_response(&body, media_key, line_key, episode, generation)
            }
            other => Err(IrisError::NotSupported(format!(
                "unsupported protocol {other:?}"
            ))),
        }
    }
}

#[cfg(test)]
mod tests {
    use std::sync::Mutex;

    use iris_model::HeaderEntry;
    use iris_net::BoxFuture;

    use super::*;

    const SAMPLE_XML: &str = include_str!("../../../fixtures/sample_cms_xml.xml");
    const SAMPLE_JSON: &str = include_str!("../../../fixtures/sample_cms_json.json");
    const SAMPLE_TYPE4: &str = include_str!("../../../fixtures/sample_type4.json");

    struct MockFetcher {
        response: String,
        recorded_urls: Mutex<Vec<String>>,
    }

    impl MockFetcher {
        fn new(response: impl Into<String>) -> Arc<Self> {
            Arc::new(Self {
                response: response.into(),
                recorded_urls: Mutex::new(Vec::new()),
            })
        }

        fn last_url(&self) -> String {
            self.recorded_urls
                .lock()
                .expect("lock")
                .last()
                .cloned()
                .unwrap_or_default()
        }
    }

    impl HttpFetcher for MockFetcher {
        fn get_text<'a>(
            &'a self,
            url: &'a str,
            _headers: &'a [HeaderEntry],
            cancel: CancellationToken,
        ) -> BoxFuture<'a, Result<String, IrisError>> {
            let url_owned = url.to_string();
            let resp = self.response.clone();
            Box::pin(async move {
                if cancel.is_cancelled() {
                    return Err(IrisError::Cancelled);
                }
                self.recorded_urls.lock().expect("lock").push(url_owned);
                Ok(resp)
            })
        }
    }

    fn make_site(key: &str, protocol: SourceProtocol, api: &str) -> SiteDescriptor {
        SiteDescriptor {
            key: key.to_string(),
            name: key.to_string(),
            raw_type: match protocol {
                SourceProtocol::CmsXml => 0,
                SourceProtocol::CmsJson => 1,
                SourceProtocol::Type4Http => 4,
                _ => 3,
            },
            protocol,
            api: api.to_string(),
            play_url: None,
            ext: None,
            searchable: true,
            quick_search: true,
            filterable: true,
            changeable: true,
            enabled: true,
            support_reason: None,
            jar: None,
            player_type: None,
            timeout_sec: None,
            click: None,
        }
    }

    #[tokio::test]
    async fn cms_xml_adapter_builds_expected_urls_and_resolves_direct_media() {
        let fetcher = MockFetcher::new(SAMPLE_XML);
        let site = make_site(
            "demo_xml",
            SourceProtocol::CmsXml,
            "https://api.example.invalid/vod/xml",
        );
        let adapter = HttpSourceAdapter::new("cfg1", site, fetcher.clone()).expect("adapter");

        let home = adapter.home(CancellationToken::new()).await.expect("home");
        assert_eq!(fetcher.last_url(), "https://api.example.invalid/vod/xml");
        assert_eq!(home.categories.len(), 2);

        let page = adapter
            .list("11", &BTreeMap::new(), 2, CancellationToken::new())
            .await
            .expect("list");
        assert_eq!(
            fetcher.last_url(),
            "https://api.example.invalid/vod/xml?ac=videolist&t=11&pg=2"
        );
        assert_eq!(page.items.len(), 2);

        let _ = adapter
            .search("星海", 1, CancellationToken::new())
            .await
            .expect("search");
        assert!(fetcher.last_url().starts_with("https://api.example.invalid/vod/xml?wd="));

        let detail = adapter
            .detail("v101", CancellationToken::new())
            .await
            .expect("detail");
        assert_eq!(
            fetcher.last_url(),
            "https://api.example.invalid/vod/xml?ac=videolist&ids=v101"
        );
        assert_eq!(detail.lines.len(), 2);

        let direct_ep = EpisodeItem {
            key: "A#1".to_string(),
            name: "第1集".to_string(),
            token: "https://cdn.example.invalid/stream/ep1.m3u8?auth=1".to_string(),
        };
        let resolved = adapter
            .resolve(
                detail.media_key.clone(),
                "A",
                &direct_ep,
                7,
                CancellationToken::new(),
            )
            .await
            .expect("resolve");
        match resolved {
            ResolveOutcome::Direct(req) => {
                assert_eq!(req.url, direct_ep.token);
                assert_eq!(req.format_hint.as_deref(), Some("hls"));
                assert_eq!(req.request_generation, 7);
            }
            other => panic!("expected Direct, got {other:?}"),
        }
    }

    #[tokio::test]
    async fn cms_json_adapter_builds_expected_urls() {
        let fetcher = MockFetcher::new(SAMPLE_JSON);
        let site = make_site(
            "demo_json",
            SourceProtocol::CmsJson,
            "https://api.example.invalid/vod/json",
        );
        let adapter = HttpSourceAdapter::new("cfg1", site, fetcher.clone()).expect("adapter");

        let _ = adapter.home(CancellationToken::new()).await.expect("home");
        assert_eq!(fetcher.last_url(), "https://api.example.invalid/vod/json");

        let _ = adapter
            .list("11", &BTreeMap::new(), 1, CancellationToken::new())
            .await
            .expect("list");
        assert_eq!(
            fetcher.last_url(),
            "https://api.example.invalid/vod/json?ac=detail&t=11&pg=1"
        );

        let _ = adapter
            .search("demo", 1, CancellationToken::new())
            .await
            .expect("search");
        assert_eq!(
            fetcher.last_url(),
            "https://api.example.invalid/vod/json?wd=demo&ac=detail"
        );

        let _ = adapter
            .detail("v101", CancellationToken::new())
            .await
            .expect("detail");
        assert_eq!(
            fetcher.last_url(),
            "https://api.example.invalid/vod/json?ac=detail&ids=v101"
        );
    }

    #[tokio::test]
    async fn type4_adapter_encodes_filters_and_resolves_direct_and_needs_parser() {
        let fetcher = MockFetcher::new(SAMPLE_JSON);
        let site = make_site(
            "demo_t4",
            SourceProtocol::Type4Http,
            "https://t4.example.invalid/vod/demo",
        );
        let adapter = HttpSourceAdapter::new("cfg1", site.clone(), fetcher.clone()).expect("t4");

        let _ = adapter.home(CancellationToken::new()).await.expect("home");
        assert_eq!(
            fetcher.last_url(),
            "https://t4.example.invalid/vod/demo?filter=true"
        );

        let _ = adapter
            .list("11", &BTreeMap::new(), 1, CancellationToken::new())
            .await
            .expect("list empty filters");
        assert_eq!(
            fetcher.last_url(),
            "https://t4.example.invalid/vod/demo?ac=detail&t=11&pg=1&filter=true&ext=e30%3D"
        );

        // Direct resolve with headers (parse == 0)
        let resolve_fetcher = MockFetcher::new(SAMPLE_TYPE4);
        let resolve_adapter =
            HttpSourceAdapter::new("cfg1", site.clone(), resolve_fetcher.clone()).expect("t4");
        let ep = EpisodeItem {
            key: "A#2".to_string(),
            name: "第2集".to_string(),
            token: "a02".to_string(),
        };
        let media_key = MediaKey {
            config_id: "cfg1".to_string(),
            site_key: "demo_t4".to_string(),
            item_id: "v101".to_string(),
        };
        let outcome = resolve_adapter
            .resolve(media_key.clone(), "A", &ep, 4, CancellationToken::new())
            .await
            .expect("resolve direct");
        assert_eq!(
            resolve_fetcher.last_url(),
            "https://t4.example.invalid/vod/demo?play=a02&flag=A"
        );
        match outcome {
            ResolveOutcome::Direct(req) => {
                assert_eq!(req.url, "https://stream.example.invalid/vod/v101/ep2.m3u8");
                assert_eq!(req.headers.len(), 2);
                assert_eq!(req.request_generation, 4);
            }
            other => panic!("expected Direct, got {other:?}"),
        }

        // NeedsParser resolve (parse == 1)
        let parser_fetcher = MockFetcher::new(
            r#"{"parse":1,"url":"https://vip.example.invalid/play/123","header":{"Referer":"https://ref.example.invalid/"}}"#,
        );
        let parser_adapter = HttpSourceAdapter::new("cfg1", site, parser_fetcher).expect("t4");
        let outcome = parser_adapter
            .resolve(media_key, "A", &ep, 5, CancellationToken::new())
            .await
            .expect("resolve needs parser");
        match outcome {
            ResolveOutcome::NeedsParser { raw_url, headers } => {
                assert_eq!(raw_url, "https://vip.example.invalid/play/123");
                assert_eq!(headers.len(), 1);
            }
            other => panic!("expected NeedsParser, got {other:?}"),
        }
    }

    #[tokio::test]
    async fn cancellation_token_is_propagated() {
        let fetcher = MockFetcher::new(SAMPLE_JSON);
        let site = make_site(
            "demo_json",
            SourceProtocol::CmsJson,
            "https://api.example.invalid/vod/json",
        );
        let adapter = HttpSourceAdapter::new("cfg1", site, fetcher).expect("adapter");
        let cancel = CancellationToken::new();
        cancel.cancel();

        let err = adapter
            .home(cancel)
            .await
            .expect_err("expected cancelled");
        assert_eq!(err, IrisError::Cancelled);
    }
}
