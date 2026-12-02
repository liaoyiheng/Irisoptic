use std::collections::HashMap;
use std::process::Stdio;
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::time::Duration;

use async_trait::async_trait;
use iris_model::IrisError;
use serde_json::{Value, json};
use tokio::io::{AsyncBufReadExt, AsyncWriteExt, BufReader};
use tokio::process::{Child, ChildStdin, ChildStdout, Command};
use tokio::sync::{Mutex, oneshot};
use tokio_util::sync::CancellationToken;
use tracing::{debug, warn};

use crate::protocol::{PluginLaunchSpec, PluginOp, PluginRequest, PluginResponse};

const SHUTDOWN_TIMEOUT: Duration = Duration::from_secs(2);

/// Platform-agnostic async invocation interface for external or sandboxed plugin hosts.
#[async_trait]
pub trait PluginInvoker: Send + Sync {
    #[allow(clippy::too_many_arguments)]
    async fn call_data(
        &self,
        op: PluginOp,
        plugin_path: Option<&str>,
        class_name: Option<&str>,
        ext: Option<&str>,
        params: Value,
        timeout: Option<Duration>,
        cancel: CancellationToken,
    ) -> Result<String, IrisError>;
}

enum WaiterOutcome {
    Response(PluginResponse),
    ParseError(String),
    Disconnected(String),
}

struct ProcessHandle {
    child: Mutex<Child>,
    stdin: Mutex<ChildStdin>,
    pending: Arc<Mutex<HashMap<u64, oneshot::Sender<WaiterOutcome>>>>,
    closed: Arc<AtomicBool>,
    close_reason: Arc<Mutex<Option<String>>>,
}

/// Manages a long-lived external plugin host child process communicating via multiplexed NDJSON over stdio.
///
/// Handles lazy startup, concurrent in-flight requests routed by `id`, crash detection & automatic
/// respawn, per-request timeouts/cancellation without terminating sibling requests, and graceful shutdown.
pub struct PluginProcessClient {
    spec: PluginLaunchSpec,
    next_id: AtomicU64,
    process: Mutex<Option<Arc<ProcessHandle>>>,
}

impl PluginProcessClient {
    pub fn new(spec: PluginLaunchSpec) -> Self {
        Self {
            spec,
            next_id: AtomicU64::new(1),
            process: Mutex::new(None),
        }
    }

    pub fn spec(&self) -> &PluginLaunchSpec {
        &self.spec
    }

    /// Sends a `ping` request and expects an `ok: true` reply.
    pub async fn ping(&self, cancel: CancellationToken) -> Result<(), IrisError> {
        let _ = self
            .call_data(PluginOp::Ping, None, None, None, json!({}), None, cancel)
            .await?;
        Ok(())
    }

    /// Sends an `inspect` request for a plugin artifact.
    pub async fn inspect(
        &self,
        plugin_path: &str,
        class_name: Option<&str>,
        ext: Option<&str>,
        cancel: CancellationToken,
    ) -> Result<String, IrisError> {
        self.call_data(
            PluginOp::Inspect,
            Some(plugin_path),
            class_name,
            ext,
            json!({}),
            None,
            cancel,
        )
        .await
    }

    /// Executes an RPC call and extracts `response.data`, mapping host errors into [`IrisError`].
    #[allow(clippy::too_many_arguments)]
    pub async fn call_data(
        &self,
        op: PluginOp,
        plugin_path: Option<&str>,
        class_name: Option<&str>,
        ext: Option<&str>,
        params: Value,
        timeout: Option<Duration>,
        cancel: CancellationToken,
    ) -> Result<String, IrisError> {
        let resp = self
            .request(op, plugin_path, class_name, ext, params, timeout, cancel)
            .await?;
        if resp.ok {
            return Ok(resp.data.unwrap_or_default());
        }
        Err(map_host_error(
            op,
            resp.error_code.as_deref(),
            resp.error.as_deref(),
        ))
    }

    /// Executes a raw NDJSON request/response roundtrip against the managed child process.
    #[allow(clippy::too_many_arguments)]
    pub async fn request(
        &self,
        op: PluginOp,
        plugin_path: Option<&str>,
        class_name: Option<&str>,
        ext: Option<&str>,
        params: Value,
        timeout: Option<Duration>,
        cancel: CancellationToken,
    ) -> Result<PluginResponse, IrisError> {
        if cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }

        let effective_timeout = timeout.unwrap_or(self.spec.default_timeout);
        let req_id = self.next_id.fetch_add(1, Ordering::Relaxed);
        let request = PluginRequest::new(
            req_id,
            self.spec.kind,
            op,
            plugin_path.map(ToOwned::to_owned),
            class_name.map(ToOwned::to_owned),
            ext.map(ToOwned::to_owned),
            params,
        );

        let mut payload = serde_json::to_string(&request).map_err(|err| {
            IrisError::Parse(format!("failed to serialize plugin request: {err}"))
        })?;
        payload.push('\n');

        let handle = self.ensure_running().await?;
        let rx = match register_waiter(&handle, req_id).await {
            Ok(rx) => rx,
            Err(reason) => {
                let exit_detail = self.invalidate_and_collect_exit(&handle).await;
                return Err(IrisError::Network(format!(
                    "plugin host IO error during '{op}': {reason}{exit_detail}"
                )));
            }
        };

        if let Err(err) = write_request_line(&handle, &payload).await {
            handle.pending.lock().await.remove(&req_id);
            fail_all_pending(&handle, &err).await;
            let exit_detail = self.invalidate_and_collect_exit(&handle).await;
            return Err(IrisError::Network(format!(
                "plugin host IO error during '{op}': {err}{exit_detail}"
            )));
        }

        let outcome = tokio::select! {
            biased;
            _ = cancel.cancelled() => {
                handle.pending.lock().await.remove(&req_id);
                warn!(op = %op, id = req_id, "plugin request cancelled; keeping child process alive");
                return Err(IrisError::Cancelled);
            }
            _ = tokio::time::sleep(effective_timeout) => {
                handle.pending.lock().await.remove(&req_id);
                warn!(
                    op = %op,
                    id = req_id,
                    timeout_ms = effective_timeout.as_millis(),
                    "plugin request timed out; keeping child process alive"
                );
                return Err(IrisError::Network(format!(
                    "plugin request '{op}' timed out after {}ms",
                    effective_timeout.as_millis()
                )));
            }
            recv_res = rx => recv_res,
        };

