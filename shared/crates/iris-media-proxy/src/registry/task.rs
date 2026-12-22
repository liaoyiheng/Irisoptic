use std::{
    collections::{HashMap, VecDeque},
    sync::{
        Arc,
        atomic::{AtomicBool, Ordering},
    },
    time::{Duration, Instant},
};

use axum::http::StatusCode;
use iris_model::{HttpHeaders, HttpRequest};
use parking_lot::Mutex;
use tokio::sync::{Semaphore, watch};
use tokio_util::sync::CancellationToken;
use url::Url;

use super::{ProxyRefreshCallback, token};

pub(super) const MAX_RESOURCES: usize = 16_384;
const MAX_DEPTH: u8 = 8;

#[derive(Clone, PartialEq, Eq, Hash)]
pub(crate) struct Source {
    pub url: Url,
    pub headers: HttpHeaders,
    pub hls: bool,
    pub depth: u8,
}

pub(crate) struct Task {
    pub source: super::Input,
    pub log_alias: String,
    pub request_id: Option<String>,
    pub refresh: Refresh,
    pub allowed_domains: Vec<String>,
    pub(super) expires: Mutex<Instant>,
    pub(super) sliding_ttl: Duration,
    pub(super) last_used: Mutex<Instant>,
    pub(super) resources: Mutex<Resources>,
    pub cancel: CancellationToken,
    pub(super) speed: Mutex<Speed>,
    pub requests: Arc<Semaphore>,
    pub ranges: crate::transfer::RangeSession,
}

pub(crate) struct Refresh {
    callback: Option<ProxyRefreshCallback>,
    used: AtomicBool,
    result: watch::Sender<RefreshResult>,
}

enum RefreshResult {
    Pending,
    Finished(Option<Source>),
}

impl Refresh {
    pub(super) fn new(callback: Option<ProxyRefreshCallback>) -> Self {
        Self {
            callback,
            used: AtomicBool::new(false),
            result: watch::Sender::new(RefreshResult::Pending),
        }
    }

    pub fn enabled(&self) -> bool {
        self.callback.is_some()
    }

    pub fn current(&self, source: Source) -> (Source, bool) {
        if source.depth == 0
            && let RefreshResult::Finished(Some(refreshed)) = &*self.result.borrow()
        {
            return (refreshed.clone(), true);
        }
        (source, false)
    }

    pub async fn renew(&self, task: &Arc<Task>, source: &Source) -> Option<Source> {
        let callback = self.callback.as_ref().filter(|_| source.depth == 0)?;
        if !self.used.swap(true, Ordering::Relaxed) {
            // Keep renewal alive across a seek, which can cancel the original request.
            let task = task.clone();
            let callback = callback.clone();
            let hls = source.hls;
            tokio::spawn(async move { task.finish_refresh(callback, hls).await });
        }
        let mut result = self.result.subscribe();
        let updated = result
            .wait_for(|result| matches!(result, RefreshResult::Finished(_)))
            .await
            .ok()?;
        match &*updated {
            RefreshResult::Finished(target) => target.clone(),
            RefreshResult::Pending => None,
        }
    }
}

impl Task {
    async fn finish_refresh(&self, callback: ProxyRefreshCallback, hls: bool) {
        let task = self;
        let renew = async {
            tracing::debug!(req = task.request_id.as_deref(), task = %task.log_alias, "refreshing upstream media target");
            callback().await.ok().and_then(|target| {
                Some(Source {
                    url: HttpRequest::get(target.upstream_url).resolved_url().ok()?,
                    headers: target.headers,
                    hls,
                    depth: 0,
                })
            })
        };
        let target = tokio::select! {
            biased;
            _ = task.cancel.cancelled() => None,
            _ = task.expired() => None,
            target = renew => target,
        };
        tracing::debug!(req = task.request_id.as_deref(), task = %task.log_alias, success = target.is_some(), "upstream media refresh completed");
        task.refresh
            .result
            .send_replace(RefreshResult::Finished(target));
    }
}

struct Resource {
    source: Source,
    last_used: Instant,
}

#[derive(Default)]
pub(super) struct Resources {
    by_token: HashMap<String, Resource>,
    by_source: HashMap<Source, String>,
}

#[derive(Default)]
pub(super) struct Speed {
    pub(super) total: u64,
    pub(super) samples: VecDeque<(Instant, u64)>,
}

impl Speed {
    pub(super) fn trim(&mut self, now: Instant) {
        while self
            .samples
            .front()
            .is_some_and(|(time, _)| now.duration_since(*time) >= Duration::from_secs(3))
        {
            self.samples.pop_front();
        }
    }
}

impl Task {
    pub fn deadline(&self) -> Instant {
        *self.expires.lock()
    }

    pub async fn expired(&self) {
        loop {
            tokio::time::sleep_until(self.deadline().into()).await;
            if self.is_expired(Instant::now()) {
                return;
            }
        }
    }

    pub fn is_expired(&self, now: Instant) -> bool {
        now >= self.deadline()
    }

    pub fn touch(&self, now: Instant) {
        let mut last_used = self.last_used.lock();
        let mut expires = self.expires.lock();
        if now >= *expires {
            return;
        }
        *expires = (*expires).max(now + self.sliding_ttl);
        *last_used = (*last_used).max(now);
    }

    pub fn add_bytes(&self, count: usize) {
        let mut speed = self.speed.lock();
        let now = Instant::now();
        self.touch(now);
        speed.trim(now);
        let count = count as u64;
        speed.total = speed.total.saturating_add(count);
        if let Some((time, bytes)) = speed.samples.back_mut()
            && now.duration_since(*time) < Duration::from_millis(50)
        {
            *bytes += count;
        } else {
            speed.samples.push_back((now, count));
        }
    }

    pub fn child(&self, source: Source) -> Result<String, StatusCode> {
        if source.depth > MAX_DEPTH {
            return Err(StatusCode::BAD_GATEWAY);
        }
        let mut resources = self.resources.lock();
        let now = Instant::now();
        if let Some(token) = resources.by_source.get(&source).cloned() {
            resources.resolve(&token, now).expect("indexed resource");
            return Ok(token);
        }
        if resources.by_token.len() >= MAX_RESOURCES {
            resources.evict_oldest();
        }
        let token = token();
        resources.by_source.insert(source.clone(), token.clone());
        resources.by_token.insert(
            token.clone(),
            Resource {
                source,
                last_used: now,
            },
        );
        Ok(token)
    }
}

impl Resources {
    pub(super) fn resolve(&mut self, token: &str, now: Instant) -> Option<&Source> {
        let resource = self.by_token.get_mut(token)?;
        resource.last_used = now;
        Some(&resource.source)
    }

    fn evict_oldest(&mut self) {
        let oldest = self
            .by_token
            .iter()
            .min_by_key(|(_, entry)| entry.last_used)
            .map(|(token, _)| token.clone())
            .expect("full resource table");
        let resource = self.by_token.remove(&oldest).expect("oldest resource");
        self.by_source.remove(&resource.source);
    }
}
