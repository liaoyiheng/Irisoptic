//! Axum 0.8 local HTTP server for LAN push, remote control, sync, and DLNA DMR.

use std::net::SocketAddr;
use std::sync::Arc;
use std::time::{SystemTime, UNIX_EPOCH};

use axum::extract::State;
use axum::http::{HeaderMap, HeaderValue, StatusCode, header};
use axum::response::{Html, IntoResponse, Response};
use axum::routing::{get, post};
use axum::{Json, Router};
use iris_model::IrisError;
use iris_store::IrisStore;
use serde::{Deserialize, Serialize};
use tokio::net::TcpListener;
use tokio::sync::broadcast;
use tokio::task::JoinHandle;
use tokio_util::sync::CancellationToken;

use crate::dlna::{
    build_av_transport_scpd_xml, build_device_description_xml, build_soap_fault_xml,
    build_soap_response_xml, parse_av_transport_soap,
};
use crate::events::{LanEvent, PushPayload, RemoteControlCommand};
use crate::remote_ui::render_remote_html;
use crate::sync::{SyncMode, SyncSnapshot, export_sync_snapshot, merge_sync_snapshot};

const EVENT_CHANNEL_CAPACITY: usize = 64;

#[derive(Clone)]
struct ServerState {
    store: Arc<IrisStore>,
    device_name: String,
    udn: String,
    events_tx: broadcast::Sender<LanEvent>,
}

/// Request body accepted by `POST /api/sync/import`.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SyncImportRequest {
    #[serde(default)]
    pub mode: SyncMode,
    pub snapshot: SyncSnapshot,
}

#[derive(Debug, Serialize)]
struct OkResponse {
    ok: bool,
}

#[derive(Debug, Serialize)]
struct ErrorResponse {
    error: String,
}

/// Local LAN collaboration HTTP server.
#[derive(Debug)]
pub struct LanServer;

/// Handle controlling a running [`LanServer`] instance.
#[derive(Debug)]
pub struct LanServerHandle {
    events_tx: broadcast::Sender<LanEvent>,
    shutdown_token: CancellationToken,
    join_handle: Option<JoinHandle<()>>,
}

impl LanServerHandle {
    /// Subscribes to live [`LanEvent`] notifications emitted by HTTP and DLNA endpoints.
    pub fn subscribe_events(&self) -> broadcast::Receiver<LanEvent> {
        self.events_tx.subscribe()
    }

    /// Triggers graceful shutdown of the background HTTP server task.
    pub fn shutdown(&self) {
        self.shutdown_token.cancel();
    }

    /// Triggers graceful shutdown and awaits completion of the server task.
    pub async fn shutdown_and_wait(mut self) {
        self.shutdown_token.cancel();
        if let Some(handle) = self.join_handle.take() {
            let _ = handle.await;
        }
    }
}

impl Drop for LanServerHandle {
    fn drop(&mut self) {
        self.shutdown_token.cancel();
    }
}

impl LanServer {
    /// Binds the LAN HTTP server to `addr` (supports `127.0.0.1:0` for ephemeral test ports)
    /// and spawns it onto the current Tokio runtime.
    pub async fn bind(
        addr: SocketAddr,
        store: Arc<IrisStore>,
        device_name: impl Into<String>,
    ) -> Result<(SocketAddr, LanServerHandle), IrisError> {
        let listener = TcpListener::bind(addr)
            .await
            .map_err(|err| IrisError::Network(format!("bind LAN server at {addr} failed: {err}")))?;
        let local_addr = listener
            .local_addr()
            .map_err(|err| IrisError::Internal(format!("query local_addr failed: {err}")))?;

        let device_name = device_name.into();
        let udn = build_stable_udn(&device_name, local_addr.port());
        let (events_tx, _) = broadcast::channel(EVENT_CHANNEL_CAPACITY);
        let state = ServerState {
            store,
            device_name,
            udn,
            events_tx: events_tx.clone(),
        };

        let router = build_router(state);
        let shutdown_token = CancellationToken::new();
        let server_shutdown = shutdown_token.clone();

        let join_handle = tokio::spawn(async move {
            let result = axum::serve(listener, router)
                .with_graceful_shutdown(async move {
                    server_shutdown.cancelled().await;
                })
                .await;
            if let Err(err) = result {
                tracing::warn!(error = %err, "LAN HTTP server terminated with error");
            }
        });

        Ok((
            local_addr,
            LanServerHandle {
                events_tx,
                shutdown_token,
                join_handle: Some(join_handle),
            },
        ))
    }
}

