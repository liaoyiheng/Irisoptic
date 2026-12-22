use super::*;
use serde_json::json;
use std::sync::Arc;

fn response(body: &str) -> Vec<u8> {
    let mut packet = douyu_packet(body);
    packet[8..10].copy_from_slice(&690u16.to_le_bytes());
    packet
}

#[test]
fn douyu_endpoint_order_and_guest_packet() {
    let (endpoints, packet) = douyu(6979222);
    assert_eq!(endpoints.len(), 8);
    for (ep, port) in endpoints.iter().zip(8501..=8506) {
        assert!(ep.wss);
        assert_eq!((ep.host.as_str(), ep.port), ("danmuproxy.douyu.com", port));
    }
    assert_eq!(endpoints[6], Endpoint::tcp("danmuproxy.douyu.com", 8601));
    assert_eq!(endpoints[7], Endpoint::tcp("openbarrage.douyutv.com", 8601));
    assert_eq!(&packet[12..], b"type@=loginreq/roomid@=6979222/\0");
    assert_eq!(&packet[..4], &((packet.len() - 4) as u32).to_le_bytes());
    assert_eq!(&packet[4..8], &packet[..4]);
    assert_eq!(&packet[8..12], &689u32.to_le_bytes());
}

#[test]
fn douyu_every_split_preserves_coalesced_messages() {
    let bytes = [
        response("type@=chatmsg/nn@=a@Ab/txt@=一@S二@AS/"),
        response("type@=mrkl/"),
        response("type@=chatmsg/txt@=第二条/"),
    ]
    .concat();
    for split in 0..=bytes.len() {
        let mut pending = Vec::new();
        let mut items = decode(&mut pending, &bytes[..split], true).unwrap().items;
        items.extend(decode(&mut pending, &bytes[split..], true).unwrap().items);
        assert!(pending.is_empty());
        assert_eq!(items.len(), 2);
        assert_eq!(items[0].sender.as_deref(), Some("a@b"));
        assert_eq!(items[0].text, "一/二@S");
        assert_eq!(items[1].text, "第二条");
    }
    assert!(decode(&mut vec![], &response("type@=error/code@=52/"), true).is_err());
    assert!(decode(&mut vec![], &[255; 4], true).is_err());
}

async fn read_binary(stream: &mut tokio::io::DuplexStream) -> Vec<u8> {
    assert_eq!(stream.read_u8().await.unwrap(), 0x82);
    let size = stream.read_u8().await.unwrap();
    assert!(size & 0x80 != 0);
    let mut mask = [0; 4];
    stream.read_exact(&mut mask).await.unwrap();
    let mut bytes = vec![0; (size & 127) as usize];
    stream.read_exact(&mut bytes).await.unwrap();
    for (i, b) in bytes.iter_mut().enumerate() {
        *b ^= mask[i % 4];
    }
    bytes
}

#[tokio::test]
async fn douyu_wss_login_then_join_and_receive_combined_chat() {
    let (endpoints, login) = douyu(42);
    let (client, mut server) = tokio::io::duplex(1024);
    let (tx, mut rx) = tokio::sync::mpsc::unbounded_channel();
    let handler: BatchHandler = Arc::new(move |items| tx.send(items).unwrap());
    let session = Session {
        platform: LivePlatform::Douyu,
        room_id: 42,
        endpoint: &endpoints[0],
        on_batch: &handler,
    };
    let expected_login = login.clone();
    let peer = async move {
        assert_eq!(read_binary(&mut server).await, expected_login);
        let ack = response("type@=loginres/");
        server.write_all(&[0x82, ack.len() as u8]).await.unwrap();
        server.write_all(&ack).await.unwrap();
        assert_eq!(
            read_binary(&mut server).await,
            douyu_packet("type@=joingroup/rid@=42/gid@=-9999/")
        );
        let data = [
            response("type@=chatmsg/txt@=first/"),
            response("type@=chatmsg/txt@=next/"),
        ]
        .concat();
        server.write_all(&[0x82, data.len() as u8]).await.unwrap();
        server.write_all(&data).await.unwrap();
        let items = rx.recv().await.unwrap();
        assert_eq!(items.len(), 2);
        assert_eq!(items[1].text, "next");
        assert!(items[0].received_at_ms > 0);
    };
    let mut attempt = 3;
    let result = timeout(Duration::from_secs(1), async {
        tokio::join!(session.pump(client, &login, &mut attempt), peer)
    })
    .await
    .unwrap();
    assert!(result.0.is_err());
    assert_eq!(attempt, 0);
}

#[test]
fn burst_exceeding_queue_limit_is_delivered_in_order() {
    let count = crate::danmaku::QUEUE_LIMIT * 2 + 1;
    let packets: Vec<_> = (0..count)
        .flat_map(|i| response(&format!("type@=chatmsg/txt@={i}/")))
        .collect();
    let batch = decode(&mut vec![], &packets, true).unwrap();
    let (tx, rx) = std::sync::mpsc::channel();
    let callback: BatchHandler = Arc::new(move |items| {
        assert!(items.len() <= crate::danmaku::QUEUE_LIMIT);
        for item in items {
            tx.send(item.text.parse::<usize>().unwrap()).unwrap();
        }
    });
    deliver(batch.items, &callback);
    assert!(rx.try_iter().eq(0..count));
}

#[test]
fn bilibili_protover_two_auth_and_rejection() {
    let data = json!({"token":"room-token", "host_list":[{"host":"example.org","port":2243}]});
    let (hosts, packet) = super::super::bilibili_auth(&data, 42, 9, "visitor").unwrap();
    assert_eq!(hosts[0], Endpoint::tcp("example.org", 2243));
    assert_eq!(packet[8..12], 7u32.to_be_bytes());
    let body: serde_json::Value = serde_json::from_slice(&packet[BILI_HEADER..]).unwrap();
    assert_eq!(
        body,
        json!({"roomid":42,"uid":9,"protover":2,"platform":"web","type":2,"buvid":"visitor","key":"room-token"})
    );
    let success = bilibili_packet(8, 1, br#"{"code":0}"#);
    let rejected = bilibili_packet(8, 1, br#"{"code":-101}"#);
    assert!(decode(&mut vec![], &success, false).unwrap().joined);
    assert!(decode(&mut vec![], &rejected, false).is_err());
}
