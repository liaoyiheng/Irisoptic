mod input;
#[cfg(test)]
mod tests;

use std::{
    collections::{BTreeMap, HashMap},
    net::{IpAddr, Ipv4Addr, SocketAddr},
    sync::Arc,
    time::Duration,
};

use input::ActiveSearchInput;
use iris_lan::{
    dlna::{DlnaClient, Renderer},
    server::{LanEvent, LanServer, LanServerHandle, RendererFeedback, RendererPhase, SyncAccess},
};
use iris_model::{
    CastDeviceInfo, ErrorCode, HttpRequest, IrisError, MediaFormatHint, PlaybackScene,
    ProxyStreamKind, ProxyStreamSpec,
};
use iris_playback::{CastEffect, CastPhase, CastSessionMachine, RemotePlayback, StopDestination};
use serde_json::{Value, json};
use tokio::sync::{Mutex, broadcast};
use uuid::Uuid;

use crate::{IrisCore, field, lan_ip, store_sync::StoreSync, unknown_method};

pub(crate) struct LanServices {
    client: DlnaClient,
    cast: Mutex<CastSession>,
    receiver: Mutex<Option<LanServerHandle>>,
    input: Mutex<Option<ActiveSearchInput>>,
    udn: String,
}

#[derive(Default)]
struct CastSession {
    machine: CastSessionMachine,
    devices: HashMap<String, Renderer>,
    media_uri: Option<String>,
    relay: Option<String>,
    owned_loopback: Option<String>,
    reports_progress: bool,
}

impl LanServices {
    pub(crate) fn new() -> Result<Self, IrisError> {
        Ok(Self {
            client: DlnaClient::new()?,
            cast: Mutex::default(),
            receiver: Mutex::default(),
            input: Mutex::default(),
            udn: format!("uuid:{}", Uuid::new_v4()),
        })
    }
}

impl IrisCore {
    pub(crate) async fn lan_call(&self, method: &str, params: &Value) -> Result<Value, IrisError> {
        match method {
            "cast.discover" => {
                let timeout = field::<Option<u64>>(params, "timeoutMs")?
                    .unwrap_or(2000)
                    .clamp(100, 10_000);
                let ip = match lan_ip() {
                    Some(IpAddr::V4(ip)) => ip,
                    _ => return Err(lan_unavailable()),
                };
                let devices = self
                    .lan
                    .client
                    .discover(ip, Duration::from_millis(timeout))
                    .await?;
                let mut session = self.lan.cast.lock().await;
                session.devices.extend(
                    devices
                        .iter()
                        .map(|device| (device.id.clone(), device.clone())),
                );
                Ok(json!({"devices":devices.iter().map(device_info).collect::<Vec<_>>()}))
            }
            "cast.start" => self.cast_start(params).await,
            "cast.control" => self.cast_control(params).await,
            "cast.status" => {
                let mut session = self.lan.cast.lock().await;
                self.refresh_cast(&mut session).await;
                Ok(cast_state(&session))
            }
            "lan.start_receiver" => self.start_receiver(params).await,
            "lan.publish_receiver_feedback" => self.publish_receiver_feedback(params).await,
            "lan.stop_receiver" => {
                if let Some(handle) = self.lan.receiver.lock().await.take() {
                    handle.shutdown().await;
                }
                Ok(json!({"running":false}))
            }
            "lan.start_search_input" => self.start_search_input(params).await,
            "lan.stop_search_input" => self.stop_search_input(params).await,
            _ => Err(unknown_method()),
        }
    }

