//! Live TV & platform live operations:
//! - Independent catch-up eligibility evaluation (never inferred from EPG alone)
//! - IPTV playlist parsing (M3U / TVBox TXT), last-channel memory, and group password locks
//! - Platform live room model with quality/line separation and status/auth gating

use iris_account::SessionStatus;
use iris_model::{IrisError, LiveGroup, LiveStreamCandidate};
use iris_parse::{
    EpgGuide, EpgProgram, is_iptv_m3u, is_tvbox_txt, parse_iptv_m3u, parse_tvbox_txt_lives,
    parse_xmltv_streaming,
};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};

use crate::IrisCore;

const MILLIS_PER_HOUR: i64 = 3_600_000;

/// Explicit catch-up capability declared by a live source or channel.
///
/// EPG history alone never implies catch-up availability; all fields must be satisfied.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct CatchupCapability {
    pub template: Option<String>,
    pub window_hours: u32,
    pub authorized: bool,
}

/// Evaluates whether an ended EPG programme can be played via catch-up at `now_ms`.
///
/// Requires all four conditions simultaneously:
/// 1. `program.end_ms <= now_ms` (programme has finished)
/// 2. `cap.authorized == true`
/// 3. `cap.template` is `Some` and non-empty after trimming
/// 4. `cap.window_hours > 0` and `now_ms - program.end_ms <= window_hours * 3_600_000`
pub fn can_catchup_program(
    program: &EpgProgram,
    now_ms: i64,
    cap: &CatchupCapability,
) -> bool {
    if !cap.authorized || cap.window_hours == 0 {
        return false;
    }
    let has_template = cap
        .template
        .as_deref()
        .is_some_and(|tpl| !tpl.trim().is_empty());
    if !has_template || program.end_ms > now_ms {
        return false;
    }

    let elapsed_ms = now_ms.saturating_sub(program.end_ms);
    let window_ms = i64::from(cap.window_hours).saturating_mul(MILLIS_PER_HOUR);
    elapsed_ms <= window_ms
}

/// Persisted last-watched IPTV channel selection for a live source.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct LastLiveChannel {
    pub source_id: String,
    pub group: String,
    pub channel: String,
    pub line_index: usize,
}

/// Broadcast lifecycle state of a platform live room.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum LiveRoomStatus {
    Online,
    Scheduled,
    Offline,
}

/// Quality tier of a platform live room, separating quality selection from same-tier backup lines.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct LiveQualityOption {
    pub id: String,
    pub label: String,
    pub streams: Vec<LiveStreamCandidate>,
}

/// Platform live room metadata, auth requirement, and available quality/line options.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PlatformLiveRoom {
    pub platform: String,
    pub room_id: String,
    pub title: String,
    pub host_name: String,
    pub status: LiveRoomStatus,
    pub cover_url: Option<String>,
    pub requires_auth: bool,
    pub qualities: Vec<LiveQualityOption>,
}

/// Selects a stream candidate from a `PlatformLiveRoom` for the requested `quality_id` and
/// same-tier backup `line_index`.
///
/// - Returns `IrisError::InvalidInput("room_offline")` when the room is `Offline`.
/// - Returns `IrisError::InvalidInput("room_scheduled")` when the room is `Scheduled`.
/// - Returns `IrisError::InvalidInput("auth_required")` when `requires_auth` is `true` and
///   `session_status` is not `Some(SessionStatus::Valid)`.
pub fn select_live_room_stream<'a>(
    room: &'a PlatformLiveRoom,
    quality_id: &str,
    line_index: usize,
    session_status: Option<SessionStatus>,
) -> Result<&'a LiveStreamCandidate, IrisError> {
    match room.status {
        LiveRoomStatus::Offline => {
            return Err(IrisError::InvalidInput("room_offline".to_string()));
        }
        LiveRoomStatus::Scheduled => {
            return Err(IrisError::InvalidInput("room_scheduled".to_string()));
        }
        LiveRoomStatus::Online => {}
    }

    if room.requires_auth && session_status != Some(SessionStatus::Valid) {
        return Err(IrisError::InvalidInput("auth_required".to_string()));
    }

    let quality = room
        .qualities
        .iter()
        .find(|q| q.id == quality_id)
        .ok_or_else(|| IrisError::InvalidInput(format!("quality_not_found: {quality_id}")))?;

    quality.streams.get(line_index).ok_or_else(|| {
        IrisError::InvalidInput(format!("line_index_out_of_bounds: {line_index}"))
    })
}

