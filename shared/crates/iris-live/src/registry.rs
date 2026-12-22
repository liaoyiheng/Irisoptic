use std::{
    collections::{BTreeMap, BTreeSet},
    sync::Arc,
};

use async_trait::async_trait;
use futures_util::future::join_all;
use iris_model::{
    CancellationToken, Clock, ErrorCode, HttpFetcher, IrisError, LiveCategory, LivePlatform,
    LiveRoomDetail, LiveRoomKey, LiveRoomSummary, LiveStreamCandidate, SecureStore,
};

use crate::danmaku::{DanmakuSession, LiveDanmakuManager};
use crate::sites::{
    bilibili::{BilibiliAccount, BilibiliAdapter},
    douyu::{DouyuAdapter, DouyuPlayback},
    huya::HuyaAdapter,
};

pub const PLATFORMS: [LivePlatform; 3] = [
    LivePlatform::Bilibili,
    LivePlatform::Huya,
    LivePlatform::Douyu,
];

#[derive(Clone, Copy, Debug, Default)]
pub struct HostCapabilities {
    pub can_discover: bool,
    pub can_play: bool,
    pub can_scan_qr: bool,
    pub can_read_danmaku: bool,
}

#[derive(Clone, Copy, Debug, Default)]
pub struct LiveCapabilities {
    pub can_discover: bool,
    pub can_play: bool,
    pub can_scan_qr: bool,
    pub can_read_danmaku: bool,
    pub can_clear_session: bool,
    pub can_cast: bool,
    pub can_favorite: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum RoomStatus {
    Online,
    Offline,
    Replay,
    Scheduled,
    Unknown,
}

#[derive(Debug, Clone)]
pub struct Category {
    pub category: LiveCategory,
    pub image_url: Option<String>,
}

#[derive(Debug, Clone)]
pub struct RoomCard {
    pub room: LiveRoomSummary,
    pub category: Option<LiveCategory>,
}

#[derive(Debug, Clone)]
pub struct RoomPage {
    pub rooms: Vec<RoomCard>,
    pub next_page: Option<u32>,
}

#[derive(Debug, Clone)]
pub struct RoomDetail {
    pub detail: LiveRoomDetail,
    pub status: RoomStatus,
}

pub struct RoomPlayback {
    pub room: RoomDetail,
    pub requested_quality_id: Option<String>,
    pub streams: Vec<LiveStreamCandidate>,
    pub quality_error: Option<IrisError>,
}

pub type PlatformResult<T> = (LivePlatform, Result<T, IrisError>);

#[async_trait]
pub trait LivePlatformAdapter: Send + Sync {
    fn platform(&self) -> LivePlatform;
    async fn categories(&self, cancel: &CancellationToken) -> Result<Vec<Category>, IrisError>;
    async fn rooms(
        &self,
        category: Option<&LiveCategory>,
        page: u32,
        cancel: &CancellationToken,
    ) -> Result<RoomPage, IrisError>;
    async fn room_detail(
        &self,
        room_id: &str,
        cancel: &CancellationToken,
    ) -> Result<RoomDetail, IrisError>;
    async fn resolve_streams(
        &self,
        room: RoomDetail,
        quality: Option<&str>,
        cancel: &CancellationToken,
    ) -> Result<RoomPlayback, IrisError>;
}

pub struct LiveService {
    sites: [Arc<dyn LivePlatformAdapter>; 3],
    host: BTreeMap<LivePlatform, HostCapabilities>,
    secure: Arc<dyn SecureStore>,
    bilibili_account: Arc<BilibiliAccount>,
    danmaku: LiveDanmakuManager,
}

impl LiveService {
    pub fn new(
        http: Arc<dyn HttpFetcher>,
        secure: Arc<dyn SecureStore>,
        clock: Arc<dyn Clock>,
        host: BTreeMap<LivePlatform, HostCapabilities>,
    ) -> Self {
        Self::with_douyu_playback(http, secure, clock, host, None)
    }

    pub fn with_douyu_playback(
        http: Arc<dyn HttpFetcher>,
        secure: Arc<dyn SecureStore>,
        clock: Arc<dyn Clock>,
        host: BTreeMap<LivePlatform, HostCapabilities>,
        douyu: Option<Arc<dyn DouyuPlayback>>,
    ) -> Self {
        let bilibili_account = Arc::new(BilibiliAccount::new(http.clone(), secure.clone(), clock));
        let mut service = Self {
            sites: [
                Arc::new(BilibiliAdapter::new(http.clone(), bilibili_account.clone())),
                Arc::new(HuyaAdapter::new(http.clone())),
                Arc::new(DouyuAdapter::new(http, douyu.clone())),
            ],
            host,
            secure,
            bilibili_account,
            danmaku: LiveDanmakuManager::default(),
        };
        if douyu.is_none() {
            if let Some(capability) = service.host.get_mut(&LivePlatform::Douyu) {
                capability.can_play = false;
            }
        }
        service
    }

