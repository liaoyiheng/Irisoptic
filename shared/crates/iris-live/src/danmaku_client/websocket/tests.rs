use super::*;

#[test]
fn rfc6455_upgrade_challenge_and_response() {
    let key = "dGhlIHNhbXBsZSBub25jZQ==";
    let mut headers = HeaderMap::new();
    headers.insert("connection", "keep-alive, Upgrade".parse().unwrap());
    headers.insert("upgrade", "WebSocket".parse().unwrap());
    headers.insert(
        "sec-websocket-accept",
        "s3pPLMBiTxaQ9kYGzzhZRbK+xOo=".parse().unwrap(),
    );
    validate(StatusCode::SWITCHING_PROTOCOLS, &headers, key).unwrap();
    assert!(validate(StatusCode::OK, &headers, key).is_err());
    headers.insert("sec-websocket-accept", "invalid".parse().unwrap());
    assert!(validate(StatusCode::SWITCHING_PROTOCOLS, &headers, key).is_err());
}

#[test]
fn client_masks_binary_and_extended_lengths() {
    for (len, header) in [(0, 2), (125, 2), (126, 4), (65535, 4), (65536, 10)] {
        let payload = vec![0x42; len];
        let bytes = frame(2, &payload);
        assert_eq!(bytes[0], 0x82);
        assert_eq!(bytes[1] & 0x80, 0x80);
        assert_eq!(bytes.len(), header + 4 + len);
        let mask = &bytes[header..header + 4];
        assert!(
            bytes[header + 4..]
                .iter()
                .enumerate()
                .all(|(i, b)| b ^ mask[i % 4] == payload[i])
        );
    }
}

#[tokio::test]
async fn fragmented_binary_survives_interleaved_ping_and_next_message() {
    let mut ws = Reader::default();
    let mut bytes: &[u8] = &[2, 2, 1, 2, 0x89, 1, 9, 0x80, 2, 3, 4, 0x82, 1, 5];
    assert!(matches!(ws.read(&mut bytes).await.unwrap(), Event::Ping(data) if data == [9]));
    assert!(matches!(ws.read(&mut bytes).await.unwrap(), Event::Binary(data) if data == [1,2,3,4]));
    assert!(matches!(ws.read(&mut bytes).await.unwrap(), Event::Binary(data) if data == [5]));
    for invalid in [
        &[0x80, 0][..],
        &[0x82, 0x80],
        &[0x09, 0],
        &[0x82, 127, 0, 0, 0, 0, 0, 32, 0, 1],
    ] {
        assert_eq!(
            ws.read(&mut &invalid[..]).await.err().unwrap().kind(),
            io::ErrorKind::InvalidData
        );
    }
}
