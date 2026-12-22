use std::sync::{Arc, Weak};

use iris_model::{
    CancellationToken, Clock, EpgChannel, EpgProgramme, ErrorCode, HttpFetcher, HttpRequest,
    IptvChannelKey, IrisError,
};
use parking_lot::Mutex;
use serde::{Deserialize, Serialize};
use tokio::runtime::Handle;

use super::{
    IptvPersistence, IptvService, ProgrammesInRange, ProgrammesOwned, Request, State, cancel,
    cancelled, check_status, complete, download, epg_url, unknown_source,
};
use crate::epg::{IndexedGuide, MAX_GUIDE_BYTES, Programmes, XmltvGuide, parse_guide_bytes};

const EPG_FRESH_TTL_MS: i64 = 30 * 60 * 1000;
const EPG_WINDOW_MS: i64 = 2 * 86_400_000;

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PersistedEpgCache {
    pub epg_url: String,
    pub fetched_at_ms: i64,
    pub programmes: Vec<EpgProgramme>,
}

#[derive(Debug, Clone)]
pub enum EpgCacheEntry {
    Fresh(PersistedEpgCache),
    Stale(PersistedEpgCache),
}

pub(super) struct CachedGuide {
    guide: IndexedGuide,
    url: String,
    fetched_at_ms: i64,
    stale: bool,
}

impl IptvService {
    pub async fn refresh_epg(&self, id: &str) -> Result<bool, IrisError> {
        self.refresh_epg_with_force(id, false).await
    }

    pub async fn refresh_epg_with_force(&self, id: &str, force: bool) -> Result<bool, IrisError> {
        self.ensure_snapshot_loaded(id)?;
        let refresh = {
            let mut state = self.state.lock();
            let source = state.sources.get(id).ok_or_else(unknown_source)?;
            let url = epg_url(source)
                .ok_or_else(|| {
                    IrisError::new(ErrorCode::NotConfigured, "No programme guide configured")
                })?
                .to_owned();
            let revision = source.snapshot.revision;
            if !force && let Some(stale) = self.cache_is_stale(&mut state, id, &url) {
                let background = stale
                    .then(|| self.prepare_revalidation(&mut state, id, &url, revision))
                    .flatten();
                drop(state);
                if let Some((runtime, refresh)) = background {
                    runtime.spawn(refresh.run());
                }
                return Ok(true);
            }
            self.start_guide_refresh(&mut state, id, url, revision)
        };
        refresh.run().await?;
        Ok(true)
    }

    // None means the caller must fetch XMLTV before returning a guide.
    fn cache_is_stale(&self, state: &mut State, id: &str, url: &str) -> Option<bool> {
        let now_ms = self.clock.now_ms();
        if let Some(cache) = state.guides.get(id).filter(|cache| cache.url == url) {
            let fresh = now_ms >= cache.fetched_at_ms
                && now_ms.saturating_sub(cache.fetched_at_ms) < EPG_FRESH_TTL_MS;
            return (fresh || cache.stale).then_some(cache.stale);
        }
        let cache = self.load_disk_guide(id, url, now_ms)?;
        let stale = cache.stale;
        state.guides.insert(id.into(), cache);
        Some(stale)
    }

    fn prepare_revalidation(
        &self,
        state: &mut State,
        id: &str,
        url: &str,
        revision: u64,
    ) -> Option<(Handle, GuideRefresh)> {
        if state.guide_requests.contains_key(id) {
            return None;
        }
        let runtime = Handle::try_current().ok()?;
        let refresh = self.start_guide_refresh(state, id, url.to_owned(), revision);
        Some((runtime, refresh))
    }

    fn load_disk_guide(&self, id: &str, url: &str, now_ms: i64) -> Option<CachedGuide> {
        let (cache, stale) = match self.persistence.load_epg_cache(id, url, now_ms).ok()?? {
            EpgCacheEntry::Fresh(cache) => (cache, false),
            EpgCacheEntry::Stale(cache) => (cache, true),
        };
        if cache.epg_url != url {
            return None;
        }
        Some(CachedGuide {
            guide: index_programmes(cache.programmes),
            url: cache.epg_url,
            fetched_at_ms: cache.fetched_at_ms,
            stale,
        })
    }

