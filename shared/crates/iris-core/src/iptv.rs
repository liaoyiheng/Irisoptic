use std::sync::{
    Arc,
    atomic::{AtomicU64, Ordering},
};

use iris_iptv::{
    EpgCacheEntry, IptvCatalogSnapshot, IptvPersistence, IptvService, PersistedEpgCache,
    service::{SavedChannel, SavedSource},
};
use iris_model::{
    Clock, EpgProgramme, ErrorCode, HttpFetcher, HttpRequest, HttpResponse, IptvChannelKey,
    IptvSourceConfig, IrisError, PlaybackScene, SourcePlayResult,
};
use iris_store::{CatalogCacheLookup, IrisStore};
use serde_json::{Value, json};
use tokio::sync::RwLock;
use uuid::Uuid;

use crate::{IrisCore, error_value, field, unknown_method};

mod guide;
mod persistence;
mod local;
use local::{IptvHttp, LOCAL_PLAYLIST_PREFIX, MAX_PLAYLIST_BYTES, PendingImport, read_playlist};

const EPG_SOFT_TTL_MS: i64 = 30 * 60 * 1000;
const EPG_HARD_TTL_MS: i64 = 24 * 60 * 60 * 1000;

struct IptvStore {
    clock: Arc<dyn Clock>,
    store: Arc<IrisStore>,
    epg_writes: parking_lot::Mutex<()>,
}

impl IptvStore {
    fn read_saved_source(&self, config: IptvSourceConfig) -> Result<Option<SavedSource>, IrisError> {
        let Some(snapshot) = self.store.load_iptv_snapshot(&config.source_id)? else {
            return Ok(None);
        };
        let metadata = self
            .store
            .get_setting(&metadata_key(&config.source_id))?
            .and_then(|raw| serde_json::from_str(&raw).ok())
            .unwrap_or_default();
        Ok(Some(SavedSource { config, snapshot, metadata }))
    }

    fn remove_source(&self, source_id: &str) -> Result<(), IrisError> {
        let _guard = self.epg_writes.lock();
        self.store.delete_catalog_cache_prefix(&epg_cache_prefix(source_id))?;
        self.store.remove_iptv_source(source_id)?;
        self.store.delete_setting(&metadata_key(source_id))?;
        Ok(())
    }
}

pub(crate) struct IptvServices {
    service: RwLock<IptvService>,
    persistence: Arc<IptvStore>,
    http: Arc<IptvHttp>,
    clock: Arc<dyn Clock>,
    active: tokio::sync::Mutex<Option<IptvAttempt>>,
    next_request: AtomicU64,
}

struct IptvAttempt {
    id: u64,
    service_id: u64,
    key: IptvChannelKey,
    line_index: usize,
    proxy: Option<String>,
}

impl IptvServices {
    pub(crate) fn new(
        store: Arc<IrisStore>,
        http: Arc<dyn HttpFetcher>,
        clock: Arc<dyn Clock>,
        preview: bool,
    ) -> Result<Self, IrisError> {
        let persistence = Arc::new(IptvStore { store, clock: clock.clone(), epg_writes: Default::default() });
        if preview {
            for item in iris_iptv::fixtures::preview_sources() {
                persistence.save_source(&SavedSource {
                    config: item.config,
                    snapshot: item.snapshot,
                    metadata: Default::default(),
                })?;
            }
        }
        let http = Arc::new(IptvHttp { upstream: http, imports: Default::default() });
        let service = IptvService::new(http.clone(), clock.clone(), persistence.clone())?;
        Ok(Self {
            service: RwLock::new(service),
            persistence,
            http,
            clock,
            active: Default::default(),
            next_request: AtomicU64::new(1 << 52),
        })
    }
}

