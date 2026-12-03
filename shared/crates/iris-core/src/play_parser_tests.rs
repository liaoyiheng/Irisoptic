use std::sync::Arc;
use std::sync::atomic::{AtomicUsize, Ordering};

use iris_model::{EpisodeItem, HeaderEntry, IrisError, ResolveOutcome};
use iris_store::IrisStore;

use super::*;
use crate::IrisCore;
use crate::tests::{MemorySecureStore, MockRouterFetcher, TestPlatform};

fn make_test_core(fetcher: Arc<MockRouterFetcher>, config_json: &str) -> IrisCore {
    let store = Arc::new(IrisStore::open_in_memory().expect("open store"));
    let core = IrisCore::with_dependencies(
        store,
        fetcher,
        TestPlatform::desktop(),
        Arc::new(MemorySecureStore::default()),
    );
    let candidate = core
        .preview_config_text("https://cfg.test.local/main.json", config_json)
        .expect("preview config");
    core.activate_config("cfg-1".to_string(), "Test".to_string(), candidate, 1_000)
        .expect("activate config");
    core
}

fn sample_episode(token: &str) -> EpisodeItem {
    EpisodeItem {
        key: "L1#1".to_string(),
        name: "第1集".to_string(),
        token: token.to_string(),
    }
}

#[test]
fn maccms_player_aaaa_decodes_encrypt_0_1_and_2() {
    let html_e0 = r#"<script>var player_aaaa={"flag":"play","encrypt":0,"url":"https:\/\/cdn.test.local\/e0\/index.m3u8?a=1"};</script>"#;
    assert_eq!(
        extract_media_url_from_html(html_e0).as_deref(),
        Some("https://cdn.test.local/e0/index.m3u8?a=1")
    );

    // encrypt=1: percent-encoded
    let html_e1 = r#"<script>var player_aaaa={"flag":"play","encrypt":1,"url":"https%3A%2F%2Fcdn.test.local%2Fe1%2Fvideo.mp4%3Fsig%3Dok"};</script>"#;
    assert_eq!(
        extract_media_url_from_html(html_e1).as_deref(),
        Some("https://cdn.test.local/e1/video.mp4?sig=ok")
    );

    // encrypt=2: base64(percent-encoded("https://cdn.test.local/e2/play.m3u8"))
    // "https%3A%2F%2Fcdn.test.local%2Fe2%2Fplay.m3u8" -> base64:
    // aHR0cHMlM0ElMkYlMkZjZG4udGVzdC5sb2NhbCUyRmUyJTJGcGxheS5tM3U4
    let html_e2 = r#"<script>var player_aaaa={"flag":"play","encrypt":"2","url":"aHR0cHMlM0ElMkYlMkZjZG4udGVzdC5sb2NhbCUyRmUyJTJGcGxheS5tM3U4"};</script>"#;
    assert_eq!(
        extract_media_url_from_html(html_e2).as_deref(),
        Some("https://cdn.test.local/e2/play.m3u8")
    );

    // Direct .mkv link in page
    let html_mkv = r#"<video src="https://cdn.test.local/movie/4k.mkv?k=1&amp;v=2"></video>"#;
    assert_eq!(
        extract_media_url_from_html(html_mkv).as_deref(),
        Some("https://cdn.test.local/movie/4k.mkv?k=1&v=2")
    );
}

#[test]
fn iframe_extractor_skips_blank_and_finds_relative_src() {
    let html = r#"
        <html><body>
            <iframe src="about:blank"></iframe>
            <iframe id="player" class="x" src="./embed/player.html?id=42&amp;hd=1"></iframe>
        </body></html>
    "#;
    assert_eq!(
        extract_first_iframe_src(html).as_deref(),
        Some("./embed/player.html?id=42&hd=1")
    );
}

#[test]
fn decode_base64_and_percent_unescape_handle_unicode_and_padding() {
    assert_eq!(decode_base64_utf8("aGVsbG8=").as_deref(), Some("hello"));
    assert_eq!(decode_base64_utf8("aGVsbG8").as_deref(), Some("hello"));
    assert_eq!(
        percent_decode_unescape("https%3A%2F%2Fa.test%2F%u4E2D%u6587.m3u8"),
        "https://a.test/中文.m3u8"
    );
}

