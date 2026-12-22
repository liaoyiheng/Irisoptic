mod account;
mod fallback;
mod wbi;
pub use account::{BilibiliAccount, QrLoginStatus};
pub(crate) use wbi::BilibiliWbiCache;

use std::{collections::BTreeSet, sync::Arc};

use async_trait::async_trait;
use iris_model::{
    CancellationToken, HttpFetcher, HttpRequest, IrisError, LiveCategory, LivePlatform,
    LiveQualityOption, MediaFormatHint,
};
use serde_json::Value;

use super::{
    auth_required, business_error, candidate, fetch_json, first_text, flag, i64_value, id,
    normalize_image_url, protocol, room_id, rows, summary, text, u64_value,
};
use crate::registry::{
    Category, LivePlatformAdapter, RoomCard, RoomDetail, RoomPage, RoomPlayback, RoomStatus,
    room_page, room_playback,
};

const API: &str = "https://api.live.bilibili.com";
const SITE: &str = "https://live.bilibili.com/";
const ORIGIN: &str = "https://live.bilibili.com";
const RECOMMEND: &str = "/xlive/web-interface/v1/webMain/getUserRecommend";
const ALL_ROOMS: &str = "/xlive/web-interface/v1/second/getListByArea";
const CATEGORY_ROOMS: &str = "/xlive/web-interface/v1/second/getList";
const PLAY_INFO: &str = "/xlive/web-room/v2/index/getRoomPlayInfo";

pub struct BilibiliAdapter {
    http: Arc<dyn HttpFetcher>,
    account: Arc<BilibiliAccount>,
    wbi: BilibiliWbiCache,
}

impl BilibiliAdapter {
    pub fn new(http: Arc<dyn HttpFetcher>, account: Arc<BilibiliAccount>) -> Self {
        let wbi = account.wbi.clone();
        Self { http, account, wbi }
    }

    async fn data(
        &self,
        path: &str,
        query: &[(&str, &str)],
        cookie: Option<&str>,
        cancel: &CancellationToken,
    ) -> Result<Value, IrisError> {
        let mut request = HttpRequest::get(format!("{API}{path}"));
        request.headers.insert("Referer".into(), SITE.into());
        let signed_endpoint = matches!(path, ALL_ROOMS | CATEGORY_ROOMS | PLAY_INFO);
        let query = query
            .iter()
            .map(|(key, value)| ((*key).into(), (*value).into()))
            .collect();
        let (query, visitor) = if signed_endpoint {
            request.headers.insert("Origin".into(), ORIGIN.into());
            self.wbi.sign_query(&*self.http, query, cancel).await
        } else {
            (query, None)
        };
        request.query = query;
        let prefer_recommend = path == ALL_ROOMS && visitor.is_some();
        if let Some(cookie) = cookie.or(visitor.as_deref()) {
            request.headers.insert("Cookie".into(), cookie.into());
        }
        if prefer_recommend {
            let mut base: Vec<(String, String)> = request
                .query
                .iter()
                .filter(|(k, _)| k != "wts" && k != "w_rid")
                .cloned()
                .collect();
            if !base.iter().any(|(k, _)| k == "platform") {
                base.push(("platform".into(), "web".into()));
            }
            let (signed, _) = self.wbi.sign_query(&*self.http, base, cancel).await;
            let mut recommend = request.clone();
            recommend.url = format!("{API}{RECOMMEND}");
            recommend.query = signed;
            if let Ok(data) = self.fetch_data(recommend, cancel).await
                && data["list"].is_array()
            {
                return Ok(data);
            }
        }
        self.fetch_data(request, cancel).await
    }

    async fn fetch_data(
        &self,
        request: HttpRequest,
        cancel: &CancellationToken,
    ) -> Result<Value, IrisError> {
        let mut root = fetch_json(&*self.http, request, cancel).await?;
        check_code(&root)?;
        Ok(root["data"].take())
    }

    async fn authenticated_play_info(
        &self,
        room: &str,
        quality: &str,
        cancel: &CancellationToken,
    ) -> Result<Option<Value>, IrisError> {
        let Some((cookie, account_cancel)) = self.account.verified_cookie()? else {
            return Ok(None);
        };
        tokio::select! {
            biased;
            _ = account_cancel.cancelled() => Err(super::cancelled()),
            data = self.play_info(room, quality, Some(&cookie), cancel) => data.map(Some),
        }
    }

