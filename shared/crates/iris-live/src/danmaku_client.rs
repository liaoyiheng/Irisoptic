mod session;
mod websocket;

use crate::sites::{DESKTOP_UA, bilibili::BilibiliWbiCache, normalize_image_url};
use flate2::read::ZlibDecoder;
use iris_model::{CancellationToken, HttpFetcher, HttpRequest, LiveDanmakuItem, LivePlatform};
use serde_json::{Value, json};
use std::{
    io::{self, Read},
    sync::Arc,
    time::Duration,
};
use tokio::time::timeout;

pub type DanmakuMessage = LiveDanmakuItem;
type BatchHandler = Arc<dyn Fn(Vec<DanmakuMessage>) + Send + Sync>;
const MAX_FRAME: usize = 2 * 1024 * 1024;
const MAX_INFLATED: usize = 4 * MAX_FRAME;
const CONNECT_TIMEOUT: Duration = Duration::from_secs(8);
const BILI_HEADER: usize = 16;
const DOUYU_HEADER: usize = 12;

pub fn parse_bilibili_packets(buf: &[u8]) -> Vec<DanmakuMessage> {
    let mut items = Vec::new();
    let mut remaining = MAX_INFLATED;
    parse_bilibili(buf, 0, &mut remaining, &mut items);
    items
}

fn parse_bilibili(
    mut buf: &[u8],
    depth: usize,
    remaining: &mut usize,
    items: &mut Vec<DanmakuMessage>,
) {
    while buf.len() >= BILI_HEADER {
        let len = u32::from_be_bytes([buf[0], buf[1], buf[2], buf[3]]) as usize;
        let header = usize::from(u16::from_be_bytes([buf[4], buf[5]]));
        if !(BILI_HEADER..=len).contains(&header) || len > buf.len() || len > MAX_FRAME {
            break;
        }
        let body = &buf[header..len];
        if buf[8..12] == [0, 0, 0, 5] {
            match u16::from_be_bytes([buf[6], buf[7]]) {
                0 if let Some(item) = parse_bilibili_message(body) => items.push(item),
                2 if depth < 2 && *remaining > 0 => {
                    let mut inflated = Vec::new();
                    if ZlibDecoder::new(body)
                        .take(*remaining as u64 + 1)
                        .read_to_end(&mut inflated)
                        .is_ok()
                        && inflated.len() <= *remaining
                    {
                        *remaining -= inflated.len();
                        parse_bilibili(&inflated, depth + 1, remaining, items);
                    } else {
                        *remaining = 0;
                    }
                }
                _ => (),
            }
        }
        buf = &buf[len..];
    }
}

fn parse_bilibili_message(body: &[u8]) -> Option<DanmakuMessage> {
    let value: Value = serde_json::from_slice(body).ok()?;
    let command = value["cmd"].as_str()?;
    if command.starts_with("SUPER_CHAT_MESSAGE") {
        let data = &value["data"];
        let user_info = &data["user_info"];
        let message = data["message"].as_str().unwrap_or_default().to_owned();
        return Some(LiveDanmakuItem {
            text: message.clone(),
            sender: user_info["uname"].as_str().map(str::to_owned),
            color_rgb: None,
            received_at_ms: 0,
            super_chat: Some(iris_model::LiveSuperChat {
                id: data["id"].as_u64(),
                uid: data["uid"].as_u64(),
                user: user_info["uname"].as_str().map(str::to_owned),
                avatar: user_info["face"].as_str().and_then(normalize_image_url),
                price_cny: data["price"].as_f64(),
                message,
                message_jpn: data["message_jpn"].as_str().map(str::to_owned),
                duration_secs: data["time"].as_u64(),
                background_color: data["background_color"].as_str().map(str::to_owned),
                background_bottom_color: data["background_bottom_color"]
                    .as_str()
                    .map(str::to_owned),
                start_time_ms: data["start_time"]
                    .as_i64()
                    .and_then(|v| v.checked_mul(1000)),
            }),
        });
    }
    if !command.starts_with("DANMU_MSG") {
        return None;
    }
    let info = &value["info"];
    Some(LiveDanmakuItem {
        text: info[1].as_str()?.into(),
        sender: info[2][1].as_str().map(str::to_owned),
        color_rgb: info[0][3]
            .as_u64()
            .filter(|color| *color <= 0xff_ffff)
            .map(|color| color as u32),
        received_at_ms: 0,
        super_chat: None,
    })
}

pub fn parse_douyu_stt(payload: &str) -> Option<DanmakuMessage> {
    let fields = payload
        .trim_end_matches('\0')
        .split('/')
        .filter_map(|field| field.split_once("@="));
    let (mut text, mut sender, mut color_rgb, mut chat) = (None, None, None, false);
    for (name, value) in fields {
        match name {
            "type" => chat = value == "chatmsg",
            "txt" => text = Some(decode_stt(value)),
            "nn" => sender = Some(decode_stt(value)),
            "col" => {
                color_rgb = match value {
                    "1" => Some(0xff2e2e),
                    "2" => Some(0x00ccff),
                    "3" => Some(0x66ff00),
                    "4" => Some(0xff6600),
                    "5" => Some(0xcc00ff),
                    "6" => Some(0xff3399),
                    _ => None,
                }
            }
            _ => (),
        }
    }
    if !chat {
        return None;
    }
    Some(LiveDanmakuItem {
        text: text?,
        sender,
        color_rgb,
        received_at_ms: 0,
        super_chat: None,
    })
}

