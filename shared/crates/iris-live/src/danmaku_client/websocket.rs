use std::io;

use base64::{Engine, engine::general_purpose::STANDARD};
use reqwest::{Client, StatusCode, Upgraded, header::HeaderMap};
use tokio::io::{AsyncRead, AsyncReadExt};

use super::{DESKTOP_UA, MAX_FRAME, invalid_frame};

#[cfg(test)]
mod tests;

pub(super) async fn connect(host: &str, port: u16) -> io::Result<Upgraded> {
    let key = STANDARD.encode(rand::random::<[u8; 16]>());
    let response = Client::builder()
        .http1_only()
        .redirect(reqwest::redirect::Policy::none())
        .build()
        .map_err(io::Error::other)?
        .get(format!("https://{host}:{port}/"))
        .header("Origin", "https://www.douyu.com")
        .header("User-Agent", DESKTOP_UA)
        .header("Connection", "Upgrade")
        .header("Upgrade", "websocket")
        .header("Sec-WebSocket-Version", "13")
        .header("Sec-WebSocket-Key", &key)
        .send()
        .await
        .map_err(|error| io::Error::other(format!("WSS handshake: {error:?}")))?;
    validate(response.status(), response.headers(), &key)?;
    response.upgrade().await.map_err(io::Error::other)
}

fn validate(status: StatusCode, headers: &HeaderMap, key: &str) -> io::Result<()> {
    if status != StatusCode::SWITCHING_PROTOCOLS {
        return Err(io::Error::other(format!(
            "WSS upgrade rejected: HTTP {status}"
        )));
    }
    let has = |name: &str, token: &str| {
        headers
            .get_all(name)
            .iter()
            .filter_map(|h| h.to_str().ok())
            .flat_map(|s| s.split(','))
            .any(|v| v.trim().eq_ignore_ascii_case(token))
    };
    if !has("connection", "upgrade")
        || !has("upgrade", "websocket")
        || headers.contains_key("sec-websocket-extensions")
        || headers.contains_key("sec-websocket-protocol")
        || headers
            .get("sec-websocket-accept")
            .is_none_or(|value| value != accept(key).as_str())
    {
        return Err(io::Error::other(
            "invalid WSS upgrade headers or Sec-WebSocket-Accept",
        ));
    }
    Ok(())
}

// RFC 6455 §4.2.2 requires SHA-1 over exactly 24 bytes of base64 key and 36 bytes of GUID.
// Only these two fixed, padded blocks are needed. TLS verification stays with rustls.
fn accept(key: &str) -> String {
    let mut input = [0u8; 128];
    input[..24].copy_from_slice(key.as_bytes());
    input[24..60].copy_from_slice(b"258EAFA5-E914-47DA-95CA-C5AB0DC85B11");
    input[60] = 0x80;
    input[120..].copy_from_slice(&(60u64 * 8).to_be_bytes());
    let mut state = [
        0x67452301u32,
        0xefcdab89,
        0x98badcfe,
        0x10325476,
        0xc3d2e1f0,
    ];
    for block in input.chunks_exact(64) {
        let mut w = [0u32; 80];
        for (dst, chunk) in w.iter_mut().zip(block.chunks_exact(4)) {
            *dst = u32::from_be_bytes(chunk.try_into().unwrap());
        }
        for i in 16..80 {
            w[i] = (w[i - 3] ^ w[i - 8] ^ w[i - 14] ^ w[i - 16]).rotate_left(1);
        }
        let [mut a, mut b, mut c, mut d, mut e] = state;
        for (i, word) in w.into_iter().enumerate() {
            let (f, k) = match i {
                0..=19 => ((b & c) | (!b & d), 0x5a827999),
                20..=39 => (b ^ c ^ d, 0x6ed9eba1),
                40..=59 => ((b & c) | (b & d) | (c & d), 0x8f1bbcdc),
                _ => (b ^ c ^ d, 0xca62c1d6),
            };
            let next = a
                .rotate_left(5)
                .wrapping_add(f)
                .wrapping_add(e)
                .wrapping_add(k)
                .wrapping_add(word);
            [a, b, c, d, e] = [next, a, b.rotate_left(30), c, d];
        }
        for (v, word) in state.iter_mut().zip([a, b, c, d, e]) {
            *v = v.wrapping_add(word);
        }
    }
    STANDARD.encode(state.map(u32::to_be_bytes).as_flattened())
}

pub(super) fn frame(opcode: u8, payload: &[u8]) -> Vec<u8> {
    let mut bytes = Vec::with_capacity(payload.len() + 14);
    bytes.push(0x80 | opcode);
    match payload.len() {
        n @ 0..=125 => bytes.push(0x80 | n as u8),
        n @ 126..=65535 => {
            bytes.push(0xfe);
            bytes.extend_from_slice(&(n as u16).to_be_bytes());
        }
        n => {
            bytes.push(0xff);
            bytes.extend_from_slice(&(n as u64).to_be_bytes());
        }
    }
    let mask = rand::random::<[u8; 4]>();
    bytes.extend_from_slice(&mask);
    bytes.extend(payload.iter().enumerate().map(|(i, b)| b ^ mask[i % 4]));
    bytes
}

#[derive(Default)]
pub(super) struct Reader {
    fragment: Option<Vec<u8>>,
}

pub(super) enum Event {
    Binary(Vec<u8>),
    Ping(Vec<u8>),
    Close(Vec<u8>),
}

impl Reader {
    pub(super) async fn read(
        &mut self,
        stream: &mut (impl AsyncRead + Unpin),
    ) -> io::Result<Event> {
        loop {
            let flags = stream.read_u8().await?;
            let len = stream.read_u8().await?;
            let fin = flags & 0x80 != 0;
            let opcode = flags & 0x0f;
            if flags & 0x70 != 0 || len & 0x80 != 0 || (opcode >= 8 && (!fin || len > 125)) {
                return Err(invalid_frame());
            }
            let size = match len {
                126 => u64::from(stream.read_u16().await?),
                127 => stream.read_u64().await?,
                n => u64::from(n),
            };
            if size > MAX_FRAME as u64
                || (len == 126 && size < 126)
                || (len == 127 && size <= 65535)
            {
                return Err(invalid_frame());
            }
            let mut data = vec![0; size as usize];
            stream.read_exact(&mut data).await?;
            match opcode {
                8 if size != 1 => return Ok(Event::Close(data)),
                9 => return Ok(Event::Ping(data)),
                10 => continue,
                2 if self.fragment.is_none() && fin => return Ok(Event::Binary(data)),
                2 if self.fragment.is_none() => self.fragment = Some(data),
                0 => {
                    let partial = self.fragment.as_mut().ok_or_else(invalid_frame)?;
                    if partial.len() + data.len() > MAX_FRAME {
                        return Err(invalid_frame());
                    }
                    partial.extend(data);
                    if fin {
                        return Ok(Event::Binary(self.fragment.take().unwrap()));
                    }
                }
                _ => return Err(invalid_frame()),
            }
        }
    }
}