    async fn play_info(
        &self,
        room: &str,
        quality: &str,
        cookie: Option<&str>,
        cancel: &CancellationToken,
    ) -> Result<Value, IrisError> {
        self.data(
            PLAY_INFO,
            &[
                ("room_id", room),
                ("qn", quality),
                ("protocol", "0,1"),
                ("format", "0,1,2"),
                ("codec", "0,1"),
                ("platform", "web"),
            ],
            cookie,
            cancel,
        )
        .await
    }
}

fn http_status(error: &IrisError) -> Option<u64> {
    error.details.as_ref()?.get("httpStatus")?.as_u64()
}

pub(super) fn check_code(value: &Value) -> Result<(), IrisError> {
    match i64_value(&value["code"]) {
        Some(0) => Ok(()),
        Some(code) => Err(business_error(code)),
        None => Err(protocol("Missing Bilibili response code")),
    }
}

#[async_trait]
impl LivePlatformAdapter for BilibiliAdapter {
    fn platform(&self) -> LivePlatform {
        LivePlatform::Bilibili
    }

    async fn categories(&self, cancel: &CancellationToken) -> Result<Vec<Category>, IrisError> {
        let data = self
            .data(
                "/room/v1/Area/getList",
                &[("need_entrance", "1"), ("parent_id", "0")],
                None,
                cancel,
            )
            .await?;
        if !data.is_array() {
            return Err(protocol("Missing Bilibili categories"));
        }
        let mut categories = Vec::new();
        for row in rows(&data) {
            let Some(parent) = parse_category(row, None) else {
                continue;
            };
            let parent_id = parent.category.id.clone();
            categories.push(parent);
            categories.extend(
                rows(&row["list"]).filter_map(|child| parse_category(child, Some(&parent_id))),
            );
        }
        Ok(categories)
    }

    async fn rooms(
        &self,
        category: Option<&LiveCategory>,
        page: u32,
        cancel: &CancellationToken,
    ) -> Result<RoomPage, IrisError> {
        let data = self.room_list_data(category, page, cancel).await?;
        let list = data["list"]
            .as_array()
            .ok_or_else(|| protocol("Missing Bilibili room list"))?;
        let cards = list.iter().filter_map(|row| {
            if let Some(category) = category.filter(|category| category.parent_id.is_some()) {
                if id(&row["area_id"]).is_some_and(|id| id != category.id) {
                    return None;
                }
            }
            Some(RoomCard {
                room: parse_room(row, text(&row["uname"]), None, RoomStatus::Online)?,
                category: parse_room_category(row).or_else(|| category.cloned()),
            })
        });
        Ok(room_page(
            cards,
            page,
            flag(&data["has_more"]).unwrap_or(list.len() >= 30),
        ))
    }

    async fn room_detail(
        &self,
        id: &str,
        cancel: &CancellationToken,
    ) -> Result<RoomDetail, IrisError> {
        let query = [("room_id", room_id(id)?)];
        match self
            .data("/xlive/web-room/v1/index/getInfoByRoom", &query, None, cancel)
            .await
        {
            Ok(data) => fallback::parse_room_detail(
                &data["room_info"],
                &data["anchor_info"]["base_info"],
            ),
            Err(error) if fallback::use_room_detail_fallback(&error) => {
                self.fallback_room_detail(&query, cancel).await
            }
            Err(error) => Err(error),
        }
    }

    async fn resolve_streams(
        &self,
        room: RoomDetail,
        quality: Option<&str>,
        cancel: &CancellationToken,
    ) -> Result<RoomPlayback, IrisError> {
        let requested = quality.unwrap_or("0");
        room_id(requested)?;
        let room_number = room.detail.room.key.room_id.clone();
        room_id(&room_number)?;
        let quality_number = requested
            .parse::<u32>()
            .map_err(|_| IrisError::invalid_input("Invalid Bilibili quality"))?;
        let mut outcome = room_playback(room, quality);
        let default_quality = quality_number == 0;
        let authenticated = if default_quality {
            self.authenticated_play_info(&room_number, requested, cancel).await?
        } else {
            None
        };
        let data = match authenticated {
            Some(data) => data,
            None => self.play_info(&room_number, requested, None, cancel).await?,
        };
        let (qualities, streams) = parse_play_info(&data)?;
        let exact = streams.iter().any(|stream| stream.quality_id == requested);
        let needs_auth = !default_quality && !exact
            && qualities.iter().any(|option| option.id == requested && option.requires_auth);
        outcome.room.detail.qualities = qualities;
        outcome.streams = streams;
        if needs_auth {
            if let Some(signed) = self.authenticated_play_info(&room_number, requested, cancel).await? {
                let (qualities, streams) = parse_play_info(&signed)?;
                if streams.iter().any(|stream| stream.quality_id == requested) {
                    outcome.room.detail.qualities = qualities;
                    outcome.streams = streams;
                    retain_quality(&mut outcome, requested);
                    return Ok(outcome);
                }
            }
            outcome.quality_error = Some(auth_required());
        } else if exact {
            retain_quality(&mut outcome, requested);
        } else if !default_quality {
            outcome.quality_error = Some(IrisError::new(
                iris_model::ErrorCode::PlaybackUnsupported,
                "Bilibili returned a different quality",
            ));
        }
        Ok(outcome)
    }
}

