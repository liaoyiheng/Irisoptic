use std::sync::Arc;

use async_trait::async_trait;
use iris_model::{
    CancellationToken, ErrorCode, HttpFetcher, HttpRequest, IrisError, LiveCategory, LivePlatform,
    LiveQualityOption, LiveRoomDetail, MediaFormatHint,
};
use serde_json::Value;

use super::{
    business_error, candidate, fetch_json, first_text, flag, i64_value, id, normalize_image_url, protocol,
    room_id, rows, summary, text, u64_value,
};
use crate::registry::{
    Category, LivePlatformAdapter, RoomCard, RoomDetail, RoomPage, RoomPlayback, RoomStatus,
    room_page, room_playback,
};

#[path = "douyu_sign.rs"]
mod douyu_sign;
pub use douyu_sign::LiveDouyuPlayback;

const SITE: &str = "https://www.douyu.com/";

/// Supplies playback data for a host with an available Douyu viewer session path.
/// The response uses the normal Douyu `data` envelope and reflects the actual returned rate.
#[async_trait]
pub trait DouyuPlayback: Send + Sync {
    async fn fetch(
        &self,
        room_id: &str,
        rate: &str,
        cdn: Option<&str>,
        cancel: &CancellationToken,
    ) -> Result<Value, IrisError>;
}

pub struct DouyuAdapter {
    http: Arc<dyn HttpFetcher>,
    playback: Option<Arc<dyn DouyuPlayback>>,
}

impl DouyuAdapter {
    pub fn new(http: Arc<dyn HttpFetcher>, playback: Option<Arc<dyn DouyuPlayback>>) -> Self {
        Self { http, playback }
    }

    async fn get(&self, url: String, cancel: &CancellationToken) -> Result<Value, IrisError> {
        let mut request = HttpRequest::get(url);
        request.headers.insert("Referer".into(), SITE.into());
        let value = fetch_json(&*self.http, request, cancel).await?;
        check_code(&value)?;
        Ok(value)
    }
}

#[async_trait]
impl LivePlatformAdapter for DouyuAdapter {
    fn platform(&self) -> LivePlatform {
        LivePlatform::Douyu
    }

    async fn categories(&self, cancel: &CancellationToken) -> Result<Vec<Category>, IrisError> {
        let response = self
            .get("https://m.douyu.com/api/cate/list".into(), cancel)
            .await?;
        let data = &response["data"];
        let parents = data["cate1Info"]
            .as_array()
            .ok_or_else(|| protocol("Missing Douyu categories"))?;
        let mut categories = Vec::new();
        for parent in parents {
            let (Some(parent_id), Some(name)) =
                (id(&parent["cate1Id"]), text(&parent["cate1Name"]))
            else {
                continue;
            };
            categories.push(Category {
                category: LiveCategory {
                    id: parent_id.clone(),
                    name: name.into(),
                    parent_id: None,
                },
                image_url: None,
            });
            categories.extend(rows(&data["cate2Info"]).filter_map(|child| {
                if id(&child["cate1Id"]).as_deref() != Some(&parent_id) {
                    return None;
                }
                Some(Category {
                    category: LiveCategory {
                        id: id(&child["cate2Id"])?,
                        name: text(&child["cate2Name"])?.into(),
                        parent_id: Some(parent_id.clone()),
                    },
                    image_url: text(&child["icon"]).and_then(normalize_image_url),
                })
            }));
        }
        Ok(categories)
    }

