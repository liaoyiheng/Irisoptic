use iris_model::{EpisodeItem, IrisError, MediaKey, ResolveOutcome};
use iris_source::parse_tvbox_player_content;

/// Normalizes a spider `play(...)` JSON response (`url`, `playUrl`/`play_url`, `header`/`headers`,
/// `parse`, `jx`, `sub`/`subs`) into a `ResolveOutcome`.
pub(crate) fn parse_spider_play_response(
    raw: &str,
    media_key: MediaKey,
    line_key: &str,
    episode: &EpisodeItem,
    generation: u64,
) -> Result<ResolveOutcome, IrisError> {
    parse_tvbox_player_content(raw, "spider play", media_key, line_key, episode, generation)
}

#[cfg(test)]
mod tests {
    use std::sync::Arc;

    use iris_model::{HeaderEntry, SiteDescriptor, SourceProtocol};
    use iris_net::{BoxFuture, HttpFetcher};
    use iris_source::{DEFAULT_VIP_FLAGS, SourceAdapter};
    use tokio_util::sync::CancellationToken;

    use super::*;
    use crate::{JsRuntimeConfig, JsSpiderAdapter};

    struct NoopFetcher;

    impl HttpFetcher for NoopFetcher {
        fn get_text<'a>(
            &'a self,
            url: &'a str,
            _headers: &'a [HeaderEntry],
            _cancel: CancellationToken,
        ) -> BoxFuture<'a, Result<String, IrisError>> {
            let msg = format!("unexpected network call: {url}");
            Box::pin(async move { Err(IrisError::Network(msg)) })
        }
    }

    fn sample_key() -> MediaKey {
        MediaKey {
            config_id: "cfg-js".to_string(),
            site_key: "demo_js".to_string(),
            item_id: "v1".to_string(),
        }
    }

    fn sample_ep() -> EpisodeItem {
        EpisodeItem {
            key: "L1#1".to_string(),
            name: "第1集".to_string(),
            token: "tok1".to_string(),
        }
    }

    #[test]
    fn spider_play_response_supports_play_url_jx_and_inline_headers() {
        let raw_inline = r#"{
            "parse": 0,
            "url": "//cdn.test.local/live.m3u8@Referer=https://inline.test/@Origin=https://orig.test",
            "header": {"Referer": "https://explicit.test/"}
        }"#;
        let outcome =
            parse_spider_play_response(raw_inline, sample_key(), "L1", &sample_ep(), 1)
                .expect("ok");
        match outcome {
            ResolveOutcome::Direct(req) => {
                assert_eq!(req.url, "https://cdn.test.local/live.m3u8");
                assert!(
                    req.headers
                        .iter()
                        .any(|h| h.name == "Referer" && h.value == "https://explicit.test/")
                );
                assert!(
                    req.headers
                        .iter()
                        .any(|h| h.name == "Origin" && h.value == "https://orig.test")
                );
            }
            other => panic!("expected Direct, got {other:?}"),
        }

        let raw_jx = r#"{
            "parse": 0,
            "jx": "1",
            "playUrl": "https://jx.test.local/?url=",
            "url": "https://v.qq.com/x/page/abc.html"
        }"#;
        let outcome =
            parse_spider_play_response(raw_jx, sample_key(), "L1", &sample_ep(), 2).expect("ok");
        match outcome {
            ResolveOutcome::NeedsParser { raw_url, .. } => {
                assert_eq!(
                    raw_url,
                    "https://jx.test.local/?url=https%3A%2F%2Fv.qq.com%2Fx%2Fpage%2Fabc.html"
                );
            }
            other => panic!("expected NeedsParser, got {other:?}"),
        }
    }

    #[tokio::test]
    async fn js_spider_adapter_passes_default_vip_flags_to_play() {
        let script = r#"
            function play(flag, id, vipFlags) {
                var ok = Array.isArray(vipFlags)
                    && vipFlags.indexOf("youku") >= 0
                    && vipFlags.indexOf("qq") >= 0
                    && vipFlags.indexOf("iqiyi") >= 0
                    && vipFlags.indexOf("leshi") >= 0;
                return {
                    parse: 0,
                    url: ok
                        ? "https://cdn.test.local/" + vipFlags.length + ".m3u8"
                        : ""
                };
            }
        "#;
        let site = SiteDescriptor {
            key: "demo_js".to_string(),
            name: "Demo JS".to_string(),
            raw_type: 3,
            protocol: SourceProtocol::SpiderJs,
            api: "https://mock.test.local/spider.js".to_string(),
            play_url: None,
            ext: None,
            searchable: true,
            quick_search: false,
            filterable: false,
            changeable: false,
            enabled: true,
            support_reason: None,
            jar: None,
            player_type: None,
            timeout_sec: None,
            click: None,
        };
        let adapter = JsSpiderAdapter::new(
            "cfg-js",
            site,
            script,
            Arc::new(NoopFetcher),
            JsRuntimeConfig::default(),
        );
        let outcome = adapter
            .resolve(sample_key(), "qq", &sample_ep(), 1, CancellationToken::new())
            .await
            .expect("resolve ok");
        match outcome {
            ResolveOutcome::Direct(req) => {
                assert_eq!(
                    req.url,
                    format!("https://cdn.test.local/{}.m3u8", DEFAULT_VIP_FLAGS.len())
                );
            }
            other => panic!("expected Direct, got {other:?}"),
        }
    }
}
