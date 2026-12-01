//! DLNA control-point discovery/casting (via `rupnp`) and built-in DMR receiver support.

use std::collections::HashSet;
use std::net::{Ipv4Addr, SocketAddr, SocketAddrV4};
use std::time::Duration;

use iris_model::IrisError;
use rupnp::http::Uri;
use rupnp::ssdp::{SearchTarget, URN};
use serde::{Deserialize, Serialize};
use tokio::net::UdpSocket;
use tokio::time::Instant;

use crate::events::{LanEvent, RemoteControlCommand};

/// Standard UPnP `AVTransport:1` service URN.
pub const AV_TRANSPORT_URN: URN = URN::service("schemas-upnp-org", "AVTransport", 1);

/// Standard UPnP `MediaRenderer:1` device URN.
pub const MEDIA_RENDERER_URN: URN = URN::device("schemas-upnp-org", "MediaRenderer", 1);

const SSDP_MULTICAST_ADDR: SocketAddrV4 = SocketAddrV4::new(Ipv4Addr::new(239, 255, 255, 250), 1900);
const AV_TRANSPORT_SERVICE_TYPE: &str = "urn:schemas-upnp-org:service:AVTransport:1";
const AV_TRANSPORT_SERVICE_ID: &str = "urn:upnp-org:serviceId:AVTransport";

/// Summary of a discovered DLNA MediaRenderer capable of `AVTransport:1`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct DlnaDeviceInfo {
    pub friendly_name: String,
    pub device_type: String,
    pub location: String,
    pub udn: Option<String>,
    pub av_transport_service_id: String,
}

/// Parsed `AVTransport:1` SOAP control request handled by the built-in DMR.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum DlnaSoapAction {
    SetAVTransportURI {
        uri: String,
        metadata: Option<String>,
    },
    Play,
    Pause,
    Stop,
}

impl DlnaSoapAction {
    /// Returns the UPnP action name used to build the SOAP response wrapper.
    pub fn action_name(&self) -> &'static str {
        match self {
            Self::SetAVTransportURI { .. } => "SetAVTransportURI",
            Self::Play => "Play",
            Self::Pause => "Pause",
            Self::Stop => "Stop",
        }
    }

    /// Converts this SOAP action into the corresponding [`LanEvent`].
    pub fn into_lan_event(self) -> LanEvent {
        match self {
            Self::SetAVTransportURI { uri, metadata } => LanEvent::DlnaSetUri { uri, metadata },
            Self::Play => LanEvent::DlnaTransport(RemoteControlCommand::Play),
            Self::Pause => LanEvent::DlnaTransport(RemoteControlCommand::Pause),
            Self::Stop => LanEvent::DlnaTransport(RemoteControlCommand::Stop),
        }
    }
}

/// Discovers DLNA MediaRenderers on the local network using SSDP M-SEARCH and `rupnp`.
pub async fn discover_dlna_renderers(timeout: Duration) -> Result<Vec<DlnaDeviceInfo>, IrisError> {
    if timeout.is_zero() {
        return Ok(Vec::new());
    }

    let locations = ssdp_search_locations(&SearchTarget::URN(AV_TRANSPORT_URN), timeout).await?;
    let mut devices = Vec::new();
    for location in locations {
        match inspect_dlna_renderer(&location).await {
            Ok(Some(info)) => devices.push(info),
            Ok(None) => {}
            Err(err) => {
                tracing::debug!(location = %location, error = %err, "skipping unreachable DLNA device");
            }
        }
    }
    Ok(devices)
}

/// Fetches and parses a single UPnP device description URL via `rupnp`, returning
/// `Ok(Some(DlnaDeviceInfo))` when the device exposes `AVTransport:1`.
pub async fn inspect_dlna_renderer(location: &str) -> Result<Option<DlnaDeviceInfo>, IrisError> {
    let uri: Uri = location
        .parse()
        .map_err(|err| IrisError::InvalidInput(format!("invalid DLNA location URI: {err}")))?;
    let device = rupnp::Device::from_url_and_properties(uri, &["UDN"])
        .await
        .map_err(|err| IrisError::Network(format!("fetch DLNA device description failed: {err}")))?;

    let Some(service) = device.find_service(&AV_TRANSPORT_URN) else {
        return Ok(None);
    };

    Ok(Some(DlnaDeviceInfo {
        friendly_name: device.friendly_name().to_string(),
        device_type: device.device_type().to_string(),
        location: device.url().to_string(),
        udn: device.get_extra_property("UDN").map(str::to_string),
        av_transport_service_id: service.service_id().to_string(),
    }))
}

