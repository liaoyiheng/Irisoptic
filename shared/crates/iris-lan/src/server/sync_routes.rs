use std::sync::Arc;

use axum::{
    Json,
    extract::{FromRequest, Request, State},
    http::{HeaderMap, StatusCode, header},
    response::IntoResponse,
};
use iris_model::{Clock, SyncSnapshot};

use super::ReceiverState;
use crate::sync::{self, SyncStore};

fn authorized(
    state: &ReceiverState,
    headers: &HeaderMap,
) -> Result<Arc<dyn SyncStore>, StatusCode> {
    let config = state.sync.as_ref().ok_or(StatusCode::NOT_FOUND)?;
    let bearer = headers
        .get(header::AUTHORIZATION)
        .and_then(|value| value.to_str().ok())
        .and_then(|value| value.strip_prefix("Bearer "))
        .ok_or(StatusCode::FORBIDDEN)?;
    let expected = config.bearer.as_bytes();
    if bearer.len() != expected.len()
        || bearer
            .bytes()
            .zip(expected)
            .fold(0, |difference, (actual, expected)| {
                difference | (actual ^ expected)
            })
            != 0
    {
        return Err(StatusCode::FORBIDDEN);
    }
    Ok(config.store.clone())
}

pub(super) async fn export_sync(
    State(state): State<Arc<ReceiverState>>,
    headers: HeaderMap,
) -> Result<impl IntoResponse, StatusCode> {
    let store = authorized(&state, &headers)?;
    let now = state.clock.now_ms();
    let snapshot = tokio::task::spawn_blocking(move || store.export(now).and_then(sync::sanitize))
        .await
        .map_err(|_| StatusCode::INTERNAL_SERVER_ERROR)?
        .map_err(|_| StatusCode::INTERNAL_SERVER_ERROR)?;
    Ok(([(header::CACHE_CONTROL, "no-store")], Json(snapshot)))
}

pub(super) async fn import_sync(
    State(state): State<Arc<ReceiverState>>,
    request: Request,
) -> Result<impl IntoResponse, StatusCode> {
    let store = authorized(&state, request.headers())?;
    let Json(snapshot) = Json::<SyncSnapshot>::from_request(request, &state)
        .await
        .map_err(|error| error.status())?;
    let snapshot = sync::sanitize(snapshot).map_err(|_| StatusCode::BAD_REQUEST)?;
    let report = tokio::task::spawn_blocking(move || store.merge(snapshot))
        .await
        .map_err(|_| StatusCode::INTERNAL_SERVER_ERROR)?
        .map_err(|_| StatusCode::INTERNAL_SERVER_ERROR)?;
    Ok(([(header::CACHE_CONTROL, "no-store")], Json(report)))
}
