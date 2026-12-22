use std::{
    collections::BTreeMap,
    sync::{
        Arc,
        atomic::{AtomicUsize, Ordering},
    },
};

use async_trait::async_trait;
use iris_model::{
    ErrorCode, FakeClock, HttpFetcher, HttpRequest, HttpResponse, IptvSourceConfig, IrisError,
};
use parking_lot::Mutex;
use tokio::sync::Notify;

use crate::{
    IptvPersistence, IptvService, parse_playlist, parse_xmltv,
    service::{RestoreChannel, SavedChannel, SavedSource},
};

mod lazy_cache;

const M3U: &str = include_str!("../../../../docs/rebuild/fixtures/sample_iptv.m3u");
const TXT: &str = include_str!("../../../../docs/rebuild/fixtures/sample_tvbox_lives.txt");
const XML: &str = include_str!("../../../../docs/rebuild/fixtures/sample_epg.xml");
const NUMBERED: &str = "#EXTM3U x-tvg-url=\"/guide\"\n#EXTINF:-1 tvg-id=\"cctv1\" tvg-chno=\"07\" group-title=\"Demo\",CCTV-1\n#EXTVLCOPT:http-user-agent=Fixture\nhttps://stream.example.invalid/news?b=2&a=1\n#EXTINF:-1 tvg-id=\"cctv1\" group-title=\"Demo\",CCTV-1\nhttps://stream.example.invalid/news-backup\n#EXTINF:-1 group-title=\"Demo\",Sports\nhttps://stream.example.invalid/sports\n";

#[test]
fn catalog_fixtures_preserve_groups_and_backups() {
    let m3u = parse_playlist(M3U, "m3u").unwrap();
    assert_eq!(m3u.channels.len(), 2);
    assert_eq!(m3u.channels[0].epg_channel_id.as_deref(), Some("demo1"));
    assert_eq!(
        m3u.metadata[&m3u.channels[0].key.channel_id]
            .tvg_name
            .as_deref(),
        Some("Demo HD")
    );
    let txt = parse_playlist(TXT, "txt").unwrap();
    assert_eq!(txt.channels.len(), 4);
    assert_eq!(txt.channels[0].name, txt.channels[2].name);
    assert_ne!(txt.channels[0].key, txt.channels[2].key);
    assert_eq!(txt.channels[0].lines.len(), 3);
    assert_eq!(txt.channels[2].lines.len(), 1);
    assert!(
        parse_playlist(
            "<html>Demo,#genre#\nA,https://example.invalid/A</html>",
            "a"
        )
        .is_err()
    );
    assert!(
        parse_playlist(
            "#EXTM3U\n#EXT-X-TARGETDURATION:2\n#EXTINF:2,A\nhttps://example.invalid/a.ts",
            "a"
        )
        .is_err()
    );
}

#[test]
fn parses_numeric_channel_attributes_and_headerless_txt() {
    let m3u = parse_playlist(
        "#EXTM3U\n#EXTINF:-1,One\nhttps://tv.test/one\n\
         #EXTINF:-1 tvg-chno=007,One\nhttps://tv.test/backup\n\
         #EXTINF:-1 tvg-chno=invalid channel-number=11,Two\nhttps://tv.test/two",
        "source",
    )
    .unwrap();
    assert_eq!(m3u.channels[0].number, Some(7));
    assert_eq!(m3u.channels[1].number, Some(11));

    let headerless = "# Playlist\nOne,https://tv.test/one#https://tv.test/backup\nTwo,https://tv.test/two";
    assert_eq!(crate::classify_playlist_source(headerless), crate::PlaylistSourceKind::ChannelPlaylist);
    assert_eq!(parse_playlist(headerless, "source").unwrap().channels.len(), 2);
    let text = format!("{headerless}\nSports,#genre#\nThree,https://tv.test/three");
    let channels = parse_playlist(&text, "source").unwrap().channels;
    assert_eq!(channels.len(), 3);
    assert_eq!(channels[0].lines.len(), 2);
    assert_eq!(channels[0].key.group_name, "默认频道");
    assert_eq!(channels[1].key.group_name, "默认频道");
    assert_eq!(channels[2].key.group_name, "Sports");
}

