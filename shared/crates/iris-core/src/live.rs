use std::{collections::BTreeMap, sync::Arc};

use iris_live::{
    LiveDouyuPlayback, LiveService,
    danmaku::DanmakuSession,
    fixtures::{self, PreviewRoom},
    registry::{HostCapabilities, PLATFORMS},
    sites::bilibili::QrLoginStatus,
    spawn_live_danmaku,
};
use iris_model::{
    CancellationToken, Clock, ErrorCode, HttpFetcher, IrisError, LiveCategory, LiveDanmakuItem,
    LivePlatform, LiveRoomKey, LiveStreamCandidate, MediaFormatHint, PlaybackScene, SecureStore,
    SourcePlayResult,
};
use serde_json::{Value, json};
use tokio::sync::Mutex;

use crate::{IrisCore, encode, error_value, field, unknown_method};

pub(crate) struct LiveServices {
    service: Arc<LiveService>,
    active: Mutex<ActiveLive>,
}

#[derive(Default)]
struct ActiveLive {
    generation: u64,
    cancel: CancellationToken,
    danmaku: Option<DanmakuSession>,
    danmaku_cancel: Option<CancellationToken>,
    proxies: Vec<String>,
}

impl Drop for ActiveLive {
    fn drop(&mut self) {
        if let Some(cancel) = self.danmaku_cancel.take() {
            cancel.cancel();
        }
    }
}

impl LiveServices {
    pub(crate) fn new(
        http: Arc<dyn HttpFetcher>,
        secrets: Arc<dyn SecureStore>,
        clock: Arc<dyn Clock>,
    ) -> Self {
        let hosts = PLATFORMS
            .into_iter()
            .map(|platform| {
                (
                    platform,
                    HostCapabilities {
                        can_discover: true,
                        can_play: true,
                        can_scan_qr: platform == LivePlatform::Bilibili,
                        can_read_danmaku: platform != LivePlatform::Huya,
                    },
                )
            })
            .collect();
        let douyu = Arc::new(LiveDouyuPlayback::new(http.clone()));
        // Keep live request IDs distinct from VOD and IPTV for request-ID-only stops.
        let mut active = ActiveLive::default();
        active.generation = 1 << 51;
        Self {
            service: Arc::new(LiveService::with_douyu_playback(http, secrets, clock, hosts, Some(douyu))),
            active: Mutex::new(active),
        }
    }
}

impl IrisCore {
    pub(crate) async fn live_call(&self, method: &str, params: &Value) -> Result<Value, IrisError> {
        let service = &self.live.service;
        match method {
            "live.platforms" | "live.categories" | "live.category_rooms" => {
                self.live_discovery(method, params).await
            }
            "live.recommended" => self.live_recommended(params).await,
            "live.enter_room" => self.enter_live(params).await,
            "live.stop_room" => {
                self.stop_live_if(Some(field(params, "generation")?)).await?;
                Ok(json!({"stopped":true}))
            }
            "live.accounts" => {
                let account = if self.preview.is_some() {
                    None
                } else {
                    service
                        .bilibili_account()
                        .ok_or_else(live_qr_unavailable)?
                        .verify_session()
                        .await?
                };
                Ok(json!({"accounts":account.into_iter().collect::<Vec<_>>()}))
            }
            "live.start_qr_login" => {
                self.check_bilibili(params)?;
                encode(
                    service
                        .bilibili_account()
                        .ok_or_else(live_qr_unavailable)?
                        .start_qr_login()
                        .await?,
                )
            }
            "live.poll_qr_login" => {
                self.check_bilibili(params)?;
                let status = service
                    .bilibili_account()
                    .ok_or_else(live_qr_unavailable)?
                    .poll_qr_login(&field::<String>(params, "sessionId")?)
                    .await?;
                let value = match status {
                    QrLoginStatus::WaitingScan => json!({"state":"waitingScan"}),
                    QrLoginStatus::PendingConfirm => json!({"state":"pendingConfirm"}),
                    QrLoginStatus::Expired => json!({"state":"expired"}),
                    QrLoginStatus::Failed => json!({"state":"failed"}),
                    QrLoginStatus::Confirmed(account) => {
                        json!({"state":"confirmed","nickname":account.display_name,"accountSummary":account})
                    }
                };
                Ok(value)
            }
            "live.cancel_qr_login" => {
                self.check_bilibili(params)?;
                service
                    .bilibili_account()
                    .ok_or_else(live_qr_unavailable)?
                    .cancel_qr_login(&field::<String>(params, "sessionId")?);
                Ok(json!({"cancelled":true}))
            }
            "live.clear_account" => {
                service.clear_session(field(params, "platform")?)?;
                Ok(json!({"cleared":true}))
            }
            _ => Err(unknown_method()),
        }
    }

