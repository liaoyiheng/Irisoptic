use std::time::Duration;

use iris_model::{EpgProgramme, IptvChannelKey, IptvChannelMapping, IptvSourceSnapshot};

use super::*;
use crate::{EpgCacheEntry, IptvCatalogSnapshot, PersistedEpgCache};

const GUIDE_URL: &str = "https://example.invalid/guide";
const NOW_MS: i64 = 1_764_590_400_000; // 2025-12-01 12:00 UTC
const GUIDE: &str = r#"<tv>
    <channel id="cctv1"><display-name>CCTV-1</display-name></channel>
    <programme channel="cctv1" start="20251128110000Z" stop="20251128130000Z"><title>Ancient</title></programme>
    <programme channel="cctv1" start="20251129110000Z" stop="20251129130000Z"><title>Left overlap</title></programme>
    <programme channel="cctv1" start="20251201110000Z" stop="20251201130000Z"><title>Updated</title></programme>
    <programme channel="cctv1" start="20251203120000Z" stop="20251203130000Z"><title>Right boundary</title></programme>
    <programme channel="cctv1" start="20251203120001Z" stop="20251203130000Z"><title>Future</title></programme>
</tv>"#;

struct CacheStore {
    source: SavedSource,
    mapping: Mutex<Option<IptvChannelMapping>>,
    config_calls: AtomicUsize,
    snapshot_calls: Mutex<Vec<String>>,
    last_calls: AtomicUsize,
    guide: Mutex<Option<EpgCacheEntry>>,
    saved: Notify,
}

impl CacheStore {
    fn new(guide: Option<EpgCacheEntry>) -> Self {
        let parsed = parse_playlist(NUMBERED, "a").unwrap();
        let mut source_config = config("a");
        source_config.epg_url = Some(GUIDE_URL.into());
        Self {
            mapping: Mutex::default(),
            source: SavedSource {
                config: source_config,
                snapshot: IptvSourceSnapshot {
                    source_id: "a".into(),
                    revision: 1,
                    fetched_at_ms: NOW_MS,
                    etag: None,
                    channels: parsed.channels,
                    epg_urls: Vec::new(),
                },
                metadata: parsed.metadata,
            },
            config_calls: AtomicUsize::new(0),
            snapshot_calls: Mutex::default(),
            last_calls: AtomicUsize::new(0),
            guide: Mutex::new(guide),
            saved: Notify::new(),
        }
    }

    fn key(&self) -> &IptvChannelKey {
        &self.source.snapshot.channels[0].key
    }

    fn service(self: &Arc<Self>, http: Arc<dyn HttpFetcher>) -> IptvService {
        IptvService::new(http, Arc::new(FakeClock::new(NOW_MS, 0)), self.clone()).unwrap()
    }
}

impl IptvPersistence for CacheStore {
    fn list_channel_mappings(&self, id: &str) -> Result<Vec<IptvChannelMapping>, IrisError> {
        Ok(self
            .mapping
            .lock()
            .iter()
            .filter(|m| m.source_id == id)
            .cloned()
            .collect())
    }

    fn set_channel_mapping(&self, id: &str, channel: &str, epg: &str) -> Result<(), IrisError> {
        *self.mapping.lock() = Some(IptvChannelMapping {
            source_id: id.into(),
            channel_id: channel.into(),
            epg_channel_id: epg.into(),
        });
        Ok(())
    }

    fn delete_channel_mapping(&self, id: &str, channel: &str) -> Result<bool, IrisError> {
        Ok(self
            .mapping
            .lock()
            .take_if(|m| m.source_id == id && m.channel_id == channel)
            .is_some())
    }

    fn list_sources(&self) -> Result<Vec<SavedSource>, IrisError> {
        panic!("Legacy listing would deserialize every source");
    }

    fn list_source_configs(&self) -> Result<Vec<IptvSourceConfig>, IrisError> {
        self.config_calls.fetch_add(1, Ordering::SeqCst);
        Ok(vec![self.source.config.clone(), config("b")])
    }