#[test]
fn xmltv_normalizes_offsets_and_skips_invalid_intervals() {
    let guide = parse_xmltv(XML).unwrap();
    assert_eq!(guide.channels["cctv1"].display_names.len(), 2);
    assert_eq!(guide.skipped_programmes, 3);
    assert_eq!(guide.programmes.values().map(Vec::len).sum::<usize>(), 4);
    let news = &guide.programmes["cctv1"];
    assert_eq!(news[0].title, "晚间新闻 & 联播");
    assert_eq!(news[0].end_at_ms, news[1].start_at_ms);
    assert_eq!(news[1].end_at_ms, news[2].start_at_ms);
    let at = guide.programmes_at("cctv1", news[1].start_at_ms);
    assert_eq!(at.now.unwrap().title, "焦点访谈");
    assert_eq!(at.next.unwrap().title, "纪录片剧场");
    let catchup = crate::parser::Catchup {
        mode: None,
        template: Some("https://example.invalid/{utc}".into()),
        window_hours: Some(1),
    };
    assert!(crate::can_catchup_program(
        &catchup,
        true,
        &news[0],
        news[0].end_at_ms + 3_600_000
    ));
    assert!(!crate::can_catchup_program(
        &catchup,
        true,
        &news[0],
        news[0].end_at_ms + 3_600_001
    ));
    assert!(!crate::can_catchup_program(
        &catchup,
        false,
        &news[0],
        news[0].end_at_ms
    ));
}

#[test]
fn xmltv_cross_midnight_and_offsets_query_current_next_and_ranges() {
    let xml = r#"<tv>
      <programme start="20240101233000 +08:00" stop="20240102011500 +0800" channel="tz"><title>跨午夜</title></programme>
      <programme start="20240102011500 +08:00" stop="20240102020000 +0800" channel="tz"><title>凌晨节目</title></programme>
      <programme start="20240101103000 -05:00" stop="20240101113000 -0500" channel="tz"><title>负偏移</title></programme>
      <programme start="20240101153000Z" stop="20240101163000 UTC" channel="tz"><title>UTC节目</title></programme>
    </tv>"#;
    let guide = parse_xmltv(xml).unwrap();
    let programmes = &guide.programmes["tz"];
    let cross_midnight = programmes.iter().find(|p| p.title == "跨午夜").unwrap();
    let next = programmes.iter().find(|p| p.title == "凌晨节目").unwrap();
    assert_eq!(cross_midnight.end_at_ms, next.start_at_ms);
    let after_midnight = cross_midnight.start_at_ms / 1000 + 90 * 60;
    let current_next = guide.programmes_at("tz", after_midnight * 1000);
    assert_eq!(current_next.now.unwrap().title, "跨午夜");
    assert_eq!(current_next.next.unwrap().title, "凌晨节目");
    assert_eq!(guide.current_program("tz", after_midnight).unwrap().title, "跨午夜");
    let negative = programmes.iter().find(|p| p.title == "负偏移").unwrap();
    let utc = programmes.iter().find(|p| p.title == "UTC节目").unwrap();
    assert_eq!(guide.next_program("tz", cross_midnight.start_at_ms / 1000).unwrap().start_at_ms, next.start_at_ms);
    assert_eq!(guide.programs_in_range("tz", cross_midnight.end_at_ms / 1000 - 60, next.end_at_ms / 1000), vec![cross_midnight, next]);
    assert_eq!(negative.start_at_ms, utc.start_at_ms);
    assert_eq!(negative.end_at_ms, utc.end_at_ms);
    assert_eq!(guide.programmes_at("tz", utc.start_at_ms).now.unwrap().title, "UTC节目");
    assert_eq!(guide.programs_in_range("tz", utc.start_at_ms / 1000, utc.end_at_ms / 1000), vec![utc, negative, cross_midnight]);
}

