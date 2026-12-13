use std::{net::SocketAddr, sync::Arc};

use axum::{
    Router,
    extract::{DefaultBodyLimit, State},
    http::{HeaderMap, StatusCode, header},
    response::{IntoResponse, Response},
    routing::{get, post},
};
use iris_model::{HttpRequest, IrisError, SystemClock};
use parking_lot::Mutex;
use tokio::{net::TcpListener, sync::broadcast, task::JoinHandle};
use tokio_util::sync::CancellationToken;
use url::Url;

use crate::{
    check_bind_address,
    dlna::{AV_TRANSPORT, MEDIA_RENDERER},
    network_error, ssdp,
    sync::SyncStore,
    xml::{self, Element},
};

mod sync_routes;

const MAX_SOAP: usize = 64 * 1024;
const MAX_SYNC: usize = 2 * 1024 * 1024;

#[derive(Clone, Copy, Default, PartialEq, Eq)]
pub enum RendererPhase {
    #[default]
    NoMedia,
    Stopped,
    Transitioning,
    Playing,
    Paused,
}

impl RendererPhase {
    fn wire(self) -> &'static str {
        match self {
            Self::NoMedia => "NO_MEDIA_PRESENT",
            Self::Stopped => "STOPPED",
            Self::Transitioning => "TRANSITIONING",
            Self::Playing => "PLAYING",
            Self::Paused => "PAUSED_PLAYBACK",
        }
    }
}

#[derive(Clone, Default)]
pub struct RendererFeedback {
    pub phase: RendererPhase,
    pub position_ms: Option<u64>,
    pub duration_ms: Option<u64>,
    pub can_seek: bool,
    pub failed: bool,
}

#[derive(Clone)]
pub enum LanEvent {
    SetUri { command_id: u64, uri: Url },
    Play { command_id: u64 },
    Pause { command_id: u64 },
    Stop { command_id: u64 },
    Seek { command_id: u64, position_ms: u64 },
}

pub struct SyncAccess {
    pub bearer: String,
    pub store: Arc<dyn SyncStore>,
}

struct ReceiverState {
    udn: String,
    name: String,
    events: broadcast::Sender<LanEvent>,
    transport: Mutex<Transport>,
    sync: Option<SyncAccess>,
    clock: SystemClock,
}

#[derive(Default)]
struct Transport {
    command_id: u64,
    uri: Option<Url>,
    playback: RendererFeedback,
}

pub struct LanServerHandle {
    state: Arc<ReceiverState>,
    address: SocketAddr,
    stop: CancellationToken,
    task: Option<JoinHandle<()>>,
    announcement: Option<ssdp::Announcement>,
}

pub struct LanServer;

impl LanServer {
    pub async fn bind(
        address: SocketAddr,
        udn: impl Into<String>,
        name: impl Into<String>,
        sync: Option<SyncAccess>,
    ) -> Result<LanServerHandle, IrisError> {
        check_bind_address(address.ip())?;
        let udn = udn.into();
        let name = name.into();
        if !udn.starts_with("uuid:")
            || udn.len() <= 5
            || udn.chars().any(char::is_control)
            || name.trim().is_empty()
            || name.chars().any(char::is_control)
        {
            return Err(IrisError::invalid_input("Invalid renderer identity"));
        }
        if sync.as_ref().is_some_and(|access| {
            access.bearer.len() < 16 || access.bearer.bytes().any(|byte| !byte.is_ascii_graphic())
        }) {
            return Err(IrisError::invalid_input("Invalid LAN sync bearer"));
        }
        let listener = TcpListener::bind(address)
            .await
            .map_err(|_| network_error("Cannot bind DLNA receiver"))?;
        let address = listener
            .local_addr()
            .map_err(|_| network_error("DLNA receiver address unavailable"))?;
        let (events, _) = broadcast::channel(64);
        let state = Arc::new(ReceiverState {
            udn,
            name,
            events,
            transport: Mutex::default(),
            sync,
            clock: SystemClock::default(),
        });
        let router = routes(state.clone());
        let stop = CancellationToken::new();
        let shutdown = stop.clone();
        let task = tokio::spawn(async move {
            let _ = axum::serve(listener, router)
                .with_graceful_shutdown(shutdown.cancelled_owned())
                .await;
        });
        Ok(LanServerHandle {
            state,
            address,
            stop,
            task: Some(task),
            announcement: None,
        })
    }
}

impl LanServerHandle {
    pub fn local_addr(&self) -> SocketAddr {
        self.address
    }

    pub fn subscribe_events(&self) -> broadcast::Receiver<LanEvent> {
        self.state.events.subscribe()
    }