    pub fn capabilities(&self, platform: LivePlatform) -> LiveCapabilities {
        let host = self.host.get(&platform).copied().unwrap_or_default();
        LiveCapabilities {
            can_discover: host.can_discover,
            can_play: host.can_play,
            can_scan_qr: host.can_play && host.can_scan_qr && platform == LivePlatform::Bilibili,
            can_read_danmaku: host.can_play && host.can_read_danmaku,
            can_clear_session: true,
            can_cast: false,
            can_favorite: false,
        }
    }

    pub fn bilibili_account(&self) -> Option<&BilibiliAccount> {
        self.capabilities(LivePlatform::Bilibili)
            .can_scan_qr
            .then_some(&self.bilibili_account)
    }

    pub fn clear_session(&self, platform: LivePlatform) -> Result<(), IrisError> {
        self.danmaku.leave_platform(platform);
        if platform == LivePlatform::Bilibili {
            return self.bilibili_account.clear_session();
        }
        clear_scope(&*self.secure, &format!("live:{}", platform.as_str()))?;
        clear_scope(&*self.secure, &format!("live_creds:{}", platform.as_str()))
    }

    pub fn open_danmaku(&self, room: &RoomDetail) -> Result<DanmakuSession, IrisError> {
        let key = &room.detail.room.key;
        if room.status != RoomStatus::Online || !self.capabilities(key.platform).can_read_danmaku {
            return Err(IrisError::new(
                ErrorCode::NotConfigured,
                "Live danmaku unavailable for this room",
            ));
        }
        Ok(self.danmaku.enter_room(key.clone()))
    }

    pub fn danmaku_cookie(&self, platform: LivePlatform) -> Result<Option<String>, IrisError> {
        match platform {
            LivePlatform::Bilibili => self.bilibili_account.raw_cookie(),
            _ => Ok(None),
        }
    }

    pub fn danmaku(&self) -> &LiveDanmakuManager {
        &self.danmaku
    }

    pub async fn recommendations(
        &self,
        pages: &BTreeMap<LivePlatform, u32>,
        cancel: &CancellationToken,
    ) -> Vec<PlatformResult<RoomPage>> {
        self.recommendations_for(None, pages, cancel)
            .await
            .into_iter()
            .collect()
    }

    pub async fn recommendations_for(
        &self,
        platform: Option<LivePlatform>,
        pages: &BTreeMap<LivePlatform, u32>,
        cancel: &CancellationToken,
    ) -> BTreeMap<LivePlatform, Result<RoomPage, IrisError>> {
        self.recommendation_pages(
            platform,
            |site| pages.get(&site).copied().unwrap_or(1),
            cancel,
        )
        .await
    }

    /// Fetches the same page of recommendations from each selected platform.
    pub async fn recommended_page(
        &self,
        platform: Option<LivePlatform>,
        page: u32,
        cancel: &CancellationToken,
    ) -> BTreeMap<LivePlatform, Result<RoomPage, IrisError>> {
        self.recommendation_pages(platform, |_| page, cancel).await
    }

    async fn recommendation_pages(
        &self,
        platform: Option<LivePlatform>,
        page_for: impl Fn(LivePlatform) -> u32,
        cancel: &CancellationToken,
    ) -> BTreeMap<LivePlatform, Result<RoomPage, IrisError>> {
        join_all(
            self.sites
                .iter()
                .filter(|site| {
                    let candidate = site.platform();
                    platform.is_none_or(|target| target == candidate)
                        && self.capabilities(candidate).can_discover
                })
                .map(|site| {
                    let platform = site.platform();
                    let page = page_for(platform).max(1);
                    async move { (platform, site.rooms(None, page, cancel).await) }
                }),
        )
        .await
        .into_iter()
        .collect()
    }

    pub async fn categories(
        &self,
        platform: LivePlatform,
        cancel: &CancellationToken,
    ) -> Result<Vec<Category>, IrisError> {
        self.discovery_site(platform)?.categories(cancel).await
    }

    pub async fn category_rooms(
        &self,
        platform: LivePlatform,
        category: &LiveCategory,
        page: u32,
        cancel: &CancellationToken,
    ) -> Result<RoomPage, IrisError> {
        self.discovery_site(platform)?
            .rooms(Some(category), page.max(1), cancel)
            .await
    }

