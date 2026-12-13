use std::{
    fs,
    path::Path,
    sync::{
        Arc,
        atomic::{AtomicBool, Ordering},
    },
};

use iris_model::{HttpFetcher, HttpRequest, HttpResponse, IrisError, MemorySecureStore};
use iris_source_pack::fixture_pack::{FixturePack, SUBSCRIPTION};
use serde_json::{Value, json};

use crate::IrisCore;

const UPDATE_URL: &str = "https://updated.example.invalid/manifest.json";

#[tokio::test]
async fn rollback_reactivates_a_verified_previous_pack_and_survives_reopen() {
    let directory = tempfile::tempdir().unwrap();
    let secure = Arc::new(MemorySecureStore::default());
    let http = Arc::new(UpdatedFixture(AtomicBool::new(true)));
    let core = open(directory.path(), secure.clone(), http.clone());
    let first = rpc(
        &core,
        "source_pack.install_or_update",
        json!({"subscriptionUrl":SUBSCRIPTION}),
    )
    .await;
    assert_eq!(first["data"]["status"]["version"], "2026.12.1");
    assert_eq!(
        rpc(&core, "source_pack.rollback", json!({})).await["error"]["code"],
        "NOT_CONFIGURED"
    );
    let updated = rpc(
        &core,
        "source_pack.install_or_update",
        json!({"subscriptionUrl":UPDATE_URL}),
    )
    .await;
    assert_eq!(updated["data"]["status"]["version"], "2026.12.2");
    drop(core);
    let core = open(directory.path(), secure.clone(), http.clone());
    let restored = rpc(&core, "source_pack.rollback", json!({})).await;
    assert_eq!(restored["data"]["rolledBack"], true, "{restored}");
    assert_eq!(restored["data"]["status"], first["data"]["status"]);
    assert_eq!(
        rpc(&core, "source_pack.rollback", json!({})).await["error"]["code"],
        "NOT_CONFIGURED"
    );
    drop(core);
    let core = open(directory.path(), secure, http);
    assert_eq!(
        rpc(&core, "source_pack.status", json!({})).await["data"],
        first["data"]["status"]
    );
    assert_eq!(
        rpc(&core, "source_pack.list_sites", json!({})).await["data"]["sites"],
        first["data"]["status"]["sites"]
    );
}

#[tokio::test]
async fn saved_subscription_survives_reopen_and_checks_for_updates() {
    let directory = tempfile::tempdir().unwrap();
    let secure = Arc::new(MemorySecureStore::default());
    let http = Arc::new(UpdatedFixture::default());
    let core = open(directory.path(), secure.clone(), http.clone());
    let installed = rpc(
        &core,
        "source_pack.install_or_update",
        json!({"subscriptionUrl":"  https://UPDATED.example.invalid/manifest.json  "}),
    )
    .await;
    let status = &installed["data"]["status"];
    assert_eq!(status["subscriptionUrl"], UPDATE_URL);
    assert_eq!(status["canCheckUpdate"], true);
    assert_eq!(status["version"], "2026.12.1");
    drop(core);

    let core = open(directory.path(), secure, http.clone());
    assert_eq!(
        rpc(&core, "source_pack.status", json!({})).await["data"],
        *status
    );
    let unchanged = rpc(&core, "source_pack.check_update", json!({})).await;
    assert_eq!(unchanged["data"]["unchanged304"], true);
    assert_eq!(unchanged["data"]["updated"], false);
    assert_eq!(unchanged["data"]["status"], *status);

    http.0.store(true, Ordering::Relaxed);
    let updated = rpc(&core, "source_pack.check_update", json!({})).await;
    assert_eq!(updated["data"]["unchanged304"], false);
    assert_eq!(updated["data"]["updated"], true);
    assert_eq!(updated["data"]["status"]["version"], "2026.12.2");
    assert_eq!(updated["data"]["status"]["subscriptionUrl"], UPDATE_URL);
    assert_eq!(
        rpc(&core, "source_pack.status", json!({})).await["data"],
        updated["data"]["status"]
    );

    let restored = rpc(&core, "source_pack.rollback", json!({})).await;
    assert_eq!(restored["data"]["status"], *status);
}

