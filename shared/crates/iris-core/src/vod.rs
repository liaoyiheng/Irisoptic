mod events;
mod resolve;
mod resume;
#[cfg(test)]
mod resume_tests;
mod sniff;
pub(crate) use resolve::password_prompt;
#[cfg(test)]
mod file_choice_tests;
#[cfg(test)]
mod scene_gate_tests;
mod switch;

use std::{collections::VecDeque, sync::Arc, time::{Duration, Instant}};

use iris_media_proxy::StreamProxyServer;
use iris_model::{
    CancellationToken, ErrorCode, HistoryScope, HttpRequest, IrisError, MediaDetail, MediaKey,
    PlayLine, PlayRequest, PlaybackPhase, PlaybackScene, ShareResolveOutcome, SourcePlayResult,
    VodAttemptTarget, VodCheckpoint,
};
use iris_playback::{PlaybackInput, PlaybackSessionReducer, PlaybackTarget};
use iris_source_pack::{ActivePack, runtime::parse_play};
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use tokio::sync::Mutex;

use crate::{IrisCore, encode, field, sources::pack_required, unknown_method};

const DETAIL_CACHE_LIMIT: usize = 16;
const DETAIL_CACHE_TTL: Duration = Duration::from_secs(600);

#[derive(Clone, Deserialize, Serialize)]
#[serde(rename_all = "camelCase")]
pub(crate) struct VodTarget {
    #[serde(serialize_with = "iris_model::serialize_media_key")]
    pub(crate) media_key: MediaKey,
    pub(crate) line_key: String,
    line_name: String,
    pub(crate) episode_key: String,
    episode_name: String,
    pub(crate) episode_token: String,
    #[serde(default)]
    pub(crate) file_id: Option<String>,
    file_name: Option<String>,
    season_number: Option<u32>,
    episode_number: Option<u32>,
    catalog_key: Option<iris_model::CatalogKey>,
    #[serde(skip)]
    site_name: Option<String>,
    #[serde(skip)]
    pack_name: Option<String>,
    #[serde(skip)]
    from_history: bool,
    #[serde(skip)]
    refresh: Option<iris_media_proxy::ProxyRefreshCallback>,
    title: String,
    poster_url: Option<String>,
    history_scope: Option<HistoryScope>,
    pub(crate) start_position_ms: Option<u64>,
}

#[derive(Default)]
pub(crate) struct VodState {
    player: PlaybackSessionReducer,
    sniff: Option<sniff::Pending>,
    telemetry: Option<crate::torrent::Telemetry>,
    attempt: Option<VodAttempt>,
    selected: Option<VodTarget>,
    next: Option<VodTarget>,
    detail_cache: VecDeque<CachedDetail>,
    history_lookup: Option<CancellationToken>,
}

impl VodState {
    pub(crate) fn pan_context(&self) -> Option<(u64, CancellationToken, bool)> {
        let attempt = self.attempt.as_ref()?;
        Some((attempt.request_id, attempt.cancel.clone(), self.selected.as_ref()?.from_history))
    }
}

struct CachedDetail {
    media_key: MediaKey,
    config_id: String,
    detail: MediaDetail,
    share: Option<String>,
    cached_at: Instant,
}

struct VodAttempt {
    media_key: MediaKey,
    request_id: u64,
    load_token: Option<String>,
    initial_position_ms: u64,
    cancel: CancellationToken,
    proxy_task: Option<String>,
    seen_seq: Option<u64>,
    saved: Option<VodCheckpoint>,
    latest: Option<VodCheckpoint>,
}

// The engine's synchronous destructor cancels the session and closes its active cache.
// Stop the forwarding task first, without waiting on a runtime during destruction.
impl Drop for IrisCore {
    fn drop(&mut self) {
        if let Ok(mut state) = self.vod.try_lock() {
            state.telemetry.take();
        }
    }
}