#[derive(Default)]
struct Persistence {
    sources: Mutex<BTreeMap<String, SavedSource>>,
    last: Mutex<Option<SavedChannel>>,
}

impl IptvPersistence for Persistence {
    fn list_sources(&self) -> Result<Vec<SavedSource>, IrisError> {
        Ok(self.sources.lock().values().cloned().collect())
    }
    fn save_source(&self, source: &SavedSource) -> Result<(), IrisError> {
        self.sources
            .lock()
            .insert(source.config.source_id.clone(), source.clone());
        Ok(())
    }
    fn last_channel(&self) -> Result<Option<SavedChannel>, IrisError> {
        Ok(self.last.lock().clone())
    }
    fn save_last_channel(&self, channel: &SavedChannel) -> Result<(), IrisError> {
        *self.last.lock() = Some(channel.clone());
        Ok(())
    }
}

#[derive(Default)]
struct Fetcher {
    calls: AtomicUsize,
    a_calls: AtomicUsize,
    guide_calls: AtomicUsize,
    guide_response: Mutex<Option<HttpResponse>>,
    delayed: Notify,
    release: Notify,
}

#[async_trait]
impl HttpFetcher for Fetcher {
    async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
        self.calls.fetch_add(1, Ordering::SeqCst);
        Ok(if request.url.ends_with("/a") {
            match self.a_calls.fetch_add(1, Ordering::SeqCst) {
                0 => HttpResponse::new(200, NUMBERED),
                1 => HttpResponse::new(503, "unavailable"),
                _ => {
                    self.delayed.notify_one();
                    self.release.notified().await;
                    HttpResponse::new(200, M3U)
                }
            }
        } else if request.url.ends_with("/conditional") {
            if request.headers.get("If-None-Match").is_some_and(|tag| tag == "fixture-etag") {
                HttpResponse::new(304, "")
            } else {
                let mut response = HttpResponse::new(200, NUMBERED);
                response.headers.insert("etag", "fixture-etag".parse().unwrap());
                response
            }
        } else if request.url.ends_with("/guide") {
            self.guide_calls.fetch_add(1, Ordering::SeqCst);
            self.guide_response
                .lock()
                .clone()
                .unwrap_or_else(|| HttpResponse::new(200, XML))
        } else {
            HttpResponse::new(200, TXT)
        })
    }
}

fn config(id: &str) -> IptvSourceConfig {
    IptvSourceConfig {
        source_id: id.into(),
        name: id.into(),
        playlist_url: format!("https://example.invalid/{id}"),
        epg_url: None,
        epg_offset_hours: 0,
        enabled: true,
        updated_at_ms: 1,
    }
}

#[tokio::test]
async fn not_modified_refresh_persists_freshness_without_changing_revision() {
    let fetch = Arc::new(Fetcher::default());
    let clock = Arc::new(FakeClock::new(100, 0));
    let persistence = Arc::new(Persistence::default());
    let service = IptvService::new(fetch.clone(), clock.clone(), persistence.clone()).unwrap();
    let initial = service.add_source(config("conditional")).await.unwrap();
    clock.advance_ms(150);
    let refreshed = service.refresh_source("conditional").await.unwrap();
    assert_eq!(refreshed.revision, initial.revision);
    assert_eq!(refreshed.fetched_at_ms, 250);
    let restarted = IptvService::new(fetch, clock, persistence).unwrap();
    assert_eq!(restarted.snapshot("conditional").unwrap().fetched_at_ms, 250);
}