    pub async fn room_detail(
        &self,
        key: &LiveRoomKey,
        cancel: &CancellationToken,
    ) -> Result<RoomDetail, IrisError> {
        self.playback_site(key.platform)?
            .room_detail(&key.room_id, cancel)
            .await
    }

    pub async fn enter_room(
        &self,
        key: &LiveRoomKey,
        cancel: &CancellationToken,
    ) -> Result<RoomPlayback, IrisError> {
        self.resolve_streams(key, None, cancel).await
    }

    pub async fn resolve_streams(
        &self,
        key: &LiveRoomKey,
        quality: Option<&str>,
        cancel: &CancellationToken,
    ) -> Result<RoomPlayback, IrisError> {
        let site = self.playback_site(key.platform)?;
        let detail = site.room_detail(&key.room_id, cancel).await?;
        if detail.status != RoomStatus::Online {
            return Ok(room_playback(detail, quality));
        }
        site.resolve_streams(detail, quality, cancel).await
    }

    fn site(&self, platform: LivePlatform) -> &dyn LivePlatformAdapter {
        self.sites
            .iter()
            .find(|site| site.platform() == platform)
            .expect("platform enum and registry agree")
            .as_ref()
    }

    fn discovery_site(
        &self,
        platform: LivePlatform,
    ) -> Result<&dyn LivePlatformAdapter, IrisError> {
        self.capabilities(platform)
            .can_discover
            .then(|| self.site(platform))
            .ok_or_else(|| {
                IrisError::new(
                    ErrorCode::NotConfigured,
                    "Live directory is disabled on this host",
                )
            })
    }

    fn playback_site(&self, platform: LivePlatform) -> Result<&dyn LivePlatformAdapter, IrisError> {
        self.capabilities(platform)
            .can_play
            .then(|| self.site(platform))
            .ok_or_else(|| {
                IrisError::new(
                    ErrorCode::PlaybackUnsupported,
                    "Live playback is unavailable on this host",
                )
            })
    }
}

pub(crate) fn room_playback(room: RoomDetail, quality: Option<&str>) -> RoomPlayback {
    RoomPlayback {
        room,
        requested_quality_id: quality.map(str::to_owned),
        streams: Vec::new(),
        quality_error: None,
    }
}

pub(crate) fn clear_scope(store: &dyn SecureStore, scope: &str) -> Result<(), IrisError> {
    for key in store.list_keys(scope)? {
        store.delete(scope, &key)?;
    }
    Ok(())
}

pub(crate) fn room_page(rooms: impl Iterator<Item = RoomCard>, page: u32, more: bool) -> RoomPage {
    let mut seen = BTreeSet::new();
    RoomPage {
        rooms: rooms
            .filter(|room| seen.insert(room.room.key.clone()))
            .collect(),
        next_page: more.then(|| page.checked_add(1)).flatten(),
    }
}

#[cfg(test)]
mod recommendation_tests;

#[cfg(test)]
mod tests {
    use super::*;
    use iris_model::{FakeClock, HttpRequest, HttpResponse, MemorySecureStore};

    struct BilibiliOnly;

    #[async_trait]
    impl HttpFetcher for BilibiliOnly {
        async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
            let url = request.resolved_url()?;
            match url.host_str() {
                Some("api.bilibili.com") => Ok(HttpResponse::new(404, "")),
                Some("api.live.bilibili.com") => {
                    assert!(
                        url.query_pairs()
                            .any(|(key, value)| key == "page" && value == "3")
                    );
                    Ok(HttpResponse::new(
                        200,
                        r#"{"code":0,"data":{"list":[],"has_more":true}}"#,
                    ))
                }
                _ => panic!("Unexpected platform in request: {url}"),
            }
        }
    }

    #[tokio::test]
    async fn recommendations_for_single_platform_skips_other_platforms() {
        let host = PLATFORMS
            .into_iter()
            .map(|platform| {
                (
                    platform,
                    HostCapabilities {
                        can_discover: true,
                        ..Default::default()
                    },
                )
            })
            .collect();
        let service = LiveService::new(
            Arc::new(BilibiliOnly),
            Arc::new(MemorySecureStore::default()),
            Arc::new(FakeClock::default()),
            host,
        );
        let platform = LivePlatform::Bilibili;
        let results = service
            .recommendations_for(
                Some(platform),
                &BTreeMap::from([(platform, 3)]),
                &CancellationToken::new(),
            )
            .await;
        assert_eq!(results.len(), 1);
        assert_eq!(results[&platform].as_ref().unwrap().next_page, Some(4));
    }
}