    fn load_snapshot(&self, id: &str) -> Result<Option<IptvCatalogSnapshot>, IrisError> {
        self.snapshot_calls.lock().push(id.to_owned());
        Ok((id == self.source.config.source_id).then(|| self.source.clone()))
    }

    fn save_source(&self, _: &SavedSource) -> Result<(), IrisError> {
        unreachable!()
    }

    fn last_channel(&self) -> Result<Option<SavedChannel>, IrisError> {
        self.last_calls.fetch_add(1, Ordering::SeqCst);
        Ok(None)
    }

    fn save_last_channel(&self, _: &SavedChannel) -> Result<(), IrisError> {
        unreachable!()
    }

    fn load_epg_cache(
        &self,
        id: &str,
        url: &str,
        now_ms: i64,
    ) -> Result<Option<EpgCacheEntry>, IrisError> {
        assert_eq!((id, url, now_ms), ("a", GUIDE_URL, NOW_MS));
        Ok(self.guide.lock().clone())
    }

    fn save_epg_cache(
        &self,
        id: &str,
        url: &str,
        cache: &PersistedEpgCache,
    ) -> Result<(), IrisError> {
        assert_eq!((id, url), ("a", GUIDE_URL));
        *self.guide.lock() = Some(EpgCacheEntry::Fresh(cache.clone()));
        self.saved.notify_one();
        Ok(())
    }
}

fn cached_guide(fetched_at_ms: i64) -> PersistedEpgCache {
    PersistedEpgCache {
        epg_url: GUIDE_URL.into(),
        fetched_at_ms,
        programmes: vec![EpgProgramme {
            channel_id: "cctv1".into(),
            title: "Cached".into(),
            start_at_ms: NOW_MS - 60_000,
            end_at_ms: NOW_MS + 60_000,
            description: None,
        }],
    }
}

#[test]
fn startup_and_listing_only_read_configs_and_last_channel() {
    let store = Arc::new(CacheStore::new(None));
    let service = store.service(Arc::new(Fetcher::default()));
    assert_eq!(store.config_calls.load(Ordering::SeqCst), 1);
    assert_eq!(store.last_calls.load(Ordering::SeqCst), 1);
    assert_eq!(service.sources().len(), 2);
    assert!(store.snapshot_calls.lock().is_empty());

    assert_eq!(service.select_source("a").unwrap().source_id, "a");
    assert_eq!(service.snapshot("a").unwrap().source_id, "a");
    assert!(service.channel_metadata(store.key()).is_some());
    assert_eq!(*store.snapshot_calls.lock(), ["a"]);
    assert!(service.snapshot("b").is_none());
    assert!(service.snapshot("b").is_none());
    assert_eq!(*store.snapshot_calls.lock(), ["a", "b"]);
}

#[tokio::test]
async fn fresh_disk_guide_is_available_without_network() {
    let store = Arc::new(CacheStore::new(Some(EpgCacheEntry::Fresh(cached_guide(
        NOW_MS,
    )))));
    let fetch = Arc::new(Fetcher::default());
    let service = store.service(fetch.clone());
    assert!(service.refresh_epg("a").await.unwrap());
    assert_eq!(
        service
            .programmes_at(store.key(), NOW_MS)
            .now
            .unwrap()
            .title,
        "Cached"
    );
    let restarted = store.service(fetch.clone());
    assert_eq!(
        restarted
            .programmes_at(store.key(), NOW_MS)
            .now
            .unwrap()
            .title,
        "Cached"
    );
    assert_eq!(fetch.calls.load(Ordering::SeqCst), 0);
}

#[derive(Default)]
struct GatedGuide {
    calls: AtomicUsize,
    started: Notify,
    release: Notify,
}

#[async_trait]
impl HttpFetcher for GatedGuide {
    async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
        assert_eq!(request.url, GUIDE_URL);
        self.calls.fetch_add(1, Ordering::SeqCst);
        self.started.notify_one();
        self.release.notified().await;
        Ok(HttpResponse::new(200, GUIDE))
    }
}