    async fn rooms(
        &self,
        category: Option<&LiveCategory>,
        page: u32,
        cancel: &CancellationToken,
    ) -> Result<RoomPage, IrisError> {
        let path = match category {
            Some(category) if category.parent_id.is_some() => format!(
                "gapi/rkc/directory/mixList/2_{}/{page}",
                room_id(&category.id)?
            ),
            Some(category) => format!(
                "gapi/rkc/directory/mixList/1_{}/{page}",
                room_id(&category.id)?
            ),
            None => format!("japi/weblist/apinc/allpage/6/{page}"),
        };
        let response = self.get(format!("{SITE}{path}"), cancel).await?;
        let data = &response["data"];
        let list = data["rl"]
            .as_array()
            .ok_or_else(|| protocol("Missing Douyu room list"))?;
        let cards = list.iter().filter_map(|row| {
            let row_category = directory_category(row, category);
            if category.is_some_and(|category| {
                category.parent_id.is_some()
                    && row_category
                        .as_ref()
                        .is_none_or(|row| row.id != category.id)
            }) {
                return None;
            }
            let status = if flag(&row["videoLoop"]) == Some(true) {
                RoomStatus::Replay
            } else {
                RoomStatus::Online
            };
            let room = directory_summary(row, status)?;
            Some(RoomCard {
                room,
                category: row_category,
            })
        });
        let more = u64_value(&data["pgcnt"])
            .map_or(!list.is_empty() && page < 100, |end| u64::from(page) < end);
        Ok(room_page(cards, page, more))
    }

    async fn room_detail(
        &self,
        id: &str,
        cancel: &CancellationToken,
    ) -> Result<RoomDetail, IrisError> {
        let value = self
            .get(format!("{SITE}betard/{}", room_id(id)?), cancel)
            .await?;
        let row = &value["room"];
        let status = if flag(&row["videoLoop"]) == Some(true) {
            RoomStatus::Replay
        } else {
            match i64_value(&row["show_status"]) {
                Some(1) => RoomStatus::Online,
                Some(_) => RoomStatus::Offline,
                None => RoomStatus::Unknown,
            }
        };
        let real_id = u64_value(&row["room_id"])
            .filter(|rid| *rid > 0)
            .ok_or_else(|| protocol("Missing formal Douyu room ID"))?
            .to_string();
        let avatar = room_avatar(row);
        let room = summary(
            LivePlatform::Douyu,
            real_id,
            text(&row["room_name"]),
            text(&row["nickname"]),
            (text(&row["room_pic"]), avatar.as_deref()),
            u64_value(&row["online"]),
            status,
        );
        Ok(RoomDetail {
            status,
            detail: LiveRoomDetail {
                room,
                description: text(&row["show_details"]).map(str::to_owned),
                category: directory_category(row, None),
                qualities: Vec::new(),
            },
        })
    }

    async fn resolve_streams(
        &self,
        room: RoomDetail,
        quality: Option<&str>,
        cancel: &CancellationToken,
    ) -> Result<RoomPlayback, IrisError> {
        let playback = self.playback.as_ref().ok_or_else(|| {
            IrisError::new(
                ErrorCode::PlaybackUnsupported,
                "Douyu playback path unavailable",
            )
        })?;
        let room_number = room.detail.room.key.room_id.clone();
        let rate = room_id(quality.filter(|rate| !rate.is_empty()).unwrap_or("0"))?;
        let primary = fetch_play(playback.as_ref(), &room_number, rate, None, cancel).await?;
        let mut outcome = room_playback(room, quality);
        outcome.room.detail.qualities = rows(&primary["multirates"])
            .filter_map(|row| {
                Some(LiveQualityOption {
                    id: id(&row["rate"])?,
                    label: text(&row["name"])?.into(),
                    requires_auth: false,
                })
            })
            .collect();
        let actual = id(&primary["rate"]).unwrap_or_else(|| rate.to_owned());
        outcome.streams.extend(parse_stream(&primary, &actual));
        let backup_cdn = rows(&primary["cdnsWithName"])
            .filter_map(|row| text(&row["cdn"]))
            .find(|cdn| text(&primary["cdn"]) != Some(cdn));
        if let Some(cdn) = backup_cdn {
            let backup = fetch_play(playback.as_ref(), &room_number, rate, Some(cdn), cancel).await;
            if cancel.is_cancelled() {
                return Err(super::cancelled());
            }
            let candidate = backup.ok().and_then(|backup| {
                if id(&backup["rate"]).is_some_and(|rate| rate != actual) {
                    return None;
                }
                parse_stream(&backup, &actual).filter(|candidate| {
                    outcome
                        .streams
                        .iter()
                        .all(|existing| existing.url != candidate.url)
                })
            });
            outcome.streams.extend(candidate);
        }
        if outcome.streams.is_empty() || (rate != "0" && rate != actual) {
            outcome.quality_error = Some(IrisError::new(
                ErrorCode::PlaybackUnsupported,
                "Douyu did not return the requested live stream",
            ));
        }
        Ok(outcome)
    }
}

