use std::sync::Arc;
use std::time::{Duration, Instant};

use iris_model::{HeaderEntry, IrisError, PlayLine};
use iris_source::{is_direct_media_url, merge_headers, split_tvbox_inline_headers};
use serde::{Deserialize, Serialize};
use tokio::task::JoinSet;
use tokio_util::sync::CancellationToken;

use crate::IrisCore;

pub const DEFAULT_PROBE_MAX_LINES: usize = 6;
const LINE_PROBE_TIMEOUT_MS: u64 = 1800;
const LINE_PROBE_OK_THRESHOLD_MS: u64 = 800;
const PROBE_RANGE_HEADER: &str = "bytes=0-1023";
const CHROME_USER_AGENT: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

/// Real-time reachability and latency probe result for a single playback line.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct LineProbeStatus {
    pub line_key: String,
    pub line_name: String,
    /// `"ok"` (<800ms), `"slow"` (800..=1800ms), `"failed"` (error/4xx/5xx/timeout),
    /// `"unknown"` (non-http spider token or beyond `max_lines`).
    pub status: String,
    pub latency_ms: Option<u64>,
    pub reason: Option<String>,
}

impl IrisCore {
    /// Concurrently probes the first episode URL of up to `max_lines` playback lines.
    ///
    /// Preserves the exact order of `lines`. Non-HTTP or non-direct-media tokens and any
    /// lines beyond `max_lines` are marked `"unknown"` without issuing network requests.
    pub async fn probe_play_lines(
        &self,
        lines: &[PlayLine],
        max_lines: usize,
    ) -> Vec<LineProbeStatus> {
        self.probe_play_lines_with_thresholds(
            lines,
            max_lines,
            LINE_PROBE_OK_THRESHOLD_MS,
            LINE_PROBE_TIMEOUT_MS,
        )
        .await
    }

    pub(crate) async fn probe_play_lines_with_thresholds(
        &self,
        lines: &[PlayLine],
        max_lines: usize,
        ok_threshold_ms: u64,
        timeout_ms: u64,
    ) -> Vec<LineProbeStatus> {
        let mut results: Vec<LineProbeStatus> = lines
            .iter()
            .map(|line| LineProbeStatus {
                line_key: line.key.clone(),
                line_name: line.name.clone(),
                status: "unknown".to_string(),
                latency_ms: None,
                reason: None,
            })
            .collect();

        let probe_count = max_lines.min(lines.len());
        if probe_count == 0 {
            return results;
        }

        let mut join_set = JoinSet::new();
        for (idx, line) in lines.iter().take(probe_count).enumerate() {
            let Some(raw_token) = line
                .episodes
                .first()
                .map(|ep| ep.token.trim())
                .filter(|t| !t.is_empty())
            else {
                continue;
            };
            let (clean_url, mut headers) = split_tvbox_inline_headers(raw_token);
            if !is_direct_media_url(&clean_url) {
                continue;
            }
            merge_headers(
                &mut headers,
                vec![
                    HeaderEntry {
                        name: "User-Agent".to_string(),
                        value: CHROME_USER_AGENT.to_string(),
                    },
                    HeaderEntry {
                        name: "Range".to_string(),
                        value: PROBE_RANGE_HEADER.to_string(),
                    },
                ],
            );

            let fetcher = Arc::clone(&self.fetcher);
            let line_key = line.key.clone();
            let line_name = line.name.clone();
            join_set.spawn(async move {
                let cancel = CancellationToken::new();
                let started = Instant::now();
                let probe_fut = fetcher.get_bytes(&clean_url, &headers, cancel.clone());
                let outcome =
                    tokio::time::timeout(Duration::from_millis(timeout_ms.max(1)), probe_fut).await;
                let elapsed_ms = started.elapsed().as_millis() as u64;
                let (status, reason) = match outcome {
                    Ok(Ok(_)) => {
                        let label = if elapsed_ms < ok_threshold_ms { "ok" } else { "slow" };
                        (label.to_string(), None)
                    }
                    Ok(Err(err)) => ("failed".to_string(), Some(summarize_probe_error(&err))),
                    Err(_) => {
                        cancel.cancel();
                        ("failed".to_string(), Some(format!("timeout ({timeout_ms}ms)")))
                    }
                };
                (
                    idx,
                    LineProbeStatus {
                        line_key,
                        line_name,
                        status,
                        latency_ms: Some(elapsed_ms),
                        reason,
                    },
                )
            });
        }

        while let Some(joined) = join_set.join_next().await {
            if let Ok((idx, status)) = joined {
                results[idx] = status;
            }
        }
        results
    }
}

fn summarize_probe_error(err: &IrisError) -> String {
    match err {
        IrisError::Network(msg) => {
            let trimmed = msg.trim();
            if let Some((http_status, _)) = trimmed.split_once(" for ")
                && http_status.starts_with("HTTP ")
            {
                return http_status.to_string();
            }
            truncate_chars(trimmed, 120)
        }
        IrisError::Cancelled => "cancelled".to_string(),
        other => truncate_chars(&other.to_string(), 120),
    }
}

fn truncate_chars(text: &str, max_chars: usize) -> String {
    let mut chars = text.chars();
    let collected: String = chars.by_ref().take(max_chars).collect();
    if chars.next().is_some() {
        format!("{collected}...")
    } else {
        collected
    }
}

#[cfg(test)]
mod tests {
    use std::sync::{Arc, Mutex};
    use std::time::Duration;

    use iris_model::{EpisodeItem, HeaderEntry, IrisError, PlayLine};
    use iris_net::{BoxFuture, HttpFetcher};
    use iris_store::IrisStore;
    use tokio_util::sync::CancellationToken;

