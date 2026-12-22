use super::*;
use axum::{
    Router,
    http::{HeaderMap, StatusCode},
    routing::get,
};
use iris_model::{HttpFetcher, MemorySecureStore};
use iris_net::{MockHttpFetcher, ReqwestHttpFetcher};
use iris_pan::{PanCredentials, PanDriver, PanEngine, PanTempCopyManager, driver::*};
use std::{
    fs,
    sync::atomic::{AtomicUsize, Ordering},
};

struct Driver {
    base: String,
    calls: AtomicUsize,
}

#[async_trait::async_trait]
impl PanDriver for Driver {
    fn id(&self) -> &'static str {
        "quark"
    }
    fn requires_auth_for_list(&self) -> bool {
        false
    }

    async fn verify_creds(&self, _: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError> {
        unreachable!()
    }

    async fn expand_share(
        &self,
        _: &PanContext<'_>,
        _: &PanShareRef,
        _: Option<&str>,
    ) -> Result<PanShareListOutcome, PanError> {
        Ok(PanShareListOutcome {
            files: vec![PanShareFile {
                fid: "42".into(),
                name: "movie.mp4".into(),
                is_dir: false,
                size: 10,
                fid_token: None,
                pdir_fid: None,
                extra: Default::default(),
            }],
            next_cursor: None,
            updated_creds: None,
        })
    }

    async fn resolve_file(
        &self,
        _: &PanContext<'_>,
        token: &PanEpisodeToken,
    ) -> Result<PanPlayResolved, PanError> {
        assert_eq!(token.fid.as_deref(), Some("42"));
        let version = self.calls.fetch_add(1, Ordering::SeqCst);
        Ok(PanPlayResolved {
            pan: "quark".into(),
            updated_creds: None,
            streams: vec![PanResolvedStream {
                quality: "original".into(),
                label: "HD".into(),
                url: format!("{}/{version}", self.base),
                headers: vec![HeaderEntry {
                    name: "X-Version".into(),
                    value: version.to_string(),
                }],
                format: Some("mp4".into()),
                adaptive: false,
                needs_proxy: true,
                ttl_seconds: 60,
            }],
        })
    }
}

const BUNDLE: &str = r#"let sites;
globalThis.__IRIS_SOURCES__={
 init(raw){sites=JSON.parse(raw).sites}, getSites(){return sites}, search(){return {list:[]}},
 detail(site,ids){
   if(ids[0]==="gone")return {error_code:"SHARE_INVALID",message:"share invalid"};
   return {list:[{vod_id:ids[0],vod_name:"title",vod_play_from:"line",vod_play_url:"ep$https://pan.quark.cn/s/fixture-share"}]}
 },
 play(){throw Error("use native share resolver")}
};"#;

async fn install(dir: &std::path::Path, driver: Arc<Driver>) -> IrisCore {
    let secrets = Arc::new(MemorySecureStore::default());
    let http = Arc::new(MockHttpFetcher::new());
    let mut core =
        IrisCore::open_in_memory(dir.join("cache"), secrets.clone(), http.clone()).unwrap();
    core.pan.engine = PanEngine::with_drivers(
        http,
        PanCredentials::new(secrets),
        PanTempCopyManager::default(),
        vec![driver],
    );
    let mut fixture = iris_source_pack::fixture_pack::FixturePack::default();
    let root = dir.join("fixture");
    let version = root.join("2026.12.1");
    fs::create_dir_all(&version).unwrap();
    fixture.manifest.bundle.sha256 =
        "7a05fc1090898e512ea33e5029a2760514ccb54b71e5b2b0e1f53db8c7d4314d".into();
    fixture.manifest.bundle.size = BUNDLE.len() as u64;
    fs::write(version.join("bundle.js"), BUNDLE).unwrap();
    fs::write(version.join("sites.json"), fixture.sites).unwrap();
    fs::write(
        root.join("manifest.json"),
        serde_json::to_vec(&fixture.manifest).unwrap(),
    )
    .unwrap();
    core.dispatch(
        "sources.import_local",
        &json!({"path":root,"activate":true}),
    )
    .await
    .unwrap();
    core
}

#[tokio::test]
async fn expired_file_returns_choices_and_matching_file_renews_same_range_once() {
    let dir = tempfile::tempdir().unwrap();
    let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
    let driver = Arc::new(Driver {
        base: format!("http://{}", listener.local_addr().unwrap()),
        calls: AtomicUsize::new(0),
    });
    let app = Router::new()
        .route("/0", get(|| async { StatusCode::FORBIDDEN }))
        .route(
            "/1",
            get(|headers: HeaderMap| async move {
                assert_eq!(headers["x-version"], "1");
                assert_eq!(headers["range"], "bytes=4-9");
                (
                    StatusCode::PARTIAL_CONTENT,
                    [
                        ("content-type", "video/mp4"),
                        ("content-range", "bytes 4-9/10"),
                    ],
                    "456789",
                )
            }),
        );
    let server = tokio::spawn(async move { axum::serve(listener, app).await.unwrap() });
    let core = install(dir.path(), driver.clone()).await;
    let mut row = history(&core, "sample").await;
    row.file_id = Some("removed".into());
    seed(&core, &row);
    let reply = rpc(&core, &row.media_key).await;
    assert_eq!(reply["data"]["outcome"], "fileChoices", "{reply}");
    assert_eq!(reply["data"]["playback"]["files"][0]["fileId"], "42");
    row.file_id = Some("42".into());
    seed(&core, &row);
    let reply = rpc(&core, &row.media_key).await;
    assert_eq!(reply["data"]["outcome"], "media", "{reply}");
    let play = &reply["data"]["playback"]["playRequest"];
    assert!(play["proxyTaskId"].is_string());
    assert_eq!(
        play["requestId"],
        reply["data"]["playback"]["state"]["requestId"]
    );
    let mut req = HttpRequest::get(play["engineUri"].as_str().unwrap());
    req.headers.insert("Range".into(), "bytes=4-9".into());
    let response = ReqwestHttpFetcher::new().unwrap().send(req).await.unwrap();
    assert_eq!(response.status, 206);
    assert_eq!(response.body.as_ref(), b"456789");
    assert_eq!(driver.calls.load(Ordering::SeqCst), 2);
    row.media_key.item_id = "gone".into();
    seed(&core, &row);
    assert_eq!(
        rpc(&core, &row.media_key).await["error"]["code"],
        "SHARE_INVALID"
    );
    server.abort();
}
