mod events;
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
use iris_source_pack::{ActivePack, PanScope, runtime::parse_play};
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use tokio::sync::Mutex;

use crate::{IrisCore, encode, field, sources::pack_required, unknown_method};

const DETAIL_CACHE_LIMIT: usize = 16;
const DETAIL_CACHE_TTL: Duration = Duration::from_secs(600);

#[derive(Clone, Deserialize, Serialize)]
#[serde(rename_all = "camelCase")]
pub(crate) struct VodTarget {
    pub(crate) media_key: MediaKey,
    pub(crate) line_key: String,
    line_name: String,
    pub(crate) episode_key: String,
    episode_name: String,
    pub(crate) episode_token: String,
    #[serde(default)]
    pub(crate) file_id: Option<String>,
    title: String,
    poster_url: Option<String>,
    history_scope: Option<HistoryScope>,
    pub(crate) start_position_ms: Option<u64>,
}

#[derive(Default)]
pub(crate) struct VodState {
    player: PlaybackSessionReducer,
    attempt: Option<VodAttempt>,
    selected: Option<VodTarget>,
    next: Option<VodTarget>,
    detail_cache: VecDeque<CachedDetail>,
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

impl IrisCore {
    pub(crate) async fn playback_call(
        &self,
        method: &str,
        params: &Value,
    ) -> Result<Value, IrisError> {
        match method {
            "playback.state" => encode(self.vod.lock().await.player.state()),
            "playback.select" => self.resolve_episode(field(params, "target")?).await,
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
                    (
                        state
                            .selected
                            .clone()
                            .filter(|_| state.player.state().phase == PlaybackPhase::Failed),
                        state.player.state().request_id,
                    )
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
                Ok(
                    json!({"upstreamMediaBytes":stats.upstream_media_bytes,"downloadBytesPerSec":stats.download_bytes_per_sec}),
                )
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

    async fn release_vod(&self, state: &mut VodState, flush: bool) -> Result<(), IrisError> {
        if let Some(mut old) = state.attempt.take() {
            old.cancel.cancel();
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
                self.store.save_vod_checkpoint(&latest)?;
            }
            if let Some(token) = old.load_token {
                self.store.cancel_vod_attempt(&old.media_key, &token)?;
            }
        }
        Ok(())
    }

    pub(crate) async fn resolve_episode(&self, target: VodTarget) -> Result<Value, IrisError> {
        self.resolve_episode_at(target, None).await
    }

    pub(crate) async fn resolve_episode_at(
        &self,
        mut target: VodTarget,
        expected_epoch: Option<u64>,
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
        self.stop_iptv_at(None, Some(scene_gen)).await?;
        self.stop_live_at(None, Some(scene_gen)).await?;
        let (id, cancel) = self.select_vod(&mut target, expected_epoch, scene_gen).await?;
        let result = self.resolve_selected(&target, id, cancel.clone(), scene_gen).await;
        let result = self.check_playback_generation(scene_gen).and(result);
        if let Err(error) = &result
            && !cancel.is_cancelled()
        {
            let mut state = self.vod.lock().await;
            if state.player.state().request_id == id {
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

    async fn selected_detail(&self, target: &VodTarget, cancel: CancellationToken) -> Result<(Arc<ActivePack>, MediaDetail, Option<String>), IrisError> {
        let pack = self.packs.active().await?.ok_or_else(pack_required)?;
        let cached = self.vod.lock().await.detail_cache.iter().find(|entry| {
            entry.media_key == target.media_key && entry.config_id == pack.identity.config_id
                && entry.cached_at.elapsed() < DETAIL_CACHE_TTL
                && entry.detail.lines.iter().any(|line| line.key == target.line_key && exact_episode(line, target).is_some())
        }).map(|entry| (entry.detail.clone(), entry.share.clone()));
        if let Some((detail, share)) = cached
            && self.pack_sites(&pack)?.iter().any(|site| site.key == target.media_key.site_key
                && site.iris_meta.enabled && site.capabilities.detail != Some(false))
        {
            return Ok((pack, detail, share));
        }
        let (pack, detail, share) = self.vod_detail(&target.media_key, cancel.clone()).await?;
        if cancel.is_cancelled() {
            return Err(cancelled());
        }
        self.cache_vod_detail(pack.identity.config_id.clone(), detail.clone(), share.clone()).await;
        Ok((pack, detail, share))
    }

    async fn resolve_selected(
        &self,
        target: &VodTarget,
        id: u64,
        cancel: CancellationToken,
        scene_gen: u64,
    ) -> Result<Value, IrisError> {
        let (pack, detail, share) = self.selected_detail(target, cancel.clone()).await?;
        let line = detail.lines.iter().find(|line| line.key == target.line_key)
            .ok_or_else(|| IrisError::invalid_input("Unknown playback line"))?;
        let episode = exact_episode(line, target)
            .or_else(|| line.episodes.iter().position(|episode| episode.key == target.episode_key))
            .or_else(|| line.episodes.iter().position(|episode| episode.name == target.episode_name))
            .ok_or_else(|| IrisError::invalid_input("Unknown playback episode"))?;
        let episode_token = &line.episodes[episode].token;
        let next = line.episodes.get(episode + 1).map(|episode| VodTarget {
            episode_key: episode.key.clone(),
            episode_name: episode.name.clone(),
            episode_token: episode.token.clone(),
            file_id: None,
            start_position_ms: Some(0),
            ..target.clone()
        });
        if share.is_none() && let Some(detected) = iris_pan::detect_share(&target.episode_token) {
            let outcome = self.pan.engine.resolve_share(
                detected.pan_id, &target.episode_token, target.file_id.as_deref(), None, cancel.clone(),
            ).await;
            if cancel.is_cancelled() || !self.is_current_playback_generation(scene_gen) {
                return Err(cancelled());
            }
            return match outcome {
                ShareResolveOutcome::Media { play } => self.publish_play(target, id, next, play, scene_gen).await,
                outcome => self.pan_play_outcome(encode(outcome)?, target, id).await,
            };
        }
        let scope = share.and_then(|url| {
            iris_pan::detect_share(&url).map(|share| PanScope {
                pan: share.pan_id,
                share_url: url,
                file_id: target
                    .file_id
                    .clone()
                    .filter(|id| !id.trim().is_empty())
                    .or_else(|| Some(episode_token.clone())),
            })
        });
        // Share packs may forward the play argument as the file ID in irisHost.pan.resolveShare.
        let play_token = scope
            .as_ref()
            .and_then(|scope| scope.file_id.clone())
            .unwrap_or_else(|| episode_token.clone());
        let mut raw = pack
            .runtime
            .play(
                &target.media_key.site_key,
                &target.line_key,
                &play_token,
                scope,
                cancel.clone(),
            )
            .await?;
        self.check_playback_generation(scene_gen)?;
        match raw["kind"].as_str() {
            Some("media") => raw = raw["play"].take(),
            _ if raw.get("kind").is_some() => return self.pan_play_outcome(raw, target, id).await,
            _ => (),
        }
        if let Some(outcome) = crate::pan_host::empty_play_outcome(
            self.pan.engine.credentials(),
            &raw,
            &format!("{} {}", target.line_name, target.line_key),
        ) {
            return self.pan_play_outcome(outcome?, target, id).await;
        }
        let mut play = parse_play(raw)?;
        if play.parse != 0 {
            let state = self.vod.lock().await;
            if state.player.state().request_id != id || cancel.is_cancelled() {
                return Err(cancelled());
            }
            return Ok(
                json!({"outcome":"needsParser","parserUrl":play.url,"state":state.player.state()}),
            );
        }
        if self.preview.is_some()
            && HttpRequest::get(&play.url).resolved_url()?.host_str()
                == Some("media.example.invalid")
        {
            play.url = self.fixture_media.url(&play.url).await?;
        }
        self.publish_play(target, id, next, play, scene_gen).await
    }

    async fn publish_play(
        &self,
        target: &VodTarget,
        id: u64,
        next: Option<VodTarget>,
        play: SourcePlayResult,
        scene_gen: u64,
    ) -> Result<Value, IrisError> {
        let mut state = self.vod.lock().await;
        self.check_playback_generation(scene_gen)?;
        let attempt = state
            .attempt
            .as_mut()
            .filter(|attempt| attempt.request_id == id)
            .ok_or_else(cancelled)?;
        let request = self
            .media_request(
                id,
                PlaybackScene::Vod,
                target.media_key.safe_storage_hash(),
                play,
            )
            .await?;
        attempt.proxy_task.clone_from(&request.proxy_task_id);
        self.check_playback_generation(scene_gen)?;
        let load_token = self.store.begin_vod_attempt(&VodAttemptTarget {
            media_key: target.media_key.clone(),
            title: target.title.clone(),
            poster_url: target.poster_url.as_deref().map(clean_poster),
            site_name: None,
            pack_name: None,
            line_key: target.line_key.clone(),
            line_name: target.line_name.clone(),
            episode_key: target.episode_key.clone(),
            episode_name: target.episode_name.clone(),
            history_scope: target.history_scope,
        })?;
        attempt.load_token = Some(load_token.clone());
        state
            .player
            .set_next_episode(id, next.as_ref().map(|next| next.episode_key.clone()));
        state.next = next;
        let request = PlayRequest {
            media_key: Some(target.media_key.clone()),
            line_key: Some(target.line_key.clone()),
            episode_key: Some(target.episode_key.clone()),
            start_position_ms: target.start_position_ms.unwrap_or(0),
            ..request
        };
        Ok(
            json!({"outcome":"media","playRequest":request,"loadToken":load_token,"state":state.player.state()}),
        )
    }
}

fn exact_episode(line: &PlayLine, target: &VodTarget) -> Option<usize> {
    line.episodes.iter().position(|episode| {
        episode.token == target.episode_token && episode.key == target.episode_key
    })
}

fn clean_poster(value: &str) -> String {
    iris_net::redact_url_secrets(value)
}

pub(crate) fn cancelled() -> IrisError {
    IrisError::new(ErrorCode::Cancelled, "Playback was replaced")
}

pub(crate) type SharedVod = Mutex<VodState>;
pub(crate) type SharedProxy = Arc<StreamProxyServer>;
