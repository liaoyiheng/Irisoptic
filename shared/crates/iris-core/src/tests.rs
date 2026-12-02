use std::collections::HashMap;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use iris_model::{HeaderEntry, IrisError, MediaKey, SourceProtocol};
use iris_net::{BoxFuture, HttpFetcher};
use iris_store::IrisStore;
use tokio_util::sync::CancellationToken;

use crate::{IrisCore, PlatformInfo, SecureStore};

pub(crate) struct TestPlatform {
    jar_supported: bool,
}

impl TestPlatform {
    pub(crate) fn desktop() -> Arc<Self> {
        Arc::new(Self {
            jar_supported: false,
        })
    }

    pub(crate) fn android() -> Arc<Self> {
        Arc::new(Self {
            jar_supported: true,
        })
    }
}

impl PlatformInfo for TestPlatform {
    fn platform_name(&self) -> String {
        if self.jar_supported {
            "android-test".to_string()
        } else {
            "test-host".to_string()
        }
    }

    fn supports_jar_spider(&self) -> bool {
        self.jar_supported
    }
}

#[derive(Default)]
pub(crate) struct MemorySecureStore {
    entries: Mutex<HashMap<String, String>>,
}

impl SecureStore for MemorySecureStore {
    fn get(&self, key: &str) -> Result<Option<String>, IrisError> {
        Ok(self.entries.lock().expect("lock").get(key).cloned())
    }

    fn set(&self, key: &str, value: &str) -> Result<(), IrisError> {
        self.entries
            .lock()
            .expect("lock")
            .insert(key.to_string(), value.to_string());
        Ok(())
    }

    fn delete(&self, key: &str) -> Result<(), IrisError> {
        self.entries.lock().expect("lock").remove(key);
        Ok(())
    }
}

type RouteHandler = Box<dyn Fn(&str) -> Result<String, IrisError> + Send + Sync>;

pub(crate) struct MockRouterFetcher {
    handler: RouteHandler,
    delay: Duration,
}

impl MockRouterFetcher {
    pub(crate) fn new<F>(handler: F) -> Arc<Self>
    where
        F: Fn(&str) -> Result<String, IrisError> + Send + Sync + 'static,
    {
        Arc::new(Self {
            handler: Box::new(handler),
            delay: Duration::ZERO,
        })
    }

    pub(crate) fn with_delay<F>(delay: Duration, handler: F) -> Arc<Self>
    where
        F: Fn(&str) -> Result<String, IrisError> + Send + Sync + 'static,
    {
        Arc::new(Self {
            handler: Box::new(handler),
            delay,
        })
    }
}

impl HttpFetcher for MockRouterFetcher {
    fn get_text<'a>(
        &'a self,
        url: &'a str,
        _headers: &'a [HeaderEntry],
        cancel: CancellationToken,
    ) -> BoxFuture<'a, Result<String, IrisError>> {
        let url_owned = url.to_string();
        let delay = self.delay;
        Box::pin(async move {
            if cancel.is_cancelled() {
                return Err(IrisError::Cancelled);
            }
            if !delay.is_zero() {
                tokio::select! {
                    biased;
                    _ = cancel.cancelled() => return Err(IrisError::Cancelled),
                    _ = tokio::time::sleep(delay) => {}
                }
            }
            if cancel.is_cancelled() {
                return Err(IrisError::Cancelled);
            }
            (self.handler)(&url_owned)
        })
    }
}

pub(crate) fn make_core() -> IrisCore {
    IrisCore::new(
        TestPlatform::desktop(),
        Arc::new(MemorySecureStore::default()),
    )
}

pub(crate) fn make_core_with_fetcher(
    platform: Arc<dyn PlatformInfo>,
    fetcher: Arc<dyn HttpFetcher>,
) -> IrisCore {
    let store = Arc::new(IrisStore::open_in_memory().expect("in-memory store"));
    IrisCore::with_dependencies(
        store,
        fetcher,
        platform,
        Arc::new(MemorySecureStore::default()),
    )
}