#[tokio::test]
async fn epg_range_returns_overlaps_and_current_next_from_a_large_guide() {
    use std::fmt::Write;

    let fetch = Arc::new(Fetcher::default());
    let start = chrono::DateTime::parse_from_rfc3339("2024-01-01T00:00:00Z").unwrap();
    let slot_ms = 5 * 60 * 1000;
    let timestamp = |slot: i64| (start + chrono::Duration::milliseconds(slot * slot_ms))
        .format("%Y%m%d%H%M%SZ").to_string();
    let times: Vec<_> = (0..=200).map(timestamp).collect();
    let mut guide = String::from("<tv>");
    for channel in 0..200 {
        let name = if channel == 42 { "CCTV-1" } else { "Other" };
        write!(guide, "<channel id=\"c{channel}\"><display-name>{name}</display-name></channel>").unwrap();
        for (slot, times) in times.windows(2).enumerate().rev() {
            write!(guide, "<programme channel=\"c{channel}\" start=\"{}\" stop=\"{}\"><title>{channel}/{slot}</title></programme>", times[0], times[1]).unwrap();
        }
    }
    write!(guide, "<programme channel=\"c42\" start=\"{}\" stop=\"{}\"><title>Overlap</title></programme></tv>", times[10], times[183]).unwrap();
    *fetch.guide_response.lock() = Some(HttpResponse::new(200, guide));
    let at = |slot: i64| start.timestamp_millis() + slot * slot_ms;
    let service = IptvService::new(fetch, Arc::new(FakeClock::new(at(190), 0)), Arc::new(Persistence::default())).unwrap();
    let catalog = service.add_source(config("a")).await.unwrap();
    let channel = &catalog.channels[0];
    service.refresh_epg("a").await.unwrap();

    let range = service.programmes_in_range(&channel.key, at(180) + 1, at(183));
    let titles: Vec<_> = range.programmes.iter().map(|p| p.title.as_str()).collect();
    assert_eq!(titles, ["Overlap", "42/180", "42/181", "42/182"]);
    assert_eq!(range.current_next.now.unwrap().title, "42/190");
    assert_eq!(range.current_next.next.unwrap().title, "42/191");
    assert_eq!(range.channel.unwrap().key, channel.key);
    assert_eq!(range.metadata.unwrap().number.as_deref(), Some("07"));
    let boundary = service.programmes_in_range_at(&channel.key, at(183), at(184), at(181));
    assert_eq!(boundary.programmes[0].title, "42/183");
    assert_eq!(boundary.programmes.len(), 1);
    assert_eq!(boundary.current_next.now.unwrap().title, "Overlap");
}

#[tokio::test]
async fn epg_refresh_uses_fresh_cache_within_ttl_and_refreshes_when_expired_or_forced() {
    let fetch = Arc::new(Fetcher::default());
    let clock = Arc::new(FakeClock::new(100, 0));
    let service = IptvService::new(
        fetch.clone(),
        clock.clone(),
        Arc::new(Persistence::default()),
    )
    .unwrap();
    service.add_source(config("a")).await.unwrap();

    assert!(service.refresh_epg("a").await.unwrap());
    assert_eq!(fetch.guide_calls.load(Ordering::SeqCst), 1);
    clock.advance_ms(30 * 60 * 1000 - 1);
    assert!(service.refresh_epg("a").await.unwrap());
    assert_eq!(fetch.guide_calls.load(Ordering::SeqCst), 1);
    clock.advance_ms(1);
    assert!(service.refresh_epg("a").await.unwrap());
    assert_eq!(fetch.guide_calls.load(Ordering::SeqCst), 2);
    assert!(service.refresh_epg_with_force("a", true).await.unwrap());
    assert_eq!(fetch.guide_calls.load(Ordering::SeqCst), 3);
}