    pub fn start_ssdp(&mut self) -> Result<(), IrisError> {
        if self.announcement.is_some() {
            return Ok(());
        }
        let SocketAddr::V4(address) = self.address else {
            return Err(IrisError::invalid_input(
                "SSDP requires an IPv4 LAN interface",
            ));
        };
        let location = Url::parse(&format!("http://{address}/dlna/device.xml"))
            .expect("socket address forms URL");
        self.announcement = Some(ssdp::announce(*address.ip(), &self.state.udn, location)?);
        Ok(())
    }

    pub fn publish_feedback(&self, command_id: u64, feedback: RendererFeedback) -> bool {
        let mut transport = self.state.transport.lock();
        if self.stop.is_cancelled() || transport.command_id != command_id || transport.uri.is_none()
        {
            return false;
        }
        transport.playback = feedback;
        true
    }

    pub async fn shutdown(mut self) {
        self.stop_receiver();
        if let Some(announcement) = self.announcement.take() {
            announcement.shutdown().await;
        }
        if let Some(task) = self.task.take() {
            task.abort();
            let _ = task.await;
        }
    }

    fn stop_receiver(&self) {
        let mut transport = self.state.transport.lock();
        self.stop.cancel();
        if transport.uri.take().is_some() {
            transport.playback = RendererFeedback::default();
            let command_id = transport.next_command();
            let _ = self.state.events.send(LanEvent::Stop { command_id });
        }
    }
}

impl Drop for LanServerHandle {
    fn drop(&mut self) {
        self.stop_receiver();
    }
}

fn routes(state: Arc<ReceiverState>) -> Router {
    let mut router = Router::new()
        .route("/dlna/device.xml", get(device_xml))
        .route("/dlna/avtransport.xml", get(avtransport_xml))
        .route(
            "/dlna/control/avtransport",
            post(control).layer(DefaultBodyLimit::max(MAX_SOAP)),
        );
    if state.sync.is_some() {
        router = router
            .route("/api/sync/export", get(sync_routes::export_sync))
            .route(
                "/api/sync/import",
                post(sync_routes::import_sync).layer(DefaultBodyLimit::max(MAX_SYNC)),
            );
    }
    router.with_state(state)
}

async fn device_xml(State(state): State<Arc<ReceiverState>>) -> Response {
    let identity = xml::fields_xml(&[("friendlyName", &state.name), ("UDN", &state.udn)]);
    xml_response(
        StatusCode::OK,
        format!(
            r#"<?xml version="1.0"?><root xmlns="urn:schemas-upnp-org:device-1-0"><specVersion><major>1</major><minor>0</minor></specVersion><device><deviceType>{MEDIA_RENDERER}</deviceType>{identity}<manufacturer>Irisoptic</manufacturer><modelName>Irisoptic Renderer</modelName><serviceList><service><serviceType>{AV_TRANSPORT}</serviceType><serviceId>urn:upnp-org:serviceId:AVTransport</serviceId><SCPDURL>/dlna/avtransport.xml</SCPDURL><controlURL>/dlna/control/avtransport</controlURL><eventSubURL></eventSubURL></service></serviceList></device></root>"#
        ),
    )
}

async fn avtransport_xml() -> Response {
    xml_response(StatusCode::OK, crate::service_description::document())
}

async fn control(
    State(state): State<Arc<ReceiverState>>,
    headers: HeaderMap,
    body: String,
) -> Response {
    let action = match parse_action(&headers, &body) {
        Some(action) => action,
        None => return fault(402, "Invalid Args"),
    };
    let mut transport = state.transport.lock();
    let result = transport.dispatch(&state.events, &action);
    match result {
        Ok(result) => {
            let action = action.name;
            xml_response(
                StatusCode::OK,
                xml::envelope(&format!(
                    r#"<u:{action}Response xmlns:u="{AV_TRANSPORT}">{result}</u:{action}Response>"#
                )),
            )
        }
        Err((code, reason)) => fault(code, reason),
    }
}

fn parse_action(headers: &HeaderMap, body: &str) -> Option<Element> {
    let header = headers
        .get("soapaction")?
        .to_str()
        .ok()?
        .trim()
        .trim_matches('"');
    let (service, name) = header.split_once('#')?;
    if service != AV_TRANSPORT {
        return None;
    }
    let mut root = xml::parse(body)?;
    if root.name != "Envelope" {
        return None;
    }
    let body = root
        .children
        .iter_mut()
        .find(|child| child.name == "Body")?;
    if body.children.len() != 1 {
        return None;
    }
    let action = body.children.pop()?;
    (action.name == name && action.value("InstanceID") == Some("0")).then_some(action)
}