impl IrisCore {
    pub(crate) async fn playback_call(
        &self,
        method: &str,
        params: &Value,
    ) -> Result<Value, IrisError> {
        match method {
            "playback.resume_history" => self.resume_history(field(params, "mediaKey")?).await,
            "playback.state" => encode(self.vod.lock().await.player.state()),
            "playback.sniff_result" => self.sniff_result(params).await,
            "playback.select" => self.resolve_with_password(field(params, "target")?, None, field::<Option<String>>(params,"sharePassword")?.as_deref()).await,
            "playback.engine_event" => {
                self.engine_event(
                    serde_json::from_value(params.clone())
                        .map_err(|_| IrisError::invalid_input("Invalid playback engine event"))?,
                )
                .await
            }
            "playback.stop" => {
                self.stop_playback(params).await?;
                Ok(json!({"state":self.vod.lock().await.player.state()}))
            }
            "playback.retry" => {
                let (target, epoch) = {
                    let state = self.vod.lock().await;
                    let player = state.player.state();
                    let retryable = matches!(
                        player.phase,
                        PlaybackPhase::Failed
                            | PlaybackPhase::Resolving
                            | PlaybackPhase::Connecting
                            | PlaybackPhase::Buffering
                            | PlaybackPhase::WaitingFirstFrame
                    );
                    (state.selected.clone().filter(|_| retryable), player.request_id)
                };
                match target {
                    Some(target) => self.resolve_episode_at(target, Some(epoch)).await,
                    None => Ok(json!({"state":self.vod.lock().await.player.state()})),
                }
            }
            "playback.line_switch" => self.line_switch(params).await,
            "playback.bind_thumb" => {
                let state = self.vod.lock().await;
                let Some(saved) = state
                    .attempt
                    .as_ref()
                    .and_then(|attempt| attempt.saved.as_ref())
                else {
                    return Ok(json!({"bound":false}));
                };
                let key = field::<MediaKey>(params, "mediaKey")?;
                let id = field::<String>(params, "checkpointId")?;
                let bound = saved.media_key == key
                    && saved.checkpoint_id == id
                    && self.store.bind_history_thumb_cas(
                        saved,
                        &field::<String>(params, "lineKey")?,
                        &field::<String>(params, "episodeKey")?,
                        &field::<String>(params, "thumbRef")?,
                        field(params, "thumbPositionMs")?,
                    )?;
                Ok(json!({"bound":bound}))
            }
            "playback.proxy_stats" => {
                let stats = self
                    .proxy
                    .get_stream_stats(&field::<String>(params, "taskId")?)
                    .await?;
                let mut result = stats.torrent.map_or_else(|| json!({}), |stats| json!(stats));
                result["upstreamMediaBytes"] = json!(stats.upstream_media_bytes);
                result["downloadBytesPerSec"] = json!(stats.download_bytes_per_sec);
                Ok(result)
            }
            _ => Err(unknown_method()),
        }
    }

    pub(crate) async fn vod_epoch(&self) -> u64 {
        let state = self.vod.lock().await;
        if state.selected.is_some() {
            state.player.state().request_id
        } else {
            0
        }
    }

    pub(crate) async fn stop_vod_if(&self, request_id: Option<u64>) -> Result<(), IrisError> {
        self.stop_vod_at(request_id, None).await
    }

    pub(crate) async fn stop_vod_at(
        &self,
        request_id: Option<u64>,
        generation: Option<u64>,
    ) -> Result<(), IrisError> {
        let mut state = self.vod.lock().await;
        if let Some(generation) = generation {
            self.check_playback_generation(generation)?;
        }
        if request_id.is_some_and(|id| id != state.player.state().request_id) {
            return Ok(());
        }
        self.release_vod(&mut state, true).await?;
        state.player.stop();
        state.selected = None;
        state.next = None;
        Ok(())
    }

    pub(crate) async fn clear_torrent(&self) -> Result<u64, IrisError> {
        let mut state = self.vod.lock().await;
        let engine = &self.torrent.engine;
        if state.telemetry.take().is_none() {
            return engine.clear_cache().await;
        }
        // Let clear_cache measure the active stream before cancellation removes its pieces.
        if !engine.is_active() && let Some(attempt) = &state.attempt {
            attempt.cancel.cancel();
        }
        let cleared = engine.clear_cache().await;
        self.release_vod(&mut state, true).await?;
        state.player.stop();
        state.selected = None;
        state.next = None;
        cleared
    }

    async fn release_vod(&self, state: &mut VodState, flush: bool) -> Result<(), IrisError> {
        state.sniff = None;
        if let Some(lookup) = state.history_lookup.take() {
            lookup.cancel();
        }
        if let Some(mut old) = state.attempt.take() {
            let torrent = state.telemetry.take().is_some();
            old.cancel.cancel();
            if torrent {
                self.torrent.engine.stop().await?;
            }
            if let Some(task) = old.proxy_task.take() {
                self.proxy.release_stream(&task).await?;
            }
            if flush
                && let Some(latest) = old.latest.take()
                && old
                    .saved
                    .as_ref()
                    .is_some_and(|saved| saved.seq < latest.seq)
            {
                if self.store.save_vod_checkpoint(&latest)? {
                    self.library_changed("watch_history");
                }
            }
            if let Some(token) = old.load_token {
                self.store.cancel_vod_attempt(&old.media_key, &token)?;
            }
        }
        Ok(())
    }

