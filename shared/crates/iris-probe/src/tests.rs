use std::collections::HashMap;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use iris_model::{HeaderEntry, IrisError};
use iris_net::{BoxFuture, HttpFetcher};
use tokio_util::sync::CancellationToken;

use crate::{
    DeviceCapabilities, HlsPlaylistKind, HlsProbeOptions, ProbeRecord, ProbeStage, StreamCandidate,
    probe_hls_manifest, probe_hls_manifest_with_options, rank_candidates,
};

#[derive(Clone)]
enum MockResponse {
    Ok(String),
    Err(IrisError),
    DelayedOk { delay: Duration, body: String },
}

struct MockFetcher {
    routes: HashMap<String, MockResponse>,
    recorded_calls: Mutex<Vec<(String, Vec<HeaderEntry>)>>,
}

impl MockFetcher {
    fn new(routes: Vec<(&str, MockResponse)>) -> Self {
        let map = routes
            .into_iter()
            .map(|(k, v)| (k.to_string(), v))
            .collect();
        Self {
            routes: map,
            recorded_calls: Mutex::new(Vec::new()),
        }
    }

    fn calls(&self) -> Vec<(String, Vec<HeaderEntry>)> {
        self.recorded_calls.lock().expect("lock calls").clone()
    }
}

impl HttpFetcher for MockFetcher {
    fn get_text<'a>(
        &'a self,
        url: &'a str,
        headers: &'a [HeaderEntry],
        cancel: CancellationToken,
    ) -> BoxFuture<'a, Result<String, IrisError>> {
        let url_owned = url.to_string();
        let headers_owned = headers.to_vec();
        self.recorded_calls
            .lock()
            .expect("lock calls")
            .push((url_owned.clone(), headers_owned));

        let resp = self.routes.get(&url_owned).cloned();
        Box::pin(async move {
            if cancel.is_cancelled() {
                return Err(IrisError::Cancelled);
            }
            match resp {
                Some(MockResponse::Ok(body)) => Ok(body),
                Some(MockResponse::Err(err)) => Err(err),
                Some(MockResponse::DelayedOk { delay, body }) => {
                    tokio::select! {
                        biased;
                        _ = cancel.cancelled() => Err(IrisError::Cancelled),
                        _ = tokio::time::sleep(delay) => Ok(body),
                    }
                }
                None => Err(IrisError::Network(format!("HTTP 404 for {url_owned}"))),
            }
        })
    }
}

fn sample_candidate(id: &str, url: &str) -> StreamCandidate {
    StreamCandidate {
        id: id.to_string(),
        url: url.to_string(),
        headers: vec![HeaderEntry {
            name: "Referer".to_string(),
            value: "https://player.example.invalid/".to_string(),
        }],
        is_hdr: false,
        codec_hint: Some("avc1.640028".to_string()),
        bitrate_kbps: Some(4000),
    }
}

