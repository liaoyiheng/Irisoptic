use std::{
    collections::{BTreeMap, HashSet},
    sync::Arc,
    time::Duration,
};

use iris_model::{
    CancellationToken, Clock, EpgProgramme, ErrorCode, HttpFetcher, HttpRequest, HttpResponse,
    IptvChannel, IptvChannelKey, IptvLastChannelRecord, IptvSourceConfig, IptvSourceSnapshot,
    IrisError,
};
use parking_lot::Mutex;
use serde::{Deserialize, Serialize};
use url::Url;

mod epg_cache;
mod guide_settings;
mod selection;
pub use epg_cache::{EpgCacheEntry, PersistedEpgCache};
pub use selection::{PlaybackAttempt, RestoreChannel};

use crate::parser::{ChannelMetadata, parse_with_base};
use epg_cache::CachedGuide;

const MAX_PLAYLIST_BYTES: usize = 8 * 1024 * 1024;

#[derive(Clone, Serialize, Deserialize)]
pub struct SavedSource {
    pub config: IptvSourceConfig,
    pub snapshot: IptvSourceSnapshot,
    #[serde(default)]
    pub metadata: BTreeMap<String, ChannelMetadata>,
}

/// A persisted catalogue, including the channel metadata needed for playback and guide matching.
pub type IptvCatalogSnapshot = SavedSource;

#[derive(Clone, Serialize, Deserialize)]
pub struct SavedChannel {
    pub record: IptvLastChannelRecord,
    pub tvg_id: Option<String>,
    pub name: String,
}

pub trait IptvPersistence: Send + Sync {
    fn list_sources(&self) -> Result<Vec<SavedSource>, IrisError>;
    fn save_source(&self, source: &SavedSource) -> Result<(), IrisError>;
    fn last_channel(&self) -> Result<Option<SavedChannel>, IrisError>;
    fn save_last_channel(&self, channel: &SavedChannel) -> Result<(), IrisError>;

    fn set_epg_offset(&self, _source_id: &str, _offset_hours: i32) -> Result<(), IrisError> {
        Ok(())
    }

    fn list_channel_mappings(
        &self,
        _source_id: &str,
    ) -> Result<Vec<iris_model::IptvChannelMapping>, IrisError> {
        Ok(Vec::new())
    }

    fn set_channel_mapping(
        &self,
        _source_id: &str,
        _channel_id: &str,
        _epg_channel_id: &str,
    ) -> Result<(), IrisError> {
        Ok(())
    }

    fn delete_channel_mapping(
        &self,
        _source_id: &str,
        _channel_id: &str,
    ) -> Result<bool, IrisError> {
        Ok(false)
    }

    fn list_source_configs(&self) -> Result<Vec<IptvSourceConfig>, IrisError> {
        Ok(self
            .list_sources()?
            .into_iter()
            .map(|saved| saved.config)
            .collect())
    }

    fn load_snapshot(&self, source_id: &str) -> Result<Option<IptvCatalogSnapshot>, IrisError> {
        Ok(self
            .list_sources()?
            .into_iter()
            .find(|saved| saved.config.source_id == source_id))
    }

    fn load_epg_cache(
        &self,
        _source_id: &str,
        _epg_url: &str,
        _now_ms: i64,
    ) -> Result<Option<EpgCacheEntry>, IrisError> {
        Ok(None)
    }

    fn save_epg_cache(
        &self,
        _source_id: &str,
        _epg_url: &str,
        _cache: &PersistedEpgCache,
    ) -> Result<(), IrisError> {
        Ok(())
    }
}

struct Request {
    id: u64,
    cancel: CancellationToken,
}

#[derive(Default)]
struct State {
    configs: BTreeMap<String, IptvSourceConfig>,
    sources: BTreeMap<String, SavedSource>,
    loaded_snapshots: HashSet<String>,
    browsing: Option<String>,
    requests: BTreeMap<String, Request>,
    guides: BTreeMap<String, CachedGuide>,
    guide_requests: BTreeMap<String, Request>,
    errors: BTreeMap<String, IrisError>,
    active: Option<PlaybackAttempt>,
    last: Option<SavedChannel>,
    seq: u64,
    confirmed_request: Option<u64>,
}

pub struct IptvService {
    http: Arc<dyn HttpFetcher>,
    clock: Arc<dyn Clock>,
    persistence: Arc<dyn IptvPersistence>,
    state: Arc<Mutex<State>>,
}

impl IptvService {
    pub fn new(
        http: Arc<dyn HttpFetcher>,
        clock: Arc<dyn Clock>,
        persistence: Arc<dyn IptvPersistence>,
    ) -> Result<Self, IrisError> {
        let configs = persistence
            .list_source_configs()?
            .into_iter()
            .map(|config| (config.source_id.clone(), config))
            .collect();
        let last = persistence.last_channel()?;
        Ok(Self {
            http,
            clock,
            persistence,
            state: Arc::new(Mutex::new(State {
                configs,
                last,
                ..State::default()
            })),
        })
    }

