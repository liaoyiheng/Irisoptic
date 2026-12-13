use std::sync::{
    Arc,
    atomic::{AtomicBool, Ordering},
};

use axum::{Router, extract::State, http::HeaderMap, routing::post};
use iris_lan::dlna::Renderer;
use serde_json::{Value, json};

use crate::IrisCore;

const MEDIA: &str = "https://media.example.invalid/video.mp4";

#[tokio::test]
async fn cast_takes_over_and_returns_at_the_confirmed_position() {
    let cache = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(cache.path().into()).unwrap();
    let server = start_cast(&core, false).await;
    let response = core
        .call_json("cast.control", r#"{"action":"transfer_back"}"#)
        .await;
    let result: Value = serde_json::from_str(&response).unwrap();
    assert_eq!(result["data"]["resumeLocalPositionMs"], 300_000, "{result}");
    assert_eq!(result["data"]["castState"], "idle");
    server.abort();
}

#[tokio::test]
async fn cast_transfer_back_retries_unconfirmed_stop() {
    let cache = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(cache.path().into()).unwrap();
    let server = start_cast(&core, true).await;
    let action = r#"{"action":"transfer_back"}"#;

    let result: Value =
        serde_json::from_str(&core.call_json("cast.control", action).await).unwrap();
    assert_eq!(result["error"]["code"], "CAST_FAILED", "{result}");
    assert_eq!(result["error"]["retryable"], true);
    let status: Value = serde_json::from_str(&core.call_json("cast.status", "{}").await).unwrap();
    assert_eq!(status["data"]["castState"], "failed", "{status}");

    let result: Value =
        serde_json::from_str(&core.call_json("cast.control", action).await).unwrap();
    assert_eq!(result["data"]["castState"], "idle", "{result}");
    assert_eq!(result["data"]["resumeLocalPositionMs"], 300_000);
    server.abort();
}

async fn start_cast(core: &IrisCore, ignore_first_stop: bool) -> tokio::task::JoinHandle<()> {
    let socket = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
    let address = socket.local_addr().unwrap();
    let router = Router::new()
        .route("/control", post(render))
        .with_state(Arc::new(RendererState {
            playing: AtomicBool::new(false),
            ignore_next_stop: AtomicBool::new(ignore_first_stop),
        }));
    let server = tokio::spawn(async move {
        axum::serve(socket, router).await.unwrap();
    });
    core.lan.cast.lock().await.devices.insert(
        "loopback".into(),
        Renderer {
            id: "loopback".into(),
            udn: None,
            name: "Test renderer".into(),
            location: format!("http://{address}/device.xml").parse().unwrap(),
            control_url: format!("http://{address}/control").parse().unwrap(),
        },
    );
    let response = core.call_json("cast.start",&json!({"deviceId":"loopback","scene":"vod","mediaUri":MEDIA,"title":"Test","startPositionMs":300000}).to_string()).await;
    let result: Value = serde_json::from_str(&response).unwrap();
    assert_eq!(result["data"]["castState"], "playing", "{result}");
    server
}

#[tokio::test]
async fn receiver_applies_feedback_only_to_the_current_command() {
    let cache = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(cache.path().into()).unwrap();
    let reply: Value =
        serde_json::from_str(&core.call_json("lan.publish_receiver_feedback", "{}").await).unwrap();
    assert_eq!(reply["data"]["published"], false);
    let mut events = core.subscribe_events();
    let reply: Value = serde_json::from_str(
        &core
            .call_json(
                "lan.start_receiver",
                r#"{"deviceName":"Test renderer","bindIp":"127.0.0.1"}"#,
            )
            .await,
    )
    .unwrap();
    let client = iris_lan::dlna::DlnaClient::new().unwrap();
    let device = client
        .inspect(reply["data"]["url"].as_str().unwrap())
        .await
        .unwrap();
    client
        .set_uri(&device, MEDIA, "Test", "video/mp4")
        .await
        .unwrap();
    let event: Value = serde_json::from_str(
        &tokio::time::timeout(std::time::Duration::from_secs(3), events.recv())
            .await
            .unwrap()
            .unwrap(),
    )
    .unwrap();
    assert_eq!(event["command"], "set_uri");
    let id = event["commandGeneration"].as_u64().unwrap();
    let mut feedback = json!({"commandGeneration":id,"transportState":"PLAYING","positionMs":300000,"durationMs":1440000,"uri":MEDIA,"hasConfirmedFirstFrame":true});
    let reply: Value = serde_json::from_str(
        &core
            .call_json("lan.publish_receiver_feedback", &feedback.to_string())
            .await,
    )
    .unwrap();
    assert_eq!(reply["data"]["published"], true);
    assert_eq!(
        client.transport_info(&device).await.unwrap().state,
        "PLAYING"
    );
    assert_eq!(
        client.position_info(&device).await.unwrap().position_ms,
        Some(300000)
    );
    feedback["commandGeneration"] = json!(id - 1);
    let reply: Value = serde_json::from_str(
        &core
            .call_json("lan.publish_receiver_feedback", &feedback.to_string())
            .await,
    )
    .unwrap();
    assert_eq!(reply["data"]["published"], false);
    core.call_json("lan.stop_receiver", "{}").await;
}

#[tokio::test]
async fn search_input_preserves_string_route_ids_and_accepts_numeric_ids() {
    use iris_model::{HttpFetcher, HttpMethod, HttpRequest};

    let cache = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(cache.path().into()).unwrap();
    let mut events = core.subscribe_events();
    let http = iris_net::ReqwestHttpFetcher::new().unwrap();
    for route in [json!("search-tv"), json!(42)] {
        let result = core
            .call_json(
                "lan.start_search_input",
                &json!({"routeId":route,"mode":"sources","bindIp":"127.0.0.1"}).to_string(),
            )
            .await;
        let result: Value = serde_json::from_str(&result).unwrap();
        let id = result["data"]["sessionId"].as_str().unwrap();
        let url = url::Url::parse(result["data"]["url"].as_str().unwrap()).unwrap();
        let mut request = HttpRequest::new(
            HttpMethod::Post,
            url.join("/api/search-input").unwrap().to_string(),
        );
        request
            .headers
            .insert("Origin".into(), url.origin().ascii_serialization());
        request
            .headers
            .insert("Content-Type".into(), "application/json".into());
        request.body = Some(
            json!({"token":url.fragment().unwrap(),"submissionId":"test","text":"sample"})
                .to_string()
                .into(),
        );
        assert_eq!(http.send(request).await.unwrap().status, 200);
        let item = tokio::time::timeout(std::time::Duration::from_secs(3), events.recv())
            .await
            .unwrap()
            .unwrap();
        let item: Value = serde_json::from_str(&item).unwrap();
        assert_eq!(item["kind"], "search_input_accepted");
        assert_eq!(
            item["routeId"],
            route
                .as_str()
                .map_or_else(|| route.to_string(), str::to_owned)
        );
        let wire = if route.is_string() {
            json!(id)
        } else {
            json!(id.parse::<u64>().unwrap())
        };
        let result = core
            .call_json(
                "lan.stop_search_input",
                &json!({"sessionId":wire}).to_string(),
            )
            .await;
        let result: Value = serde_json::from_str(&result).unwrap();
        assert_eq!(result["data"]["stopped"], true);
        assert!(core.lan.input.lock().await.is_none());
    }
}

struct RendererState {
    playing: AtomicBool,
    ignore_next_stop: AtomicBool,
}

async fn render(State(state): State<Arc<RendererState>>, headers: HeaderMap) -> String {
    let soap = headers["soapaction"].to_str().unwrap().trim_matches('"');
    let (_, action) = soap.rsplit_once('#').unwrap();
    let response = match action {
        "Play" => {
            state.playing.store(true, Ordering::Relaxed);
            String::new()
        }
        "Stop" => {
            if !state.ignore_next_stop.swap(false, Ordering::Relaxed) {
                state.playing.store(false, Ordering::Relaxed);
            }
            String::new()
        }
        "GetTransportInfo" => format!(
            "<CurrentTransportState>{}</CurrentTransportState><CurrentTransportStatus>OK</CurrentTransportStatus><CurrentSpeed>1</CurrentSpeed>",
            if state.playing.load(Ordering::Relaxed) {
                "PLAYING"
            } else {
                "STOPPED"
            }
        ),
        "GetPositionInfo" => format!(
            "<TrackURI>{MEDIA}</TrackURI><RelTime>00:05:00</RelTime><TrackDuration>00:24:00</TrackDuration>"
        ),
        "SetAVTransportURI" | "Seek" => String::new(),
        _ => panic!("Unexpected renderer action: {action}"),
    };
    format!(
        r#"<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:{action}Response xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">{response}</u:{action}Response></s:Body></s:Envelope>"#
    )
}
