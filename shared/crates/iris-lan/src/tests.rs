use std::net::{Ipv4Addr, SocketAddr};
use std::sync::Arc;
use std::time::Duration;

use iris_account::REDACTED_PLACEHOLDER;
use iris_model::{FavoriteRecord, HeaderEntry, MediaKey, WatchHistoryRecord};
use iris_store::IrisStore;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpStream;

use crate::{
    LanEvent, LanServer, PushPayload, RemoteControlCommand, SYNC_SCHEMA_VERSION,
    SyncImportRequest, SyncMode, SyncSnapshot, build_av_transport_action_args,
    cast_to_dlna_renderer, discover_dlna_renderers, export_sync_snapshot, inspect_dlna_renderer,
    merge_sync_snapshot, parse_av_transport_soap, verify_snapshot_no_secrets,
};

struct HttpResponse {
    status: u16,
    headers: String,
    body: String,
}

async fn send_http(
    addr: SocketAddr,
    method: &str,
    path: &str,
    extra_headers: &[(&str, &str)],
    body: &str,
) -> HttpResponse {
    let mut stream = TcpStream::connect(addr).await.expect("connect LAN server");
    let mut req = format!("{method} {path} HTTP/1.1\r\nHost: {addr}\r\nConnection: close\r\n");
    for (name, value) in extra_headers {
        req.push_str(&format!("{name}: {value}\r\n"));
    }
    if !body.is_empty() {
        req.push_str(&format!("Content-Length: {}\r\n", body.len()));
    }
    req.push_str("\r\n");
    req.push_str(body);

    stream.write_all(req.as_bytes()).await.expect("write HTTP request");
    stream.flush().await.expect("flush HTTP request");

    let mut raw = Vec::new();
    stream.read_to_end(&mut raw).await.expect("read HTTP response");
    let text = String::from_utf8(raw).expect("UTF-8 HTTP response");
    let (head, resp_body) = text.split_once("\r\n\r\n").expect("HTTP header/body separator");
    let status_line = head.lines().next().expect("HTTP status line");
    let status = status_line
        .split_whitespace()
        .nth(1)
        .expect("HTTP status code")
        .parse::<u16>()
        .expect("numeric status code");

    HttpResponse {
        status,
        headers: head.to_string(),
        body: resp_body.to_string(),
    }
}

fn sample_key(id: &str) -> MediaKey {
    MediaKey {
        config_id: "cfg-main".to_string(),
        site_key: "site-vod".to_string(),
        item_id: id.to_string(),
    }
}

fn sample_favorite(id: &str, title: &str, poster_url: Option<&str>, added_at_ms: i64) -> FavoriteRecord {
    FavoriteRecord {
        media_key: sample_key(id),
        title: title.to_string(),
        poster_url: poster_url.map(str::to_string),
        remarks: Some("HD".to_string()),
        added_at_ms,
    }
}

fn sample_history(
    id: &str,
    title: &str,
    episode: &str,
    position_ms: u64,
    updated_at_ms: i64,
) -> WatchHistoryRecord {
    WatchHistoryRecord {
        media_key: sample_key(id),
        title: title.to_string(),
        poster_url: Some("https://img.example.invalid/poster.jpg".to_string()),
        line_key: "line-1".to_string(),
        episode_key: format!("ep-{episode}"),
        episode_name: format!("第{episode}集"),
        position_ms,
        duration_ms: Some(2_700_000),
        updated_at_ms,
    }
}