impl IrisCore {
    pub(crate) async fn iptv_call(&self, method: &str, params: &Value) -> Result<Value, IrisError> {
        if method == "iptv.remove_source" {
            return self.remove_iptv(field(params, "sourceId")?).await;
        }
        if method == "iptv.import_local" {
            return self.import_local_iptv(params).await;
        }
        let service = self.iptv.service.read().await;
        match method {
            "iptv.list_sources" => Ok(json!({"sources":service.sources()})),
            "iptv.add_source" => {
                let config = IptvSourceConfig {
                    epg_offset_hours: 0,
                    source_id: Uuid::new_v4().to_string(),
                    name: field(params, "name")?,
                    playlist_url: field(params, "url")?,
                    epg_url: field(params, "epgUrl")?,
                    enabled: true,
                    updated_at_ms: self.clock.now_ms(),
                };
                let snapshot = service.add_source(config.clone()).await?;
                Ok(json!({"source":config,"snapshot":snapshot}))
            }
            "iptv.refresh_source" => {
                let id = field::<String>(params, "sourceId")?;
                if service.sources().iter().any(|source| source.source_id == id && source.playlist_url.starts_with(LOCAL_PLAYLIST_PREFIX)) {
                    let snapshot = service.snapshot(&id);
                    return Ok(json!({"snapshot":snapshot,"refreshed":false}));
                }
                match service.refresh_source(&id).await {
                    Ok(snapshot) => Ok(json!({"snapshot":snapshot,"refreshed":true})),
                    Err(error) => match service.snapshot(&id) {
                        Some(snapshot) => Ok(
                            json!({"snapshot":snapshot,"refreshed":false,"error":error_value(error)}),
                        ),
                        None => Err(error),
                    },
                }
            }
            "iptv.get_snapshot" | "iptv.set_epg_offset" | "iptv.list_channel_mappings"
            | "iptv.set_channel_mapping" | "iptv.delete_channel_mapping" => guide::guide_call(&service,method,params),
            "iptv.get_last_channel" => Ok(json!({"record":self.store.get_iptv_last_channel()?})),
            "iptv.get_epg" | "iptv.query_epg" | "iptv.epg_range" => self.iptv_epg(&service, params).await,
            "iptv.select_channel" => {
                self.select_iptv(&service, channel_key(params)?, field(params, "lineIndex")?)
                    .await
            }
            "iptv.confirm_first_frame" => {
                let id = field::<u64>(params, "requestId")?;
                let key = channel_key(params)?;
                let line_index = field::<usize>(params, "lineIndex")?;
                let active = self.iptv.active.lock().await;
                let committed = match active.as_ref().filter(|attempt| {
                    attempt.id == id && attempt.key == key && attempt.line_index == line_index
                }) {
                    Some(attempt) => service.confirm_first_frame(attempt.service_id)?,
                    None => false,
                };
                Ok(json!({"committed":committed}))
            }
            _ => Err(unknown_method()),
        }
    }

    async fn iptv_epg(&self, service: &IptvService, params: &Value) -> Result<Value, IrisError> {
        let key = channel_key(params)?;
        let at = field::<Option<i64>>(params, "atMs")?.unwrap_or_else(|| self.clock.now_ms());
        let force = field::<Option<bool>>(params, "forceRefresh")?.unwrap_or(false);
        let start = field::<Option<i64>>(params, "startAtMs")?;
        let end = field::<Option<i64>>(params, "endAtMs")?;
        if start.is_some() != end.is_some() {
            return Err(IrisError::invalid_input("startAtMs and endAtMs must be supplied together"));
        }
        let default_days = field::<Option<u32>>(params, "days")?.unwrap_or(7).clamp(1, 31);
        let start_at = start.unwrap_or(at);
        let end_at = end.unwrap_or_else(|| start_at.saturating_add(i64::from(default_days) * 86_400_000));
        if end_at <= start_at || end_at.saturating_sub(start_at) > 31 * 86_400_000 {
            return Err(IrisError::invalid_input("Invalid IPTV EPG time range"));
        }
        let refresh = service.refresh_epg_with_force(&key.source_id, force).await;
        let range = service.programmes_in_range_at(&key, start_at, end_at, at);
        let current_next = range.current_next;
        if let Err(error) = refresh
            && error.code != ErrorCode::NotConfigured
            && (error.code == ErrorCode::Cancelled
                || (current_next.now.is_none() && current_next.next.is_none()))
        {
            return Err(error);
        }
        let now_ms = self.clock.now_ms();
        let format_programme = |programme: &EpgProgramme| {
            programme_value(programme, range.metadata.as_ref(), range.channel.as_ref(), now_ms)
        };
        let programmes: Vec<_> = range.programmes.iter().map(format_programme).collect();
        let now = current_next.now.as_ref().map(format_programme);
        let next = current_next.next.as_ref().map(format_programme);
        Ok(json!({"now":now,"next":next,"current":current_next.now,"programmes":programmes,"canCatchup":now.as_ref().is_some_and(|entry| entry["canCatchup"] == true)}))
    }