#[tokio::test]
async fn resolve_episode_step1_promotes_direct_media_without_network() {
    let calls = Arc::new(AtomicUsize::new(0));
    let calls_cloned = Arc::clone(&calls);
    let fetcher = MockRouterFetcher::new(move |url| {
        if url.contains("play=") {
            Ok(r#"{"parse":1,"url":"https://cdn.test.local/direct.m3u8","header":{"Cookie":"a=1"}}"#.to_string())
        } else {
            calls_cloned.fetch_add(1, Ordering::SeqCst);
            Err(IrisError::Network(format!("unexpected fetch: {url}")))
        }
    });
    let cfg = r#"{
        "sites": [{"key": "t4", "name": "T4", "type": 4, "api": "https://t4.test.local/vod"}],
        "parses": [{"name": "P1", "type": 1, "url": "https://jx.test.local/api?url="}]
    }"#;
    let core = make_test_core(fetcher, cfg);

    let outcome = core
        .resolve_episode("t4", "v1", "L1", &sample_episode("ep1"))
        .await
        .expect("resolve ok");
    assert_eq!(calls.load(Ordering::SeqCst), 0);
    match outcome {
        ResolveOutcome::Direct(req) => {
            assert_eq!(req.url, "https://cdn.test.local/direct.m3u8");
            assert_eq!(req.format_hint.as_deref(), Some("hls"));
            assert_eq!(
                req.headers,
                vec![
                    HeaderEntry {
                        name: "Cookie".to_string(),
                        value: "a=1".to_string(),
                    },
                    HeaderEntry {
                        name: "Referer".to_string(),
                        value: "https://cdn.test.local/".to_string(),
                    },
                ]
            );
        }
        other => panic!("expected Direct, got {other:?}"),
    }
}

#[tokio::test]
async fn resolve_episode_step2_uses_type1_json_parsers_and_merges_headers() {
    let fetcher = MockRouterFetcher::new(|url| {
        if url.starts_with("https://jx-bad.test.local/api?url=") {
            Ok(r#"{"code":200,"url":"https://jx-bad.test.local/player.html"}"#.to_string())
        } else if url.starts_with("https://jx-ok.test.local/json?url=") {
            assert!(url.contains("https%3A%2F%2Fv.qq.com%2Fx%2Fcover%2Fabc.html"));
            Ok(r#"{
                "code": 200,
                "data": {
                    "url": ["4K", "//cdn.test.local/stream/4k.m3u8@Origin=https://orig.test@Referer=https://inline-ref.test/"],
                    "header": {"Referer": "https://parser-ref.test/"}
                }
            }"#.to_string())
        } else {
            Err(IrisError::Network(format!("unexpected url: {url}")))
        }
    });

    let cfg = r#"{
        "sites": [{"key": "cms", "name": "CMS", "type": 1, "api": "https://cms.test.local/api"}],
        "parses": [
            {"name": "BadJson", "type": 1, "url": "https://jx-bad.test.local/api?url="},
            {"name": "GoodJson", "type": 1, "url": "https://jx-ok.test.local/json?url="}
        ]
    }"#;
    let core = make_test_core(fetcher, cfg);

    let ep = sample_episode("https://v.qq.com/x/cover/abc.html@User-Agent=SpiderUA");
    let outcome = core
        .resolve_episode("cms", "v1", "qq", &ep)
        .await
        .expect("resolve ok");
    match outcome {
        ResolveOutcome::Direct(req) => {
            assert_eq!(req.url, "https://cdn.test.local/stream/4k.m3u8");
            assert_eq!(req.format_hint.as_deref(), Some("hls"));
            assert!(
                req.headers
                    .iter()
                    .any(|h| h.name == "Referer" && h.value == "https://parser-ref.test/")
            );
            assert!(
                req.headers
                    .iter()
                    .any(|h| h.name == "Origin" && h.value == "https://orig.test")
            );
            assert!(
                req.headers
                    .iter()
                    .any(|h| h.name == "User-Agent" && h.value == "SpiderUA")
            );
        }
        other => panic!("expected Direct, got {other:?}"),
    }
}

