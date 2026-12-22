use std::{
    collections::BTreeMap,
    sync::{
        Arc,
        atomic::{AtomicUsize, Ordering},
    },
};

use async_trait::async_trait;
use iris_model::{
    CancellationToken, ErrorCode, FakeClock, HttpFetcher, HttpRequest, HttpResponse, IrisError,
    LiveDanmakuItem, LivePlatform, LiveRoomKey, MemorySecureStore, SecureStore,
};
use serde_json::{Value, json};
use tokio::sync::Notify;

use crate::{
    LiveService,
    danmaku::{DanmakuMode, LiveDanmakuManager, parse_danmaku_xml},
    registry::{HostCapabilities, PLATFORMS, RoomStatus},
    sites::{
        bilibili::{BilibiliAccount, QrLoginStatus},
        douyu::DouyuPlayback,
    },
};

mod audit_tests;

fn room(platform: LivePlatform, id: &str) -> LiveRoomKey {
    LiveRoomKey {
        platform,
        room_id: id.into(),
    }
}

fn response(value: Value) -> HttpResponse {
    HttpResponse::new(200, value.to_string())
}

struct Directory {
    fixture: Value,
    bili_list_calls: AtomicUsize,
    douyu_replays: bool,
}

impl Directory {
    fn new(douyu_replays: bool) -> Self {
        Self {
            fixture: serde_json::from_str(include_str!(
                "../../../../docs/rebuild/fixtures/sample_live_platform_directory.json"
            ))
            .unwrap(),
            bili_list_calls: AtomicUsize::new(0),
            douyu_replays,
        }
    }
}

