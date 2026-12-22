use super::*;
use iris_model::TorrentByteStream;
use tokio::{
    io::{AsyncReadExt, AsyncWriteExt},
    net::{TcpListener, TcpStream},
    time::timeout,
};

const DATA: &[u8] = b"abcdefghij";
const META: &[u8] = b"d4:infod6:lengthi10e4:name5:a.mp412:piece lengthi16384e6:pieces20:\xd6\x8c\x19\xa0\xa3\x45\xb7\xea\xb7\x8d\x5e\x11\xe9\x91\xc0\x26\xec\x60\xdb\x63ee";

const HASH: &str = "d2a124fbf1970468d8abde11d44ef60cee42d4a6";

async fn serve(payload: Vec<u8>) -> String {
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();
    tokio::spawn(async move {
        while let Ok((mut sock, _)) = listener.accept().await {
            let mut buf = [0; 4096];
            if sock.read(&mut buf).await.is_err() {
                continue;
            }
            let head = format!(
                "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                payload.len()
            );
            if sock.write_all(head.as_bytes()).await.is_ok() {
                let _ = sock.write_all(&payload).await;
            }
        }
    });
    format!("http://{addr}")
}

async fn send(peer: &mut TcpStream, msg: &[u8]) -> std::io::Result<()> {
    peer.write_u32(msg.len() as u32).await?;
    peer.write_all(msg).await
}

async fn seed(mut peer: TcpStream, delay: Duration) -> std::io::Result<()> {
    let mut header = [0; 68];
    peer.read_exact(&mut header).await?;
    header[20..28].fill(0);
    header[48..].copy_from_slice(b"-IR0001-012345678901");
    peer.write_all(&header).await?;
    send(&mut peer, &[5, 128]).await?;
    send(&mut peer, &[1]).await?;
    while let Ok(len) = peer.read_u32().await {
        if len > 65536 {
            break;
        }
        let mut msg = vec![0; len as usize];
        peer.read_exact(&mut msg).await?;
        if len == 13 && msg[0] == 6 {
            tokio::time::sleep(delay).await;
            send(&mut peer, &[&[7][..], &msg[1..9], DATA].concat()).await?;
        }
    }
    Ok(())
}

async fn torrent_url(delay: Duration) -> String {
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let port = listener.local_addr().unwrap().port();
    tokio::spawn(async move {
        while let Ok((peer, _)) = listener.accept().await {
            tokio::spawn(seed(peer, delay));
        }
    });
    let reply = [
        &b"d8:intervali60e5:peers6:\x7f\0\0\x01"[..],
        &port.to_be_bytes(),
        b"e",
    ]
    .concat();
    let announce = format!("{}/announce", serve(reply).await);
    let head = format!("d8:announce{}:{announce}", announce.len());
    let url = serve([head.as_bytes(), &META[1..]].concat()).await;
    format!("{url}/a.torrent")
}

tokio::task_local! { static PROBE: bool; }

#[tokio::test]
async fn offline_seed_stream_seek_and_cleanup() {
    let tmp = tempfile::tempdir().unwrap();
    let engine = TorrentEngine::configured(
        tmp.path().into(),
        DEFAULT_CACHE_LIMIT_BYTES,
        || PROBE.try_with(|p| *p).unwrap_or(false),
        true,
    );
    assert_eq!(engine.cache_limit_bytes(), 2 * 1024 * MIB);
    assert!(engine.set_cache_limit_bytes(5).await.is_err());
    let url = torrent_url(Duration::ZERO).await;
    let files = engine
        .resolve_files(&url, Some(1), CancellationToken::new())
        .await
        .unwrap();
    assert_eq!(files[0].name, "a.mp4");
    let dir = tmp.path().join("torrent").join(HASH);
    let first = engine
        .open_stream(&url, 0, Some(2), CancellationToken::new())
        .await
        .unwrap();
    engine.set_cache_limit_bytes(1024 * MIB).await.unwrap();
    check_reader(&engine, &first).await;
    assert_eq!(sweep_stale_cache(tmp.path()).await, 0);
    let token = CancellationToken::new();
    let mut main = first.open_reader(0, token.clone()).await.unwrap();
    let mut probe = PROBE
        .scope(true, first.open_reader(7, CancellationToken::new()))
        .await
        .unwrap();
    let (a, b) = tokio::join!(main.read(2), probe.read(5));
    assert_eq!(&a.unwrap()[..], &DATA[..2]);
    assert_eq!(&b.unwrap()[..], &DATA[7..]);
    assert!(probe.read(3).await.unwrap().is_empty());
    let mut next = first
        .open_reader(5, CancellationToken::new())
        .await
        .unwrap();
    assert_eq!(main.read(1).await.unwrap_err().code, ErrorCode::Cancelled);
    let second = engine
        .open_stream(&url, 0, Some(3), CancellationToken::new())
        .await
        .unwrap();
    assert_eq!(next.read(1).await.unwrap_err().code, ErrorCode::Cancelled);
    assert!(second.generation() > first.generation());
    engine.stop_generation(first.generation()).await.unwrap();
    assert!(engine.is_active());
    let mut reader = second
        .open_reader(0, CancellationToken::new())
        .await
        .unwrap();
    assert_eq!(&reader.read(10).await.unwrap()[..], DATA);
    assert_eq!(second.content_type(), "video/mp4");
    std::fs::remove_file(dir.join("0.part")).unwrap();
    let mut broken = second
        .open_reader(0, CancellationToken::new())
        .await
        .unwrap();
    assert_eq!(broken.read(1).await.unwrap_err().code, ErrorCode::Storage);
    let mut events = engine.subscribe();
    timeout(
        Duration::from_secs(3),
        events.wait_for(|s| s.as_ref().is_some_and(|s| s.state == State::Error)),
    )
    .await
    .unwrap()
    .unwrap();
    engine.shutdown().await.unwrap();
    assert!(!dir.exists());
    assert_eq!(engine.cache_usage_bytes().await, 0);
}