    fn start_guide_refresh(
        &self,
        state: &mut State,
        id: &str,
        url: String,
        revision: u64,
    ) -> GuideRefresh {
        state.seq += 1;
        let request_id = state.seq;
        let token = CancellationToken::new();
        cancel(&mut state.guide_requests, id);
        state.guide_requests.insert(
            id.into(),
            Request {
                id: request_id,
                cancel: token.clone(),
            },
        );
        GuideRefresh {
            state: Arc::downgrade(&self.state),
            http: self.http.clone(),
            clock: self.clock.clone(),
            persistence: self.persistence.clone(),
            id: id.to_owned(),
            url,
            revision,
            request_id,
            token,
        }
    }

    pub fn programmes_at(&self, key: &IptvChannelKey, at_ms: i64) -> ProgrammesOwned {
        self.programmes_in_range_at(key, at_ms, at_ms, at_ms)
            .current_next
    }

    /// Returns programmes overlapping [start_ms, end_ms), plus now/next at the service clock.
    pub fn programmes_in_range(
        &self,
        key: &IptvChannelKey,
        start_ms: i64,
        end_ms: i64,
    ) -> ProgrammesInRange {
        self.programmes_in_range_at(key, start_ms, end_ms, self.clock.now_ms())
    }

    /// Like `programmes_in_range`, with a separate timestamp for the now/next lookup.
    pub fn programmes_in_range_at(
        &self,
        key: &IptvChannelKey,
        start_ms: i64,
        end_ms: i64,
        at_ms: i64,
    ) -> ProgrammesInRange {
        let id = &key.source_id;
        if self.ensure_snapshot_loaded(id).is_err() {
            return ProgrammesInRange::default();
        }
        let mut state = self.state.lock();
        let Some(saved) = state.sources.get(id) else {
            return ProgrammesInRange::default();
        };
        let Some(index) = saved
            .snapshot
            .channels
            .iter()
            .position(|channel| &channel.key == key)
        else {
            return ProgrammesInRange::default();
        };
        let mut result = ProgrammesInRange {
            channel: Some(saved.snapshot.channels[index].clone()),
            metadata: saved.metadata.get(&key.channel_id).cloned(),
            ..ProgrammesInRange::default()
        };
        let Some(url) = epg_url(saved) else {
            return result;
        };
        let Ok(mappings) = self.persistence.list_channel_mappings(id) else {
            return result;
        };
        let manual = mappings
            .iter()
            .find(|m| m.source_id == *id && m.channel_id == key.channel_id);
        let mut background = None;
        if state.guides.get(id).is_none_or(|cache| cache.url != url) {
            let (url, revision) = (url.to_owned(), saved.snapshot.revision);
            if self.cache_is_stale(&mut state, id, &url) == Some(true) {
                background = self.prepare_revalidation(&mut state, id, &url, revision);
            }
        }
        let saved = &state.sources[id];
        let Some(cache) = state
            .guides
            .get(id)
            .filter(|cache| Some(cache.url.as_str()) == epg_url(saved))
        else {
            return result;
        };
        let channels = &saved.snapshot.channels;
        let epg_id = manual.map(|m| m.epg_channel_id.as_str()).or_else(|| {
            cache
                .guide
                .guide
                .match_channel(&channels[index], channels, &saved.metadata)
        });
        if let Some(id) = epg_id {
            let shift = i64::from(saved.config.epg_offset_hours) * 3_600_000;
            result.fill_from_guide(&cache.guide, id, shift, start_ms, end_ms, at_ms);
        }
        drop(state);
        if let Some((runtime, refresh)) = background {
            runtime.spawn(refresh.run());
        }
        result
    }
}

impl ProgrammesInRange {
    // Query the original XMLTV timeline and shift only the owned output.
    fn fill_from_guide(
        &mut self,
        guide: &IndexedGuide,
        id: &str,
        shift: i64,
        start_ms: i64,
        end_ms: i64,
        at_ms: i64,
    ) {
        let shifted = |p: &EpgProgramme| EpgProgramme {
            start_at_ms: p.start_at_ms.saturating_add(shift),
            end_at_ms: p.end_at_ms.saturating_add(shift),
            ..p.clone()
        };
        let Programmes { now, next } = guide.programmes_at(id, at_ms.saturating_sub(shift));
        self.current_next = ProgrammesOwned {
            now: now.map(shifted),
            next: next.map(shifted),
        };
        self.programmes = guide
            .programmes_in_range(
                id,
                start_ms.saturating_sub(shift),
                end_ms.saturating_sub(shift),
            )
            .map(shifted)
            .collect();
    }
}

