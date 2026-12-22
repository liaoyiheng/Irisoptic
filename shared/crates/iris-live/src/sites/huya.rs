#[path = "huya_streams.rs"]
mod streams;

use std::{
    sync::Arc,
    time::{SystemTime, UNIX_EPOCH},
};

use async_trait::async_trait;
use futures_util::future::join_all;
use iris_model::{
    CancellationToken, ErrorCode, HttpFetcher, HttpRequest, IrisError, LiveCategory, LivePlatform,
    LiveQualityOption, LiveRoomDetail,
};
use serde_json::Value;

use super::{
    business_error, fetch_json, first_text, flag, i64_value, id, normalize_image_url, protocol,
    request, room_id, rows, summary, text, u64_value,
};
use crate::registry::{
    Category, LivePlatformAdapter, RoomCard, RoomDetail, RoomPage, RoomPlayback, RoomStatus,
    room_page, room_playback,
};

const SITE: &str = "https://www.huya.com/";
const MOBILE_UA: &str = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";
const PARENTS: [(&str, &str); 4] = [("1", "网游"), ("2", "单机"), ("3", "娱乐"), ("8", "手游")];

pub struct HuyaAdapter {
    http: Arc<dyn HttpFetcher>,
}

impl HuyaAdapter {
    pub fn new(http: Arc<dyn HttpFetcher>) -> Self {
        Self { http }
    }

    async fn data(
        &self,
        url: &str,
        query: &[(&str, &str)],
        cancel: &CancellationToken,
    ) -> Result<Value, IrisError> {
        let mut request = HttpRequest::get(url);
        request.query = query
            .iter()
            .map(|(key, value)| ((*key).into(), (*value).into()))
            .collect();
        request.headers.insert("Referer".into(), SITE.into());
        let mut value = fetch_json(&*self.http, request, cancel).await?;
        if let Some(code) = i64_value(&value["status"]).or_else(|| i64_value(&value["code"])) {
            if !matches!(code, 0 | 200) {
                return Err(business_error(code));
            }
        }
        if value["data"].is_null() {
            return Err(protocol("Missing Huya response data"));
        }
        Ok(value["data"].take())
    }

    async fn profile(&self, id: &str, cancel: &CancellationToken) -> Result<Value, IrisError> {
        self.data(
            "https://mp.huya.com/cache.php",
            &[
                ("m", "Live"),
                ("do", "profileRoom"),
                ("roomid", room_id(id)?),
            ],
            cancel,
        )
        .await
    }

    async fn mobile_streams(
        &self,
        id: &str,
        bitrate: &str,
        cancel: &CancellationToken,
    ) -> Result<Vec<iris_model::LiveStreamCandidate>, IrisError> {
        let mut req = HttpRequest::get(format!("https://m.huya.com/{}", room_id(id)?));
        req.headers.insert("Referer".into(), SITE.into());
        req.headers.insert("User-Agent".into(), MOBILE_UA.into());
        let response = request(&*self.http, req, cancel).await?;
        let html =
            std::str::from_utf8(&response.body).map_err(|_| protocol("Invalid Huya room HTML"))?;
        Ok(streams::html_candidates(html, bitrate, now_ms()))
    }
}

#[async_trait]
impl LivePlatformAdapter for HuyaAdapter {
    fn platform(&self) -> LivePlatform {
        LivePlatform::Huya
    }

