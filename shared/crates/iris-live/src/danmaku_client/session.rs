use std::{
    io,
    time::{Duration, SystemTime, UNIX_EPOCH},
};

use iris_model::{CancellationToken, HttpFetcher, LivePlatform};
use tokio::{
    io::{AsyncRead, AsyncReadExt, AsyncWrite, AsyncWriteExt},
    net::TcpStream,
    time::{Instant, MissedTickBehavior, interval_at, sleep, sleep_until, timeout},
};

use super::{
    BILI_HEADER, BatchHandler, CONNECT_TIMEOUT, DANMU_INFO, DOUYU_HEADER, DanmakuMessage,
    MAX_FRAME, bilibili, bilibili_packet, douyu_packet, invalid_frame, parse_bilibili_packets,
    parse_douyu_stt,
    websocket::{self, Event},
};

#[cfg(test)]
mod tests;

#[derive(Debug, PartialEq)]
pub(super) struct Endpoint {
    host: String,
    port: u16,
    wss: bool,
}

impl Endpoint {
    pub(super) fn tcp(host: &str, port: u16) -> Self {
        Self {
            host: host.into(),
            port,
            wss: false,
        }
    }
}

fn douyu(room: u64) -> (Vec<Endpoint>, Vec<u8>) {
    const HOST: &str = "danmuproxy.douyu.com";
    let mut endpoints: Vec<_> = (8501..=8506)
        .map(|port| Endpoint {
            host: HOST.into(),
            port,
            wss: true,
        })
        .collect();
    endpoints.push(Endpoint::tcp(HOST, 8601));
    endpoints.push(Endpoint::tcp("openbarrage.douyutv.com", 8601));
    let login = douyu_packet(&format!("type@=loginreq/roomid@={room}/"));
    (endpoints, login)
}

pub(super) async fn run(
    platform: LivePlatform,
    room_id: u64,
    http: &dyn HttpFetcher,
    cookie: Option<&str>,
    cancel: &CancellationToken,
    on_batch: &BatchHandler,
) {
    const RETRIES: u32 = 3;
    let mut attempt = 0;
    while attempt <= RETRIES {
        if attempt > 0 {
            let delay_secs = 1 << (attempt - 1);
            tracing::info!(?platform, %room_id, attempt, delay_secs, "reconnecting live danmaku");
            sleep(Duration::from_secs(delay_secs)).await;
        }
        let (endpoints, login) = match platform {
            LivePlatform::Bilibili => {
                tracing::info!(?platform, %room_id, endpoint = DANMU_INFO, "requesting live danmaku info");
                match bilibili(room_id, http, cookie, cancel).await {
                    Ok(info) => info,
                    Err(error) => {
                        tracing::warn!(?platform, %room_id, endpoint = DANMU_INFO, %error, "live danmaku info failed");
                        attempt += 1;
                        continue;
                    }
                }
            }
            LivePlatform::Douyu => douyu(room_id),
            LivePlatform::Huya => return,
        };
        for endpoint in &endpoints {
            let session = Session {
                platform,
                room_id,
                endpoint,
                on_batch,
            };
            tracing::info!(?platform, %room_id, ?endpoint, attempt, "connecting live danmaku");
            if let Err(error) = session.connect(&login, &mut attempt).await {
                tracing::warn!(?platform, %room_id, ?endpoint, %error, "live danmaku connection failed");
            }
        }
        attempt += 1;
    }
    tracing::warn!(?platform, %room_id, "live danmaku retries exhausted");
}

struct Session<'a> {
    platform: LivePlatform,
    room_id: u64,
    endpoint: &'a Endpoint,
    on_batch: &'a BatchHandler,
}

