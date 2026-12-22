//! One engine per application. The session starts on first metadata resolution.
mod cache;
mod ffi;
mod playback;
#[cfg(all(feature = "qa-observe", not(debug_assertions)))]
compile_error!("QA requires debug assertions");
#[cfg(feature = "qa-observe")]
#[doc(hidden)]
pub mod qa;
mod session;
mod source;
mod trackers;
#[cfg(test)]
mod tests;

pub use cache::{DEFAULT_CACHE_LIMIT_BYTES, sweep_stale_cache};
pub use playback::TorrentPlaybackHandle;
pub use source::is_torrent_source;

use iris_model::{
    CancellationToken, ErrorCode, IrisError, TorrentMediaFile, TorrentPlaybackState as State,
    TorrentPlaybackStats as Stats,
};
use parking_lot::Mutex;
use session::Session;
use source::Metadata;
use std::{
    path::PathBuf,
    sync::{
        Arc,
        atomic::{AtomicU64, Ordering},
    },
    time::{Duration, Instant},
};
use tokio::sync::watch;

const MIB: u64 = 1024 * 1024;
type Result<T> = std::result::Result<T, IrisError>;

fn cancelled() -> IrisError {
    IrisError::new(ErrorCode::Cancelled, "Torrent request cancelled")
}
fn storage() -> IrisError {
    IrisError::new(ErrorCode::Storage, "Torrent cache unavailable")
}
fn failure() -> IrisError {
    IrisError::new(ErrorCode::UpstreamOffline, "Torrent unavailable")
}

struct Pending {
    generation: u64,
    token: CancellationToken,
}

struct Cached {
    source: String,
    resolved: Instant,
    data: Arc<Metadata>,
    session: Arc<Session>,
}

pub struct TorrentEngine {
    network: session::Network,
    root: PathBuf,
    limit: AtomicU64,
    probe: fn() -> bool,
    local: bool,
    trackers: trackers::Cache,
    lifetime: CancellationToken,
    pending: Mutex<Pending>,
    gate: Arc<tokio::sync::Mutex<()>>,
    cached: Mutex<Option<Cached>>,
    active_playback: Mutex<Option<Arc<TorrentPlaybackHandle>>>,
    events: watch::Sender<Option<Stats>>,
}

impl TorrentEngine {
    pub fn new(cache_root: PathBuf) -> Arc<Self> {
        Self::configured(cache_root, DEFAULT_CACHE_LIMIT_BYTES, || false, cfg!(test))
    }

    pub fn configured(
        cache_root: PathBuf,
        limit: u64,
        probe: fn() -> bool,
        local: bool,
    ) -> Arc<Self> {
        Arc::new(Self {
            network: Default::default(),
            root: cache_root,
            limit: limit.into(),
            probe,
            local,
            trackers: Default::default(),
            lifetime: CancellationToken::new(),
            pending: Mutex::new(Pending {
                generation: 0,
                token: CancellationToken::new(),
            }),
            gate: Default::default(),
            cached: Default::default(),
            active_playback: Default::default(),
            events: watch::channel(None).0,
        })
    }

    pub fn cache_limit_bytes(&self) -> u64 {
        self.limit.load(Ordering::Relaxed)
    }
    pub async fn set_cache_limit_bytes(&self, limit: u64) -> Result<()> {
        if ![1024 * MIB, 2048 * MIB, 4096 * MIB].contains(&limit) {
            return Err(IrisError::invalid_input("Invalid torrent cache limit"));
        }
        let _guard = self.gate.lock().await;
        let session = self
            .active_playback
            .lock()
            .as_ref()
            .map(|a| a.session.clone())
            .or_else(|| self.cached.lock().as_ref().map(|c| c.session.clone()));
        if let Some(session) = session {
            session.call(move |s| s.set_limit(limit)).await?;
        }
        self.limit.store(limit, Ordering::Relaxed);
        Ok(())
    }
    pub async fn cache_usage_bytes(&self) -> u64 {
        let root = self.root.join("torrent");
        tokio::task::spawn_blocking(move || cache::usage(&root))
            .await
            .unwrap_or_default()
    }
    pub fn is_active(&self) -> bool {
        self.active_playback.lock().is_some()
    }
    pub fn subscribe(&self) -> watch::Receiver<Option<Stats>> {
        self.events.subscribe()
    }
    pub fn stats_snapshot(&self) -> Option<Stats> {
        self.events.borrow().clone()
    }