/// Casts `uri` to a DLNA MediaRenderer identified by its device description `location` URL
/// using `rupnp` (`SetAVTransportURI` followed by `Play`).
pub async fn cast_to_dlna_renderer(
    location: &str,
    uri: &str,
    metadata: Option<&str>,
) -> Result<(), IrisError> {
    if uri.trim().is_empty() {
        return Err(IrisError::InvalidInput("cast media URI cannot be empty".into()));
    }
    let device_uri: Uri = location
        .parse()
        .map_err(|err| IrisError::InvalidInput(format!("invalid DLNA location URI: {err}")))?;
    let device = rupnp::Device::from_url(device_uri)
        .await
        .map_err(|err| IrisError::Network(format!("connect DLNA renderer failed: {err}")))?;
    let service = device.find_service(&AV_TRANSPORT_URN).ok_or_else(|| {
        IrisError::NotSupported("target UPnP device does not expose AVTransport:1".into())
    })?;

    let set_uri_args = build_av_transport_action_args(uri, metadata);
    service
        .action(device.url(), "SetAVTransportURI", &set_uri_args)
        .await
        .map_err(|err| IrisError::Network(format!("DLNA SetAVTransportURI failed: {err}")))?;

    let play_args = "<InstanceID>0</InstanceID><Speed>1</Speed>";
    service
        .action(device.url(), "Play", play_args)
        .await
        .map_err(|err| IrisError::Network(format!("DLNA Play failed: {err}")))?;

    Ok(())
}

/// Builds XML-escaped SOAP action arguments for `AVTransport:1#SetAVTransportURI`.
pub fn build_av_transport_action_args(uri: &str, metadata: Option<&str>) -> String {
    let escaped_uri = escape_xml(uri);
    let escaped_meta = escape_xml(metadata.unwrap_or(""));
    format!(
        "<InstanceID>0</InstanceID><CurrentURI>{escaped_uri}</CurrentURI><CurrentURIMetaData>{escaped_meta}</CurrentURIMetaData>"
    )
}

/// Generates a standard UPnP `MediaRenderer:1` Device Description XML document
/// served at `/dlna/device.xml`.
pub fn build_device_description_xml(device_name: &str, udn: &str) -> String {
    let safe_name = escape_xml(device_name);
    let safe_udn = escape_xml(udn);
    format!(
        r#"<?xml version="1.0" encoding="utf-8"?>
<root xmlns="urn:schemas-upnp-org:device-1-0">
  <specVersion>
    <major>1</major>
    <minor>0</minor>
  </specVersion>
  <device>
    <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
    <friendlyName>{safe_name}</friendlyName>
    <manufacturer>Irisoptic</manufacturer>
    <modelName>Irisoptic DMR</modelName>
    <UDN>{safe_udn}</UDN>
    <serviceList>
      <service>
        <serviceType>{AV_TRANSPORT_SERVICE_TYPE}</serviceType>
        <serviceId>{AV_TRANSPORT_SERVICE_ID}</serviceId>
        <SCPDURL>/dlna/avtransport.xml</SCPDURL>
        <controlURL>/dlna/control/avtransport</controlURL>
        <eventSubURL>/dlna/event/avtransport</eventSubURL>
      </service>
    </serviceList>
  </device>
</root>
"#
    )
}

/// Returns a standard UPnP `AVTransport:1` SCPD XML document served at `/dlna/avtransport.xml`.
pub fn build_av_transport_scpd_xml() -> &'static str {
    r#"<?xml version="1.0" encoding="utf-8"?>