    async fn cast_start(&self, params: &Value) -> Result<Value, IrisError> {
        let scene = match field::<String>(params, "scene")?.as_str() {
            "vod" => PlaybackScene::Vod,
            "iptv" => PlaybackScene::Iptv,
            "platform_live" | "platformLive" => {
                return Err(IrisError::new(
                    ErrorCode::PlaybackUnsupported,
                    "Platform live casting is unavailable",
                ));
            }
            _ => return Err(IrisError::invalid_input("Unknown cast scene")),
        };
        let device_id = field::<String>(params, "deviceId")?;
        let uri = HttpRequest::get(field::<String>(params, "mediaUri")?).resolved_url()?;
        let start = field::<u64>(params, "startPositionMs")?;
        let title: String = field(params, "title")?;
        let mime =
            field::<Option<String>>(params, "mimeType")?.unwrap_or_else(|| "video/mp4".into());
        let headers =
            field::<Option<BTreeMap<String, String>>>(params, "headers")?.unwrap_or_default();
        let mut session = self.lan.cast.lock().await;
        let device =
            session.devices.get(&device_id).cloned().ok_or_else(|| {
                IrisError::new(ErrorCode::CastFailed, "Cast device is not available")
            })?;
        session.machine.begin(scene, start)?;
        let generation = session.machine.generation();
        session
            .machine
            .choose_device(generation, device_info(&device));
        let result = async {
            self.release_cast(&mut session).await?;
            self.prepare_cast_uri(&mut session, uri, headers, generation).await
        }
        .await;
        let uri = match result {
            Ok(uri) => uri,
            Err(error) => {
                session.machine.cancel_before_sending(generation);
                self.release_cast(&mut session).await?;
                return Err(error);
            }
        };
        session.machine.media_ready(generation);
        session.media_uri = Some(uri.clone());
        let sent = async {
            self.lan
                .client
                .set_uri(&device, &uri, &title, &mime)
                .await?;
            self.lan.client.play(&device).await?;
            if start != 0 {
                self.lan.client.seek(&device, start).await?;
            }
            Ok::<_, IrisError>(())
        }
        .await;
        if let Err(error) = sent {
            session.machine.request_stop(StopDestination::Ended);
            let stopped = self.lan.client.stop(&device).await.is_ok();
            session.machine.stop_result(generation, stopped);
            if stopped {
                self.release_cast(&mut session).await?;
            }
            return Err(error);
        }
        session.machine.sent(generation);
        self.refresh_cast(&mut session).await;
        Ok(cast_state(&session))
    }

    async fn prepare_cast_uri(
        &self,
        session: &mut CastSession,
        uri: url::Url,
        headers: BTreeMap<String, String>,
        request_id: u64,
    ) -> Result<String, IrisError> {
        let loopback = uri.host_str().is_some_and(|host| {
            host == "localhost" || host.parse::<IpAddr>().is_ok_and(|ip| ip.is_loopback())
        });
        let existing = loopback
            .then(|| uri.path().strip_prefix("/proxy/stream/"))
            .flatten()
            .filter(|id| !id.contains('/'));
        if !loopback && headers.is_empty() {
            return Ok(uri.to_string());
        }
        let task_id = match existing {
            Some(id) => id.to_owned(),
            None => {
                let hls = uri.path().ends_with(".m3u8");
                let task = self
                    .register_media(ProxyStreamSpec {
                        upstream_url: uri.to_string(),
                        headers,
                        allowed_domains: Vec::new(),
                        kind: if hls {
                            ProxyStreamKind::Hls
                        } else {
                            ProxyStreamKind::Direct
                        },
                        format_hint: if hls {
                            MediaFormatHint::Hls
                        } else {
                            MediaFormatHint::Auto
                        },
                        ttl_ms: 0,
                        request_id,
                    })
                    .await?;
                session.owned_loopback = Some(task.task_id.clone());
                task.task_id
            }
        };
        let relay = self.proxy.register_lan_relay(&task_id).await?;
        session.relay = Some(relay.task_id);
        Ok(relay.engine_uri)
    }