    #[cfg(test)]
    pub(crate) async fn resolve_episode(&self, target: VodTarget) -> Result<Value, IrisError> {
        self.resolve_episode_at(target, None).await
    }

    pub(crate) async fn resolve_episode_at(
        &self,
        target: VodTarget,
        expected_epoch: Option<u64>,
    ) -> Result<Value, IrisError> {
        self.resolve_with_password(target, expected_epoch, None).await
    }

    pub(crate) async fn resolve_with_password(
        &self, target: VodTarget, expected_epoch: Option<u64>, password: Option<&str>,
    ) -> Result<Value, IrisError> {
        let scene_gen = if let Some(epoch) = expected_epoch {
            let state = self.vod.lock().await;
            if state.selected.is_none() || state.player.state().request_id != epoch {
                return Err(cancelled());
            }
            self.next_playback_generation()
        } else {
            self.next_playback_generation()
        };
        self.resolve_generation(target, expected_epoch, password, scene_gen).await
    }

    async fn resolve_generation(
        &self, mut target: VodTarget, expected_epoch: Option<u64>, password: Option<&str>, scene_gen: u64,
    ) -> Result<Value, IrisError> {
        self.stop_iptv_at(None, Some(scene_gen)).await?;
        self.stop_live_at(None, Some(scene_gen)).await?;
        let (id, cancel) = self.select_vod(&mut target, expected_epoch, scene_gen).await?;
        let result = self.resolve_selected(&mut target, id, cancel.clone(), scene_gen, password).await;
        let result = match result {
            Err(e) if e.code == ErrorCode::SharePasswordRequired => Ok(password_prompt(
                &target.media_key, Some(&target), e.details.as_ref().and_then(|v| v["pan"].as_str()))),
            other => other,
        };
        let result = self.check_playback_generation(scene_gen).and(result);
        if let Err(error) = &result
            && !cancel.is_cancelled()
        {
            let mut state = self.vod.lock().await;
            if state.player.state().request_id == id {
                log_playback(id, state.attempt.as_ref().and_then(|a| a.proxy_task.as_deref()), error.as_wire_code());
                state.player.apply(PlaybackInput::Failed {
                    request_id: id,
                    error_code: error.code,
                });
                self.release_vod(&mut state, false).await?;
            }
        }
        result
    }

    async fn select_vod(
        &self,
        target: &mut VodTarget,
        expected_epoch: Option<u64>,
        scene_gen: u64,
    ) -> Result<(u64, CancellationToken), IrisError> {
        let mut state = self.vod.lock().await;
        self.check_playback_generation(scene_gen)?;
        if expected_epoch.is_some_and(|epoch| {
            state.selected.is_none() || state.player.state().request_id != epoch
        }) {
            return Err(cancelled());
        }
        self.release_vod(&mut state, true).await?;
        self.check_playback_generation(scene_gen)?;
        if target.start_position_ms.is_none() {
            target.start_position_ms = self.resume_position(target)?;
        }
        state.player.set_autoplay(self.auto_next()?);
        state.player.select(PlaybackTarget {
            scene: PlaybackScene::Vod,
            site_key: target.media_key.site_key.clone(),
            item_key: target.media_key.item_id.clone(),
            line_key: target.line_key.clone(),
            episode_key: Some(target.episode_key.clone()),
            next_episode_key: None,
        });
        let id = state.player.state().request_id;
        let cancel = CancellationToken::new();
        state.selected = Some(target.clone());
        state.next = None;
        state.attempt = Some(VodAttempt {
            media_key: target.media_key.clone(),
            request_id: id,
            load_token: None,
            initial_position_ms: target.start_position_ms.unwrap_or(0),
            cancel: cancel.clone(),
            proxy_task: None,
            seen_seq: None,
            saved: None,
            latest: None,
        });
        Ok((id, cancel))
    }

    fn resume_position(&self, target: &VodTarget) -> Result<Option<u64>, IrisError> {
        let record = self.store.get_watch_history(&target.media_key)?;
        Ok(record.and_then(|record| {
            (record.line_key == target.line_key && record.episode_key == target.episode_key)
                .then_some(record.position_ms)
        }))
    }

    pub(crate) async fn cache_vod_detail(&self, config_id: String, detail: MediaDetail, share: Option<String>) {
        let media_key = detail.card.media_key.clone();
        let mut state = self.vod.lock().await;
        let cache = &mut state.detail_cache;
        cache.retain(|entry| entry.cached_at.elapsed() < DETAIL_CACHE_TTL
            && (entry.media_key != media_key || entry.config_id != config_id));
        if cache.len() == DETAIL_CACHE_LIMIT {
            cache.pop_back();
        }
        cache.push_front(CachedDetail { media_key, config_id, detail, share, cached_at: Instant::now() });
    }