#[async_trait]
impl HttpFetcher for Directory {
    async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
        let url = request.resolved_url()?;
        let page = url
            .query_pairs()
            .find(|(key, _)| key == "page")
            .map(|(_, value)| value.into_owned());
        let path = url.path();
        let value = match (url.host_str().unwrap(), path) {
            ("api.bilibili.com", "/x/frontend/finger/spi") => {
                return Ok(HttpResponse::new(404, ""));
            }
            ("api.live.bilibili.com", "/room/v1/Area/getList") => {
                json!({ "code":0, "data":[{"id":"2","name":"网游","list":[self.fixture["bilibiliCategory"]]}]})
            }
            ("api.live.bilibili.com", "/room/v3/area/getRoomList") => {
                return Ok(HttpResponse::new(404, ""));
            }
            ("api.live.bilibili.com", "/xlive/web-interface/v1/second/getListByArea") => {
                self.bili_list_calls.fetch_add(1, Ordering::SeqCst);
                json!({"code":-352})
            }
            ("api.live.bilibili.com", "/xlive/web-room/v1/index/getInfoByRoom") => {
                json!({"code":0,"data":{
                    "room_info":{"room_id":31057885,"live_status":1,"title":"固定房卡"},"anchor_info":{"base_info":{"uname":"主播","face":"http://img.example.org/bili-profile.jpg"}}
                }})
            }
            ("api.live.bilibili.com", "/xlive/web-room/v2/index/getRoomPlayInfo") => {
                let quality = match request.headers.get("Cookie").map(String::as_str) {
                    Some("SESSDATA=fixture") => {
                        assert!(url.query_pairs().any(|(key, value)| key == "qn" && value == "0"));
                        400
                    }
                    None => 250,
                    _ => panic!("Unexpected playback Cookie"),
                };
                json!({"code":0,"data":{"playurl_info":{"playurl":{
                    "g_qn_desc":[{"qn":400,"desc":"原画","need_login":true},{"qn":250,"desc":"高清"}],
                    "stream":[{"protocol_name":"http_hls","format":[{"format_name":"ts","codec":[{"current_qn":quality,"accept_qn":[quality],"base_url":"/index.m3u8","url_info":[{"host":"https://bili1.example.invalid","extra":"?token=1"},{"host":"https://bili2.example.invalid","extra":"?token=2"}]}]}]}]
                }}}})
            }
            ("www.huya.com", "/cache.php") => {
                assert_eq!(page.as_deref(), Some("1"));
                json!({"data":{"page":1,"totalPage":2,"datas":[self.fixture["huyaRoom"]]}})
            }
            ("mp.huya.com", "/cache.php") if url.query_pairs().any(|(key, value)| key == "roomid" && value == "888") => {
                json!({"status":200,"data":{"liveStatus":"ON","profileInfo":{"profileRoom":888}}})
            }
            ("m.huya.com", "/888") => {
                return Ok(HttpResponse::new(200, r#"<script>window.HNF_GLOBAL_INIT = {"liveLineUrl":"https:\/\/huya.example.invalid\/stream.flv"};</script>"#));
            }
            ("mp.huya.com", "/cache.php") => json!({"status":200,"data":{
                "liveStatus":if url.query_pairs().any(|(key,value)| key == "roomid" && value == "999") { "OFF" } else { "ON" },
                "liveData":self.fixture["huyaRoom"], "stream":{
                    "vMultiStreamInfo":[{"iBitRate":500,"sDisplayName":"高清"}],
                    "baseSteamInfoList":[
                        {"sHlsUrl":"https://huya1.example.invalid","sHlsUrlSuffix":"m3u8","sStreamName":"live","sHlsAntiCode":"token=one"},
                        {"sHlsUrl":"https://huya2.example.invalid","sHlsUrlSuffix":"m3u8","sStreamName":"live","sHlsAntiCode":"token=two"}
                    ]
                }
            }}),
            ("www.douyu.com", "/japi/weblist/apinc/allpage/6/1") => {
                json!({"error":0,"data":{"pgcnt":1,"rl":[self.fixture["douyuRoom"]]}})
            }
            ("www.douyu.com", "/gapi/rkc/directory/mixList/2_1/1") => {
                json!({"error":0,"data":{"pgcnt":2,"rl":[self.fixture["douyuRoom"]]}})
            }
            ("m.douyu.com", "/api/cate/list") => {
                json!({"code":0,"data":{"cate1Info":[{"cate1Id":1,"cate1Name":"网游"}],"cate2Info":[self.fixture["douyuCategory"]]}})
            }
            ("www.douyu.com", "/betard/42") => {
                json!({"room":{"room_id":6979222,"room_name":"比赛","show_status":1,"videoLoop":u8::from(self.douyu_replays),"avatar_big":"//img.example.org/douyu-profile.jpg"}})
            }
            _ => panic!("Unexpected endpoint path: {path}"),
        };
        Ok(response(value))
    }
}

struct ScriptedDouyu;

#[async_trait]
impl DouyuPlayback for ScriptedDouyu {
    async fn fetch(
        &self,
        room: &str,
        rate: &str,
        cdn: Option<&str>,
        _: &CancellationToken,
    ) -> Result<Value, IrisError> {
        assert_eq!(room, "6979222");
        assert!(matches!(rate, "0" | "2"));
        Ok(json!({"error":0,"data":{"rate":2,"cdn":cdn.unwrap_or("A"),
            "rtmp_url":format!("https://{}.example.invalid", cdn.unwrap_or("A")),"rtmp_live":"video.flv?token=redacted",
            "multirates":[{"rate":0,"name":"原画"},{"rate":2,"name":"高清"}],"cdnsWithName":[{"cdn":"A"},{"cdn":"B"}]
        }}))
    }
}

fn host() -> BTreeMap<LivePlatform, HostCapabilities> {
    PLATFORMS
        .into_iter()
        .map(|platform| {
            (
                platform,
                HostCapabilities {
                    can_discover: true,
                    can_play: true,
                    can_scan_qr: true,
                    can_read_danmaku: true,
                },
            )
        })
        .collect()
}

fn service(directory: Arc<Directory>) -> LiveService {
    LiveService::with_douyu_playback(
        directory,
        Arc::new(MemorySecureStore::default()),
        Arc::new(FakeClock::default()),
        host(),
        Some(Arc::new(ScriptedDouyu)),
    )
}

#[tokio::test]
async fn directory_fixture_and_single_platform_failure() {
    let http = Arc::new(Directory::new(false));
    let service = service(http.clone());
    let cancel = CancellationToken::new();
    let pages = service.recommendations(&BTreeMap::new(), &cancel).await;
    assert_eq!(
        pages
            .iter()
            .map(|(platform, _)| *platform)
            .collect::<Vec<_>>(),
        PLATFORMS
    );
    assert!(
        matches!(&pages[0].1, Err(error) if error.code == ErrorCode::UpstreamRejected && !error.retryable)
    );
    assert_eq!(http.bili_list_calls.load(Ordering::SeqCst), 1);
    let huya = &pages[1].1.as_ref().unwrap();
    assert_eq!(huya.next_page, Some(2));
    assert_eq!(huya.rooms[0].room.key.room_id, "10188");
    assert_eq!(huya.rooms[0].room.viewer_count, Some(9052429));
    assert_eq!(huya.rooms[0].room.popularity_kind, iris_model::PopularityKind::Heat);
    assert_eq!(huya.rooms[0].room.popularity_label.as_deref(), Some("热度"));
    assert_eq!(huya.rooms[0].category.as_ref().unwrap().name, "CS2");
    let douyu = &pages[2].1.as_ref().unwrap().rooms[0];
    assert_eq!(douyu.room.key.room_id, "6979222");
    assert_eq!(douyu.room.popularity_kind, iris_model::PopularityKind::Popularity);
    assert_eq!(douyu.room.popularity_label.as_deref(), Some("人气"));
    assert_eq!(douyu.category.as_ref().unwrap().id, "6");
    for platform in PLATFORMS {
        let caps = service.capabilities(platform);
        assert!(!caps.can_cast && !caps.can_favorite);
        assert_eq!(caps.can_scan_qr, platform == LivePlatform::Bilibili);
    }
    let bili = service
        .categories(LivePlatform::Bilibili, &cancel)
        .await
        .unwrap();
    assert_eq!(bili[1].category.parent_id.as_deref(), Some("2"));
    assert!(bili[1].image_url.as_ref().unwrap().ends_with(".png"));
    let douyu = service
        .categories(LivePlatform::Douyu, &cancel)
        .await
        .unwrap();
    assert_eq!(douyu[1].category.id, "1");
    assert_eq!(douyu[1].category.parent_id.as_deref(), Some("1"));
    let filtered = service
        .category_rooms(LivePlatform::Douyu, &douyu[1].category, 1, &cancel)
        .await
        .unwrap();
    assert!(filtered.rooms.is_empty());
    assert_eq!(filtered.next_page, Some(2));
}

#[tokio::test]
async fn quality_and_room_state_use_formal_room_and_keep_same_tier_lines() {
    let live = service(Arc::new(Directory::new(false)));
    let cancel = CancellationToken::new();
    let bili = live
        .resolve_streams(&room(LivePlatform::Bilibili, "12"), Some("400"), &cancel)
        .await
        .unwrap();
    assert_eq!(bili.room.detail.room.key.room_id, "31057885");
    assert_eq!(bili.room.detail.room.popularity_kind, iris_model::PopularityKind::OnlineViewers);
    assert_eq!(bili.room.detail.room.popularity_label.as_deref(), Some("在线"));
    assert_eq!(bili.quality_error.unwrap().code, ErrorCode::PanAuthRequired);
    assert_eq!(bili.streams.len(), 2);
    assert!(
        bili.streams
            .iter()
            .all(|stream| stream.quality_id == "250" && !stream.headers.contains_key("Cookie"))
    );
    let huya = live
        .resolve_streams(&room(LivePlatform::Huya, "10188"), Some("500"), &cancel)
        .await
        .unwrap();
    assert_eq!(huya.streams.len(), 2);
    assert!(
        huya.streams
            .iter()
            .all(|stream| stream.url.contains("&ratio=500"))
    );
    let offline = live
        .enter_room(&room(LivePlatform::Huya, "999"), &cancel)
        .await
        .unwrap();
    assert_eq!(offline.room.status, RoomStatus::Offline);
    assert!(offline.streams.is_empty());
    let douyu = live
        .resolve_streams(&room(LivePlatform::Douyu, "42"), Some("2"), &cancel)
        .await
        .unwrap();
    assert_eq!(douyu.streams.len(), 2);
    assert_eq!(douyu.room.detail.qualities.len(), 2);
    assert_eq!(douyu.room.status, RoomStatus::Online);
    let ordinary = service(Arc::new(Directory::new(false)))
        .enter_room(&room(LivePlatform::Douyu, "42"), &cancel)
        .await
        .unwrap();
    assert_eq!(ordinary.room.status, RoomStatus::Online);
    assert!(!ordinary.room.detail.room.is_replay);
    let replay = service(Arc::new(Directory::new(true)))
        .enter_room(&room(LivePlatform::Douyu, "42"), &cancel)
        .await
        .unwrap();
    assert_eq!(replay.room.status, RoomStatus::Replay);
    assert!(!replay.room.detail.room.is_live);
    assert!(replay.room.detail.room.is_replay);
    assert!(replay.streams.is_empty());
}

struct Passport {
    polls: AtomicUsize,
    pending_nav: Notify,
    release_nav: Notify,
    block_nav: bool,
    nav_rejection: std::sync::atomic::AtomicI64,
}

#[async_trait]
impl HttpFetcher for Passport {
    async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
        if request.url.ends_with("/spi") {
            return Ok(HttpResponse::new(404, ""));
        }
        if request.url.ends_with("/generate") {
            assert_eq!(request.headers["Referer"], "https://www.bilibili.com/");
            assert_eq!(request.headers["Origin"], "https://www.bilibili.com");
            return Ok(response(
                json!({"code":0,"data":{"qrcode_key":"key","url":"https://account.bilibili.com/h5/account-h5/auth/scan-web"}}),
            ));
        }
        if request.url.ends_with("/poll") {
            let code = match self.polls.fetch_add(1, Ordering::SeqCst) {
                0 => 86101,
                1 => 86090,
                _ => 0,
            };
            if code == 0 && !self.block_nav {
                let mut resp = response(
                    json!({"code":0,"data":{"code":0,"url":"https://passport.biligame.com/crossDomain?SESSDATA=session&DedeUserID=3003"}}),
                );
                resp.headers.append("set-cookie", "sid=abc,def; Secure".parse().unwrap());
                return Ok(resp);
            }
            let mut resp = response(json!({"code":0,"data":{"code":code}}));
            if code == 0 {
                resp.headers.append(
                    "set-cookie",
                    "SESSDATA=session; Secure; HttpOnly".parse().unwrap(),
                );
            }
            return Ok(resp);
        }
        assert!(request.url.ends_with("/nav"));
        assert!(request.headers["Cookie"].split("; ").any(|pair| pair == "SESSDATA=session"));
        match self.nav_rejection.load(Ordering::SeqCst) {
            412 => return Ok(HttpResponse::new(412, "")),
            0 => (),
            code => return Ok(response(json!({"code":code}))),
        }
        if self.block_nav {
            self.pending_nav.notify_one();
            self.release_nav.notified().await;
        }
        Ok(response(
            json!({"code":0,"data":{"isLogin":true,"uname":"Viewer","mid":1001}}),
        ))
    }
}