#[tokio::test]
async fn server_remote_html_push_and_remote_control_events() {
    let store = Arc::new(IrisStore::open_in_memory().expect("in-memory store"));
    let bind_addr = SocketAddr::from((Ipv4Addr::LOCALHOST, 0));
    let (addr, handle) = LanServer::bind(bind_addr, store, "LivingRoom TV")
        .await
        .expect("bind LanServer");
    let mut rx = handle.subscribe_events();

    // GET / returns 200 HTML remote UI
    let html_resp = send_http(addr, "GET", "/", &[], "").await;
    assert_eq!(html_resp.status, 200);
    assert!(html_resp.headers.to_ascii_lowercase().contains("text/html"));
    assert!(html_resp.body.contains("LivingRoom TV"));
    assert!(html_resp.body.contains("/api/push"));
    assert!(html_resp.body.contains("/api/remote"));

    // POST /api/push (MediaUrl)
    let media_push = PushPayload::MediaUrl {
        url: "https://cdn.example.invalid/live/index.m3u8".to_string(),
        title: Some("Sample Stream".to_string()),
        headers: vec![HeaderEntry {
            name: "Referer".to_string(),
            value: "https://cdn.example.invalid/".to_string(),
        }],
    };
    let push_body = serde_json::to_string(&media_push).unwrap();
    let push_resp = send_http(
        addr,
        "POST",
        "/api/push",
        &[("Content-Type", "application/json")],
        &push_body,
    )
    .await;
    assert_eq!(push_resp.status, 200);
    assert_eq!(rx.recv().await.unwrap(), LanEvent::PushReceived(media_push));

    // POST /api/push (ConfigUrl)
    let cfg_push = PushPayload::ConfigUrl {
        url: "https://repo.example.invalid/tvbox.json".to_string(),
        name: Some("主源".to_string()),
    };
    let cfg_resp = send_http(
        addr,
        "POST",
        "/api/push",
        &[("Content-Type", "application/json")],
        &serde_json::to_string(&cfg_push).unwrap(),
    )
    .await;
    assert_eq!(cfg_resp.status, 200);
    assert_eq!(rx.recv().await.unwrap(), LanEvent::PushReceived(cfg_push));

    // Empty push URL is rejected with 400
    let bad_push = PushPayload::ConfigUrl {
        url: "   ".to_string(),
        name: None,
    };
    let bad_resp = send_http(
        addr,
        "POST",
        "/api/push",
        &[("Content-Type", "application/json")],
        &serde_json::to_string(&bad_push).unwrap(),
    )
    .await;
    assert_eq!(bad_resp.status, 400);

    // POST /api/remote
    let cmds = [
        RemoteControlCommand::InputText("三体".to_string()),
        RemoteControlCommand::SeekDeltaMs(15_000),
        RemoteControlCommand::VolumeDelta(5),
        RemoteControlCommand::Toggle,
    ];
    for cmd in cmds {
        let resp = send_http(
            addr,
            "POST",
            "/api/remote",
            &[("Content-Type", "application/json")],
            &serde_json::to_string(&cmd).unwrap(),
        )
        .await;
        assert_eq!(resp.status, 200);
        assert_eq!(rx.recv().await.unwrap(), LanEvent::RemoteCommand(cmd));
    }

    handle.shutdown_and_wait().await;
}