fn decode_stt(value: &str) -> String {
    value.replace("@S", "/").replace("@A", "@")
}

pub fn spawn_live_danmaku(
    platform: LivePlatform,
    room_id: String,
    http: Arc<dyn HttpFetcher>,
    cookie: Option<String>,
    cancel: CancellationToken,
    on_batch: BatchHandler,
) {
    tokio::spawn(async move {
        if platform == LivePlatform::Huya {
            tracing::info!(?platform, %room_id, "Huya live danmaku protocol is not implemented");
            return;
        }
        let Some(room) = room_id.parse::<u64>().ok().filter(|id| *id > 0) else {
            tracing::warn!(?platform, %room_id, "invalid live danmaku room ID");
            return;
        };
        // Drop the entire request, transport and retry timer on room exit.
        tokio::select! {
            biased;
            _ = cancel.cancelled() => (),
            _ = session::run(platform, room, &*http, cookie.as_deref(), &cancel, &on_batch) => (),
        }
    });
}

const DANMU_INFO: &str = "https://api.live.bilibili.com/xlive/web-room/v1/index/getDanmuInfo";

async fn bilibili(
    room: u64,
    http: &dyn HttpFetcher,
    cookie: Option<&str>,
    cancel: &CancellationToken,
) -> io::Result<(Vec<session::Endpoint>, Vec<u8>)> {
    let (query, visitor_cookie) = BilibiliWbiCache::default()
        .sign_query(
            http,
            vec![("id".into(), room.to_string()), ("type".into(), "0".into())],
            cancel,
        )
        .await;
    if visitor_cookie.is_none() {
        tracing::warn!(
            room_id = room,
            endpoint = DANMU_INFO,
            "Bilibili WBI unavailable, trying unsigned danmaku query"
        );
    }
    let mut req = HttpRequest::get(DANMU_INFO);
    req.query = query;
    req.timeout = Some(CONNECT_TIMEOUT);
    req.cancel = cancel.child_token();
    let _stop_request = req.cancel.clone().drop_guard();
    req.headers.insert("User-Agent".into(), DESKTOP_UA.into());
    req.headers
        .insert("Referer".into(), "https://live.bilibili.com/".into());
    req.headers
        .insert("Origin".into(), "https://live.bilibili.com".into());
    let cookie = match (cookie.map(str::to_owned), visitor_cookie) {
        (Some(cookie), Some(visitor)) if bilibili_cookie_field(&cookie, "buvid3=").is_none() => {
            format!("{cookie}; {visitor}")
        }
        (cookie, visitor) => cookie.or(visitor).unwrap_or_default(),
    };
    let uid = bilibili_cookie_field(&cookie, "DedeUserID=")
        .and_then(|value| value.parse::<u64>().ok())
        .unwrap_or(0);
    let buvid = bilibili_cookie_field(&cookie, "buvid3=")
        .unwrap_or_default()
        .to_owned();
    if !cookie.is_empty() {
        req.headers.insert("Cookie".into(), cookie);
    }
    let response = timeout(CONNECT_TIMEOUT, http.send(req))
        .await?
        .map_err(io::Error::other)?;
    if !(200..300).contains(&response.status) || response.body.len() > MAX_FRAME {
        return Err(io::Error::other(format!(
            "getDanmuInfo HTTP {} ({} bytes)",
            response.status,
            response.body.len()
        )));
    }
    let value: Value = serde_json::from_slice(&response.body)?;
    if let Some(code) = value["code"].as_i64().filter(|&v| v != 0) {
        return Err(io::Error::other(format!(
            "getDanmuInfo rejected: code {code}"
        )));
    }
    let data = &value["data"];
    bilibili_auth(data, room, uid, &buvid)
}

fn bilibili_auth(
    data: &Value,
    room: u64,
    uid: u64,
    buvid: &str,
) -> io::Result<(Vec<session::Endpoint>, Vec<u8>)> {
    let token = data["token"]
        .as_str()
        .filter(|s| !s.is_empty())
        .ok_or_else(|| io::Error::other("getDanmuInfo missing token"))?;
    let primary = data["host_list"]
        .as_array()
        .into_iter()
        .flatten()
        .find_map(|host| {
            let port = u16::try_from(host["port"].as_u64()?).ok()?;
            Some(session::Endpoint::tcp(host["host"].as_str()?, port))
        });
    let fallback = session::Endpoint::tcp("broadcastlv.chat.bilibili.com", 2243);
    let mut endpoints: Vec<_> = primary
        .filter(|host| host != &fallback)
        .into_iter()
        .collect();
    endpoints.push(fallback);
    let auth = json!({
        "uid": uid,
        "roomid": room,
        "protover": 2,
        "platform": "web",
        "type": 2,
        "key": token,
        "buvid": buvid,
    });
    Ok((
        endpoints,
        bilibili_packet(7, 1, auth.to_string().as_bytes()),
    ))
}