fn passport(block_nav: bool) -> Arc<Passport> {
    Arc::new(Passport {
        polls: AtomicUsize::new(0),
        pending_nav: Notify::new(),
        release_nav: Notify::new(),
        block_nav,
        nav_rejection: std::sync::atomic::AtomicI64::new(0),
    })
}

#[tokio::test]
async fn qr_states_and_secure_storage_are_isolated() {
    let http = passport(false);
    let store = Arc::new(MemorySecureStore::default());
    store.set("pan:bilibili", "cookie", "pan-session").unwrap();
    let clock = Arc::new(FakeClock::default());
    let account = BilibiliAccount::new(http, store.clone(), clock.clone());
    let qr = account.start_qr_login().await.unwrap();
    assert_eq!(
        account.poll_qr_login(&qr.session_id).await.unwrap(),
        QrLoginStatus::WaitingScan
    );
    assert_eq!(
        account.poll_qr_login(&qr.session_id).await.unwrap(),
        QrLoginStatus::PendingConfirm
    );
    assert!(
        matches!(account.poll_qr_login(&qr.session_id).await.unwrap(), QrLoginStatus::Confirmed(account) if account.account_ref == "1001")
    );
    assert!(
        account
            .verify_session()
            .await
            .unwrap()
            .unwrap()
            .authenticated
    );
    assert!(store.get("live:bilibili", "cookie").unwrap().is_some());
    account.clear_session().unwrap();
    assert!(store.get("live:bilibili", "cookie").unwrap().is_none());
    assert_eq!(
        store.get("pan:bilibili", "cookie").unwrap().as_deref(),
        Some("pan-session")
    );
    let qr = account.start_qr_login().await.unwrap();
    clock.advance_ms(180_000);
    assert_eq!(
        account.poll_qr_login(&qr.session_id).await.unwrap(),
        QrLoginStatus::Expired
    );
}

