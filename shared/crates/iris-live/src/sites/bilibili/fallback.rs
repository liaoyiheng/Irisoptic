use iris_model::{CancellationToken, IrisError, LiveCategory, LiveRoomDetail};
use serde_json::Value;

use super::{
    ALL_ROOMS, BilibiliAdapter, CATEGORY_ROOMS, RoomDetail, RoomStatus, http_status, id,
    normalize_image_url, parse_room, parse_room_category, protocol, status, text,
};

pub(super) const ROOM_LIST: &str = "/room/v3/area/getRoomList";

impl BilibiliAdapter {
    pub(super) async fn room_list_data(
        &self,
        category: Option<&LiveCategory>,
        page: u32,
        cancel: &CancellationToken,
    ) -> Result<Value, IrisError> {
        let (parent, area) = match category {
            Some(category) => match category.parent_id.as_deref() {
                Some(parent) => (parent, category.id.as_str()),
                None => (category.id.as_str(), "0"),
            },
            None => ("0", "0"),
        };
        let page = page.to_string();
        let query = [
            ("platform", "web"),
            ("parent_area_id", parent),
            ("cate_id", "0"),
            ("area_id", area),
            ("sort_type", "online"),
            ("page", page.as_str()),
            ("page_size", "30"),
        ];
        match self.data(ROOM_LIST, &query, None, cancel).await {
            Err(error) if http_status(&error) == Some(404) => {
                let mut query = vec![
                    ("page", page.as_str()),
                    ("page_size", "30"),
                    ("sort", "online"),
                ];
                let path = if category.is_some() {
                    query.extend([("parent_area_id", parent), ("area_id", area)]);
                    CATEGORY_ROOMS
                } else {
                    ALL_ROOMS
                };
                self.data(path, &query, None, cancel).await
            }
            result => result,
        }
    }

    pub(super) async fn fallback_room_detail(
        &self,
        query: &[(&str, &str)],
        cancel: &CancellationToken,
    ) -> Result<RoomDetail, IrisError> {
        let row = self.data("/room/v1/Room/get_info", query, None, cancel).await?;
        let mut detail = parse_room_detail(&row, &Value::Null)?;
        if let Some(uid) = id(&row["uid"])
            && let Ok(master) = self
                .data("/live_user/v1/Master/info", &[("uid", &uid)], None, cancel)
                .await
        {
            let info = &master["info"];
            let room = &mut detail.detail.room;
            if let Some(anchor) = text(&info["uname"]) {
                room.anchor_name = anchor.to_owned();
            }
            if let Some(avatar) = text(&info["face"]).and_then(normalize_image_url) {
                room.anchor_avatar_url = Some(avatar);
            }
        }
        Ok(detail)
    }
}

pub(super) fn use_room_detail_fallback(error: &IrisError) -> bool {
    http_status(error).is_some_and(|status| !(200..300).contains(&status))
        || error
            .details
            .as_ref()
            .and_then(|details| details["businessCode"].as_i64())
            == Some(-352)
}

pub(super) fn parse_room_detail(row: &Value, anchor: &Value) -> Result<RoomDetail, IrisError> {
    let status = status(row, RoomStatus::Unknown);
    let room = parse_room(row, text(&anchor["uname"]), text(&anchor["face"]), status)
        .ok_or_else(|| protocol("Missing Bilibili room identity"))?;
    Ok(RoomDetail {
        status,
        detail: LiveRoomDetail {
            room,
            description: text(&row["description"]).map(str::to_owned),
            category: parse_room_category(row),
            qualities: Vec::new(),
        },
    })
}