type Fault = (u16, &'static str);

impl Transport {
    fn next_command(&mut self) -> u64 {
        self.command_id = self
            .command_id
            .checked_add(1)
            .expect("renderer command ID exhausted");
        self.command_id
    }

    fn dispatch(
        &mut self,
        events: &broadcast::Sender<LanEvent>,
        action: &Element,
    ) -> Result<String, Fault> {
        let event = match action.name.as_str() {
            "SetAVTransportURI" => {
                let uri = action.value("CurrentURI").ok_or((402, "Invalid Args"))?;
                let uri = HttpRequest::get(uri)
                    .resolved_url()
                    .map_err(|_| (716, "Resource not found"))?;
                self.uri = Some(uri.clone());
                self.playback = RendererFeedback {
                    phase: RendererPhase::Stopped,
                    ..RendererFeedback::default()
                };
                LanEvent::SetUri {
                    command_id: self.next_command(),
                    uri,
                }
            }
            "Play" => {
                self.require_media()?;
                if action.value("Speed") != Some("1") {
                    return Err((717, "Play speed not supported"));
                }
                self.playback.phase = RendererPhase::Transitioning;
                LanEvent::Play {
                    command_id: self.next_command(),
                }
            }
            "Pause" => {
                self.require_media()?;
                LanEvent::Pause {
                    command_id: self.next_command(),
                }
            }
            "Stop" => {
                self.playback.phase = if self.uri.is_some() {
                    RendererPhase::Transitioning
                } else {
                    RendererPhase::NoMedia
                };
                LanEvent::Stop {
                    command_id: self.next_command(),
                }
            }
            "Seek" => {
                self.require_media()?;
                if !self.playback.can_seek || action.value("Unit") != Some("REL_TIME") {
                    return Err((710, "Seek mode not supported"));
                }
                let position_ms = action
                    .value("Target")
                    .and_then(xml::parse_rel_time)
                    .ok_or((711, "Illegal seek target"))?;
                if self
                    .playback
                    .duration_ms
                    .is_some_and(|duration| position_ms > duration)
                {
                    return Err((711, "Illegal seek target"));
                }
                LanEvent::Seek {
                    command_id: self.next_command(),
                    position_ms,
                }
            }
            "GetTransportInfo" => {
                return Ok(xml::fields_xml(&[
                    ("CurrentTransportState", self.playback.phase.wire()),
                    (
                        "CurrentTransportStatus",
                        if self.playback.failed {
                            "ERROR_OCCURRED"
                        } else {
                            "OK"
                        },
                    ),
                    ("CurrentSpeed", "1"),
                ]));
            }
            "GetPositionInfo" => return Ok(self.position_info()),
            "GetCurrentTransportActions" => {
                return Ok(xml::fields_xml(&[("Actions", self.actions())]));
            }
            _ => return Err((401, "Invalid Action")),
        };
        let _ = events.send(event);
        Ok(String::new())
    }

    fn require_media(&self) -> Result<(), Fault> {
        self.uri
            .is_some()
            .then_some(())
            .ok_or((701, "Transition not available"))
    }

    fn position_info(&self) -> String {
        let duration = self.playback.duration_ms.map(xml::rel_time);
        let position = self.playback.position_ms.map(xml::rel_time);
        xml::fields_xml(&[
            ("Track", if self.uri.is_some() { "1" } else { "0" }),
            (
                "TrackDuration",
                duration.as_deref().unwrap_or("NOT_IMPLEMENTED"),
            ),
            ("TrackMetaData", ""),
            ("TrackURI", self.uri.as_ref().map_or("", Url::as_str)),
            ("RelTime", position.as_deref().unwrap_or("NOT_IMPLEMENTED")),
            ("AbsTime", "NOT_IMPLEMENTED"),
            ("RelCount", "2147483647"),
            ("AbsCount", "2147483647"),
        ])
    }

    fn actions(&self) -> &'static str {
        if self.uri.is_none() {
            return "";
        }
        match (self.playback.phase, self.playback.can_seek) {
            (RendererPhase::Playing, true) => "Pause,Stop,Seek",
            (RendererPhase::Playing, false) => "Pause,Stop",
            (_, true) => "Play,Stop,Seek",
            (_, false) => "Play,Stop",
        }
    }
}

fn xml_response(status: StatusCode, body: String) -> Response {
    (
        status,
        [
            (header::CONTENT_TYPE, "text/xml; charset=utf-8"),
            (header::CACHE_CONTROL, "no-store"),
        ],
        body,
    )
        .into_response()
}

fn fault(code: u16, reason: &str) -> Response {
    xml_response(
        StatusCode::INTERNAL_SERVER_ERROR,
        xml::envelope(&format!(
            r#"<s:Fault><faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring><detail><UPnPError xmlns="urn:schemas-upnp-org:control-1-0"><errorCode>{code}</errorCode><errorDescription>{reason}</errorDescription></UPnPError></detail></s:Fault>"#
        )),
    )
}

#[cfg(test)]
mod tests;