#[tokio::test]
async fn stale_disk_guide_returns_before_single_refresh_and_persists_the_two_day_window() {
    let store = Arc::new(CacheStore::new(Some(EpgCacheEntry::Stale(cached_guide(
        NOW_MS - 3_600_000,
    )))));
    let fetch = Arc::new(GatedGuide::default());
    let service = store.service(fetch.clone());
    let wait = Duration::from_secs(2);

    assert!(
        tokio::time::timeout(wait, service.refresh_epg("a"))
            .await
            .unwrap()
            .unwrap()
    );
    tokio::time::timeout(wait, fetch.started.notified())
        .await
        .unwrap();
    assert!(
        tokio::time::timeout(wait, service.refresh_epg("a"))
            .await
            .unwrap()
            .unwrap()
    );
    assert_eq!(
        service
            .programmes_at(store.key(), NOW_MS)
            .now
            .unwrap()
            .title,
        "Cached"
    );

    fetch.release.notify_one();
    tokio::time::timeout(wait, store.saved.notified())
        .await
        .unwrap();
    assert_eq!(
        service
            .programmes_at(store.key(), NOW_MS)
            .now
            .unwrap()
            .title,
        "Updated"
    );
    assert_eq!(fetch.calls.load(Ordering::SeqCst), 1);
    let Some(EpgCacheEntry::Fresh(cache)) = store.guide.lock().clone() else {
        panic!("Background refresh did not write the guide");
    };
    assert_eq!(cache.epg_url, GUIDE_URL);
    assert_eq!(cache.fetched_at_ms, NOW_MS);
    let titles: Vec<_> = cache.programmes.iter().map(|p| p.title.as_str()).collect();
    assert_eq!(titles, ["Left overlap", "Updated", "Right boundary"]);
}

#[test]
fn offset_and_manual_mapping_use_raw_cached_programmes() {
    let mut cache = cached_guide(NOW_MS);
    let mut other = cache.programmes[0].clone();
    other.channel_id = "manual".into();
    other.title = "Manual".into();
    cache.programmes.push(other.clone());
    other.start_at_ms += 120_000;
    other.end_at_ms += 120_000;
    other.title = "Next".into();
    cache.programmes.push(other);
    let store = Arc::new(CacheStore::new(Some(EpgCacheEntry::Fresh(cache))));
    let fetch = Arc::new(Fetcher::default());
    let service = store.service(fetch.clone());
    let key = store.key();
    assert_eq!(
        service.programmes_at(key, NOW_MS).now.unwrap().title,
        "Cached"
    );
    service
        .set_channel_mapping("a", &key.channel_id, "manual")
        .unwrap();
    assert_eq!(service.list_channel_mappings("a").unwrap().len(), 1);
    for hours in [2, -3, 0] {
        service.set_epg_offset("a", hours).unwrap();
        let at = NOW_MS + i64::from(hours) * 3_600_000;
        let result = service.programmes_in_range_at(key, at, at + 60_000, at);
        let current = result.current_next.now.unwrap();
        assert_eq!(current.title, "Manual");
        assert_eq!(
            (current.start_at_ms, current.end_at_ms),
            (at - 60_000, at + 60_000)
        );
        assert_eq!(result.programmes, [current]);
        let next = result.current_next.next.unwrap();
        assert_eq!(next.title, "Next");
        assert_eq!(next.start_at_ms, at + 60_000);
        if hours != 0 {
            assert!(service.programmes_at(key, NOW_MS).now.is_none());
        }
    }
    assert!(service.set_epg_offset("a", 13).is_err());
    service
        .set_channel_mapping("a", &key.channel_id, "missing")
        .unwrap();
    assert!(service.programmes_at(key, NOW_MS).now.is_none());
    assert!(
        service
            .delete_channel_mapping("a", &key.channel_id)
            .unwrap()
    );
    assert_eq!(
        service.programmes_at(key, NOW_MS).now.unwrap().title,
        "Cached"
    );
    assert_eq!(fetch.calls.load(Ordering::SeqCst), 0);
}
