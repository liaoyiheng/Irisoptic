use std::{
    collections::{BTreeMap, HashMap},
    net::{Ipv4Addr, SocketAddrV4},
    time::Duration,
};

use iris_model::{HttpRequest, IrisError};
use socket2::{Domain, Protocol, Socket, Type};
use tokio::{net::UdpSocket, task::JoinHandle};
use tokio_util::sync::CancellationToken;
use url::Url;

use crate::{
    dlna::{AV_TRANSPORT, MEDIA_RENDERER},
    network_error,
};

const MULTICAST: Ipv4Addr = Ipv4Addr::new(239, 255, 255, 250);
const DESTINATION: SocketAddrV4 = SocketAddrV4::new(MULTICAST, 1900);
const MAX_REPLIES: usize = 64;
const TARGETS: [&str; 3] = ["upnp:rootdevice", MEDIA_RENDERER, AV_TRANSPORT];

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SearchReply {
    pub location: Url,
    pub udn: Option<String>,
}

pub fn search_request(max_wait_seconds: u64) -> String {
    format!(
        "M-SEARCH * HTTP/1.1\r\nHOST: {DESTINATION}\r\nMAN: \"ssdp:discover\"\r\nMX: {}\r\nST: {MEDIA_RENDERER}\r\n\r\n",
        max_wait_seconds.clamp(1, 5)
    )
}

pub fn parse_search_reply(packet: &str) -> Option<SearchReply> {
    let (first, headers) = parse_packet(packet)?;
    let mut parts = first.split_whitespace();
    if !matches!(parts.next(), Some("HTTP/1.0" | "HTTP/1.1")) || parts.next() != Some("200") {
        return None;
    }
    let location = HttpRequest::get(headers.get("location").copied()?)
        .resolved_url()
        .ok()?;
    let udn = headers
        .get("usn")
        .and_then(|usn| usn.split("::").next())
        .map(str::trim)
        .filter(|udn| {
            udn.get(..5)
                .is_some_and(|prefix| prefix.eq_ignore_ascii_case("uuid:"))
                && udn.len() > 5
        })
        .map(str::to_ascii_lowercase);
    Some(SearchReply { location, udn })
}

fn parse_packet(packet: &str) -> Option<(&str, HashMap<String, &str>)> {
    let mut lines = packet.lines();
    let first = lines.next()?.trim();
    let headers = lines
        .take_while(|line| !line.trim().is_empty())
        .filter_map(|line| line.split_once(':'))
        .map(|(name, value)| (name.trim().to_ascii_lowercase(), value.trim()))
        .collect();
    Some((first, headers))
}

pub async fn search(interface: Ipv4Addr, wait: Duration) -> Result<Vec<SearchReply>, IrisError> {
    let socket = open(interface, false)?;
    let wait = wait.clamp(Duration::from_millis(100), Duration::from_secs(5));
    let request = search_request(wait.as_secs().max(1));
    socket
        .send_to(request.as_bytes(), DESTINATION)
        .await
        .map_err(|_| network_error("Cannot send SSDP discovery"))?;
    let deadline = tokio::time::Instant::now() + wait;
    let mut replies = BTreeMap::new();
    let mut buffer = [0; 8192];
    while replies.len() < MAX_REPLIES {
        let count = match tokio::time::timeout_at(deadline, socket.recv_from(&mut buffer)).await {
            Ok(Ok((count, _))) => count,
            Ok(Err(_)) => return Err(network_error("Cannot receive SSDP discovery responses")),
            Err(_) => break,
        };
        if let Ok(packet) = std::str::from_utf8(&buffer[..count])
            && let Some(reply) = parse_search_reply(packet)
        {
            let key = reply
                .udn
                .clone()
                .unwrap_or_else(|| reply.location.to_string());
            replies.entry(key).or_insert(reply);
        }
    }
    Ok(replies.into_values().collect())
}

pub struct Announcement {
    stop: CancellationToken,
    task: Option<JoinHandle<()>>,
}

impl Announcement {
    pub async fn shutdown(mut self) {
        self.stop.cancel();
        if let Some(task) = self.task.take() {
            let _ = task.await;
        }
    }
}
impl Drop for Announcement {
    fn drop(&mut self) {
        self.stop.cancel();
    }
}

