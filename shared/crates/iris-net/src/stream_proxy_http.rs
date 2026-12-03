//! HTTP request parsing, upstream redirect fetching, and response streaming helpers for `StreamProxyServer`.

use std::io;
use std::sync::Arc;

use axum::http::{HeaderMap, HeaderName, HeaderValue, Method, StatusCode, header};
use reqwest::header::{AUTHORIZATION, COOKIE, HeaderMap as ReqwestHeaderMap, HOST, LOCATION};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpStream;
use url::Url;

use crate::build_header_map;
use crate::stream_proxy::{ProxyStreamSpec, StreamProxyInner};
use crate::stream_proxy_hls::{
    MAX_PLAYLIST_BYTES, response_looks_like_hls, rewrite_hls_playlist_with_segments,
};

const MAX_REDIRECT_HOPS: usize = 5;
const MAX_REQUEST_HEADER_BYTES: usize = 16 * 1024;

const PASSTHROUGH_RESPONSE_HEADERS: [HeaderName; 6] = [
    header::CONTENT_TYPE,
    header::CONTENT_LENGTH,
    header::CONTENT_RANGE,
    header::ACCEPT_RANGES,
    header::ETAG,
    header::LAST_MODIFIED,
];

pub(crate) async fn read_http_request(
    socket: &mut TcpStream,
    buf: &mut Vec<u8>,
) -> io::Result<Option<(Method, String, HeaderMap, bool)>> {
    let header_end = loop {
        if let Some(pos) = find_header_end(buf) {
            break pos;
        }
        if buf.len() >= MAX_REQUEST_HEADER_BYTES {
            return Err(io::Error::new(
                io::ErrorKind::InvalidData,
                "request headers too large",
            ));
        }
        let mut tmp = [0u8; 2048];
        let n = socket.read(&mut tmp).await?;
        if n == 0 {
            return Ok(None);
        }
        buf.extend_from_slice(&tmp[..n]);
    };

    let raw_head = String::from_utf8_lossy(&buf[..header_end]).into_owned();
    buf.drain(..header_end + 4);

    let mut lines = raw_head.split("\r\n");
    let first_line = lines.next().unwrap_or("");
    let mut parts = first_line.split_whitespace();
    let method_str = parts.next().unwrap_or("");
    let path = parts.next().unwrap_or("").to_string();
    let version = parts.next().unwrap_or("HTTP/1.1");
    let method = Method::from_bytes(method_str.as_bytes()).unwrap_or(Method::GET);

    let mut headers = HeaderMap::new();
    for line in lines {
        let Some((name, val)) = line.split_once(':') else {
            continue;
        };
        if let (Ok(hname), Ok(hval)) = (
            HeaderName::from_bytes(name.trim().as_bytes()),
            HeaderValue::from_str(val.trim()),
        ) {
            headers.append(hname, hval);
        }
    }

    let conn_hdr = headers
        .get(header::CONNECTION)
        .and_then(|v| v.to_str().ok())
        .map(str::to_ascii_lowercase);
    let keep_alive = match conn_hdr.as_deref() {
        Some(v) if v.contains("close") => false,
        Some(v) if v.contains("keep-alive") => true,
        _ => version.eq_ignore_ascii_case("HTTP/1.1"),
    };

    Ok(Some((method, path, headers, keep_alive)))
}

fn find_header_end(buf: &[u8]) -> Option<usize> {
    buf.windows(4).position(|w| w == b"\r\n\r\n")
}

pub(crate) async fn write_simple_response(
    socket: &mut TcpStream,
    status: StatusCode,
    body: &str,
    extra_headers: Option<&str>,
    keep_alive: bool,
) -> io::Result<()> {
    let mut head = format!(
        "HTTP/1.1 {} {}\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: {}\r\n",
        status.as_u16(),
        status.canonical_reason().unwrap_or("Error"),
        body.len()
    );
    if let Some(extra) = extra_headers {
        head.push_str(extra);
    }
    head.push_str(if keep_alive {
        "Connection: keep-alive\r\n\r\n"
    } else {
        "Connection: close\r\n\r\n"
    });
    socket.write_all(head.as_bytes()).await?;
    if !body.is_empty() {
        socket.write_all(body.as_bytes()).await?;
    }
    socket.flush().await
}