    use super::*;
    use crate::{PlatformInfo, SecureStore};

    struct DummyPlatform;
    impl PlatformInfo for DummyPlatform {
        fn platform_name(&self) -> String { "test".to_string() }
        fn supports_jar_spider(&self) -> bool { false }
    }

    struct DummySecureStore;
    impl SecureStore for DummySecureStore {
        fn get(&self, _: &str) -> Result<Option<String>, IrisError> { Ok(None) }
        fn set(&self, _: &str, _: &str) -> Result<(), IrisError> { Ok(()) }
        fn delete(&self, _: &str) -> Result<(), IrisError> { Ok(()) }
    }

    #[derive(Default)]
    struct MockProbeFetcher {
        seen_requests: Mutex<Vec<(String, Vec<HeaderEntry>)>>,
    }

    impl HttpFetcher for MockProbeFetcher {
        fn get_text<'a>(
            &'a self,
            _: &'a str,
            _: &'a [HeaderEntry],
            _: CancellationToken,
        ) -> BoxFuture<'a, Result<String, IrisError>> {
            Box::pin(async { Err(IrisError::NotSupported("unexpected get_text".to_string())) })
        }

        fn get_bytes<'a>(
            &'a self,
            url: &'a str,
            headers: &'a [HeaderEntry],
            cancel: CancellationToken,
        ) -> BoxFuture<'a, Result<Vec<u8>, IrisError>> {
            let url = url.to_string();
            let headers = headers.to_vec();
            Box::pin(async move {
                self.seen_requests.lock().expect("lock").push((url.clone(), headers));
                if url.contains("/fast.m3u8") {
                    Ok(b"#EXTM3U\n".to_vec())
                } else if url.contains("/slow.mp4") {
                    tokio::time::sleep(Duration::from_millis(65)).await;
                    Ok(vec![0u8; 64])
                } else if url.contains("/error.m3u8") {
                    Err(IrisError::Network(format!("HTTP 503 for {url}")))
                } else if url.contains("/timeout.m3u8") {
                    tokio::select! {
                        _ = cancel.cancelled() => Err(IrisError::Cancelled),
                        _ = tokio::time::sleep(Duration::from_secs(5)) => Ok(Vec::new()),
                    }
                } else {
                    Err(IrisError::Network("unexpected url".to_string()))
                }
            })
        }
    }

    fn make_line(key: &str, token: &str) -> PlayLine {
        PlayLine {
            key: key.to_string(),
            name: format!("线路-{key}"),
            episodes: vec![EpisodeItem {
                key: format!("{key}#1"),
                name: "第1集".to_string(),
                token: token.to_string(),
            }],
        }
    }

    #[tokio::test]
    async fn probes_lines_concurrently_preserving_order_and_classifying_statuses() {
        let fetcher = Arc::new(MockProbeFetcher::default());
        let core = IrisCore::with_dependencies(
            Arc::new(IrisStore::open_in_memory().expect("in-memory store")),
            fetcher.clone(),
            Arc::new(DummyPlatform),
            Arc::new(DummySecureStore),
        );
        let lines = vec![
            make_line("spider", "spider_token_123"),
            make_line("fast", "https://cdn.example.invalid/fast.m3u8@Referer=https://ref.example.invalid/"),
            make_line("slow", "https://cdn.example.invalid/slow.mp4"),
            make_line("err", "https://cdn.example.invalid/error.m3u8"),
            make_line("timeout", "https://cdn.example.invalid/timeout.m3u8"),
            make_line("webpage", "https://cdn.example.invalid/watch/12345.html"),
            make_line("overflow", "https://cdn.example.invalid/fast.m3u8"),
        ];

        let statuses = core.probe_play_lines_with_thresholds(&lines, 6, 40, 140).await;
        assert_eq!(statuses.len(), 7);
        assert_eq!((statuses[0].line_key.as_str(), statuses[0].status.as_str()), ("spider", "unknown"));
        assert_eq!((statuses[1].line_key.as_str(), statuses[1].status.as_str()), ("fast", "ok"));
        assert_eq!(statuses[1].reason, None);
        assert_eq!((statuses[2].line_key.as_str(), statuses[2].status.as_str()), ("slow", "slow"));
        assert_eq!((statuses[3].line_key.as_str(), statuses[3].status.as_str()), ("err", "failed"));
        assert_eq!(statuses[3].reason.as_deref(), Some("HTTP 503"));
        assert_eq!((statuses[4].line_key.as_str(), statuses[4].status.as_str()), ("timeout", "failed"));
        assert!(statuses[4].reason.as_deref().unwrap_or_default().contains("timeout"));
        assert_eq!(statuses[5].status, "unknown");
        assert_eq!(statuses[6].status, "unknown");

        let seen = fetcher.seen_requests.lock().expect("lock");
        assert_eq!(seen.len(), 4);
        let (_, fast_headers) = seen
            .iter()
            .find(|(u, _)| u == "https://cdn.example.invalid/fast.m3u8")
            .expect("fast line probed with stripped url");
        assert!(fast_headers.iter().any(|h| h.name.eq_ignore_ascii_case("Referer") && h.value == "https://ref.example.invalid/"));
        assert!(fast_headers.iter().any(|h| h.name.eq_ignore_ascii_case("Range") && h.value == PROBE_RANGE_HEADER));
        assert!(fast_headers.iter().any(|h| h.name.eq_ignore_ascii_case("User-Agent") && h.value.contains("Chrome/")));
    }
}