    async fn cast_control(&self, params: &Value) -> Result<Value, IrisError> {
        let action = field::<String>(params, "action")?;
        let mut session = self.lan.cast.lock().await;
        let device = session
            .machine
            .device()
            .and_then(|info| session.devices.get(&info.id))
            .cloned()
            .ok_or_else(|| IrisError::new(ErrorCode::CastFailed, "No active cast session"))?;
        let client = &self.lan.client;
        match action.as_str() {
            "play" => client.play(&device).await?,
            "pause" => client.pause(&device).await?,
            "seek" => client.seek(&device, field(params, "positionMs")?).await?,
            "stop" | "transfer_back" => {
                let destination = if action == "stop" {
                    StopDestination::Ended
                } else {
                    StopDestination::LocalPlayback
                };
                if session.machine.request_stop(destination)
                    == Some(CastEffect::CollectRemotePosition)
                {
                    let generation = session.machine.generation();
                    let position = client
                        .position_info(&device)
                        .await
                        .ok()
                        .filter(|info| info.uri == session.media_uri)
                        .and_then(|info| info.position_ms);
                    session.machine.stop_position(generation, position);
                } else if session.machine.stop_failed() {
                    session.machine.retry_stop();
                }
                let generation = session.machine.generation();
                let stopped = client.stop(&device).await.is_ok()
                    && client.transport_info(&device).await.is_ok_and(|info| {
                        matches!(info.state.as_str(), "STOPPED" | "NO_MEDIA_PRESENT")
                            || (action == "stop" && info.state == "TRANSITIONING")
                    });
                let effect = session.machine.stop_result(generation, stopped);
                if !stopped {
                    return Err(IrisError::new(
                        ErrorCode::CastFailed,
                        "Renderer did not confirm stop",
                    )
                    .retryable(true));
                }
                self.release_cast(&mut session).await?;
                let mut response = cast_state(&session);
                if let Some(CastEffect::ResumeLocal { position_ms }) = effect {
                    response["resumeLocalPositionMs"] = json!(position_ms);
                }
                return Ok(response);
            }
            _ => return Err(IrisError::invalid_input("Unknown cast control")),
        }
        self.refresh_cast(&mut session).await;
        Ok(cast_state(&session))
    }

    async fn refresh_cast(&self, session: &mut CastSession) {
        if !matches!(
            session.machine.phase(),
            CastPhase::WaitingRemotePlayback
                | CastPhase::RemotePlaying
                | CastPhase::RemotePaused
                | CastPhase::RemoteUnconfirmed
        ) {
            return;
        }
        let Some(device) = session
            .machine
            .device()
            .and_then(|info| session.devices.get(&info.id))
        else {
            return;
        };
        let (transport, position) = tokio::join!(
            self.lan.client.transport_info(device),
            self.lan.client.position_info(device)
        );
        let position = position.ok().filter(|info| info.uri == session.media_uri);
        let feedback = match (
            transport.ok().as_ref().map(|value| value.state.as_str()),
            position.is_some(),
        ) {
            (Some("PLAYING"), true) => RemotePlayback::Playing,
            (Some("PAUSED_PLAYBACK"), true) => RemotePlayback::Paused,
            _ => RemotePlayback::Unconfirmed,
        };
        let position_ms = position.and_then(|info| info.position_ms);
        session.reports_progress = feedback != RemotePlayback::Unconfirmed && position_ms.is_some();
        session.machine.remote_feedback(session.machine.generation(), feedback, position_ms);
    }

    async fn release_cast(&self, session: &mut CastSession) -> Result<(), IrisError> {
        let mut first_error = None;
        for task in [session.relay.take(), session.owned_loopback.take()]
            .into_iter()
            .flatten()
        {
            if let Err(error) = self.proxy.release_stream(&task).await {
                first_error.get_or_insert(error);
            }
        }
        session.media_uri = None;
        session.reports_progress = false;
        first_error.map_or(Ok(()), Err)
    }

    async fn publish_receiver_feedback(&self, params: &Value) -> Result<Value, IrisError> {
        let receiver = self.lan.receiver.lock().await;
        let Some(receiver) = receiver.as_ref() else {
            return Ok(json!({"published":false}));
        };
        let phase = match field::<String>(params, "transportState")?.as_str() {
            "STOPPED" => RendererPhase::Stopped,
            "PLAYING" => RendererPhase::Playing,
            "PAUSED_PLAYBACK" => RendererPhase::Paused,
            "TRANSITIONING" => RendererPhase::Transitioning,
            _ => return Err(IrisError::invalid_input("Unknown receiver transport state")),
        };
        let uri: String = field(params, "uri")?;
        if !uri.is_empty() {
            HttpRequest::get(uri).resolved_url()?;
        }
        let duration_ms: u64 = field(params, "durationMs")?;
        let confirmed = field::<Option<bool>>(params, "hasConfirmedFirstFrame")?.unwrap_or(true);
        let published = receiver.publish_feedback(
            field(params, "commandGeneration")?,
            RendererFeedback {
                phase,
                position_ms: Some(field(params, "positionMs")?),
                duration_ms: Some(duration_ms),
                can_seek: confirmed && duration_ms > 0,
                failed: false,
            },
        );
        Ok(json!({"published":published}))
    }