#[test]
fn classify_source_hint_matches_contract_rules() {
    assert_eq!(
        IrisCore::classify_source_hint(0, "https://api.example.invalid/xml"),
        SourceProtocol::CmsXml
    );
    assert_eq!(
        IrisCore::classify_source_hint(1, "https://api.example.invalid/json"),
        SourceProtocol::CmsJson
    );
    assert_eq!(
        IrisCore::classify_source_hint(4, "https://t4.example.invalid/vod"),
        SourceProtocol::Type4Http
    );
    assert_eq!(
        IrisCore::classify_source_hint(3, "csp_DemoSpider"),
        SourceProtocol::SpiderJar
    );
    assert_eq!(
        IrisCore::classify_source_hint(3, "https://cdn.example.invalid/js/demo.js"),
        SourceProtocol::SpiderJs
    );
    assert_eq!(
        IrisCore::classify_source_hint(3, "https://cdn.example.invalid/py/demo.py"),
        SourceProtocol::SpiderPython
    );
    assert_eq!(
        IrisCore::classify_source_hint(99, "unknown://source"),
        SourceProtocol::Unsupported
    );
}

#[test]
fn next_generation_increments_monotonically() {
    let core = make_core();
    assert_eq!(core.next_generation(), 1);
    assert_eq!(core.next_generation(), 2);
    assert_eq!(core.next_generation(), 3);
}

#[tokio::test]
async fn demo_resolve_play_returns_headers_and_increments_generation() {
    let core = make_core();
    let key = MediaKey {
        config_id: "cfg-demo".to_string(),
        site_key: "site-demo".to_string(),
        item_id: "item-1".to_string(),
    };

    let first = core
        .demo_resolve_play(
            key.clone(),
            "ep-1".to_string(),
            "line-1".to_string(),
            "https://stream.example.invalid/demo/index.m3u8".to_string(),
        )
        .await
        .expect("first play request");

    assert_eq!(first.request_generation, 1);
    assert_eq!(first.format_hint.as_deref(), Some("hls"));
    assert!(first
        .headers
        .iter()
        .any(|h| h.name == "User-Agent" && h.value.contains("test-host")));
    assert!(first
        .headers
        .iter()
        .any(|h| h.name == "Referer" && h.value == "https://stream.example.invalid/"));

    let second = core
        .demo_resolve_play(
            key,
            "ep-2".to_string(),
            "line-1".to_string(),
            "https://stream.example.invalid/demo/video.mp4".to_string(),
        )
        .await
        .expect("second play request");
    assert_eq!(second.request_generation, 2);
    assert_eq!(second.format_hint.as_deref(), Some("mp4"));
}

#[tokio::test]
async fn demo_resolve_play_rejects_empty_url() {
    let core = make_core();
    let key = MediaKey {
        config_id: "cfg-demo".to_string(),
        site_key: "site-demo".to_string(),
        item_id: "item-1".to_string(),
    };

    let err = core
        .demo_resolve_play(
            key,
            "ep-1".to_string(),
            "line-1".to_string(),
            "   ".to_string(),
        )
        .await
        .expect_err("empty url should fail");
    assert!(matches!(err, IrisError::InvalidInput(_)));
}

