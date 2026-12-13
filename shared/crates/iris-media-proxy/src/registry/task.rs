use std::{
    collections::{HashMap, VecDeque},
    sync::Arc,
    time::{Duration, Instant},
};

use axum::http::StatusCode;
use iris_model::HttpHeaders;
use parking_lot::Mutex;
use tokio::sync::Semaphore;
use tokio_util::sync::CancellationToken;
use url::Url;

use super::token;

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
    pub source: Source,
    pub allowed_domains: Vec<String>,
    pub(super) expires: Mutex<Instant>,
    pub(super) sliding_ttl: Option<Duration>,
    pub(super) expires_at_ms: i64,
    pub(super) last_used: Mutex<Instant>,
    pub(super) resources: Mutex<Resources>,
    pub cancel: CancellationToken,
    pub(super) speed: Mutex<Speed>,
    pub requests: Arc<Semaphore>,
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

    pub fn is_expired(&self, now: Instant) -> bool {
        now >= self.deadline()
    }

    pub fn touch(&self, now: Instant) {
        let mut last_used = self.last_used.lock();
        if let Some(ttl) = self.sliding_ttl {
            let mut expires = self.expires.lock();
            *expires = (*expires).max(now + ttl);
        }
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