impl IrisCore {
    /// Parses an IPTV M3U or TVBox TXT live playlist into normalized `LiveGroup`s.
    pub fn parse_live_playlist(&self, raw_text: &str) -> Result<Vec<LiveGroup>, IrisError> {
        let cleaned = raw_text.trim_start_matches('\u{feff}').trim();
        if cleaned.is_empty() {
            return Err(IrisError::InvalidInput(
                "live playlist cannot be empty".to_string(),
            ));
        }
        if is_iptv_m3u(cleaned) {
            return Ok(parse_iptv_m3u(cleaned));
        }
        if is_tvbox_txt(cleaned) {
            return Ok(parse_tvbox_txt_lives(cleaned));
        }
        Err(IrisError::Parse(
            "unsupported live playlist format (expected IPTV M3U or TVBox TXT)".to_string(),
        ))
    }

    /// Parses an XMLTV EPG document into normalized channels and sorted programmes.
    pub fn parse_xmltv_guide(&self, raw_xml: &str) -> Result<EpgGuide, IrisError> {
        parse_xmltv_streaming(raw_xml)
    }

    /// Persists the last selected IPTV group, channel, and line index for `source_id`.
    pub fn remember_last_live_channel(
        &self,
        source_id: &str,
        group: &str,
        channel: &str,
        line_index: usize,
    ) -> Result<(), IrisError> {
        if source_id.trim().is_empty() || group.trim().is_empty() || channel.trim().is_empty() {
            return Err(IrisError::InvalidInput(
                "source_id, group, and channel must be non-empty".to_string(),
            ));
        }

        let record = LastLiveChannel {
            source_id: source_id.to_string(),
            group: group.to_string(),
            channel: channel.to_string(),
            line_index,
        };
        let json = serde_json::to_string(&record)
            .map_err(|err| IrisError::Internal(format!("serialize last live channel: {err}")))?;
        self.store.set_setting(&last_channel_key(source_id), &json)
    }

    /// Reads the last selected IPTV channel for `source_id`, if any.
    pub fn get_last_live_channel(
        &self,
        source_id: &str,
    ) -> Result<Option<LastLiveChannel>, IrisError> {
        if source_id.trim().is_empty() {
            return Err(IrisError::InvalidInput(
                "source_id must be non-empty".to_string(),
            ));
        }

        let Some(raw) = self.store.get_setting(&last_channel_key(source_id))? else {
            return Ok(None);
        };
        let record = serde_json::from_str(&raw)
            .map_err(|err| IrisError::Parse(format!("corrupt last live channel record: {err}")))?;
        Ok(Some(record))
    }

    /// Stores a SHA-256 password hash for a live channel group lock in `app_settings`.
    pub fn set_live_group_password_hash(
        &self,
        source_id: &str,
        group: &str,
        raw_password: &str,
    ) -> Result<(), IrisError> {
        if source_id.trim().is_empty() || group.trim().is_empty() {
            return Err(IrisError::InvalidInput(
                "source_id and group must be non-empty".to_string(),
            ));
        }
        if raw_password.is_empty() {
            return Err(IrisError::InvalidInput(
                "group password must not be empty".to_string(),
            ));
        }

        let hash_hex = sha256_hex(raw_password.as_bytes());
        self.store
            .set_setting(&group_password_key(source_id, group), &hash_hex)
    }

