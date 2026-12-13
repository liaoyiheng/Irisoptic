use std::{sync::Arc, time::Duration};

use iris_core::IrisCore;
use iris_model::MemorySecureStore;
use iris_net::ReqwestHttpFetcher;
use serde_json::{Value, json};

async fn rpc(core: &IrisCore, method: &str, params: Value) -> Value {
    serde_json::from_str(&core.call_json(method, &params.to_string()).await).unwrap()
}

fn live_core() -> (tempfile::TempDir, IrisCore) {
    let dir = tempfile::tempdir().unwrap();
    let http = Arc::new(ReqwestHttpFetcher::new().unwrap());
    let secrets = Arc::new(MemorySecureStore::default());
    let core = IrisCore::open_in_memory(dir.path().to_path_buf(), secrets, http).unwrap();
    (dir, core)
}

async fn probe_stream_http_200(play: &Value) -> Result<(u16, usize), String> {
    let url = play["engineUri"]
        .as_str()
        .or_else(|| play["uri"].as_str())
        .or_else(|| play["url"].as_str())
        .ok_or("missing playRequest.engineUri")?;
    let client = reqwest::Client::builder()
        .timeout(Duration::from_secs(10))
        .build()
        .map_err(|e| e.to_string())?;
    let mut req = client.get(url);
    if let Some(headers) = play["engineHeaders"].as_object().or_else(|| play["headers"].as_object()) {
        for (k, v) in headers {
            if let Some(s) = v.as_str() {
                req = req.header(k, s);
            }
        }
    }
    let mut resp = req.send().await.map_err(|e| e.to_string())?;
    let status = resp.status().as_u16();
    if status != 200 && status != 206 {
        return Err(format!("HTTP {status} for {url}"));
    }
    let chunk = tokio::time::timeout(Duration::from_secs(6), resp.chunk())
        .await
        .map_err(|_| "stream chunk read timeout".to_string())?
        .map_err(|e| e.to_string())?;
    let len = chunk.map(|b| b.len()).unwrap_or(0);
    if len == 0 {
        return Err("empty first chunk".into());
    }
    Ok((status, len))
}

#[tokio::test]
#[ignore = "hits real live public network endpoints for end-to-end verification"]
async fn live_verify_all_pan_qr_and_auth_methods() {
    let (_dir, core) = live_core();
    let qr_pans = ["quark", "uc", "aliyun", "baidu", "115", "189"];
    let mut failures = Vec::new();

    for pan in qr_pans {
        let open = rpc(&core, "pan.open_auth", json!({"entry": "settings", "panId": pan})).await;
        println!("[PAN {pan}] open_auth ok={} methods={}", open["ok"], open["data"]["methods"]);
        if open["ok"] != true {
            failures.push(format!("{pan}: open_auth failed: {open}"));
            continue;
        }
        let methods = open["data"]["methods"].as_array().cloned().unwrap_or_default();
        let has_qr = methods.iter().any(|m| m["id"] == "provider_qr");
        let has_manual = methods.iter().any(|m| m["id"] == "manual");
        let has_web = open["data"]["webLoginUrl"].as_str().is_some_and(|u| u.starts_with("https://"));
        if !has_qr || !has_manual || !has_web {
            failures.push(format!("{pan}: missing method/webUrl (qr={has_qr}, manual={has_manual}, web={has_web})"));
            continue;
        }
        let req_id = open["data"]["requestId"].clone();
        let start = rpc(&core, "pan.start_auth", json!({"requestId": req_id, "methodId": "provider_qr"})).await;
        if start["ok"] != true {
            failures.push(format!("{pan}: start_auth(provider_qr) failed: {start}"));
            continue;
        }
        let scan_url = start["data"]["challenge"]["scanUrl"].as_str().unwrap_or("");
        println!("[PAN {pan}] start_auth ok state={} scanUrl_len={} prefix={}",
            start["data"]["state"], scan_url.len(), &scan_url[..scan_url.len().min(60)]);
        if scan_url.is_empty() {
            failures.push(format!("{pan}: empty scanUrl"));
            continue;
        }
        let attempt_id = start["data"]["authAttemptId"].clone();
        let poll = rpc(&core, "pan.advance_auth", json!({"authAttemptId": attempt_id, "input": {"type": "poll"}})).await;
        println!("[PAN {pan}] poll ok={} state={}", poll["ok"], poll["data"]["state"]);
        if poll["ok"] != true || poll["data"]["state"] != "awaitingUser" {
            failures.push(format!("{pan}: unexpected poll result: {poll}"));
        }
        let _ = rpc(&core, "pan.cancel_auth", json!({"authAttemptId": attempt_id})).await;
    }

    for pan in ["123", "139", "xunlei"] {
        let open = rpc(&core, "pan.open_auth", json!({"entry": "settings", "panId": pan})).await;
        println!("[PAN {pan}] open_auth ok={} web={} methods={}", open["ok"], open["data"]["webLoginUrl"], open["data"]["methods"]);
        if open["ok"] != true {
            failures.push(format!("{pan}: open_auth failed: {open}"));
            continue;
        }
        let methods = open["data"]["methods"].as_array().cloned().unwrap_or_default();
        if !methods.iter().any(|m| m["id"] == "manual") {
            failures.push(format!("{pan}: missing manual method"));
        }
    }

    assert!(failures.is_empty(), "Pan live verification failures:\n{}", failures.join("\n"));
}

