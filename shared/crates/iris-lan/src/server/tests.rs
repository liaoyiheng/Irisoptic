use super::*;
use crate::dlna::DlnaClient;

#[tokio::test]
async fn soap_commands_round_trip_and_poll_confirmed_receiver_feedback() {
    let server = LanServer::bind(
        "127.0.0.1:0".parse().unwrap(),
        "uuid:test",
        "TV & audio",
        None,
    )
    .await
    .unwrap();
    let client = DlnaClient::new().unwrap();
    let mut events = server.subscribe_events();
    let device = client
        .inspect(&format!("http://{}/dlna/device.xml", server.local_addr()))
        .await
        .unwrap();
    assert_eq!(device.name, "TV & audio");
    let url = "https://example.test/media?a=1&sig=2";
    client
        .set_uri(&device, url, "Media", "video/mp4")
        .await
        .unwrap();
    let LanEvent::SetUri {
        command_id: old,
        uri,
    } = events.recv().await.unwrap()
    else {
        panic!("expected SetUri")
    };
    assert_eq!(uri.as_str(), url);
    client.play(&device).await.unwrap();
    let LanEvent::Play { command_id } = events.recv().await.unwrap() else {
        panic!("expected Play")
    };
    assert!(!server.publish_feedback(old, RendererFeedback::default()));
    assert!(server.publish_feedback(
        command_id,
        RendererFeedback {
            phase: RendererPhase::Playing,
            position_ms: Some(7000),
            duration_ms: Some(60_000),
            can_seek: true,
            failed: false
        }
    ));
    assert_eq!(
        client.transport_info(&device).await.unwrap().state,
        "PLAYING"
    );
    assert_eq!(
        client.position_info(&device).await.unwrap().position_ms,
        Some(7000)
    );
    assert!(
        client
            .transport_actions(&device)
            .await
            .unwrap()
            .contains(&"Seek".to_owned())
    );
    client.seek(&device, 55_000).await.unwrap();
    assert!(matches!(
        events.recv().await.unwrap(),
        LanEvent::Seek {
            position_ms: 55_000,
            ..
        }
    ));
    client.pause(&device).await.unwrap();
    assert!(matches!(
        events.recv().await.unwrap(),
        LanEvent::Pause { .. }
    ));
    client.stop(&device).await.unwrap();
    assert!(matches!(
        events.recv().await.unwrap(),
        LanEvent::Stop { .. }
    ));
    server.shutdown().await;
}