#[tokio::test]
async fn probes_master_to_media_and_first_relative_segment() {
    let master_url = "https://cdn.example.invalid/live/master.m3u8";
    let low_variant_url = "https://cdn.example.invalid/live/720p/index.m3u8";
    let high_variant_url = "https://cdn.example.invalid/live/1080p/index.m3u8";
    let first_seg_url = "https://cdn.example.invalid/live/1080p/chunks/seg001.ts";

    let master_body = "\
#EXTM3U
#EXT-X-VERSION:3
#EXT-X-STREAM-INF:BANDWIDTH=1800000,RESOLUTION=1280x720,CODECS=\"avc1.4d401f\"
720p/index.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=4500000,RESOLUTION=1920x1080,CODECS=\"avc1.640028\"
1080p/index.m3u8
";

    let media_body = "\
#EXTM3U
#EXT-X-VERSION:3
#EXT-X-TARGETDURATION:6
#EXT-X-MEDIA-SEQUENCE:100
#EXTINF:6.0,
chunks/seg001.ts
#EXTINF:6.0,
chunks/seg002.ts
#EXT-X-ENDLIST
";

    let fetcher = Arc::new(MockFetcher::new(vec![
        (master_url, MockResponse::Ok(master_body.to_string())),
        (low_variant_url, MockResponse::Ok(media_body.to_string())),
        (high_variant_url, MockResponse::Ok(media_body.to_string())),
        (first_seg_url, MockResponse::Ok("TSDATA".to_string())),
    ]));

    let candidate = sample_candidate("line-1", master_url);
    let result = probe_hls_manifest(fetcher.clone(), &candidate, CancellationToken::new())
        .await
        .expect("probe should succeed");

    assert_eq!(result.playlist_kind, Some(HlsPlaylistKind::Master));
    assert_eq!(result.variants.len(), 2);
    assert_eq!(
        result.selected_variant_url.as_deref(),
        Some(high_variant_url)
    );
    assert_eq!(result.first_segment_url.as_deref(), Some(first_seg_url));
    assert_eq!(result.segment_count, 2);
    assert_eq!(result.target_duration_secs, Some(6));
    assert!(result.is_endlist);

    assert!(result.record.resolve_ok);
    assert!(result.record.manifest_ok);
    assert!(result.record.first_segment_ok);
    assert!(!result.record.expired);
    assert_eq!(
        result.record.highest_stage(),
        Some(ProbeStage::ManifestProbeOk)
    );
    assert!(result.record.latency_ms.is_some());

    let calls = fetcher.calls();
    assert_eq!(calls.len(), 3);
    assert_eq!(calls[0].0, master_url);
    assert_eq!(calls[1].0, high_variant_url);
    assert_eq!(calls[2].0, first_seg_url);
    assert!(
        calls[2]
            .1
            .iter()
            .any(|h| h.name == "Range" && h.value == "bytes=0-1023")
    );
}

#[tokio::test]
async fn marks_expired_on_http_403_and_410_without_failing_call() {
    let url_403 = "https://cdn.example.invalid/signed/a.m3u8?token=old";
    let url_410 = "https://cdn.example.invalid/signed/b.m3u8?token=gone";
    let url_500 = "https://cdn.example.invalid/signed/c.m3u8";

    let fetcher = Arc::new(MockFetcher::new(vec![
        (
            url_403,
            MockResponse::Err(IrisError::Network(format!("HTTP 403 for {url_403}"))),
        ),
        (
            url_410,
            MockResponse::Err(IrisError::Network(format!("HTTP 410 for {url_410}"))),
        ),
        (
            url_500,
            MockResponse::Err(IrisError::Network(format!("HTTP 500 for {url_500}"))),
        ),
    ]));

    let res_403 = probe_hls_manifest(
        fetcher.clone(),
        &sample_candidate("c-403", url_403),
        CancellationToken::new(),
    )
    .await
    .expect("403 returns probe result");
    assert!(res_403.record.expired);
    assert!(!res_403.record.manifest_ok);
    assert!(res_403.record.last_error.is_some());

    let res_410 = probe_hls_manifest(
        fetcher.clone(),
        &sample_candidate("c-410", url_410),
        CancellationToken::new(),
    )
    .await
    .expect("410 returns probe result");
    assert!(res_410.record.expired);
    assert!(!res_410.record.manifest_ok);

    let res_500 = probe_hls_manifest(
        fetcher,
        &sample_candidate("c-500", url_500),
        CancellationToken::new(),
    )
    .await
    .expect("500 returns probe result");
    assert!(!res_500.record.expired);
    assert!(!res_500.record.manifest_ok);
    assert!(res_500.record.last_error.is_some());
}