impl Session<'_> {
    async fn connect(&self, login: &[u8], attempt: &mut u32) -> io::Result<()> {
        let Endpoint { host, port, wss } = self.endpoint;
        if *wss {
            let stream = timeout(CONNECT_TIMEOUT, websocket::connect(host, *port)).await??;
            self.pump(stream, login, attempt).await
        } else {
            let stream = timeout(CONNECT_TIMEOUT, TcpStream::connect((host.as_str(), *port))).await??;
            self.pump(stream, login, attempt).await
        }
    }

    async fn pump(
        &self,
        stream: impl AsyncRead + AsyncWrite + Unpin,
        login: &[u8],
        attempt: &mut u32,
    ) -> io::Result<()> {
        let Self {
            platform,
            room_id,
            endpoint,
            on_batch,
        } = self;
        tracing::info!(?platform, %room_id, ?endpoint, "live danmaku connected");
        let (mut reader, mut writer) = tokio::io::split(stream);
        self.send(&mut writer, 2, login).await?;
        let douyu = *platform == LivePlatform::Douyu;
        let (seconds, heartbeat) = if douyu {
            (45, douyu_packet("type@=mrkl/"))
        } else {
            (30, bilibili_packet(2, 1, b"[object Object]"))
        };
        let period = Duration::from_secs(seconds);
        let mut timer = interval_at(Instant::now() + period, period);
        timer.set_missed_tick_behavior(MissedTickBehavior::Delay);
        let mut ws = websocket::Reader::default();
        let mut pending = Vec::new();
        let (mut authenticated, mut joined, mut received) = (false, false, false);
        let mut deadline = Instant::now() + CONNECT_TIMEOUT;
        loop {
            // Keep the in-flight read pinned across heartbeats, including partial WS headers.
            let read = read_event(&mut reader, endpoint.wss, &mut ws);
            tokio::pin!(read);
            let event = loop {
                tokio::select! {
                    event = &mut read => break event?,
                    _ = timer.tick() => self.send(&mut writer, 2, &heartbeat).await?,
                    _ = sleep_until(deadline) => return Err(io::Error::new(io::ErrorKind::TimedOut,
                        if authenticated { "danmaku read timeout" } else { "danmaku login timeout" })),
                }
            };
            let data = match event {
                Event::Binary(data) => data,
                Event::Ping(data) => {
                    self.send(&mut writer, 10, &data).await?;
                    continue;
                }
                Event::Close(data) => {
                    self.send(&mut writer, 8, &data).await?;
                    let code = data
                        .get(..2)
                        .map(|bytes| u16::from_be_bytes([bytes[0], bytes[1]]));
                    return Err(io::Error::other(format!("WSS closed: {code:?}")));
                }
            };
            let batch = decode(&mut pending, &data, douyu)?;
            if batch.login && !authenticated {
                authenticated = true;
                *attempt = 0;
                if douyu {
                    let join = douyu_packet(&format!("type@=joingroup/rid@={room_id}/gid@=-9999/"));
                    self.send(&mut writer, 2, &join).await?;
                    tracing::info!(?platform, %room_id, ?endpoint, "live danmaku group join sent");
                }
            }
            if authenticated && batch.complete {
                deadline = Instant::now() + period * 2 + CONNECT_TIMEOUT;
            }
            if !joined && authenticated && (batch.joined || !batch.items.is_empty()) {
                joined = true;
                tracing::info!(?platform, %room_id, ?endpoint, "live danmaku group joined");
            }
            if batch.items.is_empty() {
                continue;
            }
            if !received {
                received = true;
                tracing::info!(?platform, %room_id, ?endpoint, count = batch.items.len(), "first live danmaku batch");
            }
            deliver(batch.items, on_batch);
        }
    }

    async fn send(
        &self,
        writer: &mut (impl AsyncWrite + Unpin),
        opcode: u8,
        data: &[u8],
    ) -> io::Result<()> {
        let frame;
        let bytes = if self.endpoint.wss {
            frame = websocket::frame(opcode, data);
            &frame[..]
        } else {
            data
        };
        timeout(CONNECT_TIMEOUT, async {
            writer.write_all(bytes).await?;
            writer.flush().await
        })
        .await?
    }
}

