use std::path::PathBuf;
use std::sync::Arc;
use std::time::{Duration, Instant};

use iris_model::IrisError;
use serde_json::json;
use tokio_util::sync::CancellationToken;

use crate::{PluginHostKind, PluginLaunchSpec, PluginOp, PluginProcessClient};

const PREFERRED_PYTHON: &str =
    r"D:\Dev\Envs\Python\cpython-3.13.18-windows-x86_64-none\python.exe";

const CONCURRENT_MOCK_HOST_PY: &str = r#"
import json, os, sys, threading, time

write_lock = threading.Lock()

def emit(obj):
    with write_lock:
        sys.stdout.write(json.dumps(obj) + "\n")
        sys.stdout.flush()

def handle(req):
    req_id = req["id"]
    op = req.get("op", "")
    params = req.get("params") or {}
    if op == "ping":
        emit({"id": req_id, "ok": True, "data": f"pid:{os.getpid()}"})
        return
    if params.get("crash"):
        os._exit(2)
    delay_ms = int(params.get("delay_ms", 0))
    if delay_ms > 0:
        time.sleep(delay_ms / 1000.0)
    tag = params.get("tag", "")
    emit({"id": req_id, "ok": True, "data": f"{tag}:{os.getpid()}"})

for line in sys.stdin:
    line = line.strip()
    if not line:
        continue
    req = json.loads(line)
    if req.get("op") == "shutdown":
        emit({"id": req["id"], "ok": True, "data": "bye"})
        break
    t = threading.Thread(target=handle, args=(req,), daemon=True)
    t.start()
"#;

fn resolve_python() -> PathBuf {
    let preferred = PathBuf::from(PREFERRED_PYTHON);
    if preferred.is_file() {
        return preferred;
    }
    if let Ok(env_py) = std::env::var("PYTHON") {
        let trimmed = env_py.trim();
        if !trimmed.is_empty() {
            return PathBuf::from(trimmed);
        }
    }
    let candidates: &[&str] = if cfg!(windows) {
        &["python", "python3"]
    } else {
        &["python3", "python"]
    };
    for candidate in candidates {
        if std::process::Command::new(candidate)
            .arg("--version")
            .output()
            .is_ok()
        {
            return PathBuf::from(candidate);
        }
    }
    PathBuf::from(candidates[0])
}

fn mock_concurrent_client() -> Arc<PluginProcessClient> {
    let spec = PluginLaunchSpec::new(
        PluginHostKind::Custom,
        resolve_python(),
        vec!["-u".to_string(), "-c".to_string(), CONCURRENT_MOCK_HOST_PY.to_string()],
    )
    .with_timeout(Duration::from_secs(5));
    Arc::new(PluginProcessClient::new(spec))
}

#[tokio::test]
async fn multiplexes_concurrent_requests_out_of_order() {
    let client = mock_concurrent_client();
    let cancel = CancellationToken::new();

    // Warm up process startup before measuring concurrency.
    let _ = client.ping(cancel.clone()).await.expect("warmup ping");

    let start = Instant::now();
    let (r1, r2, r3) = tokio::join!(
        client.call_data(
            PluginOp::Search,
            None,
            None,
            None,
            json!({ "delay_ms": 400, "tag": "slow" }),
            Some(Duration::from_secs(3)),
            cancel.clone(),
        ),
        client.call_data(
            PluginOp::Search,
            None,
            None,
            None,
            json!({ "delay_ms": 200, "tag": "mid" }),
            Some(Duration::from_secs(3)),
            cancel.clone(),
        ),
        client.call_data(
            PluginOp::Search,
            None,
            None,
            None,
            json!({ "delay_ms": 50, "tag": "fast" }),
            Some(Duration::from_secs(3)),
            cancel.clone(),
        ),
    );
    let elapsed = start.elapsed();

    let d1 = r1.expect("slow request");
    let d2 = r2.expect("mid request");
    let d3 = r3.expect("fast request");
    assert!(d1.starts_with("slow:"), "unexpected d1: {d1}");
    assert!(d2.starts_with("mid:"), "unexpected d2: {d2}");
    assert!(d3.starts_with("fast:"), "unexpected d3: {d3}");
    assert!(
        elapsed < Duration::from_millis(620),
        "expected concurrent execution (<620ms vs 650ms serial), took {elapsed:?}"
    );

    client.shutdown().await.expect("shutdown");
}

