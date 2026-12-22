use std::collections::BTreeMap;

use iris_model::{
    ErrorCode, IrisError, LivePlatform, LiveQualityOption, LiveRoomDetail, LiveRoomKey,
    LiveRoomSummary, LiveStreamCandidate, MediaFormatHint,
};

use crate::registry::{RoomCard, RoomDetail, RoomPage, RoomPlayback, RoomStatus, room_playback};

#[derive(Debug, Clone, Copy)]
pub enum PreviewRoom {
    Playable,
    Offline,
    LoginRequired,
    SessionExpired,
}

pub fn room(scenario: PreviewRoom) -> RoomPlayback {
    let status = if matches!(scenario, PreviewRoom::Offline) {
        RoomStatus::Offline
    } else {
        RoomStatus::Online
    };
    let detail = RoomDetail {
        status,
        detail: LiveRoomDetail {
            room: LiveRoomSummary {
                key: LiveRoomKey {
                    platform: LivePlatform::Bilibili,
                    room_id: "31057885".into(),
                },
                title: "周末游戏直播".into(),
                anchor_name: "样本主播".into(),
                anchor_avatar_url: None,
                cover_url: None,
                is_live: status == RoomStatus::Online,
                viewer_count: Some(1200),
                popularity_kind: iris_model::PopularityKind::OnlineViewers,
                popularity_label: Some("在线".into()),
                is_replay: false,
            },
            description: None,
            category: None,
            qualities: Vec::new(),
        },
    };
    let mut preview = room_playback(detail, None);
    if status == RoomStatus::Offline {
        return preview;
    }
    preview.room.detail.qualities = vec![
        LiveQualityOption {
            id: "250".into(),
            label: "高清".into(),
            requires_auth: false,
        },
        LiveQualityOption {
            id: "400".into(),
            label: "原画".into(),
            requires_auth: true,
        },
    ];
    preview.streams = vec![LiveStreamCandidate {
        quality_id: "250".into(),
        url: "https://media.example.invalid/live/preview.m3u8".into(),
        format: MediaFormatHint::Hls,
        headers: BTreeMap::new(),
        expires_at_ms: None,
    }];
    preview.quality_error = match scenario {
        PreviewRoom::LoginRequired => Some(crate::sites::auth_required()),
        PreviewRoom::SessionExpired => Some(IrisError::new(
            ErrorCode::PanAuthExpired,
            "Bilibili session expired",
        )),
        _ => None,
    };
    if preview.quality_error.is_some() {
        preview.requested_quality_id = Some("400".into());
    }
    preview
}

pub fn recommendations() -> Vec<(LivePlatform, Result<RoomPage, IrisError>)> {
    let mut card = room(PreviewRoom::Playable).room.detail.room;
    let page = |room| RoomPage {
        rooms: vec![RoomCard {
            room,
            category: None,
        }],
        next_page: None,
    };
    let bilibili = page(card.clone());
    card.key = LiveRoomKey {
        platform: LivePlatform::Huya,
        room_id: "10188".into(),
    };
    card.title = "周末电竞直播".into();
    vec![
        (LivePlatform::Bilibili, Ok(bilibili)),
        (LivePlatform::Huya, Ok(page(card))),
        (
            LivePlatform::Douyu,
            Err(IrisError::new(
                ErrorCode::SiteUnavailable,
                "Douyu directory unavailable",
            )),
        ),
    ]
}
