use super::*;
use iris_model::{MediaFormatHint, MemorySecureStore, ProxyStreamKind, ProxyStreamSpec};
use iris_net::MockHttpFetcher;
use std::{fs, net::Ipv4Addr};
use tokio::sync::{Notify, mpsc};

mod network;
mod races;

// The page credential is generated at runtime. It is never media input.
const BUNDLE: &str = r#"let sites;
globalThis.__IRIS_SOURCES__={
 init(raw){sites=JSON.parse(raw).sites}, getSites(){return sites}, search(){return {list:[]}},
 detail(site,ids){return {list:[{vod_id:ids[0],vod_name:"fixture",
   vod_play_from:"main$$$other$$$direct",vod_play_url:"ep$a$$$ep$b$$$ep$c"}]}},
 play(site,flag,token){
   const url=["https:","","fixture.invalid",token].join("/");
   if(token==="c")return {parse:0,url,format:"mp4"};
   return {parse:1,url,header:{Authorization:String(Math.random())},needsProxy:token==="b"};
 }
};"#;

async fn rpc(core: &IrisCore, method: &str, params: Value) -> Value {
    serde_json::from_str(&core.call_json(method, &params.to_string()).await).unwrap()
}

async fn data(core: &IrisCore, method: &str, params: Value) -> Value {
    let mut response = rpc(core, method, params).await;
    assert!(response["ok"] == true, "fixture method failed");
    response["data"].take()
}

struct Fixture {
    core: IrisCore,
    key: MediaKey,
    lines: Value,
    _dir: tempfile::TempDir,
}

impl Fixture {
    async fn new() -> Self {
        let dir = tempfile::tempdir().unwrap();
        let core = IrisCore::open_in_memory(
            dir.path().join("cache"),
            Arc::new(MemorySecureStore::default()),
            Arc::new(MockHttpFetcher::new()),
        )
        .unwrap();
        let mut pack = iris_source_pack::fixture_pack::FixturePack::default();
        let root = dir.path().join("fixture");
        let version = root.join("2026.12.1");
        fs::create_dir_all(&version).unwrap();
        let bundle = BUNDLE.replace("\r\n", "\n");
        pack.manifest.bundle.sha256 =
            "a5de50362a6858868988a10cb1668e9648cb194689361d5098e4b75875794750".into();
        pack.manifest.bundle.size = bundle.len() as u64;
        fs::write(version.join("bundle.js"), bundle).unwrap();
        fs::write(version.join("sites.json"), pack.sites).unwrap();
        fs::write(
            root.join("manifest.json"),
            serde_json::to_vec(&pack.manifest).unwrap(),
        )
        .unwrap();
        let imported = data(
            &core,
            "sources.import_local",
            json!({"path":root,"activate":true}),
        )
        .await;
        let key: MediaKey = serde_json::from_value(json!({"configId":imported["pack"]["configId"],
            "siteKey":"sample","itemId":"fixture"}))
        .unwrap();
        let detail = data(&core, "source_pack.site_detail", json!({"mediaKey":key})).await;
        let lines = detail["detail"]["lines"].clone();
        Self {
            core,
            key,
            lines,
            _dir: dir,
        }
    }

    async fn select(&self, index: usize) -> Value {
        let line = &self.lines[index];
        let ep = &line["episodes"][0];
        let result = data(
            &self.core,
            "playback.select",
            json!({"target":{
                "mediaKey":self.key,"lineKey":line["key"],"lineName":line["name"],
                "episodeKey":ep["key"],"episodeToken":ep["token"],"episodeName":ep["name"],
                "title":"fixture","startPositionMs":4321
            }}),
        )
        .await;
        if index < 2 {
            assert!(result["needsSniff"] == true && result["needsProxy"] == (index == 1));
            assert!(result["state"]["requestId"].is_u64() && result["loadToken"].is_string());
            assert!(result.get("playRequest").is_none());
        }
        result
    }