#[tokio::test]
async fn single_request_timeout_does_not_kill_child_or_sibling_requests() {
    let client = mock_concurrent_client();
    let cancel = CancellationToken::new();

    let initial_pid = client
        .call_data(PluginOp::Ping, None, None, None, json!({}), None, cancel.clone())
        .await
        .expect("initial ping");

    let (timeout_res, sibling_res) = tokio::join!(
        client.call_data(
            PluginOp::Search,
            None,
            None,
            None,
            json!({ "delay_ms": 800, "tag": "will-timeout" }),
            Some(Duration::from_millis(150)),
            cancel.clone(),
        ),
        client.call_data(
            PluginOp::Search,
            None,
            None,
            None,
            json!({ "delay_ms": 350, "tag": "sibling" }),
            Some(Duration::from_secs(3)),
            cancel.clone(),
        ),
    );

    let err = timeout_res.expect_err("slow request should time out");
    assert!(
        matches!(err, IrisError::Network(ref msg) if msg.contains("timed out")),
        "unexpected timeout error: {err:?}"
    );

    let sibling_data = sibling_res.expect("sibling request must succeed despite peer timeout");
    assert!(sibling_data.starts_with("sibling:"));

    let after_pid = client
        .call_data(PluginOp::Ping, None, None, None, json!({}), None, cancel.clone())
        .await
        .expect("ping after timeout");
    assert_eq!(
        initial_pid, after_pid,
        "child process must stay alive after a single request timeout"
    );

    client.shutdown().await.expect("shutdown");
}

#[tokio::test]
async fn single_request_cancel_does_not_kill_child_or_sibling_requests() {
    let client = mock_concurrent_client();
    let root_cancel = CancellationToken::new();
    let req_cancel = CancellationToken::new();

    let initial_pid = client
        .call_data(
            PluginOp::Ping,
            None,
            None,
            None,
            json!({}),
            None,
            root_cancel.clone(),
        )
        .await
        .expect("initial ping");

    let cancel_trigger = req_cancel.clone();
    tokio::spawn(async move {
        tokio::time::sleep(Duration::from_millis(100)).await;
        cancel_trigger.cancel();
    });

    let (cancelled_res, sibling_res) = tokio::join!(
        client.call_data(
            PluginOp::Search,
            None,
            None,
            None,
            json!({ "delay_ms": 800, "tag": "cancelled" }),
            Some(Duration::from_secs(3)),
            req_cancel,
        ),
        client.call_data(
            PluginOp::Search,
            None,
            None,
            None,
            json!({ "delay_ms": 300, "tag": "survivor" }),
            Some(Duration::from_secs(3)),
            root_cancel.clone(),
        ),
    );

    assert_eq!(cancelled_res.expect_err("expected cancel"), IrisError::Cancelled);
    assert!(sibling_res.expect("sibling survives cancel").starts_with("survivor:"));

    let after_pid = client
        .call_data(
            PluginOp::Ping,
            None,
            None,
            None,
            json!({}),
            None,
            root_cancel,
        )
        .await
        .expect("ping after cancel");
    assert_eq!(initial_pid, after_pid);

    client.shutdown().await.expect("shutdown");
}

#[tokio::test]
async fn child_crash_fails_pending_waiters_and_respawns_on_next_request() {
    let client = mock_concurrent_client();
    let cancel = CancellationToken::new();

    let first_pid = client
        .call_data(PluginOp::Ping, None, None, None, json!({}), None, cancel.clone())
        .await
        .expect("initial ping");

    let (waiter_res, crash_res) = tokio::join!(
        client.call_data(
            PluginOp::Search,
            None,
            None,
            None,
            json!({ "delay_ms": 2000, "tag": "inflight" }),
            Some(Duration::from_secs(5)),
            cancel.clone(),
        ),
        async {
            tokio::time::sleep(Duration::from_millis(80)).await;
            client
                .call_data(
                    PluginOp::Search,
                    None,
                    None,
                    None,
                    json!({ "crash": true }),
                    Some(Duration::from_secs(5)),
                    cancel.clone(),
                )
                .await
        }
    );

    assert!(matches!(waiter_res, Err(IrisError::Network(_))));
    assert!(matches!(crash_res, Err(IrisError::Network(_))));

    let second_pid = client
        .call_data(PluginOp::Ping, None, None, None, json!({}), None, cancel)
        .await
        .expect("respawned ping");
    assert_ne!(first_pid, second_pid, "expected a freshly respawned child PID");

    client.shutdown().await.expect("shutdown");
}