    fn replace(&self) -> Pending {
        let mut pending = self.pending.lock();
        pending.token.cancel();
        pending.generation += 1;
        pending.token = self.lifetime.child_token();
        Pending {
            generation: pending.generation,
            token: pending.token.clone(),
        }
    }

    async fn purge(&self) -> Result<()> {
        let active = self.active_playback.lock().clone();
        if let Some(active) = active {
            active.cancel.cancel();
            let result = active.session.close().await;
            self.active_playback.lock().take();
            result?;
        }
        self.events.send_replace(None);
        Ok(())
    }

    async fn discard_metadata(&self) -> Result<()> {
        let cached = self.cached.lock().take();
        if let Some(cached) = cached {
            cached.session.close().await?;
        }
        Ok(())
    }

    pub async fn stop(&self) -> Result<()> {
        let stop = self.replace();
        let _gate = self.gate.lock().await;
        if self.pending.lock().generation != stop.generation {
            return Ok(());
        }
        self.purge().await?;
        self.discard_metadata().await
    }

    pub async fn stop_generation(&self, generation: u64) -> Result<()> {
        let _gate = self.gate.lock().await;
        if self
            .active_playback
            .lock()
            .as_ref()
            .is_some_and(|a| a.generation() == generation)
        {
            self.purge().await?;
        }
        Ok(())
    }

    pub async fn clear_cache(&self) -> Result<u64> {
        let clear = self.replace();
        let _gate = self.gate.lock().await;
        if self.pending.lock().generation != clear.generation {
            return Err(cancelled());
        }
        let bytes = self.cache_usage_bytes().await;
        self.purge().await?;
        self.discard_metadata().await?;
        self.network.shutdown(&self.root).await?;
        sweep_stale_cache(&self.root).await;
        let left = self.cache_usage_bytes().await;
        if left != 0 {
            return Err(IrisError::new(
                ErrorCode::Storage,
                "Cannot clear torrent cache",
            ));
        }
        Ok(bytes)
    }

    pub async fn shutdown(&self) -> Result<()> {
        self.lifetime.cancel();
        let stopped = self.stop().await;
        let shutdown = self.network.shutdown(&self.root).await;
        stopped.and(shutdown)
    }

    async fn metadata(self: &Arc<Self>, input: &str) -> Result<Arc<Metadata>> {
        let pool = if !self.local && input.starts_with("magnet:?") {
            self.trackers.pool(&self.root, &self.lifetime).await
        } else {
            None
        };
        if let Some(cached) = self.cached.lock().as_ref()
            && cached.source == input
            && cached.resolved.elapsed() < Duration::from_secs(120)
        {
            return Ok(cached.data.clone());
        }
        self.discard_metadata().await?;
        let input_data = source::prepare(input, pool.as_deref()).await?;
        let session = Session::open(
            self.network.clone(),
            self.root.clone(),
            input_data,
            self.cache_limit_bytes(),
            self.local,
        )
        .await?;
        let data = Arc::new(session.metadata().await?);
        *self.cached.lock() = Some(Cached {
            source: input.into(),
            session,
            resolved: Instant::now(),
            data: data.clone(),
        });
        let weak = Arc::downgrade(self);
        tokio::spawn(async move {
            tokio::time::sleep(Duration::from_secs(120)).await;
            if let Some(engine) = weak.upgrade() {
                let _gate = engine.gate.lock().await;
                engine
                    .cached
                    .lock()
                    .take_if(|c| c.resolved.elapsed() >= Duration::from_secs(120));
            }
        });
        Ok(data)
    }