#[tokio::test]
async fn server_sync_export_and_bidirectional_merge_without_credentials() {
    let store = Arc::new(IrisStore::open_in_memory().expect("in-memory store"));

    // Seed local store, including a poster URL carrying an accidental query token
    store
        .upsert_favorite(&sample_favorite(
            "item-1",
            "本地旧收藏",
            Some("https://img.example.invalid/a.jpg?access_token=super_secret_123"),
            1000,
        ))
        .unwrap();
    store
        .upsert_favorite(&sample_favorite("item-2", "仅本地收藏", None, 2000))
        .unwrap();
    store
        .upsert_watch_history(&sample_history("item-1", "本地旧进度", "1", 30_000, 1000))
        .unwrap();
    store
        .upsert_watch_history(&sample_history("item-3", "本地较新进度", "5", 90_000, 5000))
        .unwrap();

    let bind_addr = SocketAddr::from((Ipv4Addr::LOCALHOST, 0));
    let (addr, handle) = LanServer::bind(bind_addr, Arc::clone(&store), "Desktop Iris")
        .await
        .expect("bind LanServer");

    // 1. Export over HTTP and verify zero credential leakage
    let export_resp = send_http(addr, "GET", "/api/sync/export", &[], "").await;
    assert_eq!(export_resp.status, 200);
    assert!(!export_resp.body.contains("super_secret_123"));
    assert!(export_resp.body.contains(REDACTED_PLACEHOLDER));

    let exported: SyncSnapshot = serde_json::from_str(&export_resp.body).expect("parse snapshot");
    assert_eq!(exported.schema_version, SYNC_SCHEMA_VERSION);
    assert_eq!(exported.favorites.len(), 2);
    assert_eq!(exported.history.len(), 2);
    verify_snapshot_no_secrets(&exported).expect("exported snapshot passes redaction check");

    // 2. Import incoming snapshot in Bidirectional mode
    let incoming = SyncSnapshot {
        schema_version: SYNC_SCHEMA_VERSION,
        exported_at_ms: 6000,
        favorites: vec![
            // Newer than local item-1 -> should update
            sample_favorite("item-1", "远端新收藏", None, 3000),
            // Older than local item-2 -> should skip
            sample_favorite("item-2", "远端旧收藏", None, 1500),
            // New item-4 -> should add
            sample_favorite("item-4", "远端新增收藏", None, 4000),
        ],
        history: vec![
            // Newer than local item-1 -> should update
            sample_history("item-1", "远端新进度", "2", 120_000, 3500),
            // Older than local item-3 -> should skip
            sample_history("item-3", "远端旧进度", "4", 10_000, 2000),
            // New item-4 -> should add
            sample_history("item-4", "远端新增进度", "1", 45_000, 4500),
        ],
    };

    let import_req = SyncImportRequest {
        mode: SyncMode::Bidirectional,
        snapshot: incoming,
    };
    let import_resp = send_http(
        addr,
        "POST",
        "/api/sync/import",
        &[("Content-Type", "application/json")],
        &serde_json::to_string(&import_req).unwrap(),
    )
    .await;
    assert_eq!(import_resp.status, 200);

    let report: crate::SyncMergeReport =
        serde_json::from_str(&import_resp.body).expect("parse merge report");
    assert_eq!(report.mode, SyncMode::Bidirectional);
    assert_eq!(report.favorites_added, 1);
    assert_eq!(report.favorites_updated, 1);
    assert_eq!(report.favorites_skipped, 1);
    assert_eq!(report.history_added, 1);
    assert_eq!(report.history_updated, 1);
    assert_eq!(report.history_skipped, 1);

    // Confirm merged state
    let merged = export_sync_snapshot(&store, 7000).unwrap();
    assert_eq!(merged.favorites.len(), 3);
    assert_eq!(merged.history.len(), 3);
    let hist_1 = store.get_watch_history(&sample_key("item-1")).unwrap().unwrap();
    assert_eq!(hist_1.position_ms, 120_000);
    let hist_3 = store.get_watch_history(&sample_key("item-3")).unwrap().unwrap();
    assert_eq!(hist_3.position_ms, 90_000);

    // 3. Upload mode must not mutate local store
    let upload_report = merge_sync_snapshot(
        &store,
        &SyncSnapshot {
            schema_version: SYNC_SCHEMA_VERSION,
            exported_at_ms: 8000,
            favorites: vec![],
            history: vec![],
        },
        SyncMode::Upload,
    )
    .unwrap();
    assert_eq!(upload_report.mode, SyncMode::Upload);
    assert_eq!(store.list_favorites(100).unwrap().len(), 3);

    // 4. Download mode replaces local store completely
    let download_report = merge_sync_snapshot(
        &store,
        &SyncSnapshot {
            schema_version: SYNC_SCHEMA_VERSION,
            exported_at_ms: 9000,
            favorites: vec![sample_favorite("only-one", "覆盖后唯一收藏", None, 9000)],
            history: vec![],
        },
        SyncMode::Download,
    )
    .unwrap();
    assert_eq!(download_report.mode, SyncMode::Download);
    assert_eq!(download_report.favorites_added, 1);
    assert_eq!(store.list_favorites(100).unwrap().len(), 1);
    assert_eq!(store.list_watch_history(100).unwrap().len(), 0);

    handle.shutdown_and_wait().await;
}