    pub fn sources(&self) -> Vec<IptvSourceConfig> {
        self.state.lock().configs.values().cloned().collect()
    }

    fn ensure_snapshot_loaded(&self, id: &str) -> Result<(), IrisError> {
        let mut state = self.state.lock();
        let config = state.configs.get(id).ok_or_else(unknown_source)?;
        if !state.loaded_snapshots.contains(id) {
            if let Some(mut saved) = self.persistence.load_snapshot(id)? {
                saved.config = config.clone();
                state.sources.insert(id.into(), saved);
            }
            state.loaded_snapshots.insert(id.into());
        }
        Ok(())
    }

    pub fn select_source(&self, id: &str) -> Option<IptvSourceSnapshot> {
        self.ensure_snapshot_loaded(id).ok()?;
        let mut state = self.state.lock();
        let snapshot = state.sources.get(id)?.snapshot.clone();
        if state.browsing.as_deref() != Some(id) {
            if let Some(old) = state.browsing.replace(id.into()) {
                cancel(&mut state.requests, &old);
                cancel(&mut state.guide_requests, &old);
            }
        }
        Some(snapshot)
    }

    pub fn snapshot(&self, id: &str) -> Option<IptvSourceSnapshot> {
        self.ensure_snapshot_loaded(id).ok()?;
        self.state
            .lock()
            .sources
            .get(id)
            .map(|source| source.snapshot.clone())
    }

    pub fn refresh_error(&self, id: &str) -> Option<IrisError> {
        self.state.lock().errors.get(id).cloned()
    }

    pub async fn add_source(
        &self,
        config: IptvSourceConfig,
    ) -> Result<IptvSourceSnapshot, IrisError> {
        iris_model::validate_epg_offset(config.epg_offset_hours)?;
        if config.source_id.trim().is_empty() || config.name.trim().is_empty() {
            return Err(IrisError::invalid_input("Source ID and name are required"));
        }
        self.fetch_catalog(config.source_id.clone(), Some(config))
            .await
    }

    pub async fn refresh_source(&self, id: &str) -> Result<IptvSourceSnapshot, IrisError> {
        self.ensure_snapshot_loaded(id)?;
        self.fetch_catalog(id.into(), None).await
    }

    async fn fetch_catalog(
        &self,
        id: String,
        config: Option<IptvSourceConfig>,
    ) -> Result<IptvSourceSnapshot, IrisError> {
        let (config, previous, request_id, token) = {
            let mut state = self.state.lock();
            let previous = state.sources.get(&id).cloned();
            let config = match (config, state.configs.get(&id)) {
                (Some(config), None) => config,
                (Some(_), Some(_)) => {
                    return Err(IrisError::invalid_input("Source already exists"));
                }
                (None, Some(config)) => config.clone(),
                (None, None) => return Err(unknown_source()),
            };
            state.seq += 1;
            let request_id = state.seq;
            let token = CancellationToken::new();
            cancel(&mut state.requests, &id);
            state.requests.insert(
                id.clone(),
                Request {
                    id: request_id,
                    cancel: token.clone(),
                },
            );
            (config, previous, request_id, token)
        };
        let result = self
            .download_catalog(config, previous.as_ref(), token)
            .await;
        let mut state = self.state.lock();
        complete(&mut state.requests, &id, request_id)?;
        let result = result.and_then(|mut saved| {
            // Settings may have changed while the playlist was downloading.
            if let Some(current) = state.configs.get(&id) {
                saved.config.epg_offset_hours = current.epg_offset_hours;
            }
            self.persistence.save_source(&saved)?;
            if previous
                .as_ref()
                .is_some_and(|old| epg_url(old) != epg_url(&saved))
            {
                state.guides.remove(&id);
                cancel(&mut state.guide_requests, &id);
            }
            let snapshot = saved.snapshot.clone();
            state.configs.insert(id.clone(), saved.config.clone());
            state.loaded_snapshots.insert(id.clone());
            state.sources.insert(id.clone(), saved);
            Ok(snapshot)
        });
        match &result {
            Ok(_) => {
                state.errors.remove(&id);
            }
            Err(error) => {
                state.errors.insert(id, error.clone());
            }
        }
        result
    }