#[tokio::test]
async fn cancel_and_clear_reject_inflight_confirmation() {
    for clear in [false, true] {
        let http = passport(true);
        http.polls.store(2, Ordering::SeqCst);
        let store = Arc::new(MemorySecureStore::default());
        let old_cookie = "SESSDATA=old-session";
        store.set("live:bilibili", "cookie", old_cookie).unwrap();
        let account = Arc::new(BilibiliAccount::new(
            http.clone(),
            store,
            Arc::new(FakeClock::default()),
        ));
        let qr = account.start_qr_login().await.unwrap();
        let poll = tokio::spawn({
            let account = account.clone();
            let key = qr.session_id.clone();
            async move { account.poll_qr_login(&key).await }
        });
        http.pending_nav.notified().await;
        assert_eq!(account.raw_cookie().unwrap().as_deref(), Some(old_cookie));
        if clear {
            account.clear_session().unwrap();
        } else {
            assert!(account.cancel_qr_login(&qr.session_id));
        }
        http.release_nav.notify_one();
        assert_eq!(poll.await.unwrap().unwrap_err().code, ErrorCode::Cancelled);
        let expected = if clear { None } else { Some(old_cookie) };
        assert_eq!(account.raw_cookie().unwrap().as_deref(), expected);
    }
}