async fn read_event(
    reader: &mut (impl AsyncRead + Unpin),
    wss: bool,
    ws: &mut websocket::Reader,
) -> io::Result<Event> {
    if wss {
        return ws.read(reader).await;
    }
    let mut buf = vec![0; 16 * 1024];
    let n = reader.read(&mut buf).await?;
    if n == 0 {
        return Err(io::Error::new(
            io::ErrorKind::UnexpectedEof,
            "danmaku TCP closed",
        ));
    }
    buf.truncate(n);
    Ok(Event::Binary(buf))
}

fn deliver(mut items: Vec<DanmakuMessage>, on_batch: &BatchHandler) {
    let timestamp = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_millis() as i64;
    for item in &mut items {
        item.received_at_ms = timestamp;
    }
    if items.len() <= crate::danmaku::QUEUE_LIMIT {
        on_batch(items);
        return;
    }
    let mut items = items.into_iter();
    while items.len() > 0 {
        on_batch(items.by_ref().take(crate::danmaku::QUEUE_LIMIT).collect());
    }
}

#[derive(Default)]
struct Batch {
    login: bool,
    joined: bool,
    complete: bool,
    items: Vec<DanmakuMessage>,
}

fn decode(pending: &mut Vec<u8>, chunk: &[u8], douyu: bool) -> io::Result<Batch> {
    pending.extend_from_slice(chunk);
    let mut batch = Batch::default();
    let mut buf = pending.as_slice();
    while buf.len() >= 4 {
        let prefix = buf[..4].try_into().unwrap();
        let (len, min) = if douyu {
            let len = (u32::from_le_bytes(prefix) as usize)
                .checked_add(4)
                .ok_or_else(invalid_frame)?;
            (len, DOUYU_HEADER + 1)
        } else {
            (u32::from_be_bytes(prefix) as usize, BILI_HEADER)
        };
        if !(min..=MAX_FRAME).contains(&len) {
            return Err(invalid_frame());
        }
        if buf.len() < len {
            break;
        }
        let (packet, rest) = buf.split_at(len);
        if douyu {
            batch.douyu(packet)?;
        } else {
            batch.bilibili(packet)?;
        }
        batch.complete = true;
        buf = rest;
    }
    pending.drain(..pending.len() - buf.len());
    Ok(batch)
}

impl Batch {
    fn douyu(&mut self, packet: &[u8]) -> io::Result<()> {
        if packet[..4] != packet[4..8] || packet.last() != Some(&0) {
            return Err(invalid_frame());
        }
        let body = std::str::from_utf8(&packet[DOUYU_HEADER..packet.len() - 1])
            .map_err(|_| invalid_frame())?;
        let field = |prefix: &str| body.split('/').find_map(|s| s.strip_prefix(prefix));
        match field("type@=") {
            Some("loginres") => self.login = true,
            Some("setmsggroup" | "joingroup") => self.joined = true,
            Some("chatmsg") => self.items.extend(parse_douyu_stt(body)),
            Some("error") => {
                let code = field("code@=").and_then(|v| v.parse::<i64>().ok());
                return Err(io::Error::other(format!(
                    "Douyu danmaku rejected: code {code:?}"
                )));
            }
            _ => (),
        }
        Ok(())
    }

    fn bilibili(&mut self, packet: &[u8]) -> io::Result<()> {
        let header = usize::from(u16::from_be_bytes([packet[4], packet[5]]));
        if !(BILI_HEADER..=packet.len()).contains(&header) {
            return Err(invalid_frame());
        }
        if packet[8..12] == 8u32.to_be_bytes() {
            let reply: serde_json::Value = serde_json::from_slice(&packet[header..])?;
            let code = reply["code"].as_i64().ok_or_else(invalid_frame)?;
            if code != 0 {
                return Err(io::Error::other(format!(
                    "Bilibili authentication rejected: code {code}"
                )));
            }
            self.login = true;
            self.joined = true;
        } else {
            self.items.extend(parse_bilibili_packets(packet));
        }
        Ok(())
    }
}