    async fn download_catalog(
        &self,
        config: IptvSourceConfig,
        previous: Option<&SavedSource>,
        token: CancellationToken,
    ) -> Result<SavedSource, IrisError> {
        let mut request = HttpRequest::get(&config.playlist_url);
        request.max_body_bytes = Some(MAX_PLAYLIST_BYTES + 1);
        if let Some(tag) = previous.and_then(|saved| saved.snapshot.etag.as_ref()) {
            request.headers.insert("If-None-Match".into(), tag.clone());
        }
        let response = download(&*self.http, request, token).await?;
        let fetched_at_ms = self.clock.now_ms();
        if response.status == 304 {
            let mut saved = previous.cloned().ok_or_else(|| status_error(304))?;
            saved.snapshot.fetched_at_ms = saved.snapshot.fetched_at_ms.max(fetched_at_ms);
            return Ok(saved);
        }
        check_status(&response)?;
        if response.truncated || response.body.len() > MAX_PLAYLIST_BYTES {
            return Err(IrisError::invalid_input("Playlist is too large"));
        }
        let base = Url::parse(
            response
                .final_url
                .as_deref()
                .unwrap_or(&config.playlist_url),
        )
        .ok();
        let content = std::str::from_utf8(&response.body)
            .map_err(|_| IrisError::invalid_input("Playlist is not UTF-8"))?;
        let parsed = parse_with_base(content, &config.source_id, base.as_ref())?;
        let snapshot = IptvSourceSnapshot {
            source_id: config.source_id.clone(),
            revision: previous.map_or(1, |old| old.snapshot.revision + 1),
            fetched_at_ms,
            etag: response
                .headers
                .get("etag")
                .and_then(|header| header.to_str().ok())
                .map(str::to_owned),
            channels: parsed.channels,
            epg_urls: parsed.epg_urls,
        };
        Ok(SavedSource {
            config,
            snapshot,
            metadata: parsed.metadata,
        })
    }

    pub fn channel_metadata(&self, key: &IptvChannelKey) -> Option<ChannelMetadata> {
        self.ensure_snapshot_loaded(&key.source_id).ok()?;
        let state = self.state.lock();
        let saved = state.sources.get(&key.source_id)?;
        saved
            .snapshot
            .channels
            .iter()
            .find(|channel| &channel.key == key)?;
        saved.metadata.get(&key.channel_id).cloned()
    }
}

async fn download(
    http: &dyn HttpFetcher,
    mut request: HttpRequest,
    token: CancellationToken,
) -> Result<HttpResponse, IrisError> {
    request.resolved_url()?;
    let timeout = Duration::from_secs(10);
    request.timeout = Some(timeout);
    request.cancel = token.child_token();
    let _cancel_on_drop = request.cancel.clone().drop_guard();
    tokio::select! {
        biased;
        _ = token.cancelled() => Err(cancelled()),
        response = tokio::time::timeout(timeout, http.send(request)) => {
            response.map_err(|_| IrisError::new(ErrorCode::Timeout, "IPTV request timed out").retryable(true))?
        }
    }
}

#[derive(Default)]
pub struct ProgrammesInRange {
    pub current_next: ProgrammesOwned,
    pub programmes: Vec<EpgProgramme>,
    pub channel: Option<IptvChannel>,
    pub metadata: Option<ChannelMetadata>,
}

#[derive(Default)]
pub struct ProgrammesOwned {
    pub now: Option<EpgProgramme>,
    pub next: Option<EpgProgramme>,
}

fn epg_url(saved: &SavedSource) -> Option<&str> {
    saved
        .config
        .epg_url
        .as_deref()
        .filter(|url| !url.trim().is_empty())
        .or_else(|| saved.snapshot.epg_urls.first().map(String::as_str))
}

fn cancel(requests: &mut BTreeMap<String, Request>, id: &str) {
    if let Some(request) = requests.remove(id) {
        request.cancel.cancel();
    }
}

fn complete(
    requests: &mut BTreeMap<String, Request>,
    id: &str,
    request_id: u64,
) -> Result<(), IrisError> {
    if !requests
        .get(id)
        .is_some_and(|request| request.id == request_id)
    {
        return Err(cancelled());
    }
    requests.remove(id);
    Ok(())
}

fn cancelled() -> IrisError {
    IrisError::new(ErrorCode::Cancelled, "IPTV request superseded")
}
fn unknown_source() -> IrisError {
    IrisError::new(ErrorCode::NotConfigured, "Unknown IPTV source")
}
fn status_error(status: u16) -> IrisError {
    IrisError::new(
        if status >= 500 {
            ErrorCode::SiteUnavailable
        } else {
            ErrorCode::UpstreamRejected
        },
        format!("IPTV HTTP {status}"),
    )
    .retryable(status >= 500 || status == 429)
}
fn check_status(response: &HttpResponse) -> Result<(), IrisError> {
    if (200..300).contains(&response.status) {
        Ok(())
    } else {
        Err(status_error(response.status))
    }
}