fn retain_quality(outcome: &mut RoomPlayback, quality: &str) {
    outcome
        .streams
        .retain(|stream| stream.quality_id == quality);
    for option in &mut outcome.room.detail.qualities {
        if option.id == quality {
            option.requires_auth = false;
        }
    }
}

fn parse_category(row: &Value, parent: Option<&str>) -> Option<Category> {
    Some(Category {
        category: LiveCategory {
            id: id(&row["id"])?,
            name: text(&row["name"])?.into(),
            parent_id: parent.map(str::to_owned),
        },
        image_url: text(&row["pic"]).and_then(normalize_image_url),
    })
}

fn parse_room_category(row: &Value) -> Option<LiveCategory> {
    Some(LiveCategory {
        id: id(&row["area_id"])?,
        name: first_text(row, &["area_name", "parent_name", "parent_area_name"])?.into(),
        parent_id: id(&row["parent_area_id"]).or_else(|| id(&row["parent_id"])),
    })
}

fn status(row: &Value, fallback: RoomStatus) -> RoomStatus {
    match i64_value(&row["live_status"]) {
        Some(0) => RoomStatus::Offline,
        Some(1) => RoomStatus::Online,
        Some(2) => RoomStatus::Replay,
        _ => fallback,
    }
}

fn parse_room(
    row: &Value,
    anchor: Option<&str>,
    avatar: Option<&str>,
    fallback: RoomStatus,
) -> Option<iris_model::LiveRoomSummary> {
    Some(summary(
        LivePlatform::Bilibili,
        id(&row["room_id"]).or_else(|| id(&row["roomid"]))?,
        text(&row["title"]),
        anchor,
        (
            first_text(row, &["cover", "system_cover", "user_cover", "keyframe"]),
            avatar.or_else(|| first_text(row, &["face", "uface", "avatar"])),
        ),
        u64_value(&row["online"]),
        status(row, fallback),
    ))
}

#[test]
fn directory_normalizes_cover_and_avatar() {
    let row = serde_json::json!({"roomid":42,"cover":" ","user_cover":"http://img.example.org/bili.jpg","face":"//img.example.org/anchor.jpg"});
    let room = parse_room(&row, None, None, RoomStatus::Online).unwrap();
    assert_eq!(room.cover_url.as_deref(), Some("https://img.example.org/bili.jpg"));
    assert_eq!(room.anchor_avatar_url.as_deref(), Some("https://img.example.org/anchor.jpg"));
}

fn parse_play_info(
    data: &Value,
) -> Result<(Vec<LiveQualityOption>, Vec<iris_model::LiveStreamCandidate>), IrisError> {
    let play = data
        .pointer("/playurl_info/playurl")
        .filter(|play| play.is_object())
        .ok_or_else(|| protocol("Missing Bilibili play information"))?;
    let mut accepted = BTreeSet::new();
    let mut seen = BTreeSet::new();
    let mut streams = Vec::new();
    for stream in rows(&play["stream"]) {
        for format in rows(&stream["format"]) {
            let hint = match text(&format["format_name"]) {
                Some("flv") => MediaFormatHint::Flv,
                Some("ts" | "fmp4") if text(&stream["protocol_name"]) == Some("http_hls") => {
                    MediaFormatHint::Hls
                }
                _ => continue,
            };
            for codec in rows(&format["codec"]) {
                accepted.extend(rows(&codec["accept_qn"]).filter_map(id));
                let (Some(base), Some(quality)) =
                    (text(&codec["base_url"]), id(&codec["current_qn"]))
                else {
                    continue;
                };
                for url_info in rows(&codec["url_info"]) {
                    let Some(host) = text(&url_info["host"]) else {
                        continue;
                    };
                    let url = format!(
                        "{host}{base}{}",
                        text(&url_info["extra"]).unwrap_or_default()
                    );
                    if seen.insert((quality.clone(), url.clone())) {
                        streams.extend(candidate(&url, &quality, hint, SITE));
                    }
                }
            }
        }
    }
    let qualities = rows(&play["g_qn_desc"])
        .filter_map(|row| {
            let id = id(&row["qn"])?;
            let current = streams.iter().any(|stream| stream.quality_id == id);
            let restricted = flag(&row["need_login"])
                .or_else(|| flag(&row["requires_login"]))
                .unwrap_or_else(|| id.parse::<u32>().is_ok_and(|qn| qn >= 400));
            if !current && !restricted && !accepted.contains(&id) {
                return None;
            }
            Some(LiveQualityOption {
                id,
                label: text(&row["desc"])?.into(),
                requires_auth: !current && restricted,
            })
        })
        .collect();
    Ok((qualities, streams))
}

