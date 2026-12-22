use super::*;
use async_trait::async_trait;
use iris_model::{HttpBody, TorrentByteStream, TorrentPlaybackStats, TorrentReader};
use tokio::sync::Notify;

struct Mock {
    data: HttpBody,
    block_offset: u64,
    blocked: Arc<Notify>,
    resume: Arc<Notify>,
    previous: Mutex<Option<CancellationToken>>,
}

impl Mock {
    fn new(data: HttpBody, block_offset: u64) -> Self {
        Self {
            data,
            block_offset,
            blocked: Arc::new(Notify::new()),
            resume: Arc::new(Notify::new()),
            previous: Mutex::default(),
        }
    }

    fn blocked_main(size: usize) -> Self {
        let data: Vec<u8> = (0..size).map(|index| (index % 251) as u8).collect();
        Self::new(data.into(), 0)
    }
}

impl Default for Mock {
    fn default() -> Self {
        Self::new(HttpBody::from_static(b"0123456789"), 1)
    }
}

struct Reader {
    remaining: HttpBody,
    pause: Option<(Arc<Notify>, Arc<Notify>)>,
}

#[async_trait]
impl TorrentByteStream for Mock {
    fn size_bytes(&self) -> u64 {
        self.data.len() as u64
    }
    fn content_type(&self) -> &'static str {
        "video/mp4"
    }
    fn stats_snapshot(&self) -> TorrentPlaybackStats {
        TorrentPlaybackStats {
            download_speed_bps: 124,
            peers_connected: 4,
            ..Default::default()
        }
    }
    async fn open_reader(
        &self,
        offset: u64,
        cancel: CancellationToken,
    ) -> Result<Box<dyn TorrentReader>, IrisError> {
        let pause = (offset == self.block_offset).then(|| {
            *self.previous.lock() = Some(cancel);
            (self.blocked.clone(), self.resume.clone())
        });
        Ok(Box::new(Reader {
            remaining: self.data.slice(offset as usize..),
            pause,
        }))
    }
}
#[async_trait]
impl TorrentReader for Reader {
    async fn read(&mut self, max: usize) -> Result<HttpBody, IrisError> {
        if let Some((blocked, resume)) = self.pause.take() {
            blocked.notify_one();
            resume.notified().await;
        }
        Ok(self.remaining.split_to(max.min(self.remaining.len())))
    }
}

#[tokio::test]
async fn torrent_http_lan_and_stats() {
    let server = StreamProxyServer::with_lan(Some(Ipv4Addr::LOCALHOST.into())).unwrap();
    let h = server
        .register_torrent_stream(Arc::new(Mock::default()))
        .await
        .unwrap();
    let http = reqwest::Client::new();
    let head = http.head(&h.engine_uri).send().await.unwrap();
    assert_eq!(head.status(), 200);
    assert_eq!(head.headers()["accept-ranges"], "bytes");
    assert_eq!(head.headers()["content-length"], "10");
    assert_eq!(head.headers()["content-type"], "video/mp4");
    let full = http.get(&h.engine_uri).send().await.unwrap();
    assert_eq!(full.status(), 200);
    assert_eq!(full.text().await.unwrap(), "0123456789");
    let invalid = http
        .get(&h.engine_uri)
        .header("range", "bytes=10-")
        .send()
        .await
        .unwrap();
    assert_eq!(invalid.status(), 416);
    assert_eq!(invalid.headers()["content-range"], "bytes */10");
    let lan = server.register_lan_relay(&h.task_id).await.unwrap();
    server.release_stream(&h.task_id).await.unwrap();
    let partial = http
        .get(&lan.engine_uri)
        .header("range", "bytes=2-6")
        .send()
        .await
        .unwrap();
    assert_eq!(partial.status(), 206);
    assert_eq!(partial.headers()["content-range"], "bytes 2-6/10");
    assert_eq!(partial.headers()["content-length"], "5");
    assert_eq!(partial.text().await.unwrap(), "23456");
    let stats = server.get_stream_stats(&lan.task_id).await.unwrap();
    assert_eq!(stats.download_bytes_per_sec, Some(124));
    assert_eq!(stats.torrent.unwrap().peers_connected, 4);
}