struct GuideRefresh {
    state: Weak<Mutex<State>>,
    http: Arc<dyn HttpFetcher>,
    clock: Arc<dyn Clock>,
    persistence: Arc<dyn IptvPersistence>,
    id: String,
    url: String,
    revision: u64,
    request_id: u64,
    token: CancellationToken,
}

impl GuideRefresh {
    async fn run(self) -> Result<(), IrisError> {
        let (guide, cache) = self.fetch().await?;
        let state = self.state.upgrade().ok_or_else(cancelled)?;
        let mut state = state.lock();
        complete(&mut state.guide_requests, &self.id, self.request_id)?;
        if !state
            .sources
            .get(&self.id)
            .is_some_and(|source| source.snapshot.revision == self.revision)
        {
            return Err(cancelled());
        }
        // A cache write failure should not discard a successfully downloaded guide.
        let _ = self.persistence.save_epg_cache(&self.id, &self.url, &cache);
        state.guides.insert(
            self.id.clone(),
            CachedGuide {
                guide,
                url: cache.epg_url,
                fetched_at_ms: cache.fetched_at_ms,
                stale: false,
            },
        );
        Ok(())
    }

    async fn fetch(&self) -> Result<(IndexedGuide, PersistedEpgCache), IrisError> {
        let mut request = HttpRequest::get(&self.url);
        request.max_body_bytes = Some(MAX_GUIDE_BYTES + 1);
        let response = download(&*self.http, request, self.token.clone()).await?;
        check_status(&response)?;
        if response.truncated || response.body.len() > MAX_GUIDE_BYTES {
            return Err(IrisError::invalid_input("Guide is too large"));
        }
        let url = self.url.clone();
        let clock = self.clock.clone();
        tokio::task::spawn_blocking(move || {
            let guide = parse_guide_bytes(&response.body)?;
            let cache = window_cache(url, clock.now_ms(), &guide);
            Ok((IndexedGuide::new(guide), cache))
        })
        .await
        .map_err(|error| {
            IrisError::new(
                ErrorCode::Internal,
                format!("XMLTV parsing failed: {error}"),
            )
        })?
    }
}

impl Drop for GuideRefresh {
    fn drop(&mut self) {
        if let Some(state) = self.state.upgrade() {
            let mut state = state.lock();
            let _ = complete(&mut state.guide_requests, &self.id, self.request_id);
        }
    }
}

impl Drop for IptvService {
    fn drop(&mut self) {
        for request in std::mem::take(&mut self.state.lock().guide_requests).into_values() {
            request.cancel.cancel();
        }
    }
}

fn window_cache(url: String, now_ms: i64, guide: &XmltvGuide) -> PersistedEpgCache {
    let start_ms = now_ms.saturating_sub(EPG_WINDOW_MS);
    let end_ms = now_ms.saturating_add(EPG_WINDOW_MS);
    PersistedEpgCache {
        epg_url: url,
        fetched_at_ms: now_ms,
        programmes: guide
            .programmes
            .values()
            .flatten()
            .filter(|p| p.start_at_ms <= end_ms && p.end_at_ms > start_ms)
            .cloned()
            .collect(),
    }
}

fn index_programmes(programmes: Vec<EpgProgramme>) -> IndexedGuide {
    let mut guide = XmltvGuide::default();
    for programme in programmes {
        let id = &programme.channel_id;
        guide
            .channels
            .entry(id.clone())
            .or_insert_with(|| EpgChannel {
                id: id.clone(),
                display_names: Vec::new(),
                icon_url: None,
            });
        guide
            .programmes
            .entry(id.clone())
            .or_default()
            .push(programme);
    }
    for programmes in guide.programmes.values_mut() {
        programmes.sort_by_key(|p| (p.start_at_ms, p.end_at_ms));
    }
    IndexedGuide::new(guide)
}