    async fn live_discovery(&self, method: &str, params: &Value) -> Result<Value, IrisError> {
        let service = &self.live.service;
        match method {
            "live.platforms" => {
                let platforms: Vec<_> = PLATFORMS.into_iter().map(|platform| {
                    let caps = service.capabilities(platform);
                    let name = match platform { LivePlatform::Bilibili => "Bilibili", LivePlatform::Huya => "Huya", LivePlatform::Douyu => "Douyu" };
                    json!({"id":platform,"name":name,"supportsGuest":caps.can_play,"supportsQrLogin":caps.can_scan_qr,"canReadDanmaku":caps.can_read_danmaku,"supportsManualCreds":false,"canCast":false,"canFavorite":false})
                }).collect();
                Ok(json!({"platforms":platforms}))
            }
            "live.categories" => {
                let platform = field(params, "platform")?;
                let categories: Vec<_> = if self.preview.is_some() {
                    vec![LiveCategory {
                        id: "preview".into(),
                        name: "Preview".into(),
                        parent_id: None,
                    }]
                } else {
                    service
                        .categories(platform, &CancellationToken::new())
                        .await?
                        .into_iter()
                        .map(|category| category.category)
                        .collect()
                };
                Ok(json!({"categories":categories}))
            }
            "live.category_rooms" => {
                let platform = field(params, "platform")?;
                let id: String = field(params, "categoryId")?;
                let page = field(params, "page")?;
                let cancel = CancellationToken::new();
                let page = if self.preview.is_some() {
                    fixtures::recommendations()
                        .into_iter()
                        .find(|(id, _)| *id == platform)
                        .map(|(_, page)| page)
                        .transpose()?
                        .ok_or_else(|| {
                            IrisError::new(
                                ErrorCode::SiteUnavailable,
                                "No fixture rooms for platform",
                            )
                        })?
                } else {
                    let category = service
                        .categories(platform, &cancel)
                        .await?
                        .into_iter()
                        .find(|category| category.category.id == id)
                        .ok_or_else(|| IrisError::invalid_input("Unknown live category"))?;
                    service
                        .category_rooms(platform, &category.category, page, &cancel)
                        .await?
                };
                let rooms: Vec<_> = page.rooms.into_iter().map(|card| card.room).collect();
                Ok(json!({"rooms":rooms,"hasMore":page.next_page.is_some()}))
            }
            _ => Err(unknown_method()),
        }
    }

    async fn live_recommended(&self, params: &Value) -> Result<Value, IrisError> {
        let only: Option<LivePlatform> = field(params, "platform")?;
        let page = field::<Option<u32>>(params, "page")?.unwrap_or(1).max(1);
        let cancel = CancellationToken::new();
        let results: BTreeMap<_, _> = if self.preview.is_some() {
            fixtures::recommendations().into_iter().collect()
        } else {
            self.live.service.recommended_page(only, page, &cancel).await
        };
        let mut rooms = Vec::new();
        let mut errors = serde_json::Map::new();
        for (platform, page) in results {
            if only.is_some_and(|only| only != platform) {
                continue;
            }
            match page {
                Ok(page) => rooms.extend(page.rooms.into_iter().map(|card| card.room)),
                Err(error) => {
                    errors.insert(platform.as_str().into(), error_value(error));
                }
            }
        }
        Ok(json!({"rooms":rooms,"platformErrors":errors}))
    }

    fn check_bilibili(&self, params: &Value) -> Result<(), IrisError> {
        if field::<LivePlatform>(params, "platform")? != LivePlatform::Bilibili
            || self.preview.is_some()
        {
            return Err(live_qr_unavailable());
        }
        Ok(())
    }

