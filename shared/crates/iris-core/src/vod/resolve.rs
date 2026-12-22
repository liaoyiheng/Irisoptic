use super::*;
use crate::torrent::{Selection, explicit_input};

pub(crate) fn password_prompt(key: &MediaKey, target: Option<&VodTarget>, pan: Option<&str>) -> Value {
    let mut requirement = json!({"action":"detail","siteKey":key.site_key,"itemId":key.item_id,
        "pan":pan,"message":"该分享链接需要提取码，请输入后重试"});
    if let Some(target) = target {
        requirement["action"] = json!("play");
        requirement["flag"] = json!(target.line_key);
        requirement["episodeToken"] = json!(target.episode_token);
    }
    json!({"status":"sharePasswordRequired","sharePasswordRequirement":requirement})
}

impl IrisCore {
    async fn selected_detail(
        &self,
        target: &VodTarget,
        password: Option<&str>,
        cancel: CancellationToken,
    ) -> Result<(Arc<ActivePack>, MediaDetail, Option<String>), IrisError> {
        let pack = self.packs.active().await?.ok_or_else(pack_required)?;
        let cached = self
            .vod
            .lock()
            .await
            .detail_cache
            .iter()
            .find(|entry| {
                entry.media_key == target.media_key
                    && entry.config_id == pack.identity.config_id
                    && entry.cached_at.elapsed() < DETAIL_CACHE_TTL
                    && entry
                        .detail
                        .lines
                        .iter()
                        .any(|line| line.key == target.line_key && exact_episode(line, target).is_some())
            })
            .map(|entry| (entry.detail.clone(), entry.share.clone()));
        if let Some((detail, share)) = cached
            && self.pack_sites(&pack)?.iter().any(|site| {
                site.key == target.media_key.site_key
                    && site.iris_meta.enabled
                    && site.capabilities.detail != Some(false)
            })
        {
            return Ok((pack, detail, share));
        }
        let (pack, detail, share) = self.vod_detail(&target.media_key, password, cancel.clone()).await?;
        if cancel.is_cancelled() {
            return Err(cancelled());
        }
        self.cache_vod_detail(pack.identity.config_id.clone(), detail.clone(), share.clone())
            .await;
        Ok((pack, detail, share))
    }

    pub(super) async fn resolve_selected(
        &self,
        target: &mut VodTarget,
        id: u64,
        cancel: CancellationToken,
        scene_gen: u64,
        password: Option<&str>,
    ) -> Result<Value, IrisError> {
        let (pack, detail, share) = self.selected_detail(target, password, cancel.clone()).await?;
        target.site_name.clone_from(&detail.card.site_name);
        target.pack_name.clone_from(&detail.card.pack_name);
        let (episode_token, next) = episode_selection(&detail, target)?;
        if let Some(episode) = detail.lines.iter().find(|line| line.key == target.line_key)
            .and_then(|line| line.episodes.iter().find(|episode| episode.token == episode_token))
        {
            target.season_number = episode.season_number.or(target.season_number);
            target.episode_number = episode.episode_number.or(target.episode_number);
        }
        if let Some(input) = explicit_input(episode_token, None) {
            let play = parse_play(json!({"url":input}))?;
            return self.resolve_media(target, id, next, play, scene_gen, cancel).await;
        }
        if detail.pan.as_deref() != Some("direct")
            && share.is_none()
            && let Some(detected) = iris_pan::detect_share(episode_token)
        {
            let mut raw = episode_token.to_owned();
            if let Some(token) = iris_pan::driver::decode_pan_token(&raw)
                && target.file_id.as_ref().is_none_or(|id| Some(id) == token.fid.as_ref())
            {
                target.file_id = token.fid;
                target.file_name = token.name.or_else(|| target.file_name.clone());
            }
            if let Some(password) = password
                && let Some(mut token) = iris_pan::driver::decode_pan_token(&raw)
            {
                token.pwd = Some(password.to_owned());
                token.fid = detected.file_id;
                raw = iris_pan::driver::encode_pan_token(&token);
            }
            let request = iris_source_pack::PanResolveRequest {
                pan: detected.pan_id, share_url: raw, file_id: target.file_id.clone(), cursor: None,
            };
            let outcome = crate::pan_proxy::resolve(&self.pan.engine, &self.proxy, request, id, cancel.clone(), target.from_history).await;
            if cancel.is_cancelled() || !self.is_current_playback_generation(scene_gen) {
                return Err(cancelled());
            }
            return match outcome {
                ShareResolveOutcome::Media { play } => self.resolve_media(target, id, next, play, scene_gen, cancel).await,
                outcome => self.pan_play_outcome(encode(outcome)?, target, id).await,
            };
        }
        let mut raw =
            crate::pan_host::play_source(&pack, target, share.clone(), episode_token, password, cancel.clone()).await?;
        self.check_playback_generation(scene_gen)?;
        if raw["error_code"] == "SHARE_PASSWORD_REQUIRED" {
            return Ok(password_prompt(
                &target.media_key,
                Some(target),
                raw["pan"].as_str().or(detail.pan.as_deref()),
            ));
        }
        if raw["pan"].is_null()
            && raw.is_object()
            && let Some(pan) = detail.pan.as_deref()
        {
            raw["pan"] = json!(pan);
        }
        let hint = format!("{} {}", target.line_name, target.line_key);
        if let Some(auth) = crate::pan_host::auth_outcome(&raw, &hint) {
            return self.pan_play_outcome(auth, target, id).await;
        }
        let cloud = raw["pan"] != "direct" && (share.is_some()
            || raw["pan"].as_str().and_then(iris_model::PanId::parse_alias).is_some());
        match raw["kind"].as_str() {
            Some("media") => raw = raw["play"].take(),
            _ if raw.get("kind").is_some() => return self.pan_play_outcome(raw, target, id).await,
            _ => (),
        }
        if let Some(outcome) = crate::pan_host::empty_play_outcome(self.pan.engine.credentials(), &raw, &hint) {
            return self.pan_play_outcome(outcome?, target, id).await;
        }
        let mut play = parse_play(raw)?;
        if cloud && play.parse == 0 && self.proxy.lookup_loopback_task_id(&play.url).is_none() {
            play.needs_proxy = true;
            target.refresh = Some(source_refresh(
                &pack, target.clone(), share, episode_token.to_owned(), password.map(str::to_owned), cancel.clone(),
            ));
        }
        self.resolve_media(target, id, next, play, scene_gen, cancel).await
    }

