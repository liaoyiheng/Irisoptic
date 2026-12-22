use super::*;
use std::time::Duration;

#[tokio::test]
async fn late_result_while_alternate_detail_is_loading() {
    use std::future::poll_fn;
    use std::task::Poll;

    let f = Fixture::new().await;
    let pending = f.select(0).await;
    let mut switching = std::pin::pin!(f.switch());
    let first = poll_fn(|cx| Poll::Ready(switching.as_mut().poll(cx))).await;
    check(&f.core, "S1", params("S1", &pending)).await;
    let next = match first {
        Poll::Ready(result) => result,
        Poll::Pending => switching.await,
    };
    check(&f.core, "M2", params("M2", &next)).await;
    f.no_history();
}

fn barrier() -> (Gate, mpsc::UnboundedReceiver<String>, Arc<Notify>) {
    let (tasks, rx) = mpsc::unbounded_channel();
    let resume = Arc::new(Notify::new());
    (
        Gate {
            tasks,
            resume: resume.clone(),
        },
        rx,
        resume,
    )
}

#[tokio::test]
async fn d1_duplicate_before_and_after_transfer() {
    let f = Fixture::new().await;
    let old = f.select(0).await;
    let (gate, mut rx, resume) = barrier();
    let first = GATE.scope(gate, check(&f.core, "H1", params("H1", &old)));
    let duplicate = async {
        let task = rx.recv().await.unwrap();
        check(&f.core, "D1", params("D1", &old)).await;
        check(&f.core, "D1", params("C1", &old)).await;
        assert!(f.core.proxy.get_stream_stats(&task).await.is_ok());
        resume.notify_one();
        task
    };
    let (winner, task) = tokio::time::timeout(Duration::from_secs(5), async {
        tokio::join!(first, duplicate)
    })
    .await
    .unwrap();
    assert!(winner["data"]["playRequest"]["proxyTaskId"] == task);
    check(&f.core, "D1", params("D1", &old)).await;
    f.active(&winner, true).await;
    assert_active_count(&f, 1).await;
    f.stop(&old).await;
    f.active(&winner, false).await;
    assert_active_count(&f, 0).await;
    f.no_history();
}

#[tokio::test]
async fn s3_registered_then_switch_preserves_winner() {
    let f = Fixture::new().await;
    let old = f.select(0).await;
    let (gate, mut rx, resume) = barrier();
    let delayed = GATE.scope(gate, check(&f.core, "S3", params("S3", &old)));
    let replace = async {
        let task = rx.recv().await.unwrap();
        assert!(f.core.proxy.get_stream_stats(&task).await.is_ok());
        let new = f.switch().await;
        let winner = check(&f.core, "M2", params("M2", &new)).await;
        assert_active_count(&f, 2).await;
        resume.notify_one();
        (task, new, winner)
    };
    let (_, (task, new, winner)) = tokio::time::timeout(Duration::from_secs(5), async {
        tokio::join!(delayed, replace)
    })
    .await
    .unwrap();
    assert!(f.core.proxy.get_stream_stats(&task).await.is_err());
    f.active(&winner, true).await;
    assert_active_count(&f, 1).await;
    f.no_history();
    f.stop(&new).await;
    f.active(&winner, false).await;
    assert_active_count(&f, 0).await;
}

#[tokio::test]
async fn abort_after_registration_cleans_only_its_task() {
    let f = Fixture::new().await;
    let old = f.select(0).await;
    let (gate, mut rx, _) = barrier();
    let mut call = Box::pin(GATE.scope(
        gate,
        rpc(&f.core, "playback.sniff_result", params("H1", &old)),
    ));
    let task = tokio::select! {
        result=rx.recv()=>result.unwrap(),
        _=&mut call=>panic!("registration should be paused"),
    };
    assert!(f.core.proxy.get_stream_stats(&task).await.is_ok());
    drop(call);
    tokio::time::timeout(Duration::from_secs(2), async {
        while f.core.vod.lock().await.attempt.is_some() {
            tokio::task::yield_now().await;
        }
    })
    .await
    .unwrap();
    assert!(f.core.proxy.get_stream_stats(&task).await.is_err());
    check(&f.core, "C2", params("C2", &old)).await;
    f.no_history();
}