    async fn switch(&self) -> Value {
        let line = &self.lines[1];
        let ep = &line["episodes"][0];
        let value = data(
            &self.core,
            "playback.line_switch",
            json!({
                "targetLineKey":line["key"],"targetLineName":line["name"],
                "targetEpisodes":[{"episodeKey":ep["key"],"name":ep["name"]}],
                "currentPositionMs":4321,"seekWindow":null
            }),
        )
        .await;
        assert!(value["needsSniff"] == true);
        value
    }

    async fn stop(&self, pending: &Value) {
        data(
            &self.core,
            "playback.stop",
            json!({"scene":"vod","requestId":pending["state"]["requestId"]}),
        )
        .await;
    }

    fn no_history(&self) {
        assert!(
            self.core
                .store
                .get_watch_history(&self.key)
                .unwrap()
                .is_none()
        );
    }

    async fn event(&self, pending: &Value, kind: &str) -> usize {
        let value = data(
            &self.core,
            "playback.engine_event",
            json!({"type":kind,
              "requestId":pending["state"]["requestId"],"loadToken":pending["loadToken"]
            }),
        )
        .await;
        value["commits"].as_array().unwrap().len()
    }

    async fn active(&self, response: &Value, expected: bool) {
        let request = &response["data"]["playRequest"];
        let task = request["proxyTaskId"].as_str().unwrap();
        assert_eq!(
            self.core.proxy.get_stream_stats(task).await.is_ok(),
            expected
        );
        let found = self
            .core
            .proxy
            .lookup_loopback_task_id(request["engineUri"].as_str().unwrap());
        assert_eq!(found.as_deref() == Some(task), expected);
    }
}

struct Gate {
    tasks: mpsc::UnboundedSender<String>,
    resume: Arc<Notify>,
}

tokio::task_local! { static GATE: Gate; }

pub(super) async fn after_register(request: &PlayRequest) {
    if let Some(id) = &request.proxy_task_id
        && let Ok(resume) = GATE.try_with(|g| {
            g.tasks.send(id.clone()).unwrap();
            g.resume.clone()
        })
    {
        resume.notified().await;
    }
}

fn case(id: &str) -> Value {
    let fixture: Value = serde_json::from_str(include_str!("sniff-v1.json")).unwrap();
    assert_eq!(fixture["cases"].as_array().unwrap().len(), 11);
    fixture["cases"]
        .as_array()
        .unwrap()
        .iter()
        .find(|v| v["id"] == id)
        .unwrap()
        .clone()
}

fn params(id: &str, pending: &Value) -> Value {
    let mut input = case(id)["params"].take();
    input["requestId"] = pending["state"]["requestId"].clone();
    input["loadToken"] = pending["loadToken"].clone();
    if input["outcome"] == "success" {
        let path = if input["format"] == "hls" {
            "manifest"
        } else {
            "movie.mp4"
        };
        input["url"] = json!(format!("http://{}/{path}", Ipv4Addr::LOCALHOST));
        if input["headers"].is_string() {
            input["headers"] = json!({"Cookie":uuid::Uuid::new_v4().to_string()});
        }
    }
    input
}

fn matches_expected(expected: &Value, actual: &Value, input: &Value) -> bool {
    match expected {
        Value::Object(map) => map
            .iter()
            .all(|(k, v)| actual.get(k).is_some_and(|a| matches_expected(v, a, input))),
        Value::String(s) if s == "<R:u64>" => actual == &input["requestId"],
        Value::String(s) if s == "<L:string>" => actual == &input["loadToken"],
        Value::String(s) if s == "<returned-uri>" || s == "<nonempty>" => {
            actual.as_str().is_some_and(|v| !v.is_empty())
        }
        Value::String(s) if s == "<existing-redacted-error>" => {
            actual["code"].is_string()
                && actual["message"].as_str().is_some_and(|v| {
                    !v.contains("://") && !v.contains(input["loadToken"].as_str().unwrap())
                })
        }
        _ => expected == actual,
    }
}