#[tokio::test]
async fn fixture_has_no_subscription_available_for_update() {
    let directory = tempfile::tempdir().unwrap();
    let core = open(
        directory.path(),
        Arc::default(),
        Arc::new(UpdatedFixture::default()),
    );
    assert_eq!(
        rpc(&core, "source_pack.status", json!({})).await["data"],
        json!({"installed":false,"siteCount":0,"sites":[],"subscriptionUrl":null,"canCheckUpdate":false})
    );
    assert_eq!(
        rpc(&core, "source_pack.check_update", json!({})).await["error"]["code"],
        "NOT_CONFIGURED"
    );
    let fixture = rpc(&core, "source_pack.install_fixture", json!({})).await;
    let status = &fixture["data"]["status"];
    assert_eq!(status["canCheckUpdate"], false);
    assert_eq!(status.get("subscriptionUrl"), Some(&Value::Null));
    let check = rpc(
        &core,
        "source_pack.check_update",
        json!({"subscriptionUrl":UPDATE_URL}),
    )
    .await;
    assert_eq!(check["error"]["code"], "NOT_CONFIGURED");
    assert_eq!(
        check["error"]["message"],
        "当前源包未记录订阅地址，请先输入一次订阅地址"
    );
    let install = rpc(
        &core,
        "source_pack.install_or_update",
        json!({"subscriptionUrl":"  "}),
    )
    .await;
    assert_eq!(install["error"]["code"], "INVALID_INPUT");
    assert_eq!(install["error"]["message"], "请输入源包订阅地址");
}

#[tokio::test]
async fn legacy_record_remembers_the_subscription_on_304() {
    let directory = tempfile::tempdir().unwrap();
    let secure = Arc::new(MemorySecureStore::default());
    let http = Arc::new(UpdatedFixture::default());
    let core = open(directory.path(), secure.clone(), http.clone());
    let params = json!({"subscriptionUrl":UPDATE_URL});
    let installed = rpc(&core, "source_pack.install_or_update", params.clone()).await;
    assert_eq!(installed["data"]["status"]["subscriptionUrl"], UPDATE_URL);
    drop(core);

    let path = directory.path().join("cache/source-packs/active.json");
    let mut record: Value = serde_json::from_slice(&fs::read(&path).unwrap()).unwrap();
    assert_eq!(
        record.as_object_mut().unwrap().remove("subscription_url"),
        Some(json!(UPDATE_URL))
    );
    fs::write(&path, serde_json::to_vec(&record).unwrap()).unwrap();

    let core = open(directory.path(), secure.clone(), http.clone());
    let legacy = rpc(&core, "source_pack.status", json!({})).await;
    assert_eq!(legacy["data"]["installed"], true);
    assert_eq!(legacy["data"]["canCheckUpdate"], false);
    assert_eq!(legacy["data"].get("subscriptionUrl"), Some(&Value::Null));
    let remembered = rpc(&core, "source_pack.install_or_update", params).await;
    assert_eq!(remembered["data"]["unchanged304"], true);
    assert_eq!(remembered["data"]["status"], installed["data"]["status"]);
    assert_eq!(
        rpc(&core, "source_pack.status", json!({})).await["data"],
        installed["data"]["status"]
    );
    drop(core);

    let core = open(directory.path(), secure, http);
    assert_eq!(
        rpc(&core, "source_pack.status", json!({})).await["data"],
        installed["data"]["status"]
    );
    let fallback = rpc(&core, "source_pack.install_or_update", json!({})).await;
    assert_eq!(fallback["data"]["unchanged304"], true);
    assert_eq!(fallback["data"]["status"], installed["data"]["status"]);
}

async fn rpc(core: &IrisCore, method: &str, params: Value) -> Value {
    serde_json::from_str(&core.call_json(method, &params.to_string()).await).unwrap()
}

fn open(directory: &Path, secure: Arc<MemorySecureStore>, http: Arc<UpdatedFixture>) -> IrisCore {
    IrisCore::open(
        &directory.join("core.sqlite"),
        directory.join("cache"),
        secure,
        http,
    )
    .unwrap()
}

#[derive(Default)]
struct UpdatedFixture(AtomicBool);

#[async_trait::async_trait]
impl HttpFetcher for UpdatedFixture {
    async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
        let url = request.resolved_url()?;
        let fixture = FixturePack::default();
        let bytes = match url.path() {
            "/manifest.json" => {
                let mut manifest = fixture.manifest;
                if self.0.load(Ordering::Relaxed) {
                    manifest.version = "2026.12.2".into();
                }
                let etag = format!("\"{}\"", manifest.version);
                if request.headers.get("If-None-Match") == Some(&etag) {
                    return Ok(HttpResponse::new(304, Vec::new()));
                }
                let mut response = HttpResponse::new(200, serde_json::to_vec(&manifest).unwrap());
                response.headers.insert("etag", etag.parse().unwrap());
                return Ok(response);
            }
            "/2026.12.1/bundle.js" => fixture.bundle,
            "/2026.12.1/sites.json" => fixture.sites,
            _ => return Ok(HttpResponse::new(404, Vec::new())),
        };
        Ok(HttpResponse::new(200, bytes))
    }
}
