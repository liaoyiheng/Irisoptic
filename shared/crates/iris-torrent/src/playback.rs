use super::*;
use async_trait::async_trait;
use iris_model::{HttpBody, TorrentByteStream, TorrentReader};

pub struct TorrentPlaybackHandle {
    generation: u64,
    pub(super) session: Arc<Session>,
    pub(super) cancel: CancellationToken,
    file: TorrentMediaFile,
    events: watch::Sender<Option<Stats>>,
    stats: Mutex<Stats>,
    last_ready: Mutex<Instant>,
    probe: fn() -> bool,
    primary: tokio::sync::Mutex<CancellationToken>,
}

fn status(ready: bool, since_ready: Duration) -> State {
    if ready {
        State::Streaming
    } else if since_ready >= Duration::from_secs(10) {
        State::Stalled
    } else {
        State::Buffering
    }
}

impl TorrentPlaybackHandle {
    pub(super) async fn new(
        engine: &TorrentEngine,
        session: Arc<Session>,
        metadata: Arc<Metadata>,
        file_index: usize,
        request_id: Option<u64>,
        pending: Pending,
    ) -> Result<Arc<Self>> {
        let file = metadata
            .files
            .iter()
            .find(|f| f.file_index == file_index)
            .cloned()
            .ok_or_else(|| IrisError::invalid_input("Invalid torrent file"))?;
        session.call(move |s| s.select(file_index)).await?;
        if pending.token.is_cancelled() {
            return Err(cancelled());
        }
        let stats = Stats {
            task_id: format!("torrent:{}", metadata.hash),
            request_id,
            state: State::Buffering,
            cache_limit_bytes: engine.cache_limit_bytes(),
            ..Default::default()
        };
        engine.events.send_replace(Some(stats.clone()));
        Ok(Arc::new(Self {
            generation: pending.generation,
            session,
            cancel: pending.token,
            file,
            events: engine.events.clone(),
            stats: Mutex::new(stats),
            last_ready: Mutex::new(Instant::now()),
            probe: engine.probe,
            primary: tokio::sync::Mutex::new(CancellationToken::new()),
        }))
    }

    pub fn generation(&self) -> u64 {
        self.generation
    }
    pub fn stats_snapshot(&self) -> Stats {
        self.stats.lock().clone()
    }

    pub(super) fn start(self: &Arc<Self>) {
        let weak = Arc::downgrade(self);
        tokio::spawn(async move {
            while let Some(active) = weak.upgrade() {
                tokio::select! {
                    biased;
                    _ = active.cancel.cancelled() => break,
                    report = active.session.call(ffi::Session::stats) => active.tick(report),
                }
                tokio::time::sleep(Duration::from_millis(250)).await;
            }
        });
    }

    fn tick(&self, result: Result<ffi::Stats>) {
        let mut stats = self.stats.lock();
        match result {
            Ok(report) => {
                stats.download_speed_bps = report.download_bps;
                stats.upload_speed_bps = report.upload_bps;
                stats.peers_connected = report.num_peers.max(0) as u32;
                stats.peers_total = report.list_peers.max(0) as u32;
                stats.cache_bytes = report.cache_bytes;
                stats.cache_limit_bytes = report.cache_limit_bytes;
                stats.buffered_bytes = report.buffered_bytes;
                stats.progress =
                    (report.file_downloaded as f64 / self.file.size_bytes as f64).min(1.);
                let mut ready = self.last_ready.lock();
                if report.buffered_bytes > 0 {
                    *ready = Instant::now();
                }
                stats.state = status(report.buffered_bytes > 0, ready.elapsed());
            }
            Err(_) => {
                stats.state = State::Error;
                stats.buffered_bytes = 0;
            }
        }
        self.events.send_if_modified(|current| {
            if self.cancel.is_cancelled() {
                return false;
            }
            *current = Some(stats.clone());
            true
        });
    }

    pub async fn open_reader(
        &self,
        offset: u64,
        cancel: CancellationToken,
    ) -> Result<Box<dyn TorrentReader>> {
        if offset >= self.file.size_bytes {
            return Err(IrisError::invalid_input("Torrent seek out of range"));
        }
        if self.cancel.is_cancelled() || cancel.is_cancelled() {
            return Err(cancelled());
        }
        let probe = (self.probe)();
        let lifetime = self.cancel.child_token();
        let mut primary = if probe {
            None
        } else {
            Some(self.primary.lock().await)
        };
        let opening = self.session.call(move |s| s.reader(probe));
        let raw = tokio::select! {
            biased;
            _ = lifetime.cancelled() => return Err(cancelled()),
            _ = cancel.cancelled() => return Err(cancelled()),
            result = opening => result?,
        };
        if let Some(previous) = primary.as_deref_mut() {
            std::mem::replace(previous, lifetime.clone()).cancel();
            *self.last_ready.lock() = Instant::now();
        }
        Ok(Box::new(Reader {
            raw: Arc::new(raw),
            offset,
            cancel,
            lifetime,
        }))
    }
}

#[async_trait]
impl TorrentByteStream for TorrentPlaybackHandle {
    fn size_bytes(&self) -> u64 {
        self.file.size_bytes
    }
    fn content_type(&self) -> &'static str {
        source::mime(&self.file.name).unwrap_or("application/octet-stream")
    }
    fn stats_snapshot(&self) -> Stats {
        self.stats_snapshot()
    }
    async fn open_reader(
        &self,
        offset: u64,
        cancel: CancellationToken,
    ) -> Result<Box<dyn TorrentReader>> {
        self.open_reader(offset, cancel).await
    }
}

struct Reader {
    raw: Arc<ffi::Reader>,
    offset: u64,
    cancel: CancellationToken,
    lifetime: CancellationToken,
}

impl Drop for Reader {
    fn drop(&mut self) {
        self.raw.cancel();
    }
}

#[async_trait]
impl TorrentReader for Reader {
    async fn read(&mut self, max_bytes: usize) -> Result<HttpBody> {
        if max_bytes == 0 {
            return Err(IrisError::invalid_input("Empty torrent buffer"));
        }
        loop {
            let reader = self.raw.clone();
            let offset = self.offset;
            let result = tokio::select! {
                biased;
                _ = self.cancel.cancelled() => None,
                _ = self.lifetime.cancelled() => None,
                result = tokio::task::spawn_blocking(move || reader.read(offset, max_bytes)) => Some(result),
            };
            if self.cancel.is_cancelled() || self.lifetime.is_cancelled() {
                self.raw.cancel();
                return Err(cancelled());
            }
            if let Some(data) = result.ok_or_else(cancelled)?.map_err(|_| failure())?? {
                self.offset += data.len() as u64;
                return Ok(data.into());
            }
        }
    }
}

#[test]
fn stalled_after_ten_seconds_recovers() {
    assert_eq!(status(false, Duration::from_secs(9)), State::Buffering);
    assert_eq!(status(false, Duration::from_secs(10)), State::Stalled);
    assert_eq!(status(true, Duration::from_secs(14)), State::Streaming);
}
