use std::{collections::BTreeMap, net::Ipv4Addr, time::Duration};

use iris_model::{ErrorCode, HttpRequest, IrisError};
use tokio::task::JoinSet;
use url::Url;

use crate::{
    network_error, ssdp,
    xml::{self, Element},
};

pub const AV_TRANSPORT: &str = "urn:schemas-upnp-org:service:AVTransport:1";
pub const MEDIA_RENDERER: &str = "urn:schemas-upnp-org:device:MediaRenderer:1";
const MAX_XML: usize = 256 * 1024;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Renderer {
    pub id: String,
    pub udn: Option<String>,
    pub name: String,
    pub location: Url,
    pub control_url: Url,
}

#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct TransportInfo {
    pub state: String,
    pub status: String,
    pub speed: String,
}

#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct PositionInfo {
    pub uri: Option<String>,
    pub duration_ms: Option<u64>,
    pub position_ms: Option<u64>,
}

#[derive(Clone)]
pub struct DlnaClient {
    client: reqwest::Client,
}

impl DlnaClient {
    pub fn new() -> Result<Self, IrisError> {
        let client = reqwest::Client::builder()
            .no_proxy()
            .redirect(reqwest::redirect::Policy::none())
            .timeout(Duration::from_secs(5))
            .build()
            .map_err(|_| network_error("Cannot initialize DLNA HTTP client"))?;
        Ok(Self { client })
    }

    pub async fn discover(
        &self,
        interface: Ipv4Addr,
        wait: Duration,
    ) -> Result<Vec<Renderer>, IrisError> {
        let replies = ssdp::search(interface, wait).await?;
        let mut inspections = JoinSet::new();
        for reply in replies {
            let client = self.clone();
            inspections.spawn(async move {
                let mut device = client.inspect(reply.location.as_str()).await?;
                if device.udn.is_none()
                    && let Some(udn) = reply.udn
                {
                    device.id.clone_from(&udn);
                    device.udn = Some(udn);
                }
                Ok::<_, IrisError>(device)
            });
        }
        let mut devices = BTreeMap::new();
        while let Some(result) = inspections.join_next().await {
            if let Ok(Ok(device)) = result {
                devices.entry(device.id.clone()).or_insert(device);
            }
        }
        Ok(devices.into_values().collect())
    }

    pub async fn inspect(&self, location: &str) -> Result<Renderer, IrisError> {
        let location = HttpRequest::get(location).resolved_url()?;
        let xml = send_xml(self.client.get(location.clone())).await?;
        parse_device(&location, &xml)
    }

    pub async fn set_uri(
        &self,
        device: &Renderer,
        uri: &str,
        title: &str,
        mime: &str,
    ) -> Result<(), IrisError> {
        let uri = HttpRequest::get(uri).resolved_url()?;
        let metadata = didl(uri.as_str(), title, mime);
        self.command(
            device,
            "SetAVTransportURI",
            &[
                ("CurrentURI", uri.as_str()),
                ("CurrentURIMetaData", &metadata),
            ],
        )
        .await?;
        Ok(())
    }

    pub async fn play(&self, device: &Renderer) -> Result<(), IrisError> {
        self.command(device, "Play", &[("Speed", "1")]).await?;
        Ok(())
    }

    pub async fn pause(&self, device: &Renderer) -> Result<(), IrisError> {
        self.command(device, "Pause", &[]).await?;
        Ok(())
    }

    pub async fn stop(&self, device: &Renderer) -> Result<(), IrisError> {
        self.command(device, "Stop", &[]).await?;
        Ok(())
    }

    pub async fn seek(&self, device: &Renderer, position_ms: u64) -> Result<(), IrisError> {
        let target = xml::rel_time(position_ms);
        self.command(device, "Seek", &[("Unit", "REL_TIME"), ("Target", &target)])
            .await?;
        Ok(())
    }

    pub async fn transport_info(&self, device: &Renderer) -> Result<TransportInfo, IrisError> {
        let reply = self.command(device, "GetTransportInfo", &[]).await?;
        Ok(TransportInfo {
            state: reply
                .value("CurrentTransportState")
                .ok_or_else(protocol)?
                .into(),
            status: reply
                .value("CurrentTransportStatus")
                .unwrap_or_default()
                .into(),
            speed: reply.value("CurrentSpeed").unwrap_or_default().into(),
        })
    }

    pub async fn position_info(&self, device: &Renderer) -> Result<PositionInfo, IrisError> {
        let reply = self.command(device, "GetPositionInfo", &[]).await?;
        Ok(PositionInfo {
            uri: reply
                .value("TrackURI")
                .filter(|value| !value.is_empty() && *value != "NOT_IMPLEMENTED")
                .map(str::to_owned),
            duration_ms: reply.value("TrackDuration").and_then(xml::parse_rel_time),
            position_ms: reply.value("RelTime").and_then(xml::parse_rel_time),
        })
    }

    pub async fn transport_actions(&self, device: &Renderer) -> Result<Vec<String>, IrisError> {
        let reply = self
            .command(device, "GetCurrentTransportActions", &[])
            .await?;
        Ok(reply
            .value("Actions")
            .unwrap_or_default()
            .split(',')
            .map(str::trim)
            .filter(|value| !value.is_empty())
            .map(str::to_owned)
            .collect())
    }