    async fn begin(
        self: &Arc<Self>,
        input: &str,
        request_id: Option<u64>,
        cancel: &CancellationToken,
    ) -> Result<(tokio::sync::OwnedMutexGuard<()>, Pending, Arc<Metadata>)> {
        if cancel.is_cancelled() || self.lifetime.is_cancelled() {
            return Err(cancelled());
        }
        if input.len() > 64 * 1024 {
            return Err(IrisError::invalid_input("Torrent source too long"));
        }
        let pending = self.replace();
        let guard = self.gate.clone().lock_owned().await;
        if pending.token.is_cancelled() {
            return Err(cancelled());
        }
        self.purge().await?;
        let hash =
            source::identity(input).unwrap_or_else(|| format!("pending-{}", pending.generation));
        let mut stats = Stats {
            task_id: format!("torrent:{hash}"),
            request_id,
            cache_limit_bytes: self.cache_limit_bytes(),
            ..Default::default()
        };
        self.events.send_replace(Some(stats.clone()));
        let future = tokio::time::timeout(Duration::from_secs(60), self.metadata(input));
        #[cfg(feature = "qa-observe")]
        qa::Trace::current().mark(qa::Stage::Magnet, qa::Outcome::Start);
        tokio::pin!(future);
        let result = loop {
            tokio::select! {
                biased;
                _=cancel.cancelled()=>break Err(cancelled()),
                _=pending.token.cancelled()=>break Err(cancelled()),
                r=&mut future=>break r.unwrap_or_else(|_|Err(IrisError::new(ErrorCode::Timeout,"Torrent metadata timeout"))),
                _=tokio::time::sleep(Duration::from_millis(500))=>{self.events.send_replace(Some(stats.clone()));}
            }
        };
        #[cfg(feature = "qa-observe")]
        match &result {
            Ok(data) => qa::Trace::current().files(data.files.len()),
            Err(e) => qa::Trace::current().mark(qa::Stage::Magnet, qa::Outcome::from_code(e.code)),
        }
        match result {
            Ok(data) => Ok((guard, pending, data)),
            Err(e) => {
                stats.state = State::Error;
                self.events
                    .send_replace((e.code != ErrorCode::Cancelled).then_some(stats));
                Err(e)
            }
        }
    }

    pub async fn resolve_files(
        self: &Arc<Self>,
        input: &str,
        request_id: Option<u64>,
        cancel: CancellationToken,
    ) -> Result<Vec<TorrentMediaFile>> {
        let (_guard, _, metadata) = self.begin(input, request_id, &cancel).await?;
        self.events.send_replace(None);
        Ok(metadata.files.clone())
    }

    pub async fn open_stream(
        self: &Arc<Self>,
        input: &str,
        file_index: usize,
        request_id: Option<u64>,
        cancel: CancellationToken,
    ) -> Result<Arc<TorrentPlaybackHandle>> {
        let (_guard, pending, metadata) = self.begin(input, request_id, &cancel).await?;
        self.events.send_replace(None);
        let cached = self.cached.lock().take().ok_or_else(cancelled)?;
        let opening = TorrentPlaybackHandle::new(
            self,
            cached.session,
            metadata,
            file_index,
            request_id,
            pending,
        );
        let active = tokio::select! {
            biased;
            _ = cancel.cancelled() => return Err(cancelled()),
            result = opening => result?,
        };
        *self.active_playback.lock() = Some(active.clone());
        let generation = active.generation();
        let weak = Arc::downgrade(self);
        let token = active.cancel.clone();
        tokio::spawn(async move {
            tokio::select! {
                _=cancel.cancelled()=>token.cancel(),
                _=token.cancelled()=>{}
            }
            if let Some(engine) = weak.upgrade() {
                let _ = engine.stop_generation(generation).await;
            }
        });
        active.start();
        Ok(active)
    }
}

impl Drop for TorrentEngine {
    fn drop(&mut self) {
        self.lifetime.cancel();
        if let Some(active) = self.active_playback.get_mut().take() {
            active.session.cancel();
        }
    }
}
