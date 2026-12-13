use std::sync::{
    Arc,
    atomic::{AtomicU64, Ordering},
};

use iris_iptv::{
    IptvPersistence, IptvService,
    service::{SavedChannel, SavedSource},
};
use iris_model::{
    Clock, ErrorCode, HttpFetcher, HttpRequest, HttpResponse, IptvChannelKey, IptvSourceConfig,
    IrisError, MediaFormatHint, PlaybackScene, SourcePlayResult,
};
use iris_store::IrisStore;
use serde_json::{Value, json};
use tokio::sync::RwLock;
use uuid::Uuid;

use crate::{IrisCore, error_value, field, unknown_method};

struct IptvStore(Arc<IrisStore>);

impl IptvPersistence for IptvStore {
    fn list_sources(&self) -> Result<Vec<SavedSource>, IrisError> {
        let mut sources = Vec::new();
        for config in self.0.list_iptv_sources()? {
            if let Some(snapshot) = self.0.get_iptv_source_snapshot(&config.source_id)? {
                let metadata = self
                    .0
                    .get_setting(&metadata_key(&config.source_id))?
                    .and_then(|raw| serde_json::from_str(&raw).ok())
                    .unwrap_or_default();
                sources.push(SavedSource {
                    config,
                    snapshot,
                    metadata,
                });
            }
        }
        Ok(sources)
    }

    fn save_source(&self, source: &SavedSource) -> Result<(), IrisError> {
        if !self
            .0
            .import_iptv_source(&source.config, &source.snapshot)?
        {
            self.0
                .replace_iptv_source_snapshot(&source.snapshot, source.config.updated_at_ms)?;
        }
        self.0.set_setting(
            &metadata_key(&source.config.source_id),
            &crate::encode(&source.metadata)?.to_string(),
        )
    }

    fn last_channel(&self) -> Result<Option<SavedChannel>, IrisError> {
        let Some(record) = self.0.get_iptv_last_channel()? else {
            return Ok(None);
        };
        let snapshot = self.0.get_iptv_source_snapshot(&record.key.source_id)?;
        let channel = snapshot.and_then(|snapshot| {
            snapshot
                .channels
                .into_iter()
                .find(|channel| channel.key == record.key)
        });
        Ok(Some(SavedChannel {
            tvg_id: channel
                .as_ref()
                .and_then(|channel| channel.epg_channel_id.clone()),
            name: channel.map(|channel| channel.name).unwrap_or_default(),
            record,
        }))
    }

    fn save_last_channel(&self, channel: &SavedChannel) -> Result<(), IrisError> {
        if !self.0.commit_iptv_last_channel(&channel.record)? {
            return Err(IrisError::new(
                ErrorCode::Cancelled,
                "IPTV channel selection was superseded",
            ));
        }
        Ok(())
    }
}

pub(crate) struct IptvServices {
    service: RwLock<IptvService>,
    persistence: Arc<IptvStore>,
    http: Arc<dyn HttpFetcher>,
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
        let persistence = Arc::new(IptvStore(store));
        if preview {
            for item in iris_iptv::fixtures::preview_sources() {
                persistence.save_source(&SavedSource {
                    config: item.config,
                    snapshot: item.snapshot,
                    metadata: Default::default(),
                })?;
            }
        }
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
        let service = self.iptv.service.read().await;
        match method {
            "iptv.list_sources" => Ok(json!({"sources":service.sources()})),
            "iptv.add_source" => {
                let config = IptvSourceConfig {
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
            "iptv.get_snapshot" => {
                Ok(json!({"snapshot":service.select_source(&field::<String>(params,"sourceId")?)}))
            }
            "iptv.get_last_channel" => Ok(json!({"record":self.store.get_iptv_last_channel()?})),
            "iptv.get_epg" | "iptv.query_epg" => {
                let key = channel_key(params)?;
                let at =
                    field::<Option<i64>>(params, "atMs")?.unwrap_or_else(|| self.clock.now_ms());
                let force = field::<Option<bool>>(params, "forceRefresh")?.unwrap_or(false);
                let refresh = service.refresh_epg_with_force(&key.source_id, force).await;
                let programmes = service.programmes_at(&key, at);
                if let Err(error) = refresh
                    && error.code != ErrorCode::NotConfigured
                    && (error.code == ErrorCode::Cancelled
                        || (programmes.now.is_none() && programmes.next.is_none()))
                {
                    return Err(error);
                }
                let can_catchup = service
                    .channel_metadata(&key)
                    .map(|metadata| metadata.catchup)
                    .zip(programmes.now.as_ref())
                    .is_some_and(|(catchup, programme)| {
                        iris_iptv::can_catchup_program(
                            &catchup,
                            true,
                            programme,
                            self.clock.now_ms(),
                        )
                    });
                let list: Vec<_> = programmes
                    .now
                    .iter()
                    .chain(programmes.next.iter())
                    .collect();
                Ok(
                    json!({"current":programmes.now,"next":programmes.next,"programmes":list,"canCatchup":can_catchup}),
                )
            }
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

    async fn select_iptv(
        &self,
        service: &IptvService,
        key: IptvChannelKey,
        index: usize,
    ) -> Result<Value, IrisError> {
        let scene_gen = self.next_playback_generation();
        self.stop_vod_at(None, Some(scene_gen)).await?;
        self.stop_live_at(None, Some(scene_gen)).await?;
        let mut active = self.iptv.active.lock().await;
        self.check_playback_generation(scene_gen)?;
        let channel = service
            .snapshot(&key.source_id)
            .and_then(|snapshot| {
                snapshot
                    .channels
                    .into_iter()
                    .find(|channel| channel.key == key)
            })
            .ok_or_else(|| IrisError::invalid_input("Unknown IPTV channel"))?;
        let line = channel
            .lines
            .get(index)
            .ok_or_else(|| IrisError::invalid_input("Unknown IPTV line"))?;
        let format = if line.url.contains(".m3u8") {
            MediaFormatHint::Hls
        } else {
            MediaFormatHint::Auto
        };
        let mut play = SourcePlayResult {
            parse: 0,
            url: line.url.clone(),
            format,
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
            play.format = MediaFormatHint::Hls;
        }
        self.check_playback_generation(scene_gen)?;
        let attempt = service.begin_playback(&key, Some(&line.line_id))?;
        let id = self.iptv.next_request.fetch_add(1, Ordering::Relaxed);
        let request = async {
            if let Some(old) = active.take()
                && let Some(proxy) = old.proxy
            {
                self.proxy.release_stream(&proxy).await?;
            }
            self.check_playback_generation(scene_gen)?;
            self.media_request(id, PlaybackScene::Iptv, key.channel_id.clone(), play)
                .await
        }
        .await;
        if !self.is_current_playback_generation(scene_gen) {
            service.fail_playback(attempt.request_id);
            if let Ok(request) = request
                && let Some(proxy) = request.proxy_task_id
            {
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
        self.store.remove_iptv_source(&id)?;
        self.store.delete_setting(&metadata_key(&id))?;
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