    /// Verifies `raw_password` against the stored SHA-256 hash for `(source_id, group)`.
    ///
    /// Returns `Ok(true)` if no password lock is configured for the group.
    pub fn verify_live_group_password(
        &self,
        source_id: &str,
        group: &str,
        raw_password: &str,
    ) -> Result<bool, IrisError> {
        if source_id.trim().is_empty() || group.trim().is_empty() {
            return Err(IrisError::InvalidInput(
                "source_id and group must be non-empty".to_string(),
            ));
        }

        let Some(stored_hash) = self.store.get_setting(&group_password_key(source_id, group))?
        else {
            return Ok(true);
        };
        Ok(sha256_hex(raw_password.as_bytes()) == stored_hash)
    }
}

fn last_channel_key(source_id: &str) -> String {
    format!("live.last_channel.{source_id}")
}

fn group_password_key(source_id: &str, group: &str) -> String {
    format!("live.group_lock.{}:{}:{}", source_id.len(), source_id, group)
}

fn sha256_hex(bytes: &[u8]) -> String {
    let digest = Sha256::digest(bytes);
    let mut hex = String::with_capacity(64);
    for byte in digest {
        use std::fmt::Write as _;
        let _ = write!(&mut hex, "{byte:02x}");
    }
    hex
}

#[cfg(test)]
mod tests {
    use std::sync::Arc;

    use iris_model::HeaderEntry;

    use super::*;
    use crate::tests::{MemorySecureStore, TestPlatform};

    fn make_core() -> IrisCore {
        IrisCore::new(TestPlatform::desktop(), Arc::new(MemorySecureStore::default()))
    }

    #[test]
    fn catchup_requires_ended_authorized_template_and_within_window() {
        let end_ms = 1_700_000_000_000_i64;
        let program = EpgProgram {
            channel_id: "cctv1".to_string(),
            title: "晚间新闻".to_string(),
            description: None,
            start_ms: end_ms - 1_800_000,
            end_ms,
        };
        let valid_cap = CatchupCapability {
            template: Some("https://catchup.example.invalid/{id}?start={start}".to_string()),
            window_hours: 24,
            authorized: true,
        };

        // 1 hour after end -> allowed.
        assert!(can_catchup_program(&program, end_ms + MILLIS_PER_HOUR, &valid_cap));
        // Exactly at 24h window boundary -> allowed.
        assert!(can_catchup_program(
            &program,
            end_ms + 24 * MILLIS_PER_HOUR,
            &valid_cap
        ));
        // 1ms past 24h window -> rejected.
        assert!(!can_catchup_program(
            &program,
            end_ms + 24 * MILLIS_PER_HOUR + 1,
            &valid_cap
        ));
        // Still airing -> rejected.
        assert!(!can_catchup_program(&program, end_ms - 1, &valid_cap));

        // Missing or blank template -> rejected.
        let no_tpl = CatchupCapability {
            template: None,
            ..valid_cap.clone()
        };
        let blank_tpl = CatchupCapability {
            template: Some("   ".to_string()),
            ..valid_cap.clone()
        };
        assert!(!can_catchup_program(&program, end_ms + 1_000, &no_tpl));
        assert!(!can_catchup_program(&program, end_ms + 1_000, &blank_tpl));

        // Unauthorized -> rejected.
        let unauth = CatchupCapability {
            authorized: false,
            ..valid_cap
        };
        assert!(!can_catchup_program(&program, end_ms + 1_000, &unauth));
    }

    #[test]
    fn parses_m3u_and_tvbox_txt_playlists() {
        let core = make_core();

        let m3u = "#EXTM3U\n#EXTINF:-1 tvg-id=\"cctv1\" group-title=\"央视\",CCTV-1\nhttps://stream.example.invalid/cctv1.m3u8\n";
        let m3u_groups = core.parse_live_playlist(m3u).expect("parse m3u");
        assert_eq!(m3u_groups.len(), 1);
        assert_eq!(m3u_groups[0].name, "央视");
        assert_eq!(m3u_groups[0].channels[0].name, "CCTV-1");

        let txt = "地方频道,#genre#\n本地新闻,https://stream.example.invalid/a.m3u8#https://stream.example.invalid/b.m3u8\n";
        let txt_groups = core.parse_live_playlist(txt).expect("parse txt");
        assert_eq!(txt_groups.len(), 1);
        assert_eq!(txt_groups[0].channels[0].streams.len(), 2);

        assert!(core.parse_live_playlist("plain text").is_err());
    }