<scpd xmlns="urn:schemas-upnp-org:service-1-0">
  <specVersion>
    <major>1</major>
    <minor>0</minor>
  </specVersion>
  <actionList>
    <action>
      <name>SetAVTransportURI</name>
      <argumentList>
        <argument><name>InstanceID</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_InstanceID</relatedStateVariable></argument>
        <argument><name>CurrentURI</name><direction>in</direction><relatedStateVariable>AVTransportURI</relatedStateVariable></argument>
        <argument><name>CurrentURIMetaData</name><direction>in</direction><relatedStateVariable>AVTransportURIMetaData</relatedStateVariable></argument>
      </argumentList>
    </action>
    <action>
      <name>Play</name>
      <argumentList>
        <argument><name>InstanceID</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_InstanceID</relatedStateVariable></argument>
        <argument><name>Speed</name><direction>in</direction><relatedStateVariable>TransportPlaySpeed</relatedStateVariable></argument>
      </argumentList>
    </action>
    <action>
      <name>Pause</name>
      <argumentList>
        <argument><name>InstanceID</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_InstanceID</relatedStateVariable></argument>
      </argumentList>
    </action>
    <action>
      <name>Stop</name>
      <argumentList>
        <argument><name>InstanceID</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_InstanceID</relatedStateVariable></argument>
      </argumentList>
    </action>
  </actionList>
  <serviceStateTable>
    <stateVariable sendEvents="no"><name>A_ARG_TYPE_InstanceID</name><dataType>ui4</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>AVTransportURI</name><dataType>string</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>AVTransportURIMetaData</name><dataType>string</dataType></stateVariable>
    <stateVariable sendEvents="no"><name>TransportPlaySpeed</name><dataType>string</dataType></stateVariable>
  </serviceStateTable>
</scpd>
"#
}

/// Parses an incoming `AVTransport:1` SOAP HTTP request (`SOAPAction` header + XML body).
pub fn parse_av_transport_soap(
    soap_action: Option<&str>,
    body: &str,
) -> Result<DlnaSoapAction, IrisError> {
    let action_name = soap_action
        .and_then(extract_action_from_header)
        .or_else(|| detect_action_from_body(body))
        .ok_or_else(|| IrisError::Parse("unable to identify AVTransport SOAP action".into()))?;

    match action_name {
        "SetAVTransportURI" => {
            let uri = extract_xml_element_text(body, "CurrentURI")
                .map(|raw| unescape_xml(raw.trim()))
                .filter(|v| !v.is_empty())
                .ok_or_else(|| {
                    IrisError::InvalidInput("SetAVTransportURI missing non-empty CurrentURI".into())
                })?;
            let metadata = extract_xml_element_text(body, "CurrentURIMetaData")
                .map(|raw| unescape_xml(raw.trim()))
                .filter(|v| !v.is_empty());
            Ok(DlnaSoapAction::SetAVTransportURI { uri, metadata })
        }
        "Play" => Ok(DlnaSoapAction::Play),
        "Pause" => Ok(DlnaSoapAction::Pause),
        "Stop" => Ok(DlnaSoapAction::Stop),
        other => Err(IrisError::NotSupported(format!(
            "unsupported AVTransport action: {other}"
        ))),
    }
}

/// Builds a standard SOAP success envelope for an `AVTransport:1` action.
pub fn build_soap_response_xml(action_name: &str) -> String {
    let safe_action = escape_xml(action_name);
    format!(
        r#"<?xml version="1.0" encoding="utf-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
  <s:Body>
    <u:{safe_action}Response xmlns:u="{AV_TRANSPORT_SERVICE_TYPE}" />
  </s:Body>
</s:Envelope>
"#
    )
}

/// Builds a standard UPnP SOAP Fault XML response.
pub fn build_soap_fault_xml(error_code: u16, description: &str) -> String {
    let safe_desc = escape_xml(description);
    format!(
        r#"<?xml version="1.0" encoding="utf-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
  <s:Body>
    <s:Fault>
      <faultcode>s:Client</faultcode>
      <faultstring>UPnPError</faultstring>
      <detail>
        <UPnPError xmlns="urn:schemas-upnp-org:control-1-0">
          <errorCode>{error_code}</errorCode>
          <errorDescription>{safe_desc}</errorDescription>
        </UPnPError>
      </detail>
    </s:Fault>
  </s:Body>
</s:Envelope>
"#
    )
}

/// Escapes special XML characters for safe embedding inside XML text or attributes.
pub(crate) fn escape_xml(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    for ch in input.chars() {
        match ch {
            '&' => out.push_str("&amp;"),
            '<' => out.push_str("&lt;"),
            '>' => out.push_str("&gt;"),
            '"' => out.push_str("&quot;"),
            '\'' => out.push_str("&apos;"),
            other => out.push(other),
        }
    }
    out
}

/// Unescapes standard XML entities.
pub(crate) fn unescape_xml(input: &str) -> String {
    input
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
}