#[tokio::test]
async fn marks_expired_when_first_segment_returns_404() {
    let media_url = "https://cdn.example.invalid/vod/index.m3u8";
    let seg_url = "https://cdn.example.invalid/vod/seg0.ts";
    let media_body = "#EXTM3U\n#EXT-X-TARGETDURATION:10\n#EXTINF:10.0,\nseg0.ts\n";

    let fetcher = Arc::new(MockFetcher::new(vec![
        (media_url, MockResponse::Ok(media_body.to_string())),
        (
            seg_url,
            MockResponse::Err(IrisError::Network(format!("HTTP 404 for {seg_url}"))),
        ),
    ]));

    let res = probe_hls_manifest(
        fetcher,
        &sample_candidate("vod-1", media_url),
        CancellationToken::new(),
    )
    .await
    .expect("segment 404 returns probe result");

    assert!(res.record.manifest_ok);
    assert!(!res.record.first_segment_ok);
    assert!(res.record.expired);
    assert_eq!(res.first_segment_url.as_deref(), Some(seg_url));
}

#[tokio::test]
async fn direct_media_probe_without_segment_fetch_still_resolves_relative_url() {
    let media_url = "https://cdn.example.invalid/stream/sub/play.m3u8";
    let media_body = "#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4.0,\n../media/001.ts\n";

    let fetcher = Arc::new(MockFetcher::new(vec![(
        media_url,
        MockResponse::Ok(media_body.to_string()),
    )]));

    let opts = HlsProbeOptions {
        verify_first_segment: false,
        segment_range_end: None,
    };

    let res = probe_hls_manifest_with_options(
        fetcher.clone(),
        &sample_candidate("direct-1", media_url),
        opts,
        CancellationToken::new(),
    )
    .await
    .expect("direct media probe ok");

    assert_eq!(res.playlist_kind, Some(HlsPlaylistKind::Media));
    assert_eq!(
        res.first_segment_url.as_deref(),
        Some("https://cdn.example.invalid/stream/media/001.ts")
    );
    assert!(res.record.manifest_ok);
    assert!(res.record.first_segment_ok);
    assert_eq!(fetcher.calls().len(), 1);
}

#[tokio::test]
async fn cancellation_token_aborts_pre_cancelled_and_inflight_probe() {
    let url = "https://cdn.example.invalid/slow/master.m3u8";
    let fetcher = Arc::new(MockFetcher::new(vec![(
        url,
        MockResponse::DelayedOk {
            delay: Duration::from_secs(5),
            body: "#EXTM3U\n#EXT-X-TARGETDURATION:5\n#EXTINF:5.0,\n0.ts\n".to_string(),
        },
    )]));

    let pre_cancel = CancellationToken::new();
    pre_cancel.cancel();
    let err = probe_hls_manifest(fetcher.clone(), &sample_candidate("s1", url), pre_cancel)
        .await
        .expect_err("pre-cancelled must fail");
    assert_eq!(err, IrisError::Cancelled);
    assert!(fetcher.calls().is_empty());

    let inflight_cancel = CancellationToken::new();
    let trigger = inflight_cancel.clone();
    tokio::spawn(async move {
        tokio::time::sleep(Duration::from_millis(40)).await;
        trigger.cancel();
    });

    let err2 = probe_hls_manifest(fetcher, &sample_candidate("s2", url), inflight_cancel)
        .await
        .expect_err("inflight cancellation must fail");
    assert_eq!(err2, IrisError::Cancelled);
}