    #[test]
    fn remembers_last_live_channel_and_verifies_group_password_lock() {
        let core = make_core();

        assert_eq!(core.get_last_live_channel("iptv-1").unwrap(), None);
        core.remember_last_live_channel("iptv-1", "央视", "CCTV-1", 2)
            .expect("remember last channel");
        let saved = core
            .get_last_live_channel("iptv-1")
            .expect("get last channel")
            .expect("some record");
        assert_eq!(
            saved,
            LastLiveChannel {
                source_id: "iptv-1".to_string(),
                group: "央视".to_string(),
                channel: "CCTV-1".to_string(),
                line_index: 2,
            }
        );

        // Unlocked group passes verification.
        assert!(core.verify_live_group_password("iptv-1", "加密组", "").unwrap());

        // Locked group validates password via SHA-256 hash.
        core.set_live_group_password_hash("iptv-1", "加密组", "s3cr3t-pin")
            .expect("set password");
        assert!(
            core.verify_live_group_password("iptv-1", "加密组", "s3cr3t-pin")
                .unwrap()
        );
        assert!(
            !core
                .verify_live_group_password("iptv-1", "加密组", "wrong-pin")
                .unwrap()
        );
    }

    #[test]
    fn platform_live_room_enforces_status_auth_and_same_tier_line_switching() {
        let stream_main = LiveStreamCandidate {
            url: "https://cdn-a.example.invalid/live/1080p.flv".to_string(),
            headers: vec![HeaderEntry {
                name: "Referer".to_string(),
                value: "https://live.example.invalid/".to_string(),
            }],
        };
        let stream_backup = LiveStreamCandidate {
            url: "https://cdn-b.example.invalid/live/1080p.flv".to_string(),
            headers: Vec::new(),
        };

        let mut room = PlatformLiveRoom {
            platform: "demo-live".to_string(),
            room_id: "10086".to_string(),
            title: "技术直播".to_string(),
            host_name: "主播A".to_string(),
            status: LiveRoomStatus::Online,
            cover_url: None,
            requires_auth: true,
            qualities: vec![LiveQualityOption {
                id: "1080p".to_string(),
                label: "蓝光 1080P".to_string(),
                streams: vec![stream_main.clone(), stream_backup.clone()],
            }],
        };

        // Requires auth: None / Expired / Unauthenticated must be rejected with "auth_required".
        assert_eq!(
            select_live_room_stream(&room, "1080p", 0, None),
            Err(IrisError::InvalidInput("auth_required".to_string()))
        );
        assert_eq!(
            select_live_room_stream(&room, "1080p", 0, Some(SessionStatus::Expired)),
            Err(IrisError::InvalidInput("auth_required".to_string()))
        );

        // Valid session allows selecting main line and switching to same-tier backup line.
        let picked_0 =
            select_live_room_stream(&room, "1080p", 0, Some(SessionStatus::Valid)).unwrap();
        let picked_1 =
            select_live_room_stream(&room, "1080p", 1, Some(SessionStatus::Valid)).unwrap();
        assert_eq!(picked_0, &stream_main);
        assert_eq!(picked_1, &stream_backup);
        assert!(select_live_room_stream(&room, "1080p", 2, Some(SessionStatus::Valid)).is_err());

        // Offline room is blocked with "room_offline" even with valid session.
        room.status = LiveRoomStatus::Offline;
        assert_eq!(
            select_live_room_stream(&room, "1080p", 0, Some(SessionStatus::Valid)),
            Err(IrisError::InvalidInput("room_offline".to_string()))
        );
    }
}