pub(crate) async fn write_hls_playlist_response(
    socket: &mut TcpStream,
    rewritten: &str,
    keep_alive: bool,
) -> io::Result<()> {
    let body = rewritten.as_bytes();
    let head = format!(
        "HTTP/1.1 200 OK\r\nContent-Type: application/vnd.apple.mpegurl\r\nContent-Length: {}\r\nConnection: {}\r\n\r\n",
        body.len(),
        if keep_alive { "keep-alive" } else { "close" }
    );
    socket.write_all(head.as_bytes()).await?;
    socket.write_all(body).await?;
    socket.flush().await
}

pub(crate) async fn write_passthrough_response(
    socket: &mut TcpStream,
    upstream: reqwest::Response,
    is_head: bool,
    token: &str,
    keep_alive: bool,
) -> io::Result<bool> {
    write_passthrough_with_prefetch(socket, upstream, is_head, token, keep_alive, None).await
}

pub(crate) async fn write_passthrough_with_prefetch(
    socket: &mut TcpStream,
    mut upstream: reqwest::Response,
    is_head: bool,
    token: &str,
    keep_alive: bool,
    prefetch_ctx: Option<(&Arc<StreamProxyInner>, u64, &ProxyStreamSpec)>,
) -> io::Result<bool> {
    if !is_head && response_looks_like_hls(&upstream) {
        let within_cap = upstream
            .content_length()
            .map(|len| len <= MAX_PLAYLIST_BYTES as u64)
            .unwrap_or(true);
        if within_cap {
            let base_url = upstream.url().clone();
            let raw_bytes = upstream
                .bytes()
                .await
                .map_err(|e| io::Error::new(io::ErrorKind::BrokenPipe, e))?;
            if let Ok(text) = std::str::from_utf8(&raw_bytes) {
                if let Some((rewritten, segments)) =
                    rewrite_hls_playlist_with_segments(text, &base_url, token)
                {
                    if let Some((state, stream_seq, base_spec)) = prefetch_ctx {
                        state.hls_prefetcher.register_playlist_and_prefetch(
                            state,
                            stream_seq,
                            base_spec,
                            segments,
                        );
                    }
                    write_hls_playlist_response(socket, &rewritten, keep_alive).await?;
                    return Ok(keep_alive);
                }
            }
            let head = format!(
                "HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: {}\r\nConnection: {}\r\n\r\n",
                raw_bytes.len(),
                if keep_alive { "keep-alive" } else { "close" }
            );
            socket.write_all(head.as_bytes()).await?;
            socket.write_all(&raw_bytes).await?;
            socket.flush().await?;
            return Ok(keep_alive);
        }
    }

    let status = StatusCode::from_u16(upstream.status().as_u16()).unwrap_or(StatusCode::BAD_GATEWAY);
    let has_content_length = upstream
        .headers()
        .contains_key(header::CONTENT_LENGTH.as_str());
    let can_keep_alive = keep_alive && (is_head || has_content_length);
    let mut head = format!(
        "HTTP/1.1 {} {}\r\n",
        status.as_u16(),
        status.canonical_reason().unwrap_or("OK")
    );
    for name in PASSTHROUGH_RESPONSE_HEADERS {
        if let Some(val) = upstream
            .headers()
            .get(name.as_str())
            .and_then(|v| v.to_str().ok())
        {
            head.push_str(&format!("{}: {}\r\n", name.as_str(), val));
        }
    }
    head.push_str(if can_keep_alive {
        "Connection: keep-alive\r\n\r\n"
    } else {
        "Connection: close\r\n\r\n"
    });
    socket.write_all(head.as_bytes()).await?;

    if !is_head {
        while let Some(chunk) = upstream
            .chunk()
            .await
            .map_err(|e| io::Error::new(io::ErrorKind::BrokenPipe, e))?
        {
            socket.write_all(&chunk).await?;
        }
    }
    socket.flush().await?;
    Ok(can_keep_alive)
}