    async fn import_local_iptv(&self, params: &Value) -> Result<Value, IrisError> {
        let name = field::<String>(params, "name")?;
        if name.trim().is_empty() {
            return Err(IrisError::invalid_input("IPTV source name is required"));
        }
        let content = field::<Option<String>>(params, "content")?;
        let path = field::<Option<String>>(params, "path")?;
        let content = match (content, path) {
            (Some(_), Some(_)) => return Err(IrisError::invalid_input("Provide either content or path, not both")),
            (Some(content), None) => content,
            (None, Some(path)) => tokio::task::spawn_blocking(move || read_playlist(path))
                .await
                .map_err(|_| IrisError::new(ErrorCode::Internal, "Cannot read local IPTV playlist"))??,
            (None, None) => return Err(IrisError::invalid_input("IPTV import requires content or path")),
        };
        if content.len() > MAX_PLAYLIST_BYTES { return Err(IrisError::invalid_input("Local IPTV playlist is too large")); }
        if iris_iptv::classify_playlist_source(&content) == iris_iptv::PlaylistSourceKind::SingleHlsStream {
            return Err(IrisError::invalid_input("这是单路 HLS 媒体流，不能作为频道清单导入"));
        }
        let source_id = Uuid::new_v4().to_string();
        let config = IptvSourceConfig {
            epg_offset_hours: 0,
            playlist_url: format!("{LOCAL_PLAYLIST_PREFIX}{source_id}"),
            source_id,
            name,
            epg_url: field(params, "epgUrl")?,
            enabled: true,
            updated_at_ms: self.clock.now_ms(),
        };
        let service = self.iptv.service.read().await;
        self.iptv.http.imports.lock().insert(config.playlist_url.clone(), content);
        let _pending = PendingImport { http: &self.iptv.http, url: &config.playlist_url };
        let snapshot = service.add_source(config.clone()).await?;
        Ok(json!({"source":config,"snapshot":snapshot,"imported":true}))
    }

    async fn select_iptv(&self, service: &IptvService, key: IptvChannelKey, index: usize) -> Result<Value, IrisError> {
        let scene_gen = self.next_playback_generation();
        self.stop_vod_at(None, Some(scene_gen)).await?;
        self.stop_live_at(None, Some(scene_gen)).await?;
        let mut active = self.iptv.active.lock().await;
        self.check_playback_generation(scene_gen)?;
        let channel = service
            .snapshot(&key.source_id)
            .and_then(|snapshot| snapshot.channels.into_iter().find(|channel| channel.key == key))
            .ok_or_else(|| IrisError::invalid_input("Unknown IPTV channel"))?;
        let line = channel
            .lines
            .get(index)
            .ok_or_else(|| IrisError::invalid_input("Unknown IPTV line"))?;
        let mut play = SourcePlayResult {
            needs_proxy: false,
            parse: 0,
            url: line.url.clone(),
            format: None,
            header: line.headers.clone(),
            streams: Vec::new(),
        };
        if self.preview.is_some()
            && url::Url::parse(&play.url).is_ok_and(|url| {
                url.host_str()
                    .is_some_and(|host| host.ends_with(".invalid"))
            })
        {
            play.url = self
                .fixture_media
                .url("https://media.example.invalid/ep1.m3u8")
                .await?;
            play.format = Some("hls".into());
        }
        self.check_playback_generation(scene_gen)?;
        let attempt = service.begin_playback(&key, Some(&line.line_id))?;
        let id = self.iptv.next_request.fetch_add(1, Ordering::Relaxed);
        let request = async {
            if let Some(proxy) = active.take().and_then(|old| old.proxy) {
                self.proxy.release_stream(&proxy).await?;
            }
            self.check_playback_generation(scene_gen)?;
            self.media_request(id, PlaybackScene::Iptv, key.channel_id.clone(), play)
                .await
        }
        .await;
        if !self.is_current_playback_generation(scene_gen) {
            service.fail_playback(attempt.request_id);
            if let Some(proxy) = request.ok().and_then(|request| request.proxy_task_id) {
                self.proxy.release_stream(&proxy).await?;
            }
            return Err(crate::vod::cancelled());
        }
        let request = match request {
            Ok(request) => request,
            Err(error) => {
                service.fail_playback(attempt.request_id);
                return Err(error);
            }
        };
        *active = Some(IptvAttempt {
            id,
            service_id: attempt.request_id,
            key,
            line_index: index,
            proxy: request.proxy_task_id.clone(),
        });
        Ok(json!({"playRequest":request,"channel":channel}))
    }

