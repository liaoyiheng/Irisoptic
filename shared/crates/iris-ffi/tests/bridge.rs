use std::{
    io::{BufRead, BufReader, Write},
    net::TcpListener,
    sync::mpsc,
    thread,
    time::Duration,
};

use iris_ffi::{FfiError, FfiEventListener, FfiIrisCore, FfiMediaKey, FfiSecureStore};
use serde_json::{Value, json};

#[test]
fn preview_exports_rpc_and_search_callbacks() {
    let cache = tempfile::tempdir().unwrap();
    let ffi = FfiIrisCore::open_preview(cache.path().to_str().unwrap().into()).unwrap();
    let status = ffi.call_json("core.status".into(), "{}".into()).unwrap();
    assert_eq!(
        serde_json::from_str::<Value>(&status).unwrap()["data"]["activePackInstalled"],
        true
    );
    let missing = ffi.call_json(
        "playback.resume_history".into(),
        json!({"mediaKey":{"configId":"pack","siteKey":"site","itemId":"missing"}}).to_string(),
    ).unwrap();
    assert_eq!(serde_json::from_str::<Value>(&missing).unwrap()["error"]["code"], "HISTORY_NOT_FOUND");
    let (send, receive) = mpsc::channel();
    let id = ffi
        .start_source_search(
            r#"{"query":"样本剧","siteKeys":["sample"]}"#.into(),
            Box::new(Listener(send)),
        )
        .unwrap();
    assert_eq!(
        receive.recv_timeout(Duration::from_secs(5)).unwrap()["kind"],
        "search_site_finished"
    );
    assert_eq!(
        receive.recv_timeout(Duration::from_secs(5)).unwrap(),
        json!({"kind":"search_finished","requestId":id,"outcome":"completed"})
    );
    ffi.remove_watch_history(FfiMediaKey {
        config_id: "fixture".into(),
        site_key: "a".into(),
        item_id: "item".into(),
    })
    .unwrap();
    ffi.clear_watch_history().unwrap();
}

#[test]
fn exported_playback_capture_matches_checked_fixture() {
    let cache = tempfile::tempdir().unwrap();
    let ffi = FfiIrisCore::open_preview(cache.path().to_str().unwrap().into()).unwrap();
    let fixture = include_str!("../../../../docs/rebuild/fixtures/playback-contract.json");
    let capture: Value =
        serde_json::from_str(&ffi.playback_contract_replay(fixture.into()).unwrap()).unwrap();
    let fixture: Value = serde_json::from_str(fixture).unwrap();
    assert_eq!(capture["initial"], fixture["initial"]);
    let expected: Vec<_> = fixture["steps"]
        .as_array()
        .unwrap()
        .iter()
        .map(|step| json!({"state":step["expected"],"commits":step["commits"]}))
        .collect();
    assert_eq!(capture["steps"], json!(expected));
}

struct Listener(mpsc::Sender<Value>);

impl FfiEventListener for Listener {
    fn on_event(&self, event_json: String) {
        let _ = self.0.send(serde_json::from_str(&event_json).unwrap());
    }
}

#[test]
fn tmdb_shelves_from_one_mib_caller_stack() {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let api_base = format!("http://{}/3", listener.local_addr().unwrap());
    let server = thread::spawn(move || serve_movie_shelves(listener));
    thread::Builder::new()
        .stack_size(1024 * 1024)
        .spawn(move || {
            let cache = tempfile::tempdir().unwrap();
            let cache_path = cache.path().to_str().unwrap().to_owned();
            let preview = FfiIrisCore::open_preview(cache_path.clone()).unwrap();
            for method in ["catalog.tmdb_movie_shelves", "catalog.tmdb_tv_shelves"] {
                let shelves = rpc(&preview, method, json!({}));
                assert_eq!(shelves.as_array().unwrap().len(), 5);
            }
            drop(preview);

            let core = FfiIrisCore::open(String::new(), cache_path, Box::new(UnusedSecureStore))
                .unwrap();
            let config = rpc(
                &core,
                "catalog.set_tmdb_config",
                json!({"apiBase": api_base, "apiKey": "fixture-key"}),
            );
            assert_eq!(config["configured"], true);
            let shelves = rpc(&core, "catalog.tmdb_movie_shelves", json!({}));
            let shelves = shelves.as_array().unwrap();
            assert_eq!(shelves.len(), 5);
            for shelf in shelves {
                assert_eq!(shelf["items"][0]["title"], "Loopback film");
            }
        })
        .unwrap()
        .join()
        .unwrap();

    let mut paths = server.join().unwrap();
    paths.sort();
    assert_eq!(
        paths,
        [
            "/3/movie/now_playing",
            "/3/movie/popular",
            "/3/movie/top_rated",
            "/3/movie/upcoming",
            "/3/trending/movie/week",
        ]
    );
}

fn rpc(core: &FfiIrisCore, method: &str, params: Value) -> Value {
    let response = core.call_json(method.into(), params.to_string()).unwrap();
    let response: Value = serde_json::from_str(&response).unwrap();
    assert_eq!(response["ok"], true, "{method}: {response}");
    response["data"].clone()
}

fn serve_movie_shelves(listener: TcpListener) -> Vec<String> {
    let body = r#"{"page":1,"total_pages":1,"results":[{"id":42,"title":"Loopback film"}]}"#;
    listener
        .incoming()
        .take(5)
        .map(|stream| {
            let mut stream = stream.unwrap();
            stream.set_read_timeout(Some(Duration::from_secs(5))).unwrap();
            let mut reader = BufReader::new(&mut stream);
            let mut line = String::new();
            reader.read_line(&mut line).unwrap();
            let target = line.split_whitespace().nth(1).unwrap();
            let path = target.split('?').next().unwrap().to_owned();
            loop {
                line.clear();
                assert_ne!(reader.read_line(&mut line).unwrap(), 0);
                if line == "\r\n" {
                    break;
                }
            }
            write!(
                stream,
                "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}",
                body.len()
            )
            .unwrap();
            path
        })
        .collect()
}

// The in-memory constructor owns its secure store and never invokes this callback.
struct UnusedSecureStore;

impl FfiSecureStore for UnusedSecureStore {
    fn get(&self, _: String, _: String) -> Result<Option<String>, FfiError> {
        unreachable!()
    }

    fn set(&self, _: String, _: String, _: String) -> Result<(), FfiError> {
        unreachable!()
    }

    fn delete(&self, _: String, _: String) -> Result<(), FfiError> {
        unreachable!()
    }

    fn list_keys(&self, _: String) -> Result<Vec<String>, FfiError> {
        unreachable!()
    }
}