// Account for live registrations without adding a registry inspection API.
async fn fill_registry(f: &Fixture) -> Vec<String> {
    let mut tasks = Vec::new();
    for _ in 0..=128 {
        let task = f
            .core
            .proxy
            .register_stream(ProxyStreamSpec {
                upstream_url: format!("http://{}/clip", Ipv4Addr::LOCALHOST),
                headers: Default::default(),
                allowed_domains: vec![],
                kind: ProxyStreamKind::Direct,
                format_hint: MediaFormatHint::Mp4,
                ttl_ms: 0,
                request_id: 0,
            })
            .await;
        match task {
            Ok(task) => tasks.push(task.task_id),
            Err(error) if error.code == ErrorCode::RateLimited => return tasks,
            Err(_) => panic!("unexpected registration failure"),
        }
    }
    panic!("registry limit changed");
}

async fn assert_active_count(f: &Fixture, expected: usize) {
    let tasks = fill_registry(f).await;
    assert_eq!(128 - tasks.len(), expected);
    for task in tasks {
        f.core.proxy.release_stream(&task).await.unwrap();
    }
}

#[tokio::test]
async fn e1_real_capacity_no_direct_fallback() {
    let f = Fixture::new().await;
    let pending = f.select(0).await;
    let tasks = fill_registry(&f).await;
    assert_eq!(tasks.len(), 128);
    let result = check(&f.core, "E1", params("E1", &pending)).await;
    assert!(result["error"]["code"] == "RATE_LIMITED");
    assert!(f.core.vod.lock().await.attempt.is_none());
    check(&f.core, "C2", params("C2", &pending)).await;
    assert_eq!(f.event(&pending, "firstFrame").await, 0);
    f.no_history();
    for task in tasks {
        assert!(f.core.proxy.get_stream_stats(&task).await.is_ok());
        f.core.proxy.release_stream(&task).await.unwrap();
    }
}

#[tokio::test]
async fn reject_malformed_without_consuming_current_attempt() {
    let f = Fixture::new().await;
    let pending = f.select(0).await;
    let base = params("M1", &pending);
    for field in [
        "requestId",
        "loadToken",
        "outcome",
        "format",
        "headers",
        "url",
    ] {
        let mut input = base.clone();
        input.as_object_mut().unwrap().remove(field);
        assert!(rpc(&f.core, "playback.sniff_result", input).await["ok"] == false);
    }
    let credential = uuid::Uuid::new_v4().to_string();
    for (field, value) in [
        ("requestId", json!("1")),
        ("loadToken", json!("")),
        ("outcome", json!("unknown")),
        ("format", json!("HLS")),
        ("headers", Value::Null),
        ("url", json!("file:///")),
        (
            "url",
            json!(format!("http://{credential}@{}/clip", Ipv4Addr::LOCALHOST)),
        ),
        (
            "url",
            json!(format!(
                "http://{}/proxy/stream/{credential}",
                Ipv4Addr::LOCALHOST
            )),
        ),
        ("headers", json!({"Host":credential})),
        ("headers", json!({"X":"\r\n"})),
        ("headers", json!({"X":credential,"x":credential})),
        ("headers", json!({"X":true})),
        ("header", json!({})),
        ("needsProxy", json!(false)),
    ] {
        let mut input = base.clone();
        input[field] = value;
        let result = rpc(&f.core, "playback.sniff_result", input).await;
        assert!(
            result["ok"] == false && !result.to_string().contains(&credential),
            "input {field}"
        );
    }
    check(&f.core, "M1", base).await;
    f.no_history();
}