#[cfg(test)]
mod tests {
    use std::sync::atomic::{AtomicUsize, Ordering};

    use iris_model::{FakeClock, HttpResponse, MemorySecureStore};
    use serde_json::json;

    use super::*;

    #[derive(Default)]
    struct SignedHttp {
        bootstrap_calls: AtomicUsize,
        live_calls: AtomicUsize,
    }

    #[async_trait]
    impl HttpFetcher for SignedHttp {
        async fn send(&self, req: HttpRequest) -> Result<HttpResponse, IrisError> {
            let url = req.resolved_url()?;
            let data = match url.path() {
                "/x/frontend/finger/spi" => {
                    self.bootstrap_calls.fetch_add(1, Ordering::SeqCst);
                    json!({"code":0,"data":{"b_3":"fixture3","b_4":"fixture4"}})
                }
                "/x/web-interface/nav" => {
                    self.bootstrap_calls.fetch_add(1, Ordering::SeqCst);
                    assert!(req.headers["Cookie"] == "buvid3=fixture3; buvid4=fixture4");
                    json!({"code":-101,"data":{"wbi_img":{
                        "img_url":"https://example.invalid/7cd084941338484aae1ad9425b84077c.png",
                        "sub_url":"https://example.invalid/4932caff0ff746eab6f01bf08b70ac45.png"
                    }}})
                }
                fallback::ROOM_LIST => return Ok(HttpResponse::new(404, "")),
                path @ (RECOMMEND | ALL_ROOMS | CATEGORY_ROOMS | PLAY_INFO) => {
                    self.live_calls.fetch_add(1, Ordering::SeqCst);
                    assert_eq!(req.headers["Referer"], SITE);
                    assert_eq!(req.headers["Origin"], ORIGIN);
                    assert!(req.headers["Cookie"] == "buvid3=fixture3; buvid4=fixture4");
                    assert!(
                        url.query_pairs()
                            .any(|(key, value)| key == "w_rid" && value.len() == 32)
                    );
                    assert!(
                        url.query_pairs()
                            .any(|(key, value)| key == "wts" && value.parse::<u64>().is_ok())
                    );
                    if path == RECOMMEND {
                        return Ok(HttpResponse::new(404, ""));
                    }
                    json!({"code":0,"data":{"list":[]}})
                }
                _ => panic!("Unexpected fixture endpoint"),
            };
            Ok(HttpResponse::new(200, data.to_string()))
        }
    }

    #[tokio::test]
    async fn signs_live_endpoints_and_reuses_guest_bootstrap() {
        let http = Arc::new(SignedHttp::default());
        let account = Arc::new(BilibiliAccount::new(
            http.clone(),
            Arc::new(MemorySecureStore::default()),
            Arc::new(FakeClock::default()),
        ));
        let adapter = BilibiliAdapter::new(http.clone(), account);
        let cancel = CancellationToken::new();
        adapter.rooms(None, 1, &cancel).await.unwrap();
        let category = LiveCategory {
            id: "2".into(),
            name: "Fixture".into(),
            parent_id: None,
        };
        adapter.rooms(Some(&category), 1, &cancel).await.unwrap();
        adapter.play_info("42", "0", None, &cancel).await.unwrap();
        assert_eq!(http.bootstrap_calls.load(Ordering::SeqCst), 2);
        assert_eq!(http.live_calls.load(Ordering::SeqCst), 4);
    }
}