#[tokio::test]
#[ignore = "hits real live public network endpoints for end-to-end verification"]
async fn live_verify_bilibili_qr_and_all_three_live_platforms() {
    let (_dir, core) = live_core();
    let mut events = core.subscribe_events();
    let mut failures = Vec::new();

    // 1. Bilibili QR Login start + poll + cancel
    let qr_start = rpc(&core, "live.start_qr_login", json!({"platform": "bilibili"})).await;
    println!("[BILI QR] start ok={} url_len={}", qr_start["ok"], qr_start["data"]["qrUrl"].as_str().unwrap_or("").len());
    if qr_start["ok"] != true {
        failures.push(format!("bilibili start_qr_login failed: {qr_start}"));
    } else {
        let qr_url = qr_start["data"]["qrUrl"].as_str().unwrap_or("");
        println!("[BILI QR] url_prefix={}", &qr_url[..qr_url.len().min(72)]);
        let poll = rpc(&core, "live.poll_qr_login", json!({"platform": "bilibili", "sessionId": qr_start["data"]["sessionId"]})).await;
        println!("[BILI QR] poll ok={} state={}", poll["ok"], poll["data"]["state"]);
        if poll["ok"] != true || poll["data"]["state"] != "waitingScan" {
            failures.push(format!("bilibili poll_qr_login unexpected: {poll}"));
        }
        let _ = rpc(&core, "live.cancel_qr_login", json!({"platform": "bilibili"})).await;
    }

    // 2. Test all three platforms: recommended + categories + enter_room + real HTTP stream read
    for platform in ["bilibili", "huya", "douyu"] {
        let rec = rpc(&core, "live.recommended", json!({"platform": platform, "page": 1})).await;
        let rooms = rec["data"]["rooms"].as_array().cloned().unwrap_or_default();
        println!("[LIVE {platform}] recommended ok={} count={}", rec["ok"], rooms.len());
        if rec["ok"] != true || rooms.is_empty() {
            failures.push(format!("{platform} recommended failed: {rec}"));
            continue;
        }
        let cats = rpc(&core, "live.categories", json!({"platform": platform})).await;
        let cat_list = cats["data"]["categories"].as_array().cloned().unwrap_or_default();
        println!("[LIVE {platform}] categories ok={} count={}", cats["ok"], cat_list.len());
        if cats["ok"] != true || cat_list.is_empty() {
            failures.push(format!("{platform} categories failed: {cats}"));
        } else if let Some(first_cat) = cat_list.first().and_then(|c| c["id"].as_str()) {
            let cat_rooms = rpc(&core, "live.category_rooms", json!({"platform": platform, "categoryId": first_cat, "page": 1})).await;
            println!("[LIVE {platform}] category_rooms({first_cat}) ok={} count={}",
                cat_rooms["ok"], cat_rooms["data"]["rooms"].as_array().map(|a| a.len()).unwrap_or(0));
            if cat_rooms["ok"] != true {
                failures.push(format!("{platform} category_rooms({first_cat}) failed: {cat_rooms}"));
            }
        }

        // Try entering up to 3 recommended rooms until one yields a live playable stream
        let mut played = false;
        let mut danmaku_count = 0usize;
        for room in rooms.iter().take(3) {
            let room_id = room["key"]["room_id"]
                .as_str()
                .or_else(|| room["key"]["roomId"].as_str())
                .unwrap_or("");
            let enter = rpc(
                &core,
                "live.enter_room",
                json!({"platform": platform, "roomId": room_id}),
            )
            .await;
            println!(
                "[LIVE {platform}] enter_room({room_id}) ok={} fallbacks={}",
                enter["ok"],
                enter["data"]["fallbackPlayRequests"]
                    .as_array()
                    .map(|a| a.len())
                    .unwrap_or(0)
            );
            if enter["ok"] != true {
                println!("  enter error: {}", enter["error"]);
                continue;
            }
            let generation = enter["data"]["danmakuGeneration"].clone();
            let mut candidates = vec![enter["data"]["playRequest"].clone()];
            if let Some(fbs) = enter["data"]["fallbackPlayRequests"].as_array() {
                candidates.extend(fbs.iter().cloned());
            }
            for (idx, cand) in candidates.iter().enumerate() {
                match probe_stream_http_200(cand).await {
                    Ok((status, bytes)) => {
                        println!(
                            "  [LIVE {platform}] stream[{idx}] fmt={} OK HTTP {status} read {bytes} bytes!",
                            cand["formatHint"]
                        );
                        played = true;
                        break;
                    }
                    Err(e) => {
                        println!(
                            "  [LIVE {platform}] stream[{idx}] fmt={} FAIL: {e}",
                            cand["formatHint"]
                        );
                    }
                }
            }
            if played && (platform == "bilibili" || platform == "douyu") {
                // Wait up to 6s for live danmaku events
                let deadline = tokio::time::Instant::now() + Duration::from_secs(6);
                while tokio::time::Instant::now() < deadline && danmaku_count == 0 {
                    let rem = deadline.saturating_duration_since(tokio::time::Instant::now());
                    if let Ok(Ok(raw)) = tokio::time::timeout(rem, events.recv()).await
                        && let Ok(ev) = serde_json::from_str::<Value>(&raw)
                        && (ev["kind"] == "live_danmaku" || ev["type"] == "live_danmaku")
                    {
                        danmaku_count += ev["items"].as_array().map(|a| a.len()).unwrap_or(0);
                    }
                }
                println!("  [LIVE {platform}] live_danmaku received={danmaku_count}");
            }
            let _ = rpc(&core, "live.stop_room", json!({"generation": generation})).await;
            if played {
                break;
            }
        }
        if !played {
            failures.push(format!("{platform}: failed to stream any of top 3 recommended rooms"));
        }
    }

    assert!(failures.is_empty(), "Live verification failures:\n{}", failures.join("\n"));
}