#[tokio::test]
async fn new_torrent_seek_preempts_blocked_read() {
    let server = StreamProxyServer::new().unwrap();
    let mock = Arc::new(Mock::default());
    let h = server.register_torrent_stream(mock.clone()).await.unwrap();
    let http = reqwest::Client::new();
    let pending = http.get(&h.engine_uri).header("range", "bytes=1-");
    let first = tokio::spawn(async move { pending.send().await?.bytes().await });
    tokio::time::timeout(Duration::from_secs(3), async {
        mock.blocked.notified().await;
        let next = http
            .get(&h.engine_uri)
            .header("range", "bytes=7-")
            .send()
            .await
            .unwrap();
        assert_eq!(next.text().await.unwrap(), "789");
        assert!(mock.previous.lock().as_ref().unwrap().is_cancelled());
        assert!(first.await.unwrap().is_err());
    })
    .await
    .unwrap();
}

#[tokio::test]
async fn torrent_short_probes_preserve_blocked_main_read() {
    let server = StreamProxyServer::new().unwrap();
    let mock = Arc::new(Mock::blocked_main(128 * 1024));
    let h = server.register_torrent_stream(mock.clone()).await.unwrap();
    let http = reqwest::Client::builder().no_proxy().build().unwrap();
    let main = http.get(&h.engine_uri).header("range", "bytes=0-");
    let main = tokio::spawn(async move { main.send().await?.error_for_status()?.bytes().await });
    let total = mock.data.len();

    tokio::time::timeout(Duration::from_secs(5), async {
        mock.blocked.notified().await;
        let suffix = http.get(&h.engine_uri).header("range", "bytes=-4096");
        let bounded = http.get(&h.engine_uri).header("range", "bytes=1024-4095");
        tokio::join!(
            assert_torrent_partial(suffix, &mock.data, total - 4096..total),
            assert_torrent_partial(bounded, &mock.data, 1024..4096),
        );
        assert!(!mock.previous.lock().as_ref().unwrap().is_cancelled());
        mock.resume.notify_one();
        assert_eq!(main.await.unwrap().unwrap(), mock.data);
    })
    .await
    .unwrap();
}

#[tokio::test]
async fn torrent_large_bounded_range_preempts_blocked_main_read() {
    let server = StreamProxyServer::new().unwrap();
    let start = 65_536;
    let limit = 8 * 1024 * 1024;
    let total = start + limit + 1;
    let mock = Arc::new(Mock::blocked_main(total));
    let h = server.register_torrent_stream(mock.clone()).await.unwrap();
    let http = reqwest::Client::builder().no_proxy().build().unwrap();
    let main = http.get(&h.engine_uri).header("range", "bytes=0-");
    let main = tokio::spawn(async move { main.send().await?.bytes().await });

    tokio::time::timeout(Duration::from_secs(5), async {
        mock.blocked.notified().await;
        let clipped_to_limit = http
            .get(&h.engine_uri)
            .header("range", format!("bytes={}-{}", start + 1, total + 100));
        assert_torrent_partial(clipped_to_limit, &mock.data, start + 1..total).await;
        assert!(!mock.previous.lock().as_ref().unwrap().is_cancelled());

        let over_limit = http
            .get(&h.engine_uri)
            .header("range", format!("bytes={start}-{}", total - 1));
        assert_torrent_partial(over_limit, &mock.data, start..total).await;
        assert!(mock.previous.lock().as_ref().unwrap().is_cancelled());
        assert!(main.await.unwrap().is_err());
    })
    .await
    .unwrap();
}

async fn assert_torrent_partial(
    request: reqwest::RequestBuilder,
    data: &[u8],
    bounds: std::ops::Range<usize>,
) {
    let response = request.send().await.unwrap();
    let expected = format!("bytes {}-{}/{}", bounds.start, bounds.end - 1, data.len());
    assert_eq!(response.status(), StatusCode::PARTIAL_CONTENT);
    assert_eq!(response.headers()["content-range"], expected);
    assert_eq!(response.headers()["accept-ranges"], "bytes");
    assert_eq!(response.content_length(), Some(bounds.len() as u64));
    assert_eq!(response.bytes().await.unwrap().as_ref(), &data[bounds]);
}