        match outcome {
            Ok(WaiterOutcome::Response(response)) => Ok(response),
            Ok(WaiterOutcome::ParseError(msg)) => Err(IrisError::Parse(msg)),
            Ok(WaiterOutcome::Disconnected(reason)) => {
                let exit_detail = self.invalidate_and_collect_exit(&handle).await;
                Err(IrisError::Network(format!(
                    "plugin host IO error during '{op}': {reason}{exit_detail}"
                )))
            }
            Err(_) => {
                let reason = handle
                    .close_reason
                    .lock()
                    .await
                    .clone()
                    .unwrap_or_else(|| "plugin host disconnected".to_string());
                let exit_detail = self.invalidate_and_collect_exit(&handle).await;
                Err(IrisError::Network(format!(
                    "plugin host IO error during '{op}': {reason}{exit_detail}"
                )))
            }
        }
    }

    /// Gracefully shuts down the child process if it is currently running.
    pub async fn shutdown(&self) -> Result<(), IrisError> {
        let mut guard = self.process.lock().await;
        let Some(handle) = guard.take() else {
            return Ok(());
        };

        if !handle.closed.load(Ordering::Acquire) {
            let req_id = self.next_id.fetch_add(1, Ordering::Relaxed);
            let request = PluginRequest::new(
                req_id,
                self.spec.kind,
                PluginOp::Shutdown,
                None,
                None,
                None,
                json!({}),
            );
            let mut payload = serde_json::to_string(&request).map_err(|err| {
                IrisError::Parse(format!("failed to serialize shutdown request: {err}"))
            })?;
            payload.push('\n');

            if let Ok(rx) = register_waiter(&handle, req_id).await {
                if write_request_line(&handle, &payload).await.is_ok() {
                    let _ = tokio::time::timeout(SHUTDOWN_TIMEOUT, rx).await;
                }
            }
        }

        fail_all_pending(&handle, "plugin host shutting down").await;

        let mut child = handle.child.lock().await;
        if tokio::time::timeout(SHUTDOWN_TIMEOUT, child.wait())
            .await
            .is_err()
        {
            let _ = child.start_kill();
            let _ = child.wait().await;
        }
        Ok(())
    }

    async fn ensure_running(&self) -> Result<Arc<ProcessHandle>, IrisError> {
        let mut guard = self.process.lock().await;
        if let Some(handle) = guard.as_ref() {
            if !handle.closed.load(Ordering::Acquire) {
                let status_check = handle.child.lock().await.try_wait();
                match status_check {
                    Ok(None) => return Ok(Arc::clone(handle)),
                    Ok(Some(status)) => {
                        warn!(?status, "plugin host exited unexpectedly; respawning");
                        fail_all_pending(handle, &format!("plugin host exited ({status})")).await;
                        *guard = None;
                    }
                    Err(err) => {
                        warn!(?err, "failed to poll plugin host status; respawning");
                        fail_all_pending(handle, &format!("failed to poll plugin host: {err}"))
                            .await;
                        *guard = None;
                    }
                }
            } else {
                *guard = None;
            }
        }

        let handle = self.spawn_process()?;
        *guard = Some(Arc::clone(&handle));
        Ok(handle)
    }

    fn spawn_process(&self) -> Result<Arc<ProcessHandle>, IrisError> {
        let mut cmd = Command::new(&self.spec.program);
        cmd.args(&self.spec.args)
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::piped())
            .kill_on_drop(true);

        if let Some(dir) = &self.spec.working_dir {
            cmd.current_dir(dir);
        }
        for (k, v) in &self.spec.env {
            cmd.env(k, v);
        }

        let mut child = cmd.spawn().map_err(|err| {
            IrisError::Internal(format!(
                "failed to spawn plugin host '{}': {err}",
                self.spec.program.display()
            ))
        })?;

        let stdin = child
            .stdin
            .take()
            .ok_or_else(|| IrisError::Internal("plugin host stdin unavailable".to_string()))?;
        let stdout = child
            .stdout
            .take()
            .ok_or_else(|| IrisError::Internal("plugin host stdout unavailable".to_string()))?;

        if let Some(stderr) = child.stderr.take() {
            tokio::spawn(async move {
                let mut reader = BufReader::new(stderr);
                let mut line = String::new();
                while let Ok(n) = reader.read_line(&mut line).await {
                    if n == 0 {
                        break;
                    }
                    let trimmed = line.trim_end();
                    if !trimmed.is_empty() {
                        debug!(target: "iris_plugin_ipc::stderr", "{trimmed}");
                    }
                    line.clear();
                }
            });
        }

        let pending = Arc::new(Mutex::new(HashMap::new()));
        let closed = Arc::new(AtomicBool::new(false));
        let close_reason = Arc::new(Mutex::new(None));

        tokio::spawn(stdout_reader_loop(
            stdout,
            Arc::clone(&pending),
            Arc::clone(&closed),
            Arc::clone(&close_reason),
        ));

        Ok(Arc::new(ProcessHandle {
            child: Mutex::new(child),
            stdin: Mutex::new(stdin),
            pending,
            closed,
            close_reason,
        }))
    }

    async fn invalidate_and_collect_exit(&self, handle: &Arc<ProcessHandle>) -> String {
        {
            let mut guard = self.process.lock().await;
            if guard.as_ref().is_some_and(|cur| Arc::ptr_eq(cur, handle)) {
                *guard = None;
            }
        }

        let mut child = handle.child.lock().await;
        match tokio::time::timeout(Duration::from_millis(200), child.wait()).await {
            Ok(Ok(status)) => format!(" (exit status: {status})"),
            _ => {
                let _ = child.start_kill();
                String::new()
            }
        }
    }
}

async fn register_waiter(
    handle: &ProcessHandle,
    req_id: u64,
) -> Result<oneshot::Receiver<WaiterOutcome>, String> {
    let mut pending = handle.pending.lock().await;
    if handle.closed.load(Ordering::Acquire) {
        let reason = handle
            .close_reason
            .lock()
            .await
            .clone()
            .unwrap_or_else(|| "plugin host disconnected".to_string());
        return Err(reason);
    }
    let (tx, rx) = oneshot::channel();
    pending.insert(req_id, tx);
    Ok(rx)
}

async fn write_request_line(handle: &ProcessHandle, payload: &str) -> Result<(), String> {
    let mut stdin = handle.stdin.lock().await;
    stdin
        .write_all(payload.as_bytes())
        .await
        .map_err(|err| format!("write stdin failed: {err}"))?;
    stdin
        .flush()
        .await
        .map_err(|err| format!("flush stdin failed: {err}"))?;
    Ok(())
}