    async fn categories(&self, cancel: &CancellationToken) -> Result<Vec<Category>, IrisError> {
        let results = join_all(PARENTS.iter().map(|(id, name)| async move {
            let data = self
                .data(
                    "https://live.cdn.huya.com/liveconfig/game/bussLive",
                    &[("bussType", id)],
                    cancel,
                )
                .await?;
            let list = data
                .as_array()
                .or_else(|| data["datas"].as_array())
                .ok_or_else(|| protocol("Missing Huya category list"))?;
            let category = LiveCategory {
                id: (*id).into(),
                name: (*name).into(),
                parent_id: None,
            };
            let mut categories = vec![Category {
                category,
                image_url: None,
            }];
            categories.extend(list.iter().filter_map(|row| {
                Some(Category {
                    category: LiveCategory {
                        id: super::id(&row["gid"])?,
                        name: first_text(row, &["gameFullName", "gameShortName"])?.into(),
                        parent_id: Some((*id).into()),
                    },
                    image_url: first_text(row, &["gameImg", "pic"]).and_then(normalize_image_url),
                })
            }));
            Ok::<_, IrisError>(categories)
        }))
        .await;
        if cancel.is_cancelled() {
            return Err(super::cancelled());
        }
        let mut categories = Vec::new();
        let mut error = None;
        for result in results {
            match result {
                Ok(items) => categories.extend(items),
                Err(failure) => {
                    error.get_or_insert(failure);
                }
            }
        }
        if categories.is_empty() {
            return Err(error.unwrap_or_else(|| protocol("Missing Huya categories")));
        }
        Ok(categories)
    }

    async fn rooms(
        &self,
        category: Option<&LiveCategory>,
        page: u32,
        cancel: &CancellationToken,
    ) -> Result<RoomPage, IrisError> {
        let game = category.map_or("0", |category| category.id.as_str());
        let page_string = page.to_string();
        let data = self
            .data(
                "https://www.huya.com/cache.php",
                &[
                    ("m", "LiveList"),
                    ("do", "getLiveListByPage"),
                    ("gameId", game),
                    ("tagAll", "0"),
                    ("page", &page_string),
                ],
                cancel,
            )
            .await?;
        let list = data["datas"]
            .as_array()
            .ok_or_else(|| protocol("Missing Huya room list"))?;
        let cards = list.iter().filter_map(|row| {
            if category.is_some() && id(&row["gid"]).is_some_and(|id| id != game) {
                return None;
            }
            Some(RoomCard {
                room: room_summary(row, status(row, RoomStatus::Online))?,
                category: room_category(row, category),
            })
        });
        Ok(room_page(
            cards,
            page,
            u64_value(&data["totalPage"])
                .map_or(list.len() >= 120, |total| u64::from(page) < total),
        ))
    }

    async fn room_detail(
        &self,
        id: &str,
        cancel: &CancellationToken,
    ) -> Result<RoomDetail, IrisError> {
        parse_profile(&self.profile(id, cancel).await?, id)
    }

    async fn resolve_streams(
        &self,
        room: RoomDetail,
        quality: Option<&str>,
        cancel: &CancellationToken,
    ) -> Result<RoomPlayback, IrisError> {
        let id = room.detail.room.key.room_id.clone();
        let data = self.profile(&id, cancel).await?;
        let detail = parse_profile(&data, &id)?;
        let mut outcome = room_playback(detail, quality);
        if outcome.room.status != RoomStatus::Online {
            return Ok(outcome);
        }
        let quality = quality.unwrap_or("0");
        if !outcome
            .room
            .detail
            .qualities
            .iter()
            .any(|option| option.id == quality)
        {
            return Err(IrisError::invalid_input("Unknown Huya quality"));
        }
        outcome.streams = streams::candidates(&data["stream"], quality, now_ms());
        if outcome.streams.is_empty() {
            match self.mobile_streams(&id, quality, cancel).await {
                Ok(streams) => outcome.streams = streams,
                Err(error) if error.code == ErrorCode::Cancelled => return Err(error),
                Err(error) => outcome.quality_error = Some(error),
            }
        }
        if outcome.streams.is_empty() && outcome.quality_error.is_none() {
            outcome.quality_error = Some(IrisError::new(
                ErrorCode::PlaybackUnsupported,
                "Huya supplied no playable guest stream",
            ));
        }
        Ok(outcome)
    }
}

pub(super) fn room_avatar(row: &Value) -> Option<&str> {
    first_text(row, &["avatar180", "avatar", "avatar52", "headPic"])
}

fn room_summary(row: &Value, status: RoomStatus) -> Option<iris_model::LiveRoomSummary> {
    Some(summary(
        LivePlatform::Huya,
        id(&row["profileRoom"])?,
        first_text(row, &["introduction", "roomName"]),
        text(&row["nick"]),
        (text(&row["screenshot"]), room_avatar(row)),
        u64_value(&row["totalCount"]),
        status,
    ))
}