async fn ssdp_search_locations(
    target: &SearchTarget,
    timeout: Duration,
) -> Result<Vec<String>, IrisError> {
    let bind_addr: SocketAddr = ([0, 0, 0, 0], 0).into();
    let socket = UdpSocket::bind(bind_addr)
        .await
        .map_err(|err| IrisError::Network(format!("bind SSDP UDP socket failed: {err}")))?;
    let _ = socket.set_multicast_ttl_v4(2);

    let mx = timeout.as_secs().clamp(1, 5);
    let request = format!(
        "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: {mx}\r\nST: {target}\r\n\r\n"
    );
    socket
        .send_to(request.as_bytes(), SSDP_MULTICAST_ADDR)
        .await
        .map_err(|err| IrisError::Network(format!("send SSDP M-SEARCH failed: {err}")))?;

    let deadline = Instant::now() + timeout;
    let mut seen = HashSet::new();
    let mut locations = Vec::new();
    let mut buf = [0u8; 2048];

    loop {
        let now = Instant::now();
        if now >= deadline {
            break;
        }
        let remaining = deadline - now;
        match tokio::time::timeout(remaining, socket.recv(&mut buf)).await {
            Err(_) => break,
            Ok(Err(err)) => {
                tracing::debug!(error = %err, "SSDP receive error");
                break;
            }
            Ok(Ok(len)) => {
                if let Ok(packet) = std::str::from_utf8(&buf[..len])
                    && let Some(loc) = extract_ssdp_location(packet)
                    && seen.insert(loc.clone())
                {
                    locations.push(loc);
                }
            }
        }
    }

    Ok(locations)
}

fn extract_ssdp_location(packet: &str) -> Option<String> {
    for line in packet.lines() {
        let Some((name, value)) = line.split_once(':') else {
            continue;
        };
        if name.trim().eq_ignore_ascii_case("location") {
            let trimmed = value.trim();
            if !trimmed.is_empty() {
                return Some(trimmed.to_string());
            }
        }
    }
    None
}

fn extract_action_from_header(header: &str) -> Option<&str> {
    let trimmed = header.trim().trim_matches('"');
    let (_, action) = trimmed.rsplit_once('#')?;
    let action = action.trim();
    if action.is_empty() {
        None
    } else {
        Some(action)
    }
}

fn detect_action_from_body(body: &str) -> Option<&'static str> {
    for candidate in ["SetAVTransportURI", "Play", "Pause", "Stop"] {
        if find_opening_tag_end(body, candidate).is_some() {
            return Some(candidate);
        }
    }
    None
}

/// Extracts inner text of an XML element matching `local_name` (with or without namespace prefix).
fn extract_xml_element_text<'a>(xml: &'a str, local_name: &str) -> Option<&'a str> {
    let content_start = find_opening_tag_end(xml, local_name)?;
    let rest = &xml[content_start..];
    let end_offset = find_closing_tag_start(rest, local_name)?;
    Some(&rest[..end_offset])
}

fn find_opening_tag_end(xml: &str, local_name: &str) -> Option<usize> {
    let bytes = xml.as_bytes();
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] != b'<' {
            i += 1;
            continue;
        }
        let tag_start = i + 1;
        if tag_start >= bytes.len() || matches!(bytes[tag_start], b'/' | b'?' | b'!') {
            i += 1;
            continue;
        }
        let mut name_end = tag_start;
        while name_end < bytes.len()
            && !matches!(bytes[name_end], b' ' | b'\t' | b'\r' | b'\n' | b'>' | b'/')
        {
            name_end += 1;
        }
        let full_name = &xml[tag_start..name_end];
        let matched = full_name == local_name
            || full_name
                .rsplit_once(':')
                .is_some_and(|(_, suffix)| suffix == local_name);
        if matched {
            let gt = xml[name_end..].find('>')?;
            let close_idx = name_end + gt;
            if close_idx > name_end && bytes[close_idx - 1] == b'/' {
                return None; // self-closing empty element
            }
            return Some(close_idx + 1);
        }
        i = name_end;
    }
    None
}

fn find_closing_tag_start(xml: &str, local_name: &str) -> Option<usize> {
    let bytes = xml.as_bytes();
    let mut i = 0;
    while i + 2 < bytes.len() {
        if bytes[i] == b'<' && bytes[i + 1] == b'/' {
            let name_start = i + 2;
            let mut name_end = name_start;
            while name_end < bytes.len()
                && !matches!(bytes[name_end], b' ' | b'\t' | b'\r' | b'\n' | b'>')
            {
                name_end += 1;
            }
            let full_name = &xml[name_start..name_end];
            let matched = full_name == local_name
                || full_name
                    .rsplit_once(':')
                    .is_some_and(|(_, suffix)| suffix == local_name);
            if matched {
                return Some(i);
            }
            i = name_end;
            continue;
        }
        i += 1;
    }
    None
}