#[tokio::test]
async fn confirm_qr_preserves_existing_cookie_when_identity_fails() {
    let http = passport(false);
    let store = Arc::new(MemorySecureStore::default());
    let account = BilibiliAccount::new(http.clone(), store.clone(), Arc::new(FakeClock::default()));
    let old_cookie = "SESSDATA=old-session";
    store.set("live:bilibili", "cookie", old_cookie).unwrap();
    for rejection in [412, -101] {
        http.polls.store(2, Ordering::SeqCst);
        http.nav_rejection.store(rejection, Ordering::SeqCst);
        let qr = account.start_qr_login().await.unwrap();
        let error = account.poll_qr_login(&qr.session_id).await.unwrap_err();
        assert_eq!(error.code, ErrorCode::UpstreamRejected);
        let stored = store.get("live:bilibili", "cookie").unwrap();
        assert_eq!(stored.as_deref(), Some(old_cookie));
    }
}

#[tokio::test]
async fn huya_online_room_without_profile_stream_uses_mobile_html() {
    let playback = service(Arc::new(Directory::new(false)))
        .enter_room(&room(LivePlatform::Huya, "888"), &CancellationToken::new())
        .await.unwrap();
    assert_eq!(playback.streams.len(), 1);
    assert_eq!(playback.streams[0].url, "https://huya.example.invalid/stream.flv");
    assert_eq!(playback.streams[0].headers["Referer"], "https://www.huya.com/");
}

fn message(text: &str) -> LiveDanmakuItem {
    LiveDanmakuItem {
        text: text.into(),
        sender: None,
        color_rgb: None,
        received_at_ms: 1,
        super_chat: None,
    }
}

#[tokio::test]
async fn xml_danmaku_and_room_generations() {
    let items = parse_danmaku_xml(include_str!(
        "../../../../docs/rebuild/fixtures/sample_danmaku.xml"
    ))
    .unwrap();
    assert_eq!(
        items
            .iter()
            .map(|item| (item.at_ms, item.mode))
            .collect::<Vec<_>>(),
        vec![
            (500, DanmakuMode::Scrolling),
            (2250, DanmakuMode::Top),
            (5000, DanmakuMode::Bottom),
            (12500, DanmakuMode::Scrolling)
        ]
    );
    assert!(items[3].item.text.contains("& 特殊符号 <ok>"));
    let manager = LiveDanmakuManager::default();
    manager.set_blocked_words(["spam".into()]);
    let a_key = room(LivePlatform::Bilibili, "1");
    let a = manager.enter_room(a_key.clone());
    assert!(manager.accept(&a, message("queued")));
    let b = manager.enter_room(room(LivePlatform::Huya, "2"));
    assert!(a.cancel.is_cancelled());
    assert!(!manager.accept(&a, message("late")));
    manager
        .run_stream(&a, futures_util::stream::pending())
        .await
        .unwrap();
    assert!(!manager.accept(&b, message("SPAM")));
    assert!(manager.drain(&b).is_empty());
    assert!(manager.accept(&b, message("B")));
    assert_eq!(manager.drain(&b), vec![message("B")]);
    let a_again = manager.enter_room(a_key);
    assert_ne!(a.room_generation, a_again.room_generation);
    assert!(!manager.accept(&a, message("late")));
    manager.leave_room();
    assert!(a_again.cancel.is_cancelled());
    assert!(!manager.accept(&a_again, message("closed")));
}
