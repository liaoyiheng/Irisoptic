use std::net::Ipv6Addr;
use std::time::Duration;

use iris_model::IrisError;
use tracing::{dispatcher::Dispatch, instrument::WithSubscriber};

use crate::{DlnaDeviceInfo, IrisCore};

impl IrisCore {
    /// Discovers renderers using an SSDP search window clamped to 1–10,000 ms.
    /// Returns an empty list if discovery fails.
    pub async fn discover_dlna_renderers(&self, timeout_ms: u64) -> Vec<DlnaDeviceInfo> {
        // The LAN layer can log raw SSDP locations while inspecting devices.
        iris_lan::discover_dlna_renderers(discovery_window(timeout_ms))
            .with_subscriber(Dispatch::none())
            .await
            .unwrap_or_default()
            .into_iter()
            .filter(|device| is_http_url(&device.location))
            .collect()
    }

    /// Sends the exact playable HTTP(S) media URI to a renderer. Query strings,
    /// signatures and tokens are passed through unchanged so anything the local
    /// player can open can also be cast. URIs are never logged or echoed in errors.
    pub async fn cast_to_dlna_renderer(
        &self,
        location: &str,
        uri: &str,
        metadata: Option<&str>,
    ) -> Result<(), IrisError> {
        let location = location.trim();
        let uri = uri.trim();
        if !is_http_url(location) {
            return Err(IrisError::InvalidInput(
                "DLNA renderer location must be an HTTP(S) URL".into(),
            ));
        }
        if !is_http_url(uri) {
            return Err(IrisError::InvalidInput(
                "DLNA media URI must be an HTTP(S) URL".into(),
            ));
        }

        let cast = iris_lan::cast_to_dlna_renderer(location, uri, metadata)
            .with_subscriber(Dispatch::none());
        tokio::time::timeout(Duration::from_secs(10), cast)
            .await
            .map_err(|_| IrisError::Network("DLNA cast timed out".into()))?
            .map_err(|error| match error {
                IrisError::NotSupported(_) => {
                    IrisError::NotSupported("renderer does not expose AVTransport:1".into())
                }
                _ => IrisError::Network("DLNA cast failed".into()),
            })
    }
}

fn discovery_window(timeout_ms: u64) -> Duration {
    Duration::from_millis(timeout_ms.clamp(1, 10_000))
}

/// Accepts absolute HTTP(S) URLs with a valid host and optional port. Everything
/// after the authority (path, query, fragment) is passed through untouched.
fn is_http_url(url: &str) -> bool {
    let Some((scheme, rest)) = url.split_once("://") else {
        return false;
    };
    if !(scheme.eq_ignore_ascii_case("http") || scheme.eq_ignore_ascii_case("https"))
        || url.chars().any(|ch| ch.is_control() || ch.is_whitespace())
    {
        return false;
    }
    let authority = rest.split(['/', '?', '#']).next().unwrap_or_default();
    let host_port = authority
        .rsplit_once('@')
        .map_or(authority, |(_, host)| host);
    if let Some(ip_and_port) = host_port.strip_prefix('[') {
        let Some((ip, port_suffix)) = ip_and_port.split_once(']') else {
            return false;
        };
        return ip.parse::<Ipv6Addr>().is_ok()
            && (port_suffix.is_empty() || port_suffix.strip_prefix(':').is_some_and(is_url_port));
    }
    let (host, port) = host_port
        .split_once(':')
        .map_or((host_port, None), |(host, port)| (host, Some(port)));
    !host.is_empty()
        && host
            .bytes()
            .all(|byte| byte.is_ascii_alphanumeric() || matches!(byte, b'.' | b'-' | b'_'))
        && port.is_none_or(is_url_port)
}

fn is_url_port(port: &str) -> bool {
    !port.is_empty()
        && port.bytes().all(|byte| byte.is_ascii_digit())
        && port.parse::<u16>().is_ok()
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::tests::make_core;

    #[test]
    fn clamps_ssdp_search_window() {
        assert_eq!(discovery_window(0), Duration::from_millis(1));
        assert_eq!(discovery_window(2_500), Duration::from_millis(2_500));
        assert_eq!(discovery_window(u64::MAX), Duration::from_secs(10));
    }

    #[test]
    fn accepts_any_playable_http_url() {
        for ok in [
            "http://192.0.2.10:1400/description.xml",
            "http://[2001:db8::1]:1400/description.xml",
            "https://media.example.invalid/video.m3u8?quality=1080",
            "https://media.example.invalid/video.m3u8?token=abc&expires=1730000000",
            "https://media.example.invalid/video.mp4?auth_key=1-0-0-abc#t=10",
            "https://user:pass@media.example.invalid/video.mp4",
        ] {
            assert!(is_http_url(ok), "{ok}");
        }
    }

    #[tokio::test]
    async fn rejects_unplayable_inputs_before_network_io() {
        let core = make_core();
        let location = "http://192.0.2.10:1400/description.xml";
        let uri = "https://media.example.invalid/video.mp4?token=secret";
        for invalid in [
            "file:///video.mp4",
            "ftp://media.example.invalid/video.mp4",
            "https:///video.mp4",
            "http://device.invalid:65536/description.xml",
            "https://media.example.invalid/video .mp4",
        ] {
            for (location, uri) in [(invalid, uri), (location, invalid)] {
                let err = core
                    .cast_to_dlna_renderer(location, uri, None)
                    .await
                    .unwrap_err();
                assert!(matches!(err, IrisError::InvalidInput(_)));
                assert!(!err.to_string().contains("secret"));
            }
        }
    }
}
