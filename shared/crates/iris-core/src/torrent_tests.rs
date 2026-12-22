use super::*;
use iris_model::{HttpFetcher, MemorySecureStore};
use iris_net::ReqwestHttpFetcher;
use std::path::Path;

fn open(dir: &Path) -> IrisCore {
    IrisCore::open(
        &dir.join("data.sqlite"),
        dir.join("cache"),
        Arc::new(MemorySecureStore::default()),
        Arc::new(ReqwestHttpFetcher::new().unwrap()),
    )
    .unwrap()
}

async fn rpc(core: &IrisCore, method: &str, params: Value) -> Value {
    let result: Value =
        serde_json::from_str(&core.call_json(method, &params.to_string()).await).unwrap();
    assert_eq!(result["ok"], true, "{method}: {result}");
    result["data"].clone()
}

#[tokio::test]
async fn cache_settings_sweep_and_restart() {
    let dir = tempfile::tempdir().unwrap();
    let stale = dir.path().join("cache/torrent/stale");
    std::fs::create_dir_all(&stale).unwrap();
    std::fs::write(stale.join("0.part"), [1; 12]).unwrap();
    let core = open(dir.path());
    let status = rpc(&core, "torrent.get_cache_status", json!({})).await;
    assert_eq!(
        status,
        json!({"usageBytes":0,"active":false,"limitBytes":2*GIB})
    );
    assert!(!stale.exists());
    for bytes in [GIB, 2 * GIB, 4 * GIB] {
        assert_eq!(
            rpc(
                &core,
                "torrent.set_cache_limit",
                json!({"limitBytes":bytes})
            )
            .await["limitBytes"],
            bytes
        );
    }
    let bad: Value = serde_json::from_str(
        &core
            .call_json("torrent.set_cache_limit", r#"{"limitBytes":123}"#)
            .await,
    )
    .unwrap();
    assert_eq!(bad["error"]["code"], "INVALID_ARGUMENT");
    drop(core);
    let core = open(dir.path());
    assert_eq!(
        rpc(&core, "torrent.get_cache_status", json!({})).await["limitBytes"],
        4 * GIB
    );
    std::fs::create_dir_all(&stale).unwrap();
    std::fs::write(stale.join("0.part"), [1; 12]).unwrap();
    assert_eq!(
        rpc(&core, "torrent.clear_cache", json!({})).await,
        json!({"clearedBytes":12,"usageBytes":0})
    );
    assert!(!stale.exists());
    core.store.set_setting(LIMIT_KEY, "543").unwrap();
    drop(core);
    assert_eq!(open(dir.path()).torrent.engine.cache_limit_bytes(), 2 * GIB);
}

use iris_model::{HttpRequest, MediaKey};
use tokio::{
    io::{AsyncReadExt, AsyncWriteExt},
    net::{TcpListener, TcpStream},
    time::timeout,
};
const SINGLE: &str = "d6:lengthi10e4:name5:a.mp412:piece lengthi16384e6:pieces20:";
const MULTI: &str = "d5:filesld6:lengthi5e4:pathl5:2.mkveed6:lengthi5e4:pathl5:1.mp4eee4:name4:show12:piece lengthi16384e6:pieces20:";
const SINGLE_HASH: &str = "d2a124fbf1970468d8abde11d44ef60cee42d4a6";
const MULTI_HASH: &str = "9bcd615e53479a940e8aa67335a0122eb9becf68";
const PIECES: &[u8] =
    b"\xd6\x8c\x19\xa0\xa3\x45\xb7\xea\xb7\x8d\x5e\x11\xe9\x91\xc0\x26\xec\x60\xdb\x63e";

async fn frame(peer: &mut TcpStream, payload: &[u8]) -> std::io::Result<()> {
    peer.write_u32(payload.len() as u32).await?;
    peer.write_all(payload).await
}

// One-piece loopback peer. BEP 10/9 supplies metadata, BEP 3 supplies the video.
async fn seed(mut peer: TcpStream, prefix: &str) -> std::io::Result<()> {
    let mut hello = [0; 68];
    peer.read_exact(&mut hello).await?;
    hello[20..28].fill(0);
    hello[25] = 16;
    hello[48..].copy_from_slice(b"-IR0001-012345678901");
    peer.write_all(&hello).await?;
    frame(&mut peer, &[5, 128]).await?;
    let info = [prefix.as_bytes(), PIECES].concat();
    let size = info.len();
    frame(
        &mut peer,
        format!("\x14\0d1:md11:ut_metadatai1ee13:metadata_sizei{size}ee").as_bytes(),
    )
    .await?;
    frame(&mut peer, &[1]).await?;
    let mut metadata_id = 1;
    loop {
        let len = peer.read_u32().await? as usize;
        if len > 65536 {
            break;
        }
        let mut msg = vec![0; len];
        peer.read_exact(&mut msg).await?;
        match msg.as_slice() {
            [20, 0, body @ ..] => {
                let text = String::from_utf8_lossy(body);
                if let Some((_, id)) = text.split_once("ut_metadatai") {
                    metadata_id = id.split('e').next().unwrap().parse().unwrap();
                }
            }
            [20, 1, ..] => {
                let header = format!("d8:msg_typei1e5:piecei0e10:total_sizei{size}ee");
                frame(
                    &mut peer,
                    &[&[20, metadata_id][..], header.as_bytes(), &info].concat(),
                )
                .await?;
            }
            [6, ..] if len == 13 => {
                let start = u32::from_be_bytes(msg[5..9].try_into().unwrap()) as usize;
                let len = u32::from_be_bytes(msg[9..13].try_into().unwrap()) as usize;
                frame(
                    &mut peer,
                    &[&[7][..], &msg[1..9], &b"abcdefghij"[start..start + len]].concat(),
                )
                .await?;
            }
            _ => {}
        }
    }
    Ok(())
}

async fn magnet(multi: bool) -> String {
    let (hash, info) = if multi {
        (MULTI_HASH, MULTI)
    } else {
        (SINGLE_HASH, SINGLE)
    };
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let port = listener.local_addr().unwrap().port();
    tokio::spawn(async move {
        while let Ok((peer, _)) = listener.accept().await {
            tokio::spawn(seed(peer, info));
        }
    });
    let http = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = http.local_addr().unwrap();
    let app = axum::Router::new().route(
        "/announce",
        axum::routing::get(move || async move {
            [
                &b"d8:intervali60e5:peers6:\x7f\0\0\x01"[..],
                &port.to_be_bytes(),
                b"e",
            ]
            .concat()
        }),
    );
    tokio::spawn(async move { axum::serve(http, app).await.unwrap() });
    format!("MaGnEt:?xt=urn:btih:{hash}&tr=http://{addr}/announce")
}

async fn target(core: &IrisCore, input: &str) -> Value {
    let status = rpc(core, "source_pack.status", json!({})).await;
    let key = MediaKey {
        config_id: status["configId"].as_str().unwrap().into(),
        site_key: "sample".into(),
        item_id: "series-7".into(),
    };
    let (_, mut detail, _) = core
        .vod_detail(&key, None, CancellationToken::new())
        .await
        .unwrap();
    let line = &mut detail.lines[0];
    let episode = &mut line.episodes[0];
    episode.token = input.into();
    let target = json!({"mediaKey":key,"lineKey":line.key,"lineName":line.name,
        "episodeKey":episode.key,"episodeName":episode.name,"episodeToken":input,"title":"Test"});
    core.cache_vod_detail(key.config_id, detail, None).await;
    target
}

async fn select(core: &IrisCore, target: &Value) -> Value {
    timeout(
        Duration::from_secs(12),
        rpc(core, "playback.select", json!({"target":target})),
    )
    .await
    .unwrap()
}

// The native cache creates the hash directory on first write. Drop requests
// asynchronous cleanup, while explicit stop and clear still drain before return.
async fn wait_cache(path: &Path, present: bool) {
    timeout(Duration::from_secs(10), async {
        while path.exists() != present {
            tokio::time::sleep(Duration::from_millis(20)).await;
        }
    })
    .await
    .unwrap();
    assert_eq!(path.is_dir(), present);
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn magnet_stream_range_events_and_stop() {
    let dir = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(dir.path().into()).unwrap();
    let mut events = core.subscribe_events();
    let input = target(&core, &magnet(false).await).await;
    let data = select(&core, &input).await;
    let play = &data["playRequest"];
    assert_eq!(data["outcome"], "media");
    assert_eq!(play["delivery"], "LOOPBACK_PROXY");
    assert_eq!(play["mimeType"], "video/mp4");
    assert_eq!(play["formatHint"], "mp4");
    assert!(play["proxyTaskId"].is_string());
    let cache = dir.path().join("torrent").join(SINGLE_HASH);
    wait_cache(&cache, true).await;
    let mut req = HttpRequest::get(play["engineUri"].as_str().unwrap());
    req.headers.insert("Range".into(), "bytes=2-6".into());
    req.timeout = Some(Duration::from_secs(10));
    let response = ReqwestHttpFetcher::new().unwrap().send(req).await.unwrap();
    assert_eq!(response.status, 206);
    assert_eq!(response.body.as_ref(), b"cdefg");
    let stats = rpc(
        &core,
        "playback.proxy_stats",
        json!({"taskId":play["proxyTaskId"]}),
    )
    .await;
    assert_eq!(stats["downloadBytesPerSec"], stats["downloadSpeedBps"]);
    assert_eq!(stats["taskId"], format!("torrent:{SINGLE_HASH}"));
    assert_eq!(stats["requestId"], play["requestId"]);
    let event = timeout(Duration::from_secs(3), async {
        loop {
            let event: Value = serde_json::from_str(&events.recv().await.unwrap()).unwrap();
            if event["kind"] == "torrent_stats" && event["state"] == "streaming" {
                break event;
            }
        }
    })
    .await
    .unwrap();
    let decoded: iris_model::TorrentPlaybackStats = serde_json::from_value(event).unwrap();
    assert_eq!(decoded.task_id, stats["taskId"]);
    assert_eq!(decoded.request_id, play["requestId"].as_u64());
    assert_eq!(decoded.cache_limit_bytes, 2 * GIB);
    let live = rpc(&core, "torrent.set_cache_limit", json!({"limitBytes":GIB})).await;
    assert_eq!(live["active"], true);
    assert_eq!(live["limitBytes"], GIB);
    rpc(&core, "playback.stop", json!({"scene":"vod"})).await;
    assert!(!cache.exists());
    assert!(!core.torrent.engine.is_active());
    let data = select(&core, &input).await;
    assert_eq!(data["outcome"], "media");
    wait_cache(&cache, true).await;
    drop(core);
    wait_cache(&cache, false).await;
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn magnet_choice_switch_and_clear() {
    let dir = tempfile::tempdir().unwrap();
    let core = IrisCore::open_preview(dir.path().into()).unwrap();
    let mut input = target(&core, &magnet(true).await).await;
    let choices = select(&core, &input).await;
    assert_eq!(
        choices,
        json!({"outcome":"fileChoices","nextCursor":null,"files":[
        {"fileId":"1","name":"1.mp4","sizeBytes":5},{"fileId":"0","name":"2.mkv","sizeBytes":5}]})
    );
    for invalid in ["2", "not-an-index"] {
        input["fileId"] = json!(invalid);
        let params = json!({"target": input}).to_string();
        let error: Value =
            serde_json::from_str(&core.call_json("playback.select", &params).await).unwrap();
        assert_eq!(error["error"]["message"], "所选视频文件不存在，请重新选择");
        assert!(!core.torrent.engine.is_active());
    }
    input["fileId"] = json!("1");
    assert_eq!(select(&core, &input).await["outcome"], "media");
    let cache = dir.path().join("torrent").join(MULTI_HASH);
    wait_cache(&cache, true).await;
    let http = target(&core, "ep1").await;
    assert_eq!(select(&core, &http).await["outcome"], "media");
    assert!(!cache.exists());
    assert!(!core.torrent.engine.is_active());
    let mut input = target(&core, input["episodeToken"].as_str().unwrap()).await;
    input["fileId"] = json!("0");
    assert_eq!(
        select(&core, &input).await["playRequest"]["mimeType"],
        "video/x-matroska"
    );
    wait_cache(&cache, true).await;
    let clear = rpc(&core, "torrent.clear_cache", json!({})).await;
    assert_eq!(clear["usageBytes"], 0);
    assert!(!cache.exists());
    assert!(!core.torrent.engine.is_active());
}

#[tokio::test]
async fn recognizes_torrents_and_rejects_over_limit() {
    assert!(explicit_input("https://example.invalid/f.TORRENT?q=1", None).is_some());
    assert_eq!(
        explicit_input("MAGNET:?xt=abc", None).unwrap(),
        "magnet:?xt=abc"
    );
    assert!(explicit_input("https://example.invalid/f.mp4?t=.torrent", None).is_none());
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let url = format!("http://{}/download", listener.local_addr().unwrap());
    let app = axum::Router::new().route(
        "/download",
        axum::routing::get(|| async {
            (
                [("content-type", "application/x-bittorrent; charset=binary")],
                vec![1u8; 8 * 1024 * 1024 + 1],
            )
        }),
    );
    tokio::spawn(async move { axum::serve(listener, app).await.unwrap() });
    let dir = tempfile::tempdir().unwrap();
    let core = open(dir.path());
    let play = serde_json::from_value(json!({"url":url})).unwrap();
    let input = core
        .torrent_input(&play, &CancellationToken::new())
        .await
        .unwrap();
    let err = core
        .torrent
        .engine
        .resolve_files(&input, Some(1), CancellationToken::new())
        .await
        .unwrap_err();
    assert_eq!(
        crate::error_value(err)["message"],
        "种子文件超过 8 MiB，无法播放"
    );
}