fn bilibili_cookie_field<'a>(cookie: &'a str, prefix: &str) -> Option<&'a str> {
    cookie
        .split(';')
        .filter_map(|field| field.trim().strip_prefix(prefix))
        .find(|value| !value.is_empty())
}

fn bilibili_packet(op: u32, version: u16, body: &[u8]) -> Vec<u8> {
    let mut packet = Vec::with_capacity(BILI_HEADER + body.len());
    packet.extend_from_slice(&((BILI_HEADER + body.len()) as u32).to_be_bytes());
    packet.extend_from_slice(&(BILI_HEADER as u16).to_be_bytes());
    packet.extend_from_slice(&version.to_be_bytes());
    packet.extend_from_slice(&op.to_be_bytes());
    packet.extend_from_slice(&1u32.to_be_bytes());
    packet.extend_from_slice(body);
    packet
}

fn douyu_packet(body: &str) -> Vec<u8> {
    let len = (DOUYU_HEADER - 4 + body.len() + 1) as u32;
    let mut packet = Vec::with_capacity(len as usize + 4);
    packet.extend_from_slice(&len.to_le_bytes());
    packet.extend_from_slice(&len.to_le_bytes());
    packet.extend_from_slice(&689u32.to_le_bytes());
    packet.extend_from_slice(body.as_bytes());
    packet.push(0);
    packet
}

fn invalid_frame() -> io::Error {
    io::Error::new(
        io::ErrorKind::InvalidData,
        "Invalid live danmaku protocol data",
    )
}

#[cfg(test)]
mod tests {
    use super::*;
    use flate2::{Compression, write::ZlibEncoder};
    use std::io::Write;
    #[test]
    fn parses_superchat_and_regular_danmaku_together() {
        let sc = json!({"cmd":"SUPER_CHAT_MESSAGE_JPN","data":{"id":77,"uid":9,"user_info":{"uname":"viewer","face":"http://x/a"},"price":30,"message":"hello","message_jpn":"jp","time":60,"background_color":"#f00","background_bottom_color":"#900","start_time":123}});
        let normal = json!({"cmd":"DANMU_MSG","info":[[0,0,0,255],"ordinary",[1,"name"]]});
        let sc = parse_bilibili_message(sc.to_string().as_bytes()).unwrap();
        let normal = parse_bilibili_message(normal.to_string().as_bytes()).unwrap();
        let detail = sc.super_chat.unwrap();
        assert_eq!(detail.avatar.as_deref(), Some("https://x/a"));
        assert_eq!(detail.price_cny, Some(30.0));
        assert_eq!(detail.user.as_deref(), Some("viewer"));
        assert_eq!(detail.message, "hello");
        assert_eq!(detail.duration_secs, Some(60));
        assert_eq!(detail.background_color.as_deref(), Some("#f00"));
        assert_eq!(detail.start_time_ms, Some(123000));
        assert!(normal.super_chat.is_none());
        assert_eq!(normal.text, "ordinary");
    }

    #[test]
    fn bilibili_zlib_packet_contains_multiple_messages() {
        let mut zlib = ZlibEncoder::new(Vec::new(), Compression::default());
        for (text, cmd) in [("hello", "DANMU_MSG:4:0"), ("bye", "DANMU_MSG")] {
            let msg = json!({"cmd":cmd,"info":[[0,0,0,16711680],text,[42,"viewer"]]});
            zlib.write_all(&bilibili_packet(5, 0, msg.to_string().as_bytes()))
                .unwrap();
        }
        let packet = bilibili_packet(5, 2, &zlib.finish().unwrap());
        let items = parse_bilibili_packets(&packet);
        assert_eq!(
            items
                .iter()
                .map(|item| item.text.as_str())
                .collect::<Vec<_>>(),
            ["hello", "bye"]
        );
        assert_eq!(items[0].sender.as_deref(), Some("viewer"));
        assert_eq!(items[0].color_rgb, Some(0xff0000));
        assert!(parse_bilibili_packets(&packet[..packet.len() - 1]).is_empty());
    }
    #[test]
    fn douyu_chatmsg_decodes_stt_escapes() {
        let msg = parse_douyu_stt("type@=chatmsg/nn@=a@Ab/txt@=a@Sb@AS/col@=2/\0").unwrap();
        assert_eq!(msg.text, "a/b@S");
        assert_eq!(msg.sender.as_deref(), Some("a@b"));
        assert_eq!(msg.color_rgb, Some(0x00ccff));
        assert!(parse_douyu_stt("type@=mrkl/txt@=ignored/").is_none());
    }
}