#[tokio::test]
async fn server_dlna_dmr_xml_and_avtransport_soap_roundtrip() {
    let store = Arc::new(IrisStore::open_in_memory().expect("in-memory store"));
    let bind_addr = SocketAddr::from((Ipv4Addr::LOCALHOST, 0));
    let (addr, handle) = LanServer::bind(bind_addr, store, "Irisoptic DMR Test")
        .await
        .expect("bind LanServer");
    let mut rx = handle.subscribe_events();

    // 1. GET /dlna/device.xml returns valid UPnP MediaRenderer XML
    let dev_resp = send_http(addr, "GET", "/dlna/device.xml", &[], "").await;
    assert_eq!(dev_resp.status, 200);
    assert!(dev_resp.headers.to_ascii_lowercase().contains("text/xml"));
    assert!(dev_resp.body.contains("urn:schemas-upnp-org:device:MediaRenderer:1"));
    assert!(dev_resp.body.contains("urn:schemas-upnp-org:service:AVTransport:1"));
    assert!(dev_resp.body.contains("/dlna/control/avtransport"));

    // 2. GET /dlna/avtransport.xml returns SCPD XML
    let scpd_resp = send_http(addr, "GET", "/dlna/avtransport.xml", &[], "").await;
    assert_eq!(scpd_resp.status, 200);
    assert!(scpd_resp.body.contains("<name>SetAVTransportURI</name>"));

    // 3. Verify rupnp can parse our DMR device.xml over loopback HTTP
    let device_url = format!("http://{addr}/dlna/device.xml");
    let info = inspect_dlna_renderer(&device_url)
        .await
        .expect("rupnp inspect_dlna_renderer")
        .expect("AVTransport service present");
    assert_eq!(info.friendly_name, "Irisoptic DMR Test");
    assert_eq!(info.av_transport_service_id, "urn:upnp-org:serviceId:AVTransport");
    assert!(info.udn.as_deref().is_some_and(|u| u.starts_with("uuid:irisoptic-")));

    // 4. Raw SOAP POST SetAVTransportURI (with XML-escaped '&' in query string)
    let raw_soap = r#"<?xml version="1.0" encoding="utf-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
  <s:Body>
    <u:SetAVTransportURI xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
      <InstanceID>0</InstanceID>
      <CurrentURI>https://stream.example.invalid/play.m3u8?a=1&amp;b=2</CurrentURI>
      <CurrentURIMetaData>&lt;DIDL-Lite&gt;demo&lt;/DIDL-Lite&gt;</CurrentURIMetaData>
    </u:SetAVTransportURI>
  </s:Body>
</s:Envelope>"#;
    let soap_resp = send_http(
        addr,
        "POST",
        "/dlna/control/avtransport",
        &[
            ("Content-Type", "text/xml; charset=utf-8"),
            (
                "SOAPAction",
                "\"urn:schemas-upnp-org:service:AVTransport:1#SetAVTransportURI\"",
            ),
        ],
        raw_soap,
    )
    .await;
    assert_eq!(soap_resp.status, 200);
    assert!(soap_resp.body.contains("SetAVTransportURIResponse"));
    assert_eq!(
        rx.recv().await.unwrap(),
        LanEvent::DlnaSetUri {
            uri: "https://stream.example.invalid/play.m3u8?a=1&b=2".to_string(),
            metadata: Some("<DIDL-Lite>demo</DIDL-Lite>".to_string()),
        }
    );

    // 5. End-to-end rupnp control-point cast_to_dlna_renderer -> SetAVTransportURI + Play
    cast_to_dlna_renderer(
        &device_url,
        "https://cdn.example.invalid/movie.mp4?hd=1&lang=zh",
        Some("Movie Title"),
    )
    .await
    .expect("rupnp cast_to_dlna_renderer");

    assert_eq!(
        rx.recv().await.unwrap(),
        LanEvent::DlnaSetUri {
            uri: "https://cdn.example.invalid/movie.mp4?hd=1&lang=zh".to_string(),
            metadata: Some("Movie Title".to_string()),
        }
    );
    assert_eq!(
        rx.recv().await.unwrap(),
        LanEvent::DlnaTransport(RemoteControlCommand::Play)
    );

    // 6. Pause and Stop SOAP commands
    for (action_name, expected_cmd) in [
        ("Pause", RemoteControlCommand::Pause),
        ("Stop", RemoteControlCommand::Stop),
    ] {
        let body = format!(
            r#"<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:{action_name} xmlns:u="urn:schemas-upnp-org:service:AVTransport:1"><InstanceID>0</InstanceID></u:{action_name}></s:Body></s:Envelope>"#
        );
        let resp = send_http(
            addr,
            "POST",
            "/dlna/control/avtransport",
            &[
                ("Content-Type", "text/xml; charset=utf-8"),
                (
                    "SOAPAction",
                    &format!("\"urn:schemas-upnp-org:service:AVTransport:1#{action_name}\""),
                ),
            ],
            &body,
        )
        .await;
        assert_eq!(resp.status, 200);
        assert_eq!(rx.recv().await.unwrap(), LanEvent::DlnaTransport(expected_cmd));
    }

    handle.shutdown_and_wait().await;
}

#[tokio::test]
async fn dlna_helpers_and_zero_timeout_discovery_unit_checks() {
    let args = build_av_transport_action_args(
        "https://cdn.example.invalid/v.m3u8?x=1&y=2",
        Some("<title>A & B</title>"),
    );
    assert!(args.contains("<InstanceID>0</InstanceID>"));
    assert!(args.contains("<CurrentURI>https://cdn.example.invalid/v.m3u8?x=1&amp;y=2</CurrentURI>"));
    assert!(args.contains("<CurrentURIMetaData>&lt;title&gt;A &amp; B&lt;/title&gt;</CurrentURIMetaData>"));

    // Parse without SOAPAction header (fallback to XML body detection)
    let parsed = parse_av_transport_soap(
        None,
        &format!("<s:Body><SetAVTransportURI>{args}</SetAVTransportURI></s:Body>"),
    )
    .expect("parse SOAP without header");
    assert_eq!(
        parsed.into_lan_event(),
        LanEvent::DlnaSetUri {
            uri: "https://cdn.example.invalid/v.m3u8?x=1&y=2".to_string(),
            metadata: Some("<title>A & B</title>".to_string()),
        }
    );

    // Zero timeout returns immediately without sending SSDP broadcast
    let devices = discover_dlna_renderers(Duration::ZERO).await.unwrap();
    assert!(devices.is_empty());
}