async fn check(core: &IrisCore, id: &str, input: Value) -> Value {
    let expected = case(id);
    let result = rpc(core, "playback.sniff_result", input.clone()).await;
    assert!(
        matches_expected(&expected["expected"], &result, &input),
        "contract case {id}"
    );
    if let Some(absent) = expected["absent"].as_array() {
        for field in absent {
            assert!(
                result
                    .pointer(&format!("/{}", field.as_str().unwrap().replace('.', "/")))
                    .is_none()
            );
        }
    }
    if result["data"]["outcome"] == "media" {
        let play = &result["data"]["playRequest"];
        assert!(play["engineHeaders"] == json!({}));
        assert!(play["state"].is_null());
    }
    result
}

#[tokio::test]
async fn h1_resolved_before_sniff_and_first_frame_once() {
    let f = Fixture::new().await;
    let pending = f.select(0).await;
    f.event(&pending, "resolved").await;
    assert_eq!(f.event(&pending, "firstFrame").await, 0);
    f.no_history();
    let reply = check(&f.core, "H1", params("H1", &pending)).await;
    assert!(reply["data"]["playRequest"]["startPositionMs"] == 4321);
    f.active(&reply, true).await;
    f.no_history();
    f.event(&pending, "resolved").await;
    assert_eq!(f.event(&pending, "firstFrame").await, 1);
    assert_eq!(f.event(&pending, "firstFrame").await, 0);
    assert!(f.core.store.get_watch_history(&f.key).unwrap().is_some());
    f.stop(&pending).await;
    f.active(&reply, false).await;
}

#[tokio::test]
async fn m1_m2_and_adjacent_direct() {
    let f = Fixture::new().await;
    let first = f.select(0).await;
    let input = params("M1", &first);
    let result = check(&f.core, "M1", input.clone()).await;
    let play = &result["data"]["playRequest"];
    assert!(play["engineUri"] == input["url"] && play["proxyTaskId"].is_null());
    assert!(play["startPositionMs"] == 4321);
    let pending = f.select(1).await;
    let forced = check(&f.core, "M2", params("M2", &pending)).await;
    f.active(&forced, true).await;
    let direct = f.select(2).await;
    assert!(direct["outcome"] == "media" && direct["playRequest"]["delivery"] == "direct");
    f.active(&forced, false).await;
    check(&f.core, "C2", params("C2", &direct)).await;
    f.no_history();
}

#[tokio::test]
async fn s1_s2_switch_and_wrong_token() {
    let f = Fixture::new().await;
    let old = f.select(0).await;
    let new = f.switch().await;
    check(&f.core, "S1", params("S1", &old)).await;
    for terminal in ["F1", "C1"] {
        check(&f.core, "S1", params(terminal, &old)).await;
    }
    let mut mixed = params("S2", &new);
    mixed["loadToken"] = old["loadToken"].clone();
    check(&f.core, "S2", mixed).await;
    let mut stale_key = params("F1", &new);
    stale_key["requestId"] = old["state"]["requestId"].clone();
    check(&f.core, "S2", stale_key).await;
    let winner = check(&f.core, "M2", params("M2", &new)).await;
    f.active(&winner, true).await;
    assert_eq!(f.event(&old, "firstFrame").await, 0);
    f.no_history();
    f.stop(&new).await;
    f.active(&winner, false).await;
}

#[tokio::test]
async fn f1_c1_c2_terminals_and_retry() {
    let f = Fixture::new().await;
    for id in ["F1", "C1", "stop"] {
        let pending = f.select(0).await;
        if id == "stop" {
            f.stop(&pending).await;
        } else {
            check(&f.core, id, params(id, &pending)).await;
        }
        assert!(f.core.vod.lock().await.attempt.is_none());
        check(&f.core, "C2", params("C2", &pending)).await;
        f.event(&pending, "resolved").await;
        assert_eq!(f.event(&pending, "firstFrame").await, 0);
        if id == "F1" {
            let next = data(&f.core, "playback.retry", json!({})).await;
            assert!(next["needsSniff"] == true && next["loadToken"] != pending["loadToken"]);
            check(&f.core, "C2", params("C2", &pending)).await;
        }
        f.no_history();
    }
}