#[tokio::test]
async fn resolve_episode_step3_sniffs_maccms_encrypt2_and_one_hop_iframe() {
    let fetcher = MockRouterFetcher::new(|url| {
        if url == "https://site.test.local/watch/100" {
            Ok(r#"<html><body><iframe src="./embed/p.html"></iframe></body></html>"#.to_string())
        } else if url == "https://site.test.local/watch/embed/p.html" {
            Ok(r#"<script>var player_aaaa={"encrypt":2,"url":"aHR0cHMlM0ElMkYlMkZjZG4udGVzdC5sb2NhbCUyRmUyJTJGcGxheS5tM3U4"};</script>"#.to_string())
        } else {
            Err(IrisError::Network(format!("unexpected url: {url}")))
        }
    });

    let cfg = r#"{
        "sites": [{"key": "cms", "name": "CMS", "type": 1, "api": "https://cms.test.local/api"}]
    }"#;
    let core = make_test_core(fetcher, cfg);

    let outcome = core
        .resolve_episode("cms", "v1", "L1", &sample_episode("https://site.test.local/watch/100"))
        .await
        .expect("resolve ok");
    match outcome {
        ResolveOutcome::Direct(req) => {
            assert_eq!(req.url, "https://cdn.test.local/e2/play.m3u8");
            assert!(
                req.headers
                    .iter()
                    .any(|h| h.name == "Referer" && h.value == "https://site.test.local/watch/embed/p.html")
            );
        }
        other => panic!("expected Direct, got {other:?}"),
    }
}

#[tokio::test]
async fn resolve_episode_step4_falls_back_to_type0_web_parser_and_preserves_needs_parser_on_miss() {
    let fetcher = MockRouterFetcher::new(|url| {
        if url == "https://vip.test.local/play/7" {
            Ok("<html><body>login required</body></html>".to_string())
        } else if url.starts_with("https://webjx.test.local/?url=") {
            Ok(r#"<script>const src = "https://cdn.test.local/webjx/final.flv?t=9";</script>"#.to_string())
        } else if url == "https://vip.test.local/play/miss" {
            Ok("<html><body>no media</body></html>".to_string())
        } else {
            Err(IrisError::Network(format!("unexpected url: {url}")))
        }
    });

    let cfg = r#"{
        "sites": [{"key": "cms", "name": "CMS", "type": 1, "api": "https://cms.test.local/api"}],
        "parses": [
            {"name": "WebJX", "type": 0, "url": "https://webjx.test.local/?url="}
        ]
    }"#;
    let core = make_test_core(fetcher, cfg);

    let hit = core
        .resolve_episode("cms", "v1", "L1", &sample_episode("https://vip.test.local/play/7"))
        .await
        .expect("hit ok");
    match hit {
        ResolveOutcome::Direct(req) => {
            assert_eq!(req.url, "https://cdn.test.local/webjx/final.flv?t=9");
            assert_eq!(req.format_hint.as_deref(), Some("flv"));
        }
        other => panic!("expected Direct from Step 4, got {other:?}"),
    }

    // When all steps miss, NeedsParser is preserved.
    let cfg_no_hit = r#"{
        "sites": [{"key": "cms", "name": "CMS", "type": 1, "api": "https://cms.test.local/api"}]
    }"#;
    let core_miss = make_test_core(
        MockRouterFetcher::new(|_| Ok("<html><body>no video</body></html>".to_string())),
        cfg_no_hit,
    );
    let miss = core_miss
        .resolve_episode(
            "cms",
            "v1",
            "L1",
            &sample_episode("https://vip.test.local/play/miss"),
        )
        .await
        .expect("miss ok");
    assert!(matches!(
        miss,
        ResolveOutcome::NeedsParser { ref raw_url, .. }
            if raw_url == "https://vip.test.local/play/miss"
    ));
}

#[tokio::test]
async fn resolve_episode_strips_inline_headers_on_direct_cms_channel() {
    let core = make_test_core(
        MockRouterFetcher::new(|url| Err(IrisError::Network(format!("unexpected: {url}")))),
        r#"{"sites": [{"key": "cms", "name": "CMS", "type": 1, "api": "https://cms.test.local/api"}]}"#,
    );

    let ep = sample_episode("//cdn.test.local/direct/ep1.m3u8@Referer=https://ref.test/@User-Agent=CmsUA");
    let outcome = core
        .resolve_episode("cms", "v1", "L1", &ep)
        .await
        .expect("direct ok");
    match outcome {
        ResolveOutcome::Direct(req) => {
            assert_eq!(req.url, "https://cdn.test.local/direct/ep1.m3u8");
            assert_eq!(req.format_hint.as_deref(), Some("hls"));
            assert!(
                req.headers
                    .iter()
                    .any(|h| h.name == "Referer" && h.value == "https://ref.test/")
            );
            assert!(
                req.headers
                    .iter()
                    .any(|h| h.name == "User-Agent" && h.value == "CmsUA")
            );
        }
        other => panic!("expected Direct, got {other:?}"),
    }
}

