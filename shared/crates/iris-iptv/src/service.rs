use std::{collections::BTreeMap, sync::Arc, time::Duration};

use iris_model::{
    CancellationToken, Clock, ErrorCode, HttpFetcher, HttpRequest, HttpResponse, IptvChannelKey,
    IptvLastChannelRecord, IptvSourceConfig, IptvSourceSnapshot, IrisError,
};
use parking_lot::Mutex;
use serde::{Deserialize, Serialize};
use url::Url;

mod selection;
pub use selection::{PlaybackAttempt, RestoreChannel};

use crate::{
    epg::{MAX_GUIDE_BYTES, Programmes, XmltvGuide, parse_guide_bytes},
    parser::{ChannelMetadata, parse_with_base},
};

const EPG_FRESH_TTL_MS: i64 = 30 * 60 * 1000;
const MAX_PLAYLIST_BYTES: usize = 8 * 1024 * 1024;

#[derive(Clone, Serialize, Deserialize)]
pub struct SavedSource {
    pub config: IptvSourceConfig,
    pub snapshot: IptvSourceSnapshot,
    #[serde(default)]
    pub metadata: BTreeMap<String, ChannelMetadata>,
}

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
}

struct Request {
    id: u64,
    cancel: CancellationToken,
}

struct CachedGuide {
    guide: XmltvGuide,
    url: String,
    fetched_at_ms: i64,
}

#[derive(Default)]
struct State {
    sources: BTreeMap<String, SavedSource>,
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
    state: Mutex<State>,
}

impl IptvService {
    pub fn new(
        http: Arc<dyn HttpFetcher>,
        clock: Arc<dyn Clock>,
        persistence: Arc<dyn IptvPersistence>,
    ) -> Result<Self, IrisError> {
        let sources = persistence
            .list_sources()?
            .into_iter()
            .map(|saved| (saved.config.source_id.clone(), saved))
            .collect();
        let last = persistence.last_channel()?;
        Ok(Self {
            http,
            clock,
            persistence,
            state: Mutex::new(State {
                sources,
                last,
                ..State::default()
            }),
        })
    }

    pub fn sources(&self) -> Vec<IptvSourceConfig> {
        self.state
            .lock()
            .sources
            .values()
            .map(|saved| saved.config.clone())
            .collect()
    }

    pub fn select_source(&self, id: &str) -> Option<IptvSourceSnapshot> {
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
        if config.source_id.trim().is_empty() || config.name.trim().is_empty() {
            return Err(IrisError::invalid_input("Source ID and name are required"));
        }
        self.fetch_catalog(config.source_id.clone(), Some(config))
            .await
    }

    pub async fn refresh_source(&self, id: &str) -> Result<IptvSourceSnapshot, IrisError> {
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
            let config = match (config, &previous) {
                (Some(config), None) => config,
                (Some(_), Some(_)) => {
                    return Err(IrisError::invalid_input("Source already exists"));
                }
                (None, Some(saved)) => saved.config.clone(),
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
        let result = result.and_then(|saved| {
            self.persistence.save_source(&saved)?;
            if previous
                .as_ref()
                .is_some_and(|old| epg_url(old) != epg_url(&saved))
            {
                if epg_url(&saved).is_none() {
                    state.guides.remove(&id);
                }
                cancel(&mut state.guide_requests, &id);
            }
            let snapshot = saved.snapshot.clone();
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
        let response = self.download(request, token).await?;
        let fetched_at_ms = self.clock.now_ms();
        if response.status == 304 {
            let mut saved = previous.cloned().ok_or_else(|| status_error(304))?;
            saved.snapshot.fetched_at_ms = fetched_at_ms;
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

    async fn download(
        &self,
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
            response = tokio::time::timeout(timeout, self.http.send(request)) => {
                response.map_err(|_| IrisError::new(ErrorCode::Timeout, "IPTV request timed out").retryable(true))?
            }
        }
    }

    pub async fn refresh_epg(&self, id: &str) -> Result<bool, IrisError> {
        self.refresh_epg_with_force(id, false).await
    }

    pub async fn refresh_epg_with_force(&self, id: &str, force: bool) -> Result<bool, IrisError> {
        let (url, revision, request_id, token) = {
            let mut state = self.state.lock();
            let saved = state.sources.get(id).ok_or_else(unknown_source)?;
            let url = epg_url(saved).ok_or_else(|| {
                IrisError::new(ErrorCode::NotConfigured, "No programme guide configured")
            })?;
            if !force
                && state.guides.get(id).is_some_and(|cached| {
                    let now_ms = self.clock.now_ms();
                    cached.url == url
                        && now_ms >= cached.fetched_at_ms
                        && now_ms.saturating_sub(cached.fetched_at_ms) < EPG_FRESH_TTL_MS
                })
            {
                return Ok(true);
            }
            let url = url.to_owned();
            let revision = saved.snapshot.revision;
            state.seq += 1;
            let id_number = state.seq;
            let token = CancellationToken::new();
            cancel(&mut state.guide_requests, id);
            state.guide_requests.insert(
                id.into(),
                Request {
                    id: id_number,
                    cancel: token.clone(),
                },
            );
            (url, revision, id_number, token)
        };
        let guide = self.download_guide(&url, token).await;
        let mut state = self.state.lock();
        complete(&mut state.guide_requests, id, request_id)?;
        if state.sources[id].snapshot.revision != revision {
            return Err(cancelled());
        }
        state.guides.insert(
            id.into(),
            CachedGuide {
                guide: guide?,
                url,
                fetched_at_ms: self.clock.now_ms(),
            },
        );
        Ok(true)
    }

    async fn download_guide(
        &self,
        url: &str,
        token: CancellationToken,
    ) -> Result<XmltvGuide, IrisError> {
        let mut request = HttpRequest::get(url);
        request.max_body_bytes = Some(MAX_GUIDE_BYTES + 1);
        let response = self.download(request, token).await?;
        check_status(&response)?;
        if response.truncated || response.body.len() > MAX_GUIDE_BYTES {
            return Err(IrisError::invalid_input("Guide is too large"));
        }
        let body = response.body;
        tokio::task::spawn_blocking(move || parse_guide_bytes(&body))
            .await
            .map_err(|error| {
                IrisError::new(
                    ErrorCode::Internal,
                    format!("XMLTV parsing failed: {error}"),
                )
            })?
    }

    pub fn channel_metadata(&self, key: &IptvChannelKey) -> Option<ChannelMetadata> {
        let state = self.state.lock();
        let saved = state.sources.get(&key.source_id)?;
        saved
            .snapshot
            .channels
            .iter()
            .find(|channel| &channel.key == key)?;
        saved.metadata.get(&key.channel_id).cloned()
    }

    pub fn programmes_at(&self, key: &IptvChannelKey, at_ms: i64) -> ProgrammesOwned {
        let state = self.state.lock();
        let result = (|| {
            let saved = state.sources.get(&key.source_id)?;
            let guide = &state.guides.get(&key.source_id)?.guide;
            let channels = &saved.snapshot.channels;
            let channel = channels.iter().find(|channel| &channel.key == key)?;
            let epg_id = guide.match_channel(channel, channels, &saved.metadata)?;
            Some(guide.programmes_at(epg_id, at_ms))
        })();
        let Programmes { now, next } = result.unwrap_or_default();
        ProgrammesOwned {
            now: now.cloned(),
            next: next.cloned(),
        }
    }
}

#[derive(Default)]
pub struct ProgrammesOwned {
    pub now: Option<iris_model::EpgProgramme>,
    pub next: Option<iris_model::EpgProgramme>,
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
