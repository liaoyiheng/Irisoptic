use std::sync::atomic::{AtomicU64, Ordering};

use iris_lan::search_input::SearchInputServer;
use iris_model::{IrisError, LanEvent};
use serde_json::{Value, json};

use super::{bind_ip, recv};
use crate::{IrisCore, field};

static NEXT_SESSION: AtomicU64 = AtomicU64::new(1);

pub(super) struct ActiveSearchInput {
    id: u64,
    server: SearchInputServer,
}

impl ActiveSearchInput {
    async fn stop(self) {
        self.server.stop_search_input(self.id).await;
    }
}

impl IrisCore {
    pub(super) async fn start_search_input(&self, params: &Value) -> Result<Value, IrisError> {
        let route = wire_id(params, "routeId")?;
        let mode = field(params, "mode")?;
        let server = SearchInputServer::new(bind_ip(params)?, |_| true)?;
        let id = NEXT_SESSION.fetch_add(1, Ordering::Relaxed);
        let mut active = self.lan.input.lock().await;
        let mut receiver = server.subscribe_events();
        let info = server.start_search_input(id, mode).await?;
        if let Some(old) = active.replace(ActiveSearchInput { id, server }) {
            old.stop().await;
        }
        let events = self.events.clone();
        tokio::spawn(async move {
            while let Some(event) = recv(&mut receiver).await {
                match event {
                    LanEvent::SearchInputAccepted(item) => {
                        let _ = events.send(json!({"kind":"search_input_accepted","routeId":route,"mode":item.mode,"text":item.text,"submissionId":item.submission_id}).to_string());
                    }
                    LanEvent::SearchInputClosed { .. } => break,
                }
            }
        });
        Ok(json!({"sessionId":id.to_string(),"url":info.url,"expiresAtMs":info.expires_at_ms}))
    }

    pub(super) async fn stop_search_input(&self, params: &Value) -> Result<Value, IrisError> {
        let id = wire_id(params, "sessionId")?;
        let mut active = self.lan.input.lock().await;
        if active
            .as_ref()
            .is_some_and(|session| session.id.to_string() == id)
            && let Some(session) = active.take()
        {
            session.stop().await;
        }
        Ok(json!({"stopped":true}))
    }
}

fn wire_id(params: &Value, key: &str) -> Result<String, IrisError> {
    match params.get(key) {
        Some(Value::String(value)) if !value.is_empty() => Ok(value.clone()),
        Some(value) if value.is_u64() => Ok(value.to_string()),
        _ => Err(IrisError::invalid_input(format!(
            "Invalid '{key}' parameter"
        ))),
    }
}