#[tokio::test]
async fn json_parsers_race_in_parallel_filter_by_flags_and_preserve_subs_and_danmaku() {
    use std::time::{Duration, Instant};

    use iris_net::{BoxFuture, HttpFetcher};

    struct RacingParserFetcher;

    impl HttpFetcher for RacingParserFetcher {
        fn get_text<'a>(
            &'a self,
            url: &'a str,
            headers: &'a [HeaderEntry],
            cancel: CancellationToken,
        ) -> BoxFuture<'a, Result<String, IrisError>> {
            let url = url.to_string();
            let headers = headers.to_vec();
            Box::pin(async move {
                if url.starts_with("https://jx-slow.test.local/api?url=") {
                    tokio::select! {
                        _ = cancel.cancelled() => return Err(IrisError::Cancelled),
                        _ = tokio::time::sleep(Duration::from_secs(3)) => {
                            return Ok(r#"{"url":"https://slow.test.local/video.m3u8"}"#.to_string());
                        }
                    }
                }
                if url.starts_with("https://jx-fast.test.local/api?url=") {
                    assert!(
                        headers
                            .iter()
                            .any(|h| h.name == "X-Parser-Token" && h.value == "secret-1"),
                        "expected ext_headers to be forwarded"
                    );
                    return Ok(r#"{
                        "url": "https://fast.test.local/4k.m3u8",
                        "danmaku": "https://dm.test.local/ep1.xml",
                        "format": "hls",
                        "subs": [{"url": "https://sub.test.local/zh.srt", "name": "简体", "lang": "zh"}]
                    }"#
                    .to_string());
                }
                if url.starts_with("https://jx-other-flag.test.local/api?url=") {
                    panic!("parser for unrelated flag should not be prioritized over matching flag");
                }
                Err(IrisError::Network(format!("unexpected url: {url}")))
            })
        }
    }

    let store = Arc::new(IrisStore::open_in_memory().expect("open store"));
    let core = IrisCore::with_dependencies(
        store,
        Arc::new(RacingParserFetcher),
        TestPlatform::desktop(),
        Arc::new(MemorySecureStore::default()),
    );
    let cfg = r#"{
        "flags": ["qq", "iqiyi"],
        "sites": [{"key": "cms", "name": "CMS", "type": 1, "api": "https://cms.test.local/api"}],
        "parses": [
            {"name": "OtherOnly", "type": 1, "url": "https://jx-other-flag.test.local/api?url=", "ext": {"flag": ["mgtv"]}},
            {"name": "SlowQQ", "type": 1, "url": "https://jx-slow.test.local/api?url=", "ext": {"flag": ["qq"]}},
            {"name": "FastQQ", "type": 1, "url": "https://jx-fast.test.local/api?url=", "ext": {"flag": ["qq"], "header": {"X-Parser-Token": "secret-1"}}}
        ]
    }"#;
    let candidate = core
        .preview_config_text("https://cfg.test.local/race.json", cfg)
        .expect("preview");
    core.activate_config("cfg-race".to_string(), "Race".to_string(), candidate, 1_000)
        .expect("activate");

    let started = Instant::now();
    let outcome = core
        .resolve_episode(
            "cms",
            "v1",
            "qq",
            &sample_episode("https://v.qq.com/x/cover/demo.html"),
        )
        .await
        .expect("resolve ok");
    assert!(
        started.elapsed() < Duration::from_secs(2),
        "fast parser should win immediately without waiting for slow parser"
    );

    match outcome {
        ResolveOutcome::Direct(req) => {
            assert_eq!(req.url, "https://fast.test.local/4k.m3u8");
            assert_eq!(req.danmaku_url.as_deref(), Some("https://dm.test.local/ep1.xml"));
            assert_eq!(req.format_hint_override.as_deref(), Some("hls"));
            assert_eq!(req.subtitles.len(), 1);
            assert_eq!(req.subtitles[0].url, "https://sub.test.local/zh.srt");
        }
        other => panic!("expected Direct, got {other:?}"),
    }
}