#[tokio::test]
async fn cancel_waiting_reader_and_close_while_reading() {
    let tmp = tempfile::tempdir().unwrap();
    let engine = TorrentEngine::new(tmp.path().into());
    let url = format!("{}/x.torrent", serve(META.to_vec()).await);
    let active = engine
        .open_stream(&url, 0, None, CancellationToken::new())
        .await
        .unwrap();
    let cancel = CancellationToken::new();
    let mut reader = active.open_reader(0, cancel.clone()).await.unwrap();
    let wait = tokio::spawn(async move { reader.read(10).await });
    tokio::time::sleep(Duration::from_millis(600)).await;
    assert!(!wait.is_finished());
    cancel.cancel();
    assert_eq!(wait.await.unwrap().unwrap_err().code, ErrorCode::Cancelled);
    let mut reader = active
        .open_reader(0, CancellationToken::new())
        .await
        .unwrap();
    let wait = tokio::spawn(async move { reader.read(10).await });
    tokio::time::sleep(Duration::from_millis(50)).await;
    engine.stop().await.unwrap();
    assert_eq!(wait.await.unwrap().unwrap_err().code, ErrorCode::Cancelled);
}

#[tokio::test]
async fn stalled_reader_resumes_after_fourteen_seconds() {
    let root = tempfile::tempdir().unwrap();
    let engine = TorrentEngine::new(root.path().into());
    let url = torrent_url(Duration::from_secs(14)).await;
    let playback = engine
        .open_stream(&url, 0, None, CancellationToken::new())
        .await
        .unwrap();
    let mut reader = playback
        .open_reader(0, CancellationToken::new())
        .await
        .unwrap();
    let task = tokio::spawn(async move { reader.read(1).await });
    let mut events = engine.subscribe();
    timeout(
        Duration::from_secs(13),
        events.wait_for(|s| s.as_ref().is_some_and(|s| s.state == State::Stalled)),
    )
    .await
    .unwrap()
    .unwrap();
    assert!(!task.is_finished());
    let data = timeout(Duration::from_secs(15), task)
        .await
        .unwrap()
        .unwrap()
        .unwrap();
    assert_eq!(&data[..], &DATA[..1]);
    timeout(
        Duration::from_secs(3),
        events.wait_for(|s| s.as_ref().is_some_and(|s| s.state == State::Streaming)),
    )
    .await
    .unwrap()
    .unwrap();
    engine.shutdown().await.unwrap();
}

#[tokio::test]
async fn stale_sweep_preserves_dht_and_unrelated_files() {
    let tmp = tempfile::tempdir().unwrap();
    let dir = tmp.path().join("torrent/stale");
    std::fs::create_dir_all(&dir).unwrap();
    std::fs::write(dir.join("0.part"), DATA).unwrap();
    std::fs::write(dir.join("owner"), DATA).unwrap();
    let dht = tmp.path().join("torrent_dht_state.bin");
    std::fs::write(&dht, DATA).unwrap();
    assert_eq!(sweep_stale_cache(tmp.path()).await, 10);
    assert_eq!(std::fs::read(dir.join("owner")).unwrap(), DATA);
    assert_eq!(std::fs::read(dht).unwrap(), DATA);
}

async fn check_reader(engine: &TorrentEngine, first: &TorrentPlaybackHandle) {
    let mut reader = first
        .open_reader(3, CancellationToken::new())
        .await
        .unwrap();
    let bytes = tokio::time::timeout(Duration::from_secs(12), reader.read(7))
        .await
        .unwrap()
        .unwrap();
    assert_eq!(&bytes[..], &DATA[3..]);
    assert_eq!(engine.cache_usage_bytes().await, 10);
    let mut events = engine.subscribe();
    let update = tokio::time::timeout(
        Duration::from_secs(3),
        events.wait_for(|event| {
            event
                .as_ref()
                .is_some_and(|s| s.cache_bytes == 10 && s.progress == 1.0)
        }),
    )
    .await
    .unwrap()
    .unwrap()
    .clone()
    .unwrap();
    assert_eq!(update.request_id, Some(2));
}