#[test]
fn ranks_candidates_by_stage_device_capabilities_and_latency() {
    let candidates = vec![
        StreamCandidate {
            id: "hdr-hevc-fast".to_string(),
            url: "https://a.invalid/1.m3u8".to_string(),
            headers: vec![],
            is_hdr: true,
            codec_hint: Some("hevc".to_string()),
            bitrate_kbps: Some(12_000),
        },
        StreamCandidate {
            id: "sdr-h264-slow".to_string(),
            url: "https://a.invalid/2.m3u8".to_string(),
            headers: vec![],
            is_hdr: false,
            codec_hint: Some("h264".to_string()),
            bitrate_kbps: Some(5_000),
        },
        StreamCandidate {
            id: "sdr-h264-fast".to_string(),
            url: "https://a.invalid/3.m3u8".to_string(),
            headers: vec![],
            is_hdr: false,
            codec_hint: Some("avc1".to_string()),
            bitrate_kbps: Some(4_000),
        },
        StreamCandidate {
            id: "playback-ok".to_string(),
            url: "https://a.invalid/4.m3u8".to_string(),
            headers: vec![],
            is_hdr: false,
            codec_hint: Some("avc1".to_string()),
            bitrate_kbps: Some(3_000),
        },
        StreamCandidate {
            id: "expired-line".to_string(),
            url: "https://a.invalid/5.m3u8".to_string(),
            headers: vec![],
            is_hdr: false,
            codec_hint: Some("avc1".to_string()),
            bitrate_kbps: Some(6_000),
        },
    ];

    let records = vec![
        ProbeRecord {
            candidate_id: "hdr-hevc-fast".to_string(),
            catalog_ok: true,
            resolve_ok: true,
            manifest_ok: true,
            first_segment_ok: true,
            playback_ok: false,
            latency_ms: Some(30),
            last_checked_ms: 1000,
            last_error: None,
            expired: false,
        },
        ProbeRecord {
            candidate_id: "sdr-h264-slow".to_string(),
            catalog_ok: true,
            resolve_ok: true,
            manifest_ok: true,
            first_segment_ok: true,
            playback_ok: false,
            latency_ms: Some(900),
            last_checked_ms: 1000,
            last_error: None,
            expired: false,
        },
        ProbeRecord {
            candidate_id: "sdr-h264-fast".to_string(),
            catalog_ok: true,
            resolve_ok: true,
            manifest_ok: true,
            first_segment_ok: true,
            playback_ok: false,
            latency_ms: Some(80),
            last_checked_ms: 1000,
            last_error: None,
            expired: false,
        },
        ProbeRecord {
            candidate_id: "playback-ok".to_string(),
            catalog_ok: true,
            resolve_ok: true,
            manifest_ok: true,
            first_segment_ok: true,
            playback_ok: true,
            latency_ms: Some(150),
            last_checked_ms: 1000,
            last_error: None,
            expired: false,
        },
        ProbeRecord {
            candidate_id: "expired-line".to_string(),
            catalog_ok: true,
            resolve_ok: true,
            manifest_ok: false,
            first_segment_ok: false,
            playback_ok: false,
            latency_ms: Some(40),
            last_checked_ms: 1000,
            last_error: Some("HTTP 403".to_string()),
            expired: true,
        },
    ];

    // Device without HDR or HEVC support, preferring low latency.
    let limited_caps = DeviceCapabilities {
        supports_hdr: false,
        supports_hevc: false,
        prefer_low_latency: true,
    };

    let ranked_limited = rank_candidates(&candidates, &records, &limited_caps);
    let order_limited: Vec<&str> = ranked_limited
        .iter()
        .map(|r| r.candidate.id.as_str())
        .collect();
    assert_eq!(
        order_limited,
        vec![
            "playback-ok",
            "sdr-h264-fast",
            "sdr-h264-slow",
            "hdr-hevc-fast",
            "expired-line",
        ]
    );
    assert!(
        ranked_limited[3]
            .reasons
            .contains(&"hdr_unsupported".to_string())
    );
    assert!(
        ranked_limited[3]
            .reasons
            .contains(&"hevc_unsupported".to_string())
    );
    assert!(ranked_limited[4].expired);

    // Capable device supporting HDR + HEVC: hdr-hevc-fast rises above sdr-h264-fast due to lower latency.
    let full_caps = DeviceCapabilities {
        supports_hdr: true,
        supports_hevc: true,
        prefer_low_latency: true,
    };
    let ranked_full = rank_candidates(&candidates, &records, &full_caps);
    let order_full: Vec<&str> = ranked_full
        .iter()
        .map(|r| r.candidate.id.as_str())
        .collect();
    assert_eq!(
        order_full,
        vec![
            "playback-ok",
            "hdr-hevc-fast",
            "sdr-h264-fast",
            "sdr-h264-slow",
            "expired-line",
        ]
    );
}