async fn fail_all_pending(handle: &ProcessHandle, reason: &str) {
    handle.closed.store(true, Ordering::Release);
    {
        let mut reason_guard = handle.close_reason.lock().await;
        if reason_guard.is_none() {
            *reason_guard = Some(reason.to_string());
        }
    }
    let waiters: Vec<_> = {
        let mut pending = handle.pending.lock().await;
        pending.drain().collect()
    };
    for (_id, tx) in waiters {
        let _ = tx.send(WaiterOutcome::Disconnected(reason.to_string()));
    }
}

async fn stdout_reader_loop(
    stdout: ChildStdout,
    pending: Arc<Mutex<HashMap<u64, oneshot::Sender<WaiterOutcome>>>>,
    closed: Arc<AtomicBool>,
    close_reason: Arc<Mutex<Option<String>>>,
) {
    let mut reader = BufReader::new(stdout);
    let mut line = String::new();

    let disconnect_reason = loop {
        line.clear();
        match reader.read_line(&mut line).await {
            Ok(0) => break "unexpected EOF on plugin stdout".to_string(),
            Err(err) => break format!("read stdout failed: {err}"),
            Ok(_) => {
                let trimmed = line.trim();
                if trimmed.is_empty() {
                    continue;
                }
                match serde_json::from_str::<PluginResponse>(trimmed) {
                    Ok(response) => {
                        let waiter = pending.lock().await.remove(&response.id);
                        if let Some(tx) = waiter {
                            let _ = tx.send(WaiterOutcome::Response(response));
                        } else {
                            debug!(
                                id = response.id,
                                "ignoring late or unmatched plugin response"
                            );
                        }
                    }
                    Err(err) => {
                        let maybe_id = serde_json::from_str::<Value>(trimmed)
                            .ok()
                            .and_then(|v| v.get("id").and_then(Value::as_u64));
                        if let Some(id) = maybe_id {
                            if let Some(tx) = pending.lock().await.remove(&id) {
                                let _ = tx.send(WaiterOutcome::ParseError(format!(
                                    "invalid NDJSON response from plugin host for id {id}: {err}"
                                )));
                            }
                        } else {
                            warn!(error = %err, "ignoring malformed NDJSON line from plugin host");
                        }
                    }
                }
            }
        }
    };

    closed.store(true, Ordering::Release);
    {
        let mut reason_guard = close_reason.lock().await;
        if reason_guard.is_none() {
            *reason_guard = Some(disconnect_reason.clone());
        }
    }
    let waiters: Vec<_> = {
        let mut pending_guard = pending.lock().await;
        pending_guard.drain().collect()
    };
    for (_id, tx) in waiters {
        let _ = tx.send(WaiterOutcome::Disconnected(disconnect_reason.clone()));
    }
}

fn map_host_error(op: PluginOp, code: Option<&str>, message: Option<&str>) -> IrisError {
    let detail = message.unwrap_or("unknown plugin host error");
    match code.unwrap_or_default() {
        "INVALID_INPUT" => IrisError::InvalidInput(detail.to_string()),
        "UNSUPPORTED_OP" | "NOT_SUPPORTED" | "UNSUPPORTED_NATIVE_LIB" => {
            IrisError::NotSupported(detail.to_string())
        }
        "PLUGIN_NOT_FOUND" => IrisError::Storage(detail.to_string()),
        other if !other.is_empty() => {
            IrisError::Internal(format!("plugin '{op}' failed [{other}]: {detail}"))
        }
        _ => IrisError::Internal(format!("plugin '{op}' failed: {detail}")),
    }
}

#[async_trait]
impl PluginInvoker for PluginProcessClient {
    async fn call_data(
        &self,
        op: PluginOp,
        plugin_path: Option<&str>,
        class_name: Option<&str>,
        ext: Option<&str>,
        params: Value,
        timeout: Option<Duration>,
        cancel: CancellationToken,
    ) -> Result<String, IrisError> {
        Self::call_data(
            self,
            op,
            plugin_path,
            class_name,
            ext,
            params,
            timeout,
            cancel,
        )
        .await
    }
}

#[cfg(test)]
#[path = "client_tests.rs"]
mod tests;
