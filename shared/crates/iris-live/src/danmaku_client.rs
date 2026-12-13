use crate::sites::{DESKTOP_UA, bilibili::BilibiliWbiCache};
use flate2::read::ZlibDecoder;
use iris_model::{CancellationToken, HttpFetcher, HttpRequest, LiveDanmakuItem, LivePlatform};
use serde_json::{Value, json};
use std::{
    io::{self, Read},
    sync::Arc,
    time::{Duration, SystemTime, UNIX_EPOCH},
};
use tokio::{
    io::{AsyncReadExt, AsyncWriteExt},
    net::{TcpStream, ToSocketAddrs},
    time::{Instant, MissedTickBehavior, interval_at, timeout},
};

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
    if !value["cmd"].as_str()?.starts_with("DANMU_MSG") {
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
        let result = tokio::select! {
            biased;
            _ = cancel.cancelled() => return,
            result = async { match platform {
                    LivePlatform::Bilibili => bilibili(room_id.parse().map_err(|_| invalid_frame())?, &*http, cookie, &cancel, &on_batch).await,
                    LivePlatform::Douyu => douyu(room_id.parse().map_err(|_| invalid_frame())?, &on_batch).await,
                    LivePlatform::Huya => {
                        tracing::debug!("huya live danmaku skipped");
                        Ok(())
                    }
                }
            } => result,
        };
        if let Err(error) = result {
            tracing::debug!(?platform, kind = ?error.kind(), "live danmaku connection ended");
        }
    });
}

async fn bilibili(
    room: u64,
    http: &dyn HttpFetcher,
    cookie: Option<String>,
    cancel: &CancellationToken,
    on_batch: &BatchHandler,
) -> io::Result<()> {
    let (query, visitor_cookie) = BilibiliWbiCache::default()
        .sign_query(
            http,
            vec![("id".into(), room.to_string()), ("type".into(), "0".into())],
            cancel,
        )
        .await;
    let mut req = HttpRequest::get(
        "https://api.live.bilibili.com/xlive/web-room/v1/index/getDanmuInfo",
    );
    req.query = query;
    req.timeout = Some(CONNECT_TIMEOUT);
    req.cancel = cancel.child_token();
    let _stop_request = req.cancel.clone().drop_guard();
    req.headers.insert("User-Agent".into(), DESKTOP_UA.into());
    req.headers
        .insert("Referer".into(), "https://live.bilibili.com/".into());
    req.headers
        .insert("Origin".into(), "https://live.bilibili.com".into());
    let cookie = match (cookie, visitor_cookie) {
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
        .map_err(|_| io::Error::other("Bilibili danmaku info request failed"))?;
    if !(200..300).contains(&response.status) || response.body.len() > MAX_FRAME {
        return Err(invalid_frame());
    }
    let value: Value = serde_json::from_slice(&response.body).map_err(|_| invalid_frame())?;
    let data = &value["data"];
    let token = data["token"]
        .as_str()
        .filter(|s| !s.is_empty())
        .ok_or_else(invalid_frame)?;
    let host = data["host_list"]
        .as_array()
        .into_iter()
        .flatten()
        .find_map(|host| {
            Some((
                host["host"].as_str()?,
                u16::try_from(host["port"].as_u64()?).ok()?,
            ))
        });
    let fallback = ("broadcastlv.chat.bilibili.com", 2243);
    let mut stream = connect_with_fallback(host.unwrap_or(fallback), fallback).await?;
    let auth = json!({
        "uid": uid,
        "roomid": room,
        "protover": 2,
        "platform": "web",
        "type": 2,
        "key": token,
        "buvid": buvid,
    });
    stream
        .write_all(&bilibili_packet(7, 1, auth.to_string().as_bytes()))
        .await?;
    pump(stream, Protocol::Bilibili, on_batch).await
}

fn bilibili_cookie_field<'a>(cookie: &'a str, prefix: &str) -> Option<&'a str> {
    cookie
        .split(';')
        .filter_map(|field| field.trim().strip_prefix(prefix))
        .find(|value| !value.is_empty())
}

async fn douyu(room: u64, on_batch: &BatchHandler) -> io::Result<()> {
    let mut stream = connect_with_fallback(
        ("danmuproxy.douyu.com", 8601),
        ("openbarrage.douyutv.com", 8601),
    )
    .await?;
    for payload in [
        format!("type@=loginreq/roomid@={room}/"),
        format!("type@=joingroup/rid@={room}/gid@=-9999/"),
    ] {
        stream.write_all(&douyu_packet(&payload)).await?;
    }
    pump(stream, Protocol::Douyu, on_batch).await
}

async fn connect_with_fallback(
    primary: (&str, u16),
    fallback: (&str, u16),
) -> io::Result<TcpStream> {
    match connect(primary).await {
        Err(_) if primary != fallback => connect(fallback).await,
        result => result,
    }
}

async fn connect(addr: impl ToSocketAddrs) -> io::Result<TcpStream> {
    timeout(CONNECT_TIMEOUT, TcpStream::connect(addr)).await?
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

#[derive(Clone, Copy)]
enum Protocol {
    Bilibili,
    Douyu,
}

impl Protocol {
    fn frame_len(self, prefix: [u8; 4]) -> Option<usize> {
        let (size, min) = match self {
            Self::Bilibili => (u32::from_be_bytes(prefix) as usize, BILI_HEADER),
            Self::Douyu => (
                (u32::from_le_bytes(prefix) as usize).checked_add(4)?,
                DOUYU_HEADER + 1,
            ),
        };
        (min..=MAX_FRAME).contains(&size).then_some(size)
    }

    fn parse(self, packet: &[u8]) -> Vec<DanmakuMessage> {
        match self {
            Self::Bilibili => parse_bilibili_packets(packet),
            Self::Douyu if packet[..4] == packet[4..8] => {
                std::str::from_utf8(&packet[DOUYU_HEADER..])
                    .ok()
                    .and_then(parse_douyu_stt)
                    .into_iter()
                    .collect()
            }
            Self::Douyu => Vec::new(),
        }
    }
}

async fn pump(
    mut stream: TcpStream,
    protocol: Protocol,
    on_batch: &BatchHandler,
) -> io::Result<()> {
    let (mut reader, mut writer) = stream.split();
    let (seconds, heartbeat) = match protocol {
        Protocol::Bilibili => (30, bilibili_packet(2, 1, b"[object Object]")),
        Protocol::Douyu => (45, douyu_packet("type@=mrkl/")),
    };
    let period = Duration::from_secs(seconds);
    let mut timer = interval_at(Instant::now() + period, period);
    timer.set_missed_tick_behavior(MissedTickBehavior::Delay);
    // Each half keeps its own future so a heartbeat never interrupts a partial TCP read.
    let read = async {
        let mut frame = Vec::new();
        loop {
            let mut prefix = [0; 4];
            reader.read_exact(&mut prefix).await?;
            frame.resize(protocol.frame_len(prefix).ok_or_else(invalid_frame)?, 0);
            frame[..4].copy_from_slice(&prefix);
            reader.read_exact(&mut frame[4..]).await?;
            let mut batch = protocol.parse(&frame);
            if !batch.is_empty() {
                let timestamp = SystemTime::now()
                    .duration_since(UNIX_EPOCH)
                    .unwrap_or_default()
                    .as_millis() as i64;
                for item in &mut batch {
                    item.received_at_ms = timestamp;
                }
                on_batch(batch);
            }
        }
    };
    let write = async {
        loop {
            timer.tick().await;
            writer.write_all(&heartbeat).await?;
        }
    };
    tokio::select! { result = read => result, result = write => result }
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