pub fn announce(interface: Ipv4Addr, udn: &str, location: Url) -> Result<Announcement, IrisError> {
    if !udn.starts_with("uuid:")
        || udn.len() <= 5
        || udn.bytes().any(|byte| byte.is_ascii_control())
    {
        return Err(IrisError::invalid_input(
            "Invalid renderer device identifier",
        ));
    }
    let location = HttpRequest::get(location.as_str()).resolved_url()?;
    let socket = open(interface, true)?;
    let stop = CancellationToken::new();
    let task = tokio::spawn(run_announcement(
        socket,
        udn.to_owned(),
        location,
        stop.clone(),
    ));
    Ok(Announcement {
        stop,
        task: Some(task),
    })
}

async fn run_announcement(socket: UdpSocket, udn: String, location: Url, stop: CancellationToken) {
    let mut interval = tokio::time::interval(Duration::from_secs(300));
    let mut buffer = [0; 8192];
    loop {
        tokio::select! {
            _ = stop.cancelled() => break,
            _ = interval.tick() => notify(&socket, &udn, &location, true).await,
            packet = socket.recv_from(&mut buffer) => {
                let Ok((count, sender)) = packet else { break; };
                let Some(target) = std::str::from_utf8(&buffer[..count]).ok().and_then(search_target) else { continue; };
                for candidate in TARGETS.into_iter().chain([udn.as_str()]) {
                    if target.eq_ignore_ascii_case("ssdp:all") || target.eq_ignore_ascii_case(candidate) {
                        let usn = usn(&udn, candidate);
                        let response = format!("HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=600\r\nEXT:\r\nLOCATION: {location}\r\nSERVER: Irisoptic UPnP/1.0\r\nST: {candidate}\r\nUSN: {usn}\r\n\r\n");
                        let _ = socket.send_to(response.as_bytes(), sender).await;
                    }
                }
            }
        }
    }
    notify(&socket, &udn, &location, false).await;
}

fn search_target(packet: &str) -> Option<&str> {
    let (first, headers) = parse_packet(packet)?;
    if !first.eq_ignore_ascii_case("M-SEARCH * HTTP/1.1")
        || !headers
            .get("man")?
            .eq_ignore_ascii_case("\"ssdp:discover\"")
    {
        return None;
    }
    headers.get("st").copied()
}

fn usn(udn: &str, target: &str) -> String {
    if target == udn {
        udn.to_owned()
    } else {
        format!("{udn}::{target}")
    }
}

async fn notify(socket: &UdpSocket, udn: &str, location: &Url, alive: bool) {
    let state = if alive { "ssdp:alive" } else { "ssdp:byebye" };
    let details = if alive {
        format!(
            "CACHE-CONTROL: max-age=600\r\nLOCATION: {location}\r\nSERVER: Irisoptic UPnP/1.0\r\n"
        )
    } else {
        String::new()
    };
    for target in TARGETS.into_iter().chain([udn]) {
        let usn = usn(udn, target);
        let notification = format!(
            "NOTIFY * HTTP/1.1\r\nHOST: {DESTINATION}\r\n{details}NT: {target}\r\nNTS: {state}\r\nUSN: {usn}\r\n\r\n"
        );
        let _ = socket.send_to(notification.as_bytes(), DESTINATION).await;
    }
}

fn open(interface: Ipv4Addr, announce: bool) -> Result<UdpSocket, IrisError> {
    let error = |_| network_error("Cannot open SSDP socket on selected interface");
    let socket = Socket::new(Domain::IPV4, Type::DGRAM, Some(Protocol::UDP)).map_err(error)?;
    socket.set_nonblocking(true).map_err(error)?;
    socket.set_multicast_if_v4(&interface).map_err(error)?;
    socket.set_multicast_ttl_v4(2).map_err(error)?;
    if announce {
        socket.set_reuse_address(true).map_err(error)?;
        socket
            .bind(&SocketAddrV4::new(Ipv4Addr::UNSPECIFIED, 1900).into())
            .map_err(error)?;
        socket
            .join_multicast_v4(&MULTICAST, &interface)
            .map_err(error)?;
    } else {
        socket
            .bind(&SocketAddrV4::new(interface, 0).into())
            .map_err(error)?;
    }
    UdpSocket::from_std(socket.into()).map_err(error)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn matches_renderer_search_and_normalizes_fallback_location() {
        assert_eq!(search_target(&search_request(2)), Some(MEDIA_RENDERER));
        let reply = parse_search_reply("HTTP/1.1 200 OK\r\nLocation: http://127.0.0.1:80/device.xml#fragment\r\nUSN: UUID:DEVICE::renderer\r\n\r\n").unwrap();
        assert_eq!(reply.udn.as_deref(), Some("uuid:device"));
        assert_eq!(reply.location.as_str(), "http://127.0.0.1/device.xml");
    }
}