    async fn start_receiver(&self, params: &Value) -> Result<Value, IrisError> {
        let ip = bind_ip(params)?;
        let name = field::<String>(params, "deviceName")?;
        let mut active = self.lan.receiver.lock().await;
        let sync = SyncAccess {
            bearer: Uuid::new_v4().to_string(),
            store: Arc::new(StoreSync(self.store.clone(), self.events.clone())),
        };
        let mut handle =
            LanServer::bind(SocketAddr::new(ip, 0), &self.lan.udn, name, Some(sync)).await?;
        if !ip.is_loopback() {
            handle.start_ssdp()?;
        }
        let url = format!("http://{}/dlna/device.xml", handle.local_addr());
        let mut receiver = handle.subscribe_events();
        let events = self.events.clone();
        tokio::spawn(async move {
            while let Some(event) = recv(&mut receiver).await {
                let value = match event {
                    LanEvent::SetUri { command_id, uri } => {
                        json!({"command":"set_uri","commandId":command_id,"uri":uri})
                    }
                    LanEvent::Play { command_id } => {
                        json!({"command":"play","commandId":command_id})
                    }
                    LanEvent::Pause { command_id } => {
                        json!({"command":"pause","commandId":command_id})
                    }
                    LanEvent::Stop { command_id } => {
                        json!({"command":"stop","commandId":command_id})
                    }
                    LanEvent::Seek {
                        command_id,
                        position_ms,
                    } => json!({"command":"seek","commandId":command_id,"positionMs":position_ms}),
                };
                let mut value = value;
                value["kind"] = json!("lan_cast_command");
                value["commandGeneration"] = value["commandId"].clone();
                let _ = events.send(value.to_string());
            }
        });
        if let Some(old) = active.replace(handle) {
            old.shutdown().await;
        }
        Ok(json!({"running":true,"url":url,"udn":self.lan.udn}))
    }
}

async fn recv<T: Clone>(receiver: &mut broadcast::Receiver<T>) -> Option<T> {
    loop {
        match receiver.recv().await {
            Ok(event) => return Some(event),
            Err(broadcast::error::RecvError::Lagged(_)) => continue,
            Err(broadcast::error::RecvError::Closed) => return None,
        }
    }
}

fn bind_ip(params: &Value) -> Result<IpAddr, IrisError> {
    Ok(field::<Option<IpAddr>>(params, "bindIp")?
        .or_else(lan_ip)
        .unwrap_or(Ipv4Addr::LOCALHOST.into()))
}

fn device_info(device: &Renderer) -> CastDeviceInfo {
    CastDeviceInfo {
        id: device.id.clone(),
        name: device.name.clone(),
        supports_seek: false,
    }
}

fn cast_state(session: &CastSession) -> Value {
    let state = match session.machine.phase() {
        CastPhase::Local | CastPhase::LocalPlayback | CastPhase::Ended => "idle",
        CastPhase::Discovering => "discovering",
        CastPhase::PreparingMedia | CastPhase::Sending | CastPhase::WaitingRemotePlayback => {
            "connecting"
        }
        CastPhase::RemotePlaying => "playing",
        CastPhase::RemotePaused => "paused",
        CastPhase::RemoteUnconfirmed => "disconnected",
        CastPhase::Stopping if session.machine.stop_failed() => "failed",
        CastPhase::Stopping => "stopping",
    };
    json!({"castState":state,"device":session.machine.device(),"positionMs":session.machine.last_position_ms(),"reportsProgress":session.reports_progress})
}

fn lan_unavailable() -> IrisError {
    IrisError::new(
        ErrorCode::NotConfigured,
        "No IPv4 LAN interface is available",
    )
}