    pub(crate) async fn stop_iptv(&self, request_id: Option<u64>) -> Result<(), IrisError> {
        self.stop_iptv_at(request_id, None).await
    }

    pub(crate) async fn stop_iptv_at(
        &self,
        request_id: Option<u64>,
        scene_gen: Option<u64>,
    ) -> Result<(), IrisError> {
        let service = self.iptv.service.read().await;
        let mut active = self.iptv.active.lock().await;
        if let Some(scene_gen) = scene_gen {
            self.check_playback_generation(scene_gen)?;
        }
        if active
            .as_ref()
            .is_some_and(|attempt| request_id.is_none_or(|id| id == attempt.id))
            && let Some(attempt) = active.take()
        {
            service.fail_playback(attempt.service_id);
            if let Some(task) = attempt.proxy {
                self.proxy.release_stream(&task).await?;
            }
        }
        Ok(())
    }

    async fn remove_iptv(&self, id: String) -> Result<Value, IrisError> {
        let mut service = self.iptv.service.write().await;
        let mut active = self.iptv.active.lock().await;
        self.iptv.persistence.remove_source(&id)?;
        *service = IptvService::new(
            self.iptv.http.clone(),
            self.iptv.clock.clone(),
            self.iptv.persistence.clone(),
        )?;
        if let Some(old) = active.take()
            && let Some(proxy) = old.proxy
        {
            self.proxy.release_stream(&proxy).await?;
        }
        Ok(json!({"removed":true}))
    }
}

fn programme_value(programme: &EpgProgramme, metadata: Option<&iris_iptv::parser::ChannelMetadata>, channel: Option<&iris_model::IptvChannel>, now_ms: i64) -> Value {
    let catchup_url = metadata.zip(channel).and_then(|(metadata, channel)| {
        iris_iptv::build_catchup_url(channel, programme, metadata, now_ms.div_euclid(1000))
    });
    json!({"channelId":programme.channel_id,"title":programme.title,"startAtMs":programme.start_at_ms,"endAtMs":programme.end_at_ms,"description":programme.description,"canCatchup":catchup_url.is_some(),"catchupUrl":catchup_url})
}

fn channel_key(params: &Value) -> Result<IptvChannelKey, IrisError> {
    Ok(IptvChannelKey {
        source_id: field(params, "sourceId")?,
        group_name: field(params, "groupName")?,
        channel_id: field(params, "channelId")?,
    })
}

fn metadata_key(id: &str) -> String {
    format!("internal.iptv.metadata.{id}")
}

fn epg_cache_prefix(source_id: &str) -> String {
    format!("iptv:epg:{source_id}:")
}

fn epg_cache_key(source_id: &str, epg_url: &str) -> String {
    format!("{}{epg_url}", epg_cache_prefix(source_id))
}

#[cfg(test)]
#[path = "iptv_tests.rs"]
mod tests;

#[cfg(test)]
#[path = "iptv_live_perf_tests.rs"]
mod perf_tests;

pub(crate) struct PreviewHttp;

#[async_trait::async_trait]
impl HttpFetcher for PreviewHttp {
    async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
        let url = request.resolved_url()?;
        let response = match (url.host_str(), url.path()) {
            (Some("example.invalid"), "/demo") => HttpResponse::new(
                200,
                include_str!("../../../../docs/rebuild/fixtures/sample_iptv.m3u"),
            ),
            (Some("example.invalid"), "/regional") => HttpResponse::new(503, Vec::new()),
            _ => HttpResponse::new(404, Vec::new()),
        };
        Ok(response)
    }
}