    async fn command(
        &self,
        device: &Renderer,
        action: &str,
        arguments: &[(&str, &str)],
    ) -> Result<Element, IrisError> {
        let body = soap_request(action, arguments);
        let reply = send_xml(
            self.client
                .post(device.control_url.clone())
                .header("content-type", "text/xml; charset=utf-8")
                .header("soapaction", format!("\"{AV_TRANSPORT}#{action}\""))
                .body(body),
        )
        .await?;
        let mut root = xml::parse(&reply).ok_or_else(protocol)?;
        let body = root
            .children
            .iter_mut()
            .find(|elem| elem.name == "Body")
            .ok_or_else(protocol)?;
        let expected = format!("{action}Response");
        if root.name != "Envelope" || body.children.len() != 1 || body.children[0].name != expected
        {
            return Err(protocol());
        }
        body.children.pop().ok_or_else(protocol)
    }
}

pub fn parse_device(location: &Url, description: &str) -> Result<Renderer, IrisError> {
    let root = xml::parse(description).ok_or_else(protocol)?;
    let device = find_renderer(root.child("device").ok_or_else(protocol)?).ok_or_else(protocol)?;
    let service = device
        .child("serviceList")
        .ok_or_else(protocol)?
        .children
        .iter()
        .find(|service| service.value("serviceType") == Some(AV_TRANSPORT))
        .ok_or_else(protocol)?;
    let base = root
        .value("URLBase")
        .and_then(|value| HttpRequest::get(value).resolved_url().ok())
        .unwrap_or_else(|| location.clone());
    let control = base
        .join(
            service
                .value("controlURL")
                .filter(|value| !value.is_empty())
                .ok_or_else(protocol)?,
        )
        .map_err(|_| protocol())?;
    let control_url = HttpRequest::get(control.as_str()).resolved_url()?;
    let udn = device
        .value("UDN")
        .filter(|udn| !udn.is_empty())
        .map(str::to_owned);
    let id = udn
        .as_deref()
        .map(|udn| udn.to_ascii_lowercase())
        .unwrap_or_else(|| location.to_string());
    Ok(Renderer {
        id,
        udn,
        name: device
            .value("friendlyName")
            .filter(|name| !name.is_empty())
            .unwrap_or("Media Renderer")
            .into(),
        location: location.clone(),
        control_url,
    })
}

fn find_renderer(device: &Element) -> Option<&Element> {
    if device.child("serviceList").is_some_and(|services| {
        services
            .children
            .iter()
            .any(|service| service.value("serviceType") == Some(AV_TRANSPORT))
    }) {
        return Some(device);
    }
    device
        .child("deviceList")?
        .children
        .iter()
        .find_map(find_renderer)
}

fn soap_request(action: &str, arguments: &[(&str, &str)]) -> String {
    xml::envelope(&format!(
        r#"<u:{action} xmlns:u="{AV_TRANSPORT}"><InstanceID>0</InstanceID>{}</u:{action}>"#,
        xml::fields_xml(arguments)
    ))
}

fn didl(uri: &str, title: &str, mime: &str) -> String {
    let uri = quick_xml::escape::escape(uri);
    let title = quick_xml::escape::escape(title);
    let mime = quick_xml::escape::escape(mime);
    format!(
        r#"<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/"><item id="1" parentID="0" restricted="1"><dc:title>{title}</dc:title><upnp:class>object.item.videoItem</upnp:class><res protocolInfo="http-get:*:{mime}:*">{uri}</res></item></DIDL-Lite>"#
    )
}

async fn send_xml(request: reqwest::RequestBuilder) -> Result<String, IrisError> {
    let mut result = request
        .send()
        .await
        .map_err(|_| network_error("DLNA request failed"))?;
    if !result.status().is_success() {
        return Err(IrisError::new(
            ErrorCode::CastFailed,
            "Renderer rejected the DLNA request",
        ));
    }
    let mut body = Vec::new();
    while let Some(chunk) = result
        .chunk()
        .await
        .map_err(|_| network_error("DLNA response interrupted"))?
    {
        if body.len() + chunk.len() > MAX_XML {
            return Err(protocol());
        }
        body.extend_from_slice(&chunk);
    }
    String::from_utf8(body).map_err(|_| protocol())
}

fn protocol() -> IrisError {
    IrisError::new(ErrorCode::Protocol, "Invalid DLNA response")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn signed_uri_and_didl_round_trip_through_nested_xml() {
        let uri = "http://127.0.0.1/media?a=one&signature=two";
        let didl = didl(uri, "Film & Music", "video/mp4");
        let body = soap_request(
            "SetAVTransportURI",
            &[("CurrentURI", uri), ("CurrentURIMetaData", &didl)],
        );
        let root = xml::parse(&body).unwrap();
        let action = root
            .child("Body")
            .unwrap()
            .child("SetAVTransportURI")
            .unwrap();
        assert_eq!(action.value("CurrentURI"), Some(uri));
        let metadata = xml::parse(action.value("CurrentURIMetaData").unwrap()).unwrap();
        let item = metadata.child("item").unwrap();
        assert_eq!(item.value("title"), Some("Film & Music"));
        assert_eq!(item.value("res"), Some(uri));
    }
}