pub(crate) async fn fetch_with_url(
    client: &reqwest::Client,
    spec: &ProxyStreamSpec,
    target_url: &Url,
    method: reqwest::Method,
    downstream_headers: &HeaderMap,
) -> Result<reqwest::Response, (StatusCode, String)> {
    let initial_url = Url::parse(&spec.url)
        .map_err(|e| (StatusCode::BAD_GATEWAY, format!("invalid upstream url: {e}")))?;
    let base_headers = build_header_map(&spec.headers)
        .map_err(|e| (StatusCode::BAD_REQUEST, format!("invalid spec headers: {e}")))?;
    let is_redirect_hop = target_url != &initial_url;
    let strip_sensitive = is_redirect_hop
        && !spec.preserve_headers_on_redirect
        && !same_origin(&initial_url, target_url);
    let req_headers =
        build_hop_headers(&base_headers, downstream_headers, is_redirect_hop, strip_sensitive);

    let resp = client
        .request(method.clone(), target_url.clone())
        .headers(req_headers)
        .send()
        .await
        .map_err(|e| (StatusCode::BAD_GATEWAY, format!("upstream request failed: {e}")))?;

    if matches!(resp.status().as_u16(), 301 | 302 | 303 | 307 | 308) {
        return fetch_with_redirects(client, spec, method, downstream_headers).await;
    }
    Ok(resp)
}

pub(crate) async fn fetch_with_redirects(
    client: &reqwest::Client,
    spec: &ProxyStreamSpec,
    mut method: reqwest::Method,
    downstream_headers: &HeaderMap,
) -> Result<reqwest::Response, (StatusCode, String)> {
    let initial_url = Url::parse(&spec.url)
        .map_err(|e| (StatusCode::BAD_GATEWAY, format!("invalid upstream url: {e}")))?;
    let base_headers = build_header_map(&spec.headers)
        .map_err(|e| (StatusCode::BAD_REQUEST, format!("invalid spec headers: {e}")))?;
    let mut current_url = initial_url.clone();

    for hop in 0..=MAX_REDIRECT_HOPS {
        let strip_sensitive = hop > 0
            && !spec.preserve_headers_on_redirect
            && !same_origin(&initial_url, &current_url);
        let req_headers =
            build_hop_headers(&base_headers, downstream_headers, hop > 0, strip_sensitive);

        let resp = client
            .request(method.clone(), current_url.clone())
            .headers(req_headers)
            .send()
            .await
            .map_err(|e| (StatusCode::BAD_GATEWAY, format!("upstream request failed: {e}")))?;

        let code = resp.status().as_u16();
        if !matches!(code, 301 | 302 | 303 | 307 | 308) {
            return Ok(resp);
        }
        let Some(location) = resp.headers().get(LOCATION).and_then(|v| v.to_str().ok()) else {
            return Ok(resp);
        };
        if hop == MAX_REDIRECT_HOPS {
            return Err((StatusCode::BAD_GATEWAY, "too many upstream redirects".to_string()));
        }

        current_url = current_url
            .join(location)
            .map_err(|e| (StatusCode::BAD_GATEWAY, format!("invalid redirect location: {e}")))?;
        if code == 303 && method != reqwest::Method::HEAD {
            method = reqwest::Method::GET;
        }
    }

    Err((StatusCode::BAD_GATEWAY, "too many upstream redirects".to_string()))
}

fn build_hop_headers(
    base_headers: &ReqwestHeaderMap,
    downstream_headers: &HeaderMap,
    is_redirect_hop: bool,
    strip_sensitive: bool,
) -> ReqwestHeaderMap {
    let mut out = ReqwestHeaderMap::with_capacity(base_headers.len() + 2);
    for (name, value) in base_headers {
        let lower = name.as_str();
        if matches!(
            lower,
            "sec-fetch-dest" | "sec-fetch-mode" | "sec-fetch-site" | "upgrade-insecure-requests"
        ) {
            continue;
        }
        if is_redirect_hop && name == HOST {
            continue;
        }
        if strip_sensitive && (name == COOKIE || name == AUTHORIZATION) {
            continue;
        }
        out.append(name.clone(), value.clone());
    }

    for key in [header::RANGE, header::IF_RANGE] {
        if let Some(val) = downstream_headers.get(&key) {
            if let Ok(req_val) = reqwest::header::HeaderValue::from_bytes(val.as_bytes()) {
                if let Ok(req_name) =
                    reqwest::header::HeaderName::from_bytes(key.as_str().as_bytes())
                {
                    out.insert(req_name, req_val);
                }
            }
        }
    }
    out
}

fn same_origin(a: &Url, b: &Url) -> bool {
    a.scheme() == b.scheme()
        && a.host_str().map(str::to_ascii_lowercase) == b.host_str().map(str::to_ascii_lowercase)
        && a.port_or_known_default() == b.port_or_known_default()
}