#[tokio::test]
async fn search_active_sites_streaming_limits_concurrency_isolates_timeout_and_streams_callbacks() {
    use iris_model::SiteSearchStatus;
    use std::sync::atomic::{AtomicUsize, Ordering};

    struct ConcurrencyTrackingFetcher {
        in_flight: AtomicUsize,
        max_seen: AtomicUsize,
    }

    impl HttpFetcher for ConcurrencyTrackingFetcher {
        fn get_text<'a>(
            &'a self,
            url: &'a str,
            _headers: &'a [HeaderEntry],
            cancel: CancellationToken,
        ) -> BoxFuture<'a, Result<String, IrisError>> {
            let url_owned = url.to_string();
            Box::pin(async move {
                let current = self.in_flight.fetch_add(1, Ordering::SeqCst) + 1;
                self.max_seen.fetch_max(current, Ordering::SeqCst);

                let result = if url_owned.contains("slow.invalid") {
                    tokio::select! {
                        biased;
                        _ = cancel.cancelled() => Err(IrisError::Cancelled),
                        _ = tokio::time::sleep(Duration::from_secs(2)) => Ok("{\"list\":[]}".to_string()),
                    }
                } else if url_owned.contains("fail.invalid") {
                    tokio::time::sleep(Duration::from_millis(15)).await;
                    Err(IrisError::Network("upstream 502".to_string()))
                } else {
                    tokio::time::sleep(Duration::from_millis(25)).await;
                    Ok(r#"{"list":[{"vod_id":"1","vod_name":"测试片","vod_pic":"https://img/1.jpg","vod_remarks":"HD"}]}"#.to_string())
                };

                self.in_flight.fetch_sub(1, Ordering::SeqCst);
                result
            })
        }
    }

    let fetcher = Arc::new(ConcurrencyTrackingFetcher {
        in_flight: AtomicUsize::new(0),
        max_seen: AtomicUsize::new(0),
    });
    let store = Arc::new(IrisStore::open_in_memory().expect("open store"));
    let core = IrisCore::with_dependencies(
        store,
        fetcher.clone(),
        TestPlatform::desktop(),
        Arc::new(MemorySecureStore::default()),
    );

    let raw_cfg = r#"{
        "sites": [
            {"key": "ok1", "name": "OK 1", "type": 1, "api": "https://ok1.invalid/api", "searchable": 1},
            {"key": "ok2", "name": "OK 2", "type": 1, "api": "https://ok2.invalid/api", "searchable": 1},
            {"key": "ok3", "name": "OK 3", "type": 1, "api": "https://ok3.invalid/api", "searchable": 1},
            {"key": "ok4", "name": "OK 4", "type": 1, "api": "https://ok4.invalid/api", "searchable": 1},
            {"key": "slow", "name": "Slow", "type": 1, "api": "https://slow.invalid/api", "searchable": 1},
            {"key": "fail", "name": "Fail", "type": 1, "api": "https://fail.invalid/api", "searchable": 1}
        ]
    }"#;
    let candidate = core
        .preview_config_text("https://cfg.invalid/main.json", raw_cfg)
        .expect("preview");
    core.activate_config("cfg-1".to_string(), "Main".to_string(), candidate, 1_000)
        .expect("activate");

    let mut streamed = Vec::new();
    let results = core
        .search_active_sites_streaming_with_options(
            "测试",
            2_000,
            2,
            Duration::from_millis(120),
            |site, status, elapsed_ms| {
                streamed.push((site.key, status, elapsed_ms));
            },
        )
        .await
        .expect("streaming search");

    assert_eq!(results.len(), 6);
    assert_eq!(streamed.len(), 6);
    assert!(
        fetcher.max_seen.load(Ordering::SeqCst) <= 2,
        "expected max concurrency <= 2, saw {}",
        fetcher.max_seen.load(Ordering::SeqCst)
    );

    for (site, _, elapsed_ms) in &results {
        assert!(elapsed_ms.is_some());
        assert!(streamed.iter().any(|(key, _, streamed_ms)| {
            key == &site.key && streamed_ms == elapsed_ms
        }));
    }

    let status_by_key: HashMap<String, SiteSearchStatus> = results
        .into_iter()
        .map(|(site, status, _)| (site.key, status))
        .collect();
    assert!(matches!(
        status_by_key.get("ok1"),
        Some(SiteSearchStatus::Results(page)) if page.items.len() == 1
    ));
    assert!(matches!(
        status_by_key.get("slow"),
        Some(SiteSearchStatus::Failed(msg)) if msg.contains("timed out")
    ));
    assert!(matches!(
        status_by_key.get("fail"),
        Some(SiteSearchStatus::Failed(msg)) if msg.contains("502")
    ));
}

#[tokio::test]
async fn search_active_sites_streaming_cancels_previous_search() {
    use iris_model::SiteSearchStatus;

    let fetcher = MockRouterFetcher::with_delay(Duration::from_millis(150), |_url| {
        Ok(r#"{"list":[{"vod_id":"9","vod_name":"延迟结果"}]}"#.to_string())
    });
    let store = Arc::new(IrisStore::open_in_memory().expect("open store"));
    let core = Arc::new(IrisCore::with_dependencies(
        store,
        fetcher,
        TestPlatform::desktop(),
        Arc::new(MemorySecureStore::default()),
    ));

    let raw_cfg = r#"{
        "sites": [
            {"key": "s1", "name": "Site 1", "type": 1, "api": "https://s1.invalid/api", "searchable": 1}
        ]
    }"#;
    let candidate = core
        .preview_config_text("https://cfg.invalid/main.json", raw_cfg)
        .expect("preview");
    core.activate_config("cfg-1".to_string(), "Main".to_string(), candidate, 1_000)
        .expect("activate");

    let core_first = core.clone();
    let first_task = tokio::spawn(async move {
        core_first
            .search_active_sites_streaming("旧关键词", 2_000, |_, _| {})
            .await
    });

    tokio::time::sleep(Duration::from_millis(30)).await;
    let second = core
        .search_active_sites_streaming("新关键词", 3_000, |_, _| {})
        .await
        .expect("second search");
    let first = first_task
        .await
        .expect("join first")
        .expect("first search result");

    assert!(matches!(first[0].1, SiteSearchStatus::Cancelled));
    assert!(matches!(second[0].1, SiteSearchStatus::Results(_)));
}