fn room_avatar(row: &Value) -> Option<String> {
    let raw = first_text(row, &["avatar_big", "avatar_mid", "avatar_small", "avatar", "owner_avatar", "av"])?;
    if raw.starts_with("//") || raw.contains(':') {
        return Some(raw.to_owned());
    }
    Some(format!("https://apic.douyucdn.cn/upload/{}", raw.trim_start_matches('/')))
}

fn directory_summary(row: &Value, status: RoomStatus) -> Option<iris_model::LiveRoomSummary> {
    let avatar = room_avatar(row);
    Some(summary(
        LivePlatform::Douyu,
        id(&row["rid"])?,
        text(&row["rn"]),
        text(&row["nn"]),
        (text(&row["rs16"]), avatar.as_deref()),
        u64_value(&row["ol"]),
        status,
    ))
}

#[test]
fn directory_normalizes_cover_and_avatar() {
    let row = serde_json::json!({"rid":42,"rs16":" http://img.example.org/douyu.jpg ","av":"avatar_v3/anchor.jpg"});
    let room = directory_summary(&row, RoomStatus::Online).unwrap();
    assert_eq!(room.cover_url.as_deref(), Some("https://img.example.org/douyu.jpg"));
    assert_eq!(room.anchor_avatar_url.as_deref(), Some("https://apic.douyucdn.cn/upload/avatar_v3/anchor.jpg"));
}

fn check_code(response: &Value) -> Result<(), IrisError> {
    match i64_value(&response["error"]).or_else(|| i64_value(&response["code"])) {
        Some(code) if code != 0 => Err(business_error(code)),
        _ => Ok(()),
    }
}

fn directory_category(row: &Value, requested: Option<&LiveCategory>) -> Option<LiveCategory> {
    Some(LiveCategory {
        id: id(&row["cid2"])?,
        name: text(&row["c2name"]).unwrap_or_default().into(),
        parent_id: id(&row["cid1"])
            .or_else(|| requested.and_then(|category| category.parent_id.clone())),
    })
}

async fn fetch_play(
    playback: &dyn DouyuPlayback,
    room: &str,
    rate: &str,
    cdn: Option<&str>,
    cancel: &CancellationToken,
) -> Result<Value, IrisError> {
    let mut response = tokio::select! {
        biased;
        _ = cancel.cancelled() => return Err(super::cancelled()),
        response = tokio::time::timeout(std::time::Duration::from_secs(10), playback.fetch(room, rate, cdn, cancel)) => {
            response.map_err(|_| IrisError::new(ErrorCode::Timeout, "Douyu playback request timed out").retryable(true))??
        }
    };
    check_code(&response)?;
    if !response["data"].is_object() {
        return Err(protocol("Missing Douyu playback data"));
    }
    Ok(response["data"].take())
}

fn parse_stream(data: &Value, quality: &str) -> Option<iris_model::LiveStreamCandidate> {
    let server = text(&data["rtmp_url"])?;
    let stream = text(&data["rtmp_live"])?;
    let url = format!(
        "{}/{}",
        server.trim_end_matches('/'),
        stream.trim_start_matches('/')
    );
    candidate(&url, quality, MediaFormatHint::Flv, SITE)
}