    async fn resolve_media(
        &self, target: &VodTarget, id: u64, next: Option<VodTarget>,
        mut play: SourcePlayResult, scene_gen: u64, cancel: CancellationToken,
    ) -> Result<Value, IrisError> {
        if let Some(input) = self.torrent_input(&play, &cancel).await {
            {
                let mut state = self.vod.lock().await;
                self.check_playback_generation(scene_gen)?;
                if cancel.is_cancelled() || state.player.state().request_id != id {
                    return Err(cancelled());
                }
                state.telemetry = Some(self.telemetry(id));
            }
            let selection = self.torrent_selection(&input, target.file_id.as_deref(), target.from_history, id, cancel.clone()).await?;
            self.check_playback_generation(scene_gen)?;
            if cancel.is_cancelled() {
                return Err(cancelled());
            }
            return match selection {
                Selection::Choices(choices) => Ok(choices),
                Selection::Stream { stream, file_id, file_name } => {
                    let mut selected = target.clone();
                    selected.file_id = Some(file_id);
                    selected.file_name = Some(file_name);
                    self.publish_play(&selected, id, next, play, scene_gen, Some(stream)).await
                }
            };
        }
        if play.parse == 0
            && self.preview.is_some()
            && HttpRequest::get(&play.url).resolved_url()?.host_str() == Some("media.example.invalid")
        {
            play.url = self.fixture_media.url(&play.url).await?;
        }
        self.publish_play(target, id, next, play, scene_gen, None).await
    }
}

fn source_refresh(
    pack: &Arc<ActivePack>, target: VodTarget, share: Option<String>, episode: String,
    password: Option<String>, cancel: CancellationToken,
) -> iris_media_proxy::ProxyRefreshCallback {
    let pack = Arc::downgrade(pack);
    Arc::new(move || {
        let pack = pack.upgrade();
        let target = target.clone();
        let share = share.clone();
        let episode = episode.clone();
        let password = password.clone();
        let cancel = cancel.clone();
        Box::pin(async move {
            if cancel.is_cancelled() {
                return Err(cancelled());
            }
            let pack = pack.ok_or_else(cancelled)?;
            let mut raw = crate::pan_host::play_source(
                &pack, &target, share, &episode, password.as_deref(), cancel.clone(),
            ).await?;
            if raw["kind"] == "media" {
                raw = raw["play"].take();
            }
            let play = parse_play(raw)?;
            let url = HttpRequest::get(&play.url).resolved_url()?;
            if cancel.is_cancelled() || play.parse != 0 || url.path().starts_with("/proxy/stream/") {
                return Err(cancelled());
            }
            Ok(iris_media_proxy::ProxyRefreshTarget { upstream_url: play.url, headers: play.header })
        })
    })
}

pub(super) fn episode_selection<'a>(
    detail: &'a MediaDetail,
    target: &VodTarget,
) -> Result<(&'a str, Option<VodTarget>), IrisError> {
    let line = detail
        .lines
        .iter()
        .find(|line| line.key == target.line_key)
        .ok_or_else(|| IrisError::invalid_input("Unknown playback line"))?;
    let episode = exact_episode(line, target)
        .or_else(|| {
            line.episodes
                .iter()
                .position(|episode| episode.key == target.episode_key)
        })
        .or_else(|| {
            line.episodes
                .iter()
                .position(|episode| episode.name == target.episode_name)
        })
        .ok_or_else(|| IrisError::invalid_input("Unknown playback episode"))?;
    let episode_token = &line.episodes[episode].token;
    let next = line.episodes.get(episode + 1).map(|episode| VodTarget {
        episode_key: episode.key.clone(),
        episode_name: episode.name.clone(),
        episode_token: episode.token.clone(),
        file_id: None,
        file_name: None,
        season_number: episode.season_number,
        episode_number: episode.episode_number,
        from_history: false,
        start_position_ms: Some(0),
        ..target.clone()
    });
    Ok((episode_token, next))
}