#[tokio::test]
async fn failed_epg_refresh_preserves_cached_guide() {
    let fetch = Arc::new(Fetcher::default());
    let clock = Arc::new(FakeClock::new(100, 0));
    let service = IptvService::new(
        fetch.clone(),
        clock.clone(),
        Arc::new(Persistence::default()),
    )
    .unwrap();
    let snapshot = service.add_source(config("a")).await.unwrap();
    let key = &snapshot.channels[0].key;
    service.refresh_epg("a").await.unwrap();
    let bulletin = parse_xmltv(XML).unwrap().programmes["cctv1"][0].clone();
    clock.advance_ms(30 * 60 * 1000);

    for (response, code) in [
        (
            HttpResponse::new(503, "unavailable"),
            ErrorCode::SiteUnavailable,
        ),
        (
            HttpResponse::new(200, &[0x1f, 0x8b][..]),
            ErrorCode::InvalidInput,
        ),
    ] {
        *fetch.guide_response.lock() = Some(response);
        let error = service.refresh_epg("a").await.unwrap_err();
        assert_eq!(error.code, code);
        assert_eq!(
            service
                .programmes_at(key, bulletin.start_at_ms)
                .now
                .as_ref(),
            Some(&bulletin)
        );
    }
    assert_eq!(fetch.guide_calls.load(Ordering::SeqCst), 3);
}

#[tokio::test]
async fn refresh_and_first_frame_are_isolated_by_request_and_source() {
    let fetch = Arc::new(Fetcher::default());
    let persistence = Arc::new(Persistence::default());
    let clock = Arc::new(FakeClock::new(100, 0));
    let service =
        Arc::new(IptvService::new(fetch.clone(), clock.clone(), persistence.clone()).unwrap());
    let a = service.add_source(config("a")).await.unwrap();
    let b = service.add_source(config("b")).await.unwrap();
    assert_eq!(a.channels[0].name, b.channels[0].name);
    assert_ne!(a.channels[0].key, b.channels[0].key);
    let a_key = &a.channels[0].key;
    let b_key = &b.channels[0].key;
    service.select_source("a").unwrap();
    assert_eq!(fetch.calls.load(Ordering::SeqCst), 2);
    assert_eq!(service.channels_by_number("a", "07"), vec![a_key.clone()]);
    assert_eq!(service.channels_by_number("a", "7"), vec![a_key.clone()]);
    assert!(service.channels_by_number("b", "07").is_empty());
    assert_eq!(
        service.adjacent_channel(a_key, false).unwrap(),
        a.channels[1].key
    );
    let first = service.begin_playback(a_key, None).unwrap();
    assert_eq!(first.line.headers["User-Agent"], "Fixture");
    assert_ne!(
        service
            .next_line(a_key, &first.line.line_id)
            .unwrap()
            .line_id,
        first.line.line_id
    );
    assert!(service.programmes_at(a_key, 0).now.is_none());
    service.refresh_epg("a").await.unwrap();
    let bulletin = parse_xmltv(XML).unwrap().programmes["cctv1"][0].clone();
    assert_eq!(
        service.programmes_at(a_key, bulletin.start_at_ms).now,
        Some(bulletin.clone())
    );
    assert!(
        service
            .programmes_at(b_key, bulletin.start_at_ms)
            .now
            .is_none()
    );
    assert!(service.confirm_first_frame(first.request_id).unwrap());
    assert!(!service.confirm_first_frame(first.request_id).unwrap());
    assert!(
        matches!(service.refresh_source("a").await, Err(error) if error.code == ErrorCode::SiteUnavailable)
    );
    assert_eq!(service.snapshot("a").unwrap().revision, 1);
    let delayed = tokio::spawn({
        let service = service.clone();
        async move { service.refresh_source("a").await }
    });
    fetch.delayed.notified().await;
    service.select_source("b").unwrap();
    fetch.release.notify_one();
    assert!(matches!(delayed.await.unwrap(), Err(error) if error.code == ErrorCode::Cancelled));
    assert_eq!(service.snapshot("a").unwrap().revision, 1);
    let second = service.begin_playback(b_key, None).unwrap();
    service.fail_playback(second.request_id);
    assert!(!service.confirm_first_frame(second.request_id).unwrap());
    assert!(
        matches!(service.restore_channel(), RestoreChannel::Found { key, .. } if &key == a_key)
    );
    let restarted = IptvService::new(fetch.clone(), clock, persistence).unwrap();
    assert!(
        matches!(restarted.restore_channel(), RestoreChannel::Found { key, .. } if &key == a_key)
    );
    assert_eq!(fetch.calls.load(Ordering::SeqCst), 5);
}