    async fn enter_live(&self, params: &Value) -> Result<Value, IrisError> {
        let key = LiveRoomKey {
            platform: field(params, "platform")?,
            room_id: field(params, "roomId")?,
        };
        let quality = field::<Option<String>>(params, "qualityId")?;
        let line_index = field::<Option<usize>>(params, "lineIndex")?.unwrap_or(0);
        if key.room_id.trim().is_empty() {
            return Err(IrisError::invalid_input("Live room ID is required"));
        }
        let scene_gen = self.next_playback_generation();
        self.stop_vod_at(None, Some(scene_gen)).await?;
        self.stop_iptv_at(None, Some(scene_gen)).await?;
        let (generation, cancel) = {
            let mut active = self.live.active.lock().await;
            self.check_playback_generation(scene_gen)?;
            self.release_live(&mut active).await?;
            self.check_playback_generation(scene_gen)?;
            (active.generation, active.cancel.clone())
        };
        let service = &self.live.service;
        let mut room = if self.preview.is_some() {
            let mut room = fixtures::room(if quality.as_deref() == Some("400") {
                PreviewRoom::LoginRequired
            } else {
                PreviewRoom::Playable
            });
            room.room.detail.room.key = key.clone();
            room
        } else {
            let room = service.resolve_streams(&key, quality.as_deref(), &cancel).await;
            self.check_playback_generation(scene_gen)?;
            room?
        };
        let mut active = self.live.active.lock().await;
        if active.generation != generation || cancel.is_cancelled() {
            return Err(IrisError::new(ErrorCode::Cancelled, "Live room was replaced"));
        }
        self.check_playback_generation(scene_gen)?;
        self.apply_live_blocklist()?;
        let mut candidates = prioritize_live_streams(std::mem::take(&mut room.streams));
        if line_index >= candidates.len() && !candidates.is_empty() {
            return Err(IrisError::invalid_input("Unknown live stream line"));
        }
        let selected_line = line_index.min(candidates.len().saturating_sub(1));
        candidates.rotate_left(selected_line);
        let max_candidates = if self.preview.is_some() { 1 } else { 3 };
        let mut requests = Vec::new();
        let mut proxies = Vec::new();
        let registered = async {
            for stream in candidates.into_iter().take(max_candidates) {
                self.check_playback_generation(scene_gen)?;
                let request = self.live_media_request(&key, generation, stream).await?;
                if let Some(task_id) = &request.proxy_task_id {
                    proxies.push(task_id.clone());
                }
                requests.push(request);
            }
            self.check_playback_generation(scene_gen)
        }
        .await;
        if let Err(error) = registered {
            self.release_live_proxies(proxies).await?;
            return Err(error);
        }
        active.proxies = proxies;
        let mut requests = requests.into_iter();
        let request = requests.next();
        let fallbacks: Vec<_> = requests.collect();
        let danmaku_error = match service.open_danmaku(&room.room) {
            Ok(session) => {
                active.danmaku = Some(session.clone());
                active.danmaku_cancel = self.start_live_danmaku(generation, session);
                None
            }
            Err(error) => Some(crate::user_error::user_message(error.code, &error.message)),
        };
        Ok(json!({"room":room.room.detail,"playRequest":request,"fallbackPlayRequests":fallbacks,"lineIndex":line_index,"canCast":false,"danmakuGeneration":generation,"danmakuError":danmaku_error,"qualityError":room.quality_error.map(error_value)}))
    }

    async fn live_media_request(
        &self,
        key: &LiveRoomKey,
        generation: u64,
        stream: LiveStreamCandidate,
    ) -> Result<iris_model::PlayRequest, IrisError> {
        let url = if self.preview.is_some() {
            self.fixture_media
                .url("https://media.example.invalid/ep1.m3u8")
                .await?
        } else {
            stream.url
        };
        self.media_request(
            generation,
            PlaybackScene::PlatformLive,
            key.room_id.clone(),
            SourcePlayResult {
                parse: 0,
                url,
                format: encode(stream.format)?.as_str().map(str::to_owned),
                needs_proxy: false,
                header: stream.headers,
                streams: Vec::new(),
            },
        )
        .await
    }

    pub(crate) async fn refresh_live_blocklist(&self) -> Result<(), IrisError> {
        let _active = self.live.active.lock().await;
        self.apply_live_blocklist()
    }

    fn apply_live_blocklist(&self) -> Result<(), IrisError> {
        let words: Vec<String> = crate::load_setting(&self.store, "liveDanmakuBlocklist")?;
        self.live.service.danmaku().set_blocked_words(words);
        Ok(())
    }