#[test]
fn directory_normalizes_cover_and_avatar() {
    let row = serde_json::json!({"profileRoom":42,"screenshot":"//img.example.org/huya.jpg","avatar180":"http://img.example.org/anchor.jpg"});
    let room = room_summary(&row, RoomStatus::Online).unwrap();
    assert_eq!(room.cover_url.as_deref(), Some("https://img.example.org/huya.jpg"));
    assert_eq!(room.anchor_avatar_url.as_deref(), Some("https://img.example.org/anchor.jpg"));
}

#[test]
fn profile_uses_anchor_avatar() {
    let data = serde_json::json!({"profileInfo":{"profileRoom":42,"avatar":"//img.example.org/profile.jpg"}});
    let detail = parse_profile(&data, "42").unwrap();
    assert_eq!(detail.detail.room.anchor_avatar_url.as_deref(), Some("https://img.example.org/profile.jpg"));
}

fn room_category(row: &Value, requested: Option<&LiveCategory>) -> Option<LiveCategory> {
    let name = text(&row["gameFullName"])?;
    Some(LiveCategory {
        id: id(&row["gid"])
            .or_else(|| requested.map(|category| category.id.clone()))
            .unwrap_or_default(),
        name: name.into(),
        parent_id: requested.and_then(|category| category.parent_id.clone()),
    })
}

fn status(row: &Value, fallback: RoomStatus) -> RoomStatus {
    if flag(&row["isReplay"]) == Some(true) {
        return RoomStatus::Replay;
    }
    match text(&row["liveStatus"]).or_else(|| text(&row["state"])) {
        Some("ON") => RoomStatus::Online,
        Some("OFF") => RoomStatus::Offline,
        Some("REPLAY") => RoomStatus::Replay,
        _ => match flag(&row["isOn"]).or_else(|| flag(&row["liveStatus"])) {
            Some(true) => RoomStatus::Online,
            Some(false) => RoomStatus::Offline,
            None => fallback,
        },
    }
}

fn parse_profile(data: &Value, requested: &str) -> Result<RoomDetail, IrisError> {
    let live = &data["liveData"];
    let profile = &data["profileInfo"];
    if !live.is_object() && !profile.is_object() && data["liveStatus"].is_null() {
        return Err(protocol("Missing Huya room information"));
    }
    let bootstrap_status = match i64_value(&data["roomInfo"]["eLiveStatus"]) {
        Some(2) => RoomStatus::Online,
        Some(3) => RoomStatus::Scheduled,
        Some(0 | 1) => RoomStatus::Offline,
        _ => RoomStatus::Unknown,
    };
    let status = status(data, status(live, bootstrap_status));
    let room_id = id(&profile["profileRoom"])
        .or_else(|| id(&live["profileRoom"]))
        .unwrap_or_else(|| requested.into());
    let room = summary(
        LivePlatform::Huya,
        room_id,
        first_text(live, &["introduction", "roomName"]),
        text(&live["nick"]).or_else(|| text(&profile["nick"])),
        (text(&live["screenshot"]), room_avatar(profile).or_else(|| room_avatar(live))),
        u64_value(&live["totalCount"]),
        status,
    );
    let mut qualities = Vec::new();
    if status == RoomStatus::Online {
        qualities.extend(rows(&data["stream"]["vMultiStreamInfo"]).filter_map(|row| {
            Some(LiveQualityOption {
                id: u64_value(&row["iBitRate"])?.to_string(),
                label: text(&row["sDisplayName"])?.into(),
                requires_auth: false,
            })
        }));
        if !qualities.iter().any(|quality| quality.id == "0") {
            qualities.insert(
                0,
                LiveQualityOption {
                    id: "0".into(),
                    label: "原画".into(),
                    requires_auth: false,
                },
            );
        }
    }
    Ok(RoomDetail {
        status,
        detail: LiveRoomDetail {
            room,
            description: text(&live["introduction"]).map(str::to_owned),
            category: room_category(live, None),
            qualities,
        },
    })
}

fn now_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_millis() as u64
}