fn build_router(state: ServerState) -> Router {
    Router::new()
        .route("/", get(handle_remote_index))
        .route("/api/push", post(handle_push))
        .route("/api/remote", post(handle_remote))
        .route("/api/sync/export", get(handle_sync_export))
        .route("/api/sync/import", post(handle_sync_import))
        .route("/dlna/device.xml", get(handle_dlna_device_xml))
        .route("/dlna/avtransport.xml", get(handle_dlna_scpd_xml))
        .route("/dlna/control/avtransport", post(handle_dlna_control))
        .with_state(state)
}

async fn handle_remote_index(State(state): State<ServerState>) -> Html<String> {
    Html(render_remote_html(&state.device_name))
}

async fn handle_push(
    State(state): State<ServerState>,
    Json(payload): Json<PushPayload>,
) -> Response {
    if payload.url().trim().is_empty() {
        return json_error(StatusCode::BAD_REQUEST, "push url cannot be empty");
    }
    let _ = state.events_tx.send(LanEvent::PushReceived(payload));
    (StatusCode::OK, Json(OkResponse { ok: true })).into_response()
}

async fn handle_remote(
    State(state): State<ServerState>,
    Json(command): Json<RemoteControlCommand>,
) -> Response {
    let _ = state.events_tx.send(LanEvent::RemoteCommand(command));
    (StatusCode::OK, Json(OkResponse { ok: true })).into_response()
}

async fn handle_sync_export(State(state): State<ServerState>) -> Response {
    let now_ms = current_unix_ms();
    match export_sync_snapshot(&state.store, now_ms) {
        Ok(snapshot) => (StatusCode::OK, Json(snapshot)).into_response(),
        Err(err) => json_error(StatusCode::INTERNAL_SERVER_ERROR, &err.to_string()),
    }
}

async fn handle_sync_import(
    State(state): State<ServerState>,
    Json(req): Json<SyncImportRequest>,
) -> Response {
    match merge_sync_snapshot(&state.store, &req.snapshot, req.mode) {
        Ok(report) => (StatusCode::OK, Json(report)).into_response(),
        Err(IrisError::InvalidInput(msg)) => json_error(StatusCode::BAD_REQUEST, &msg),
        Err(err) => json_error(StatusCode::INTERNAL_SERVER_ERROR, &err.to_string()),
    }
}

async fn handle_dlna_device_xml(State(state): State<ServerState>) -> Response {
    let xml = build_device_description_xml(&state.device_name, &state.udn);
    xml_response(StatusCode::OK, xml)
}

async fn handle_dlna_scpd_xml() -> Response {
    xml_response(StatusCode::OK, build_av_transport_scpd_xml().to_string())
}

async fn handle_dlna_control(
    State(state): State<ServerState>,
    headers: HeaderMap,
    body: String,
) -> Response {
    let soap_action = headers
        .get("soapaction")
        .and_then(|value| value.to_str().ok());

    match parse_av_transport_soap(soap_action, &body) {
        Ok(action) => {
            let action_name = action.action_name();
            let _ = state.events_tx.send(action.into_lan_event());
            xml_response(StatusCode::OK, build_soap_response_xml(action_name))
        }
        Err(IrisError::InvalidInput(msg)) | Err(IrisError::Parse(msg)) => {
            xml_response(StatusCode::BAD_REQUEST, build_soap_fault_xml(402, &msg))
        }
        Err(err) => xml_response(
            StatusCode::INTERNAL_SERVER_ERROR,
            build_soap_fault_xml(401, &err.to_string()),
        ),
    }
}

fn json_error(status: StatusCode, message: &str) -> Response {
    (
        status,
        Json(ErrorResponse {
            error: message.to_string(),
        }),
    )
        .into_response()
}

fn xml_response(status: StatusCode, xml: String) -> Response {
    let mut response = (status, xml).into_response();
    response.headers_mut().insert(
        header::CONTENT_TYPE,
        HeaderValue::from_static("text/xml; charset=utf-8"),
    );
    response
}

fn current_unix_ms() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .ok()
        .and_then(|d| i64::try_from(d.as_millis()).ok())
        .unwrap_or(0)
}

fn build_stable_udn(device_name: &str, port: u16) -> String {
    let mut hash: u64 = 0xcbf2_9ce4_8422_2325;
    for byte in device_name.as_bytes() {
        hash ^= u64::from(*byte);
        hash = hash.wrapping_mul(0x0000_0100_0000_01b3);
    }
    hash ^= u64::from(port);
    format!(
        "uuid:irisoptic-{:08x}-{:04x}-4000-8000-{:012x}",
        (hash >> 32) as u32,
        ((hash >> 16) as u16),
        hash & 0xffff_ffff_ffff
    )
}
