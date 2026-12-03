//! Token registry, expiration tombstones, and TTL utilities for `StreamProxyServer`.

use std::collections::{HashMap, VecDeque};
use std::hash::{BuildHasher, Hasher, RandomState};
use std::sync::Arc;
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

use tokio::sync::Mutex;

use crate::stream_proxy::ProxyStreamSpec;
use crate::stream_proxy_range::ProbeState;

pub(crate) const DEFAULT_STREAM_TTL_SECS: u64 = 1_800;
pub(crate) const MIN_STREAM_TTL_SECS: u64 = 30;
pub(crate) const MAX_STREAM_TTL_SECS: u64 = 7_200;
pub(crate) const MAX_ACTIVE_STREAMS: usize = 128;
const MAX_TOMBSTONES: usize = 256;
const TOMBSTONE_GRACE: Duration = Duration::from_secs(600);

#[derive(Debug, Clone)]
pub(crate) struct ActiveStream {
    spec: ProxyStreamSpec,
    pub(crate) expires_at: Instant,
    seq: u64,
    probe: Arc<Mutex<ProbeState>>,
}

#[derive(Debug, Default)]
pub(crate) struct StreamRegistry {
    pub(crate) active: HashMap<String, ActiveStream>,
    tombstones: HashMap<String, Instant>,
    tombstone_order: VecDeque<String>,
    seq_counter: u64,
}

pub(crate) enum TokenLookup {
    Active(ProxyStreamSpec, u64, Arc<Mutex<ProbeState>>),
    Expired,
    Unknown,
}

impl StreamRegistry {
    fn purge_expired(&mut self, now: Instant) -> Vec<u64> {
        let expired: Vec<(String, u64)> = self
            .active
            .iter()
            .filter_map(|(token, entry)| {
                (entry.expires_at <= now).then(|| (token.clone(), entry.seq))
            })
            .collect();
        let mut evicted_seqs = Vec::with_capacity(expired.len());
        for (token, seq) in expired {
            self.active.remove(&token);
            self.record_tombstone(token, now);
            evicted_seqs.push(seq);
        }

        while let Some(oldest) = self.tombstone_order.front() {
            let remove = match self.tombstones.get(oldest) {
                Some(expired_at) => now.saturating_duration_since(*expired_at) >= TOMBSTONE_GRACE,
                None => true,
            };
            if !remove {
                break;
            }
            if let Some(tok) = self.tombstone_order.pop_front() {
                self.tombstones.remove(&tok);
            }
        }
        evicted_seqs
    }

    fn record_tombstone(&mut self, token: String, now: Instant) {
        if self.tombstones.insert(token.clone(), now).is_none() {
            self.tombstone_order.push_back(token);
        }
        while self.tombstone_order.len() > MAX_TOMBSTONES {
            if let Some(oldest) = self.tombstone_order.pop_front() {
                self.tombstones.remove(&oldest);
            }
        }
    }

    fn evict_one_if_full(&mut self, now: Instant) -> Option<u64> {
        if self.active.len() < MAX_ACTIVE_STREAMS {
            return None;
        }
        if let Some((victim, seq)) = self
            .active
            .iter()
            .min_by_key(|(_, entry)| (entry.expires_at, entry.seq))
            .map(|(k, e)| (k.clone(), e.seq))
        {
            self.active.remove(&victim);
            self.record_tombstone(victim, now);
            return Some(seq);
        }
        None
    }

    pub(crate) fn insert(
        &mut self,
        token: String,
        spec: ProxyStreamSpec,
        ttl: Duration,
        now: Instant,
    ) -> Vec<u64> {
        let mut evicted = self.purge_expired(now);
        if let Some(seq) = self.evict_one_if_full(now) {
            evicted.push(seq);
        }
        self.seq_counter = self.seq_counter.wrapping_add(1);
        let entry = ActiveStream {
            spec,
            expires_at: now + ttl,
            seq: self.seq_counter,
            probe: Arc::new(Mutex::new(ProbeState::Unknown)),
        };
        self.active.insert(token, entry);
        evicted
    }

    pub(crate) fn resolve(&mut self, token: &str, now: Instant) -> (TokenLookup, Vec<u64>) {
        let evicted = self.purge_expired(now);
        if let Some(entry) = self.active.get(token) {
            return (
                TokenLookup::Active(entry.spec.clone(), entry.seq, Arc::clone(&entry.probe)),
                evicted,
            );
        }
        if self.tombstones.contains_key(token) {
            return (TokenLookup::Expired, evicted);
        }
        (TokenLookup::Unknown, evicted)
    }
}

pub(crate) fn clamp_ttl_seconds(ttl_seconds: u64) -> u64 {
    if ttl_seconds == 0 {
        DEFAULT_STREAM_TTL_SECS
    } else {
        ttl_seconds.clamp(MIN_STREAM_TTL_SECS, MAX_STREAM_TTL_SECS)
    }
}

pub(crate) fn next_token(seq: &AtomicU64) -> String {
    let counter = seq.fetch_add(1, Ordering::Relaxed);
    let nanos = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_nanos())
        .unwrap_or(0);
    let mut h1 = RandomState::new().build_hasher();
    h1.write_u64(counter);
    h1.write_u128(nanos);
    let mut h2 = RandomState::new().build_hasher();
    h2.write_u64(h1.finish());
    h2.write_u64(counter ^ 0x9E37_79B9_7F4A_7C15);
    format!("{:016x}{:016x}", h1.finish(), h2.finish())
}