    fn start_live_danmaku(
        &self,
        generation: u64,
        session: DanmakuSession,
    ) -> Option<CancellationToken> {
        let service = self.live.service.clone();
        let room = session.room.clone();
        let cancel = session.cancel.clone();
        let events = self.events.clone();
        let on_batch = Arc::new(move |batch: Vec<LiveDanmakuItem>| {
            let manager = service.danmaku();
            for item in batch {
                manager.accept(&session, item);
            }
            let items = manager.drain(&session);
            if !items.is_empty() && !session.cancel.is_cancelled() {
                let messages = &items;
                let super_chats: Vec<_> = items.iter().filter(|item| item.super_chat.is_some()).collect();
                let event = json!({"kind":"live_danmaku","generation":generation,"roomKey":session.room,"items":items,"messages":messages,"superChats":super_chats});
                let _ = events.send(event.to_string());
            }
        });
        if self.preview.is_some() {
            on_batch(vec![LiveDanmakuItem {
                text: format!("Preview room {}", room.room_id),
                sender: None,
                color_rgb: None,
                received_at_ms: self.clock.now_ms(),
                super_chat: None,
            }]);
            return None;
        }
        let cookie = self
            .live
            .service
            .danmaku_cookie(room.platform)
            .unwrap_or_default();
        spawn_live_danmaku(
            room.platform,
            room.room_id,
            self.http.clone(),
            cookie,
            cancel.clone(),
            on_batch,
        );
        Some(cancel)
    }

    pub(crate) async fn stop_live_if(&self, generation: Option<u64>) -> Result<(), IrisError> {
        self.stop_live_at(generation, None).await
    }

    pub(crate) async fn stop_live_at(
        &self,
        generation: Option<u64>,
        scene_gen: Option<u64>,
    ) -> Result<(), IrisError> {
        let mut active = self.live.active.lock().await;
        if let Some(scene_gen) = scene_gen {
            self.check_playback_generation(scene_gen)?;
        }
        if generation.is_none_or(|generation| active.generation == generation) {
            self.release_live(&mut active).await?;
        }
        Ok(())
    }

    async fn release_live(&self, active: &mut ActiveLive) -> Result<(), IrisError> {
        active.cancel.cancel();
        if let Some(cancel) = active.danmaku_cancel.take() {
            cancel.cancel();
        }
        active.generation += 1;
        active.cancel = CancellationToken::new();
        active.danmaku = None;
        self.live.service.danmaku().leave_room();
        self.release_live_proxies(std::mem::take(&mut active.proxies)).await
    }

    async fn release_live_proxies(&self, proxies: Vec<String>) -> Result<(), IrisError> {
        let mut first_error = None;
        for proxy in proxies {
            if let Err(error) = self.proxy.release_stream(&proxy).await {
                first_error.get_or_insert(error);
            }
        }
        first_error.map_or(Ok(()), Err)
    }
}

fn prioritize_live_streams(mut streams: Vec<LiveStreamCandidate>) -> Vec<LiveStreamCandidate> {
    // Prefer standard MPEG-TS HLS over fMP4 HLS over FLV so ExoPlayer & libmpv handle live windows reliably.
    streams.sort_by_key(|stream| match stream.format {
        MediaFormatHint::Hls => {
            let lower = stream.url.to_ascii_lowercase();
            if lower.contains("fmp4") || lower.contains(".m4s") {
                1u8
            } else {
                0u8
            }
        }
        MediaFormatHint::Flv => 2u8,
        _ => 3u8,
    });
    // Ensure at least one FLV fallback survives within the top 3 when both HLS and FLV are returned.
    if streams.len() > 3
        && streams[..3]
            .iter()
            .all(|s| s.format == MediaFormatHint::Hls)
        && let Some(flv_pos) = streams[3..]
            .iter()
            .position(|s| s.format == MediaFormatHint::Flv)
    {
        streams.swap(2, 3 + flv_pos);
    }
    streams.truncate(3);
    streams
}

fn live_qr_unavailable() -> IrisError {
    IrisError::new(ErrorCode::NotConfigured, "Live QR login is unavailable")
}

#[cfg(test)]
#[tokio::test]
async fn setting_blocklist_filters_an_already_active_room() {
    let directory = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(directory.path().to_owned()).unwrap();
    core.enter_live(&json!({"platform":"bilibili","roomId":"42"})).await.unwrap();
    let session = core.live.active.lock().await.danmaku.clone().unwrap();
    let item = LiveDanmakuItem {
        text: "spoiler".into(), sender: None, color_rgb: None, received_at_ms: 0, super_chat: None,
    };
    let manager = core.live.service.danmaku();
    assert!(manager.accept(&session, item.clone()));
    core.dispatch("settings.set", &json!({"key":"liveDanmakuBlocklist","value":"[\"spoiler\"]"})).await.unwrap();
    assert!(manager.drain(&session).is_empty());
    assert!(!manager.accept(&session, item));
}