    async fn publish_play(
        &self,
        target: &VodTarget,
        id: u64,
        next: Option<VodTarget>,
        mut play: SourcePlayResult,
        scene_gen: u64,
        torrent: Option<iris_model::TorrentStreamSource>,
    ) -> Result<Value, IrisError> {
        let mut state = self.vod.lock().await;
        self.check_playback_generation(scene_gen)?;
        let attempt = state
            .attempt
            .as_mut()
            .filter(|attempt| attempt.request_id == id)
            .ok_or_else(cancelled)?;
        let mime = if let Some(stream) = torrent {
            let mime = stream.content_type();
            let task = self.proxy.register_torrent_stream(stream).await?;
            attempt.proxy_task = Some(task.task_id);
            play = crate::torrent::loopback_play(task.engine_uri, mime);
            Some(mime)
        } else {
            None
        };
        let mut result = json!({
            "streams": play.streams, "format":play.format,"needsProxy":play.needs_proxy
        });
        let pending = (play.parse == 1).then(|| sniff::Pending::new(scene_gen, play.needs_proxy));
        if pending.is_some() {
            result["status"] = json!("needsSniff");
            result["needsSniff"] = json!(true);
            result["needsParser"] = json!(true);
            result["outcome"] = json!("needsParser");
            result["parserUrl"] = json!(play.url);
            result["sniffUrl"] = json!(play.url);
            result["headers"] = json!(play.header);
        } else {
            let request = self.media_request_with(
                id, PlaybackScene::Vod, target.media_key.safe_storage_hash(), play,
                crate::media_delivery::MediaPolicy::Standard,
                |spec| self.proxy.register_stream_with_options(spec, iris_media_proxy::ProxyStreamOptions {
                    request_id: Some(id.to_string()),
                    refresh_callback: target.refresh.clone(),
                }),
            ).await?;
            attempt.proxy_task.clone_from(&request.proxy_task_id);
            result["outcome"] = json!("media");
            result["playRequest"] = encode(PlayRequest {
                media_key: Some(target.media_key.clone()),
                line_key: Some(target.line_key.clone()),
                episode_key: Some(target.episode_key.clone()),
                start_position_ms: target.start_position_ms.unwrap_or(0),
                ..request
            })?;
            if let Some(mime) = mime {
                result["playRequest"]["delivery"] = json!("LOOPBACK_PROXY");
                result["playRequest"]["mimeType"] = json!(mime);
            }
            for key in ["streams","format","needsProxy"] {
                result["playRequest"][key] = result[key].clone();
            }
        }
        self.check_playback_generation(scene_gen)?;
        log_playback(id, attempt.proxy_task.as_deref(), "ready");
        let load_token = self.store.begin_vod_attempt(&VodAttemptTarget {
            media_key: target.media_key.clone(),
            title: target.title.clone(),
            poster_url: target.poster_url.as_deref().map(clean_poster),
            site_name: target.site_name.clone(),
            pack_name: target.pack_name.clone(),
            file_id: target.file_id.clone(),
            file_name: target.file_name.clone(),
            season_number: target.season_number,
            episode_number: target.episode_number,
            catalog_key: target.catalog_key.clone(),
            line_key: target.line_key.clone(),
            line_name: target.line_name.clone(),
            episode_key: target.episode_key.clone(),
            episode_name: target.episode_name.clone(),
            history_scope: target.history_scope,
        })?;
        attempt.load_token = Some(load_token.clone());
        state.sniff = pending;
        state
            .player
            .set_next_episode(id, next.as_ref().map(|next| next.episode_key.clone()));
        state.next = next;
        result["loadToken"] = json!(load_token);
        result["state"] = json!(state.player.state());
        Ok(result)
    }
}

fn exact_episode(line: &PlayLine, target: &VodTarget) -> Option<usize> {
    line.episodes.iter().position(|episode| {
        episode.token == target.episode_token && episode.key == target.episode_key
    })
}

fn log_playback(id: u64, task: Option<&str>, event: &'static str) {
    match task.filter(|task| !task.trim().is_empty()) {
        Some(task) => eprintln!("vod req={id} task={} {event}", iris_model::proxy_task_alias(task)),
        None => eprintln!("vod req={id} {event}"),
    }
}

fn clean_poster(value: &str) -> String {
    iris_net::redact_url_secrets(value)
}

pub(crate) fn cancelled() -> IrisError {
    IrisError::new(ErrorCode::Cancelled, "Playback was replaced")
}

pub(crate) type SharedVod = Arc<Mutex<VodState>>;
pub(crate) type SharedProxy = Arc<StreamProxyServer>;