#[tokio::test]
async fn cancellation_during_metadata_does_not_leave_work() {
    let tmp = tempfile::tempdir().unwrap();
    let engine = TorrentEngine::new(tmp.path().into());

    let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
    let uri = format!("http://{}/slow.torrent", listener.local_addr().unwrap());
    let cancel = CancellationToken::new();
    let request = engine.resolve_files(&uri, Some(1), cancel.clone());
    let stop = async {
        let (_sock, _) = listener.accept().await.unwrap();
        cancel.cancel();
    };
    let (result, _) = tokio::join!(request, stop);
    assert_eq!(result.unwrap_err().code, ErrorCode::Cancelled);
    assert!(engine.stats_snapshot().is_none());
    assert!(!engine.is_active());
}

async fn magnet_seed(
    mut peer: TcpStream,
    info: &'static [u8],
    data: &'static [u8],
) -> std::io::Result<()> {
    let mut header = [0; 68];
    peer.read_exact(&mut header).await?;
    header[20..28].fill(0);
    header[25] = 0x10;
    header[48..].copy_from_slice(b"-IR0001-012345678901");
    peer.write_all(&header).await?;
    let handshake = format!("d1:md11:ut_metadatai1ee13:metadata_sizei{}ee", info.len());
    send(&mut peer, &[&[20, 0][..], handshake.as_bytes()].concat()).await?;
    send(&mut peer, &[5, 128]).await?;
    send(&mut peer, &[1]).await?;
    let mut extension = 0;
    while let Ok(len) = peer.read_u32().await {
        if len > 65536 {
            break;
        }
        let mut msg = vec![0; len as usize];
        peer.read_exact(&mut msg).await?;
        match msg.as_slice() {
            [20, 0, handshake @ ..] => {
                let text = String::from_utf8_lossy(handshake);
                extension = text
                    .split_once("11:ut_metadatai")
                    .and_then(|(_, tail)| tail.split_once('e'))
                    .and_then(|(id, _)| id.parse::<u8>().ok())
                    .unwrap();
            }
            [20, 1, ..] => {
                let dict = format!("d8:msg_typei1e5:piecei0e10:total_sizei{}ee", info.len());
                send(
                    &mut peer,
                    &[&[20, extension][..], dict.as_bytes(), info].concat(),
                )
                .await?;
            }
            [6, ..] if len == 13 => send(&mut peer, &[&[7][..], &msg[1..9], data].concat()).await?,
            _ => {}
        }
    }
    Ok(())
}

async fn magnet_fixture(hash: &str, info: &'static [u8], data: &'static [u8]) -> String {
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let port = listener.local_addr().unwrap().port();
    tokio::spawn(async move {
        while let Ok((peer, _)) = listener.accept().await {
            tokio::spawn(magnet_seed(peer, info, data));
        }
    });
    let response = [
        &b"d8:intervali60e5:peers6:\x7f\0\0\x01"[..],
        &port.to_be_bytes(),
        b"e",
    ]
    .concat();
    format!(
        "magnet:?xt=urn:btih:{hash}&tr={}/announce",
        serve(response).await
    )
}

#[tokio::test]
async fn warm_magnet_switch_after_timeout_and_cancel_isolates_bytes() {
    let root = tempfile::tempdir().unwrap();
    let engine = TorrentEngine::new(root.path().into());
    let pending = format!("magnet:?xt=urn:btih:{HASH}");
    let request = engine.resolve_files(&pending, None, CancellationToken::new());
    assert!(timeout(Duration::from_millis(300), request).await.is_err());
    let cancel = CancellationToken::new();
    let request = engine.resolve_files(&pending, None, cancel.clone());
    let (result, _) = tokio::join!(request, async {
        tokio::time::sleep(Duration::from_millis(300)).await;
        cancel.cancel();
    });
    assert_eq!(result.unwrap_err().code, ErrorCode::Cancelled);
    let second = b"d6:lengthi10e4:name5:b.mp412:piece lengthi16384e6:pieces20:\x87\xac\xec\x17\xcd\x9d\xcd\x20\xa7\x16\xcc\x2c\xf6\x74\x17\xb7\x1c\x8a\x70\x16e";
    for (hash, info, data) in [
        (HASH, &META[7..META.len() - 1], DATA),
        (
            "63f97ea79568d38bebf8f0dda51bbf9211347c2b",
            &second[..],
            &b"0123456789"[..],
        ),
    ] {
        let magnet = magnet_fixture(hash, info, data).await;
        let playback = timeout(
            Duration::from_secs(8),
            engine.open_stream(&magnet, 0, None, CancellationToken::new()),
        )
        .await
        .unwrap()
        .unwrap();
        assert_eq!(engine.cache_usage_bytes().await, 0);
        let mut reader = playback
            .open_reader(0, CancellationToken::new())
            .await
            .unwrap();
        let bytes = timeout(Duration::from_secs(8), reader.read(10))
            .await
            .unwrap()
            .unwrap();
        assert_eq!(&bytes[..], data);
    }
    engine.clear_cache().await.unwrap();
    engine.shutdown().await.unwrap();
    assert_eq!(engine.cache_usage_bytes().await, 0);
}
