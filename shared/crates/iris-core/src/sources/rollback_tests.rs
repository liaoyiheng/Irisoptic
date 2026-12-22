use std::{
    fs,
    path::Path,
    sync::{
        Arc,
        atomic::{AtomicBool, Ordering},
    },
};

use iris_model::{
    CancellationToken, ErrorCode, HttpFetcher, HttpRequest, HttpResponse, IrisError, MediaKey, MemorySecureStore,
    PageResult, SearchCard, SourceFavoriteRecord, SourceSite, VodAttemptTarget, VodCheckpoint, VodCommitStarted, VodPackIdentity,
};
use iris_source_pack::fixture_pack::{FixturePack, SUBSCRIPTION};
use serde_json::{Value, json};

use crate::IrisCore;

const UPDATE_URL: &str = "https://updated.example.invalid/manifest.json";

#[tokio::test]
async fn rollback_reactivates_a_verified_previous_pack_and_survives_reopen() {
    let directory = tempfile::tempdir().unwrap();
    let secure = Arc::new(MemorySecureStore::default());
    let http = Arc::new(UpdatedFixture::default());
    http.0.store(true, Ordering::Relaxed);
    let core = open(directory.path(), secure.clone(), http.clone());
    let first = subscribe(&core, SUBSCRIPTION).await;
    assert_eq!(first["data"]["status"]["version"], "2026.12.1");
    assert_eq!(
        rpc(&core, "source_pack.rollback", json!({})).await["error"]["code"],
        "NOT_CONFIGURED"
    );
    let updated = subscribe(&core, UPDATE_URL).await;
    assert_eq!(updated["data"]["status"]["version"], "2026.12.2");
    drop(core);
    let core = open(directory.path(), secure.clone(), http.clone());
    let restored = rpc(&core, "source_pack.rollback", json!({})).await;
    assert_eq!(restored["data"]["rolledBack"], true, "{restored}");
    assert_eq!(restored["data"]["status"], first["data"]["status"]);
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
    let listed = rpc(&core, "sources.list_packs", json!({})).await;
    assert_eq!(listed["data"]["packs"][0]["version"], "2026.12.1");
}

#[tokio::test]
async fn saved_subscription_survives_reopen_and_checks_for_updates() {
    let directory = tempfile::tempdir().unwrap();
    let secure = Arc::new(MemorySecureStore::default());
    let http = Arc::new(UpdatedFixture::default());
    let core = open(directory.path(), secure.clone(), http.clone());
    let installed = subscribe(&core, "  https://UPDATED.example.invalid/manifest.json  ").await;
    let status = &installed["data"]["status"];
    let stored_id = core.store.find_vod_pack_config_id("community.example").unwrap().unwrap();
    assert_eq!(status["configId"], stored_id);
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
    let install = subscribe(&core, "  ").await;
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

    let path = directory.path().join("source-packs/active.json");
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

#[tokio::test]
async fn sources_import_local_activates_only_verified_pack_and_failed_switch_preserves_active() {
    let directory = tempfile::tempdir().unwrap();
    let core = open(directory.path(), Arc::default(), Arc::new(UpdatedFixture::default()));
    let package_dir = write_local_fixture(directory.path());
    let imported = rpc(&core, "sources.import_local", json!({"path":package_dir.to_string_lossy(),"activate":true})).await;
    assert_eq!(imported["data"]["active"], true, "{imported}");
    let stored_id = core.store.find_vod_pack_config_id("community.example").unwrap().unwrap();
    assert_eq!(imported["data"]["pack"]["configId"], stored_id);
    let status = rpc(&core, "source_pack.status", json!({})).await["data"].clone();
    let skipped = rpc(&core, "sources.check_updates", json!({"packId":"community.example","autoApply":false})).await;
    assert_eq!(skipped["data"]["results"][0]["status"]["state"], "skippedLocal", "{skipped}");
    let failed = rpc(&core, "sources.switch_pack", json!({"packId":"missing.pack"})).await;
    assert_eq!(failed["ok"], false);
    assert_eq!(rpc(&core, "source_pack.status", json!({})).await["data"], status);

    let invalid_dir = directory.path().join("invalid-pack");
    fs::create_dir_all(&invalid_dir).unwrap();
    fs::write(invalid_dir.join("manifest.json"), b"{}").unwrap();
    let invalid = rpc(&core, "sources.import_local", json!({"path":invalid_dir.to_string_lossy(),"activate":true})).await;
    assert_eq!(invalid["ok"], false);
    assert_eq!(rpc(&core, "source_pack.status", json!({})).await["data"], status);
}

#[tokio::test]
async fn sources_management_checks_etag_without_applying_and_search_only_uses_title_fields() {
    let directory = tempfile::tempdir().unwrap();
    let core = open(
        directory.path(),
        Arc::default(),
        Arc::new(UpdatedFixture::default()),
    );
    let installed = rpc(&core, "source_pack.install_fixture", json!({})).await;
    assert_eq!(installed["data"]["status"]["installed"], true, "{installed}");

    let listed = rpc(&core, "sources.list_packs", json!({})).await;
    assert_eq!(listed["data"]["packs"][0]["packId"], "community.example");
    let checked = rpc(&core, "sources.check_updates", json!({"autoApply":false})).await;
    assert_eq!(checked["data"]["results"][0]["status"]["state"], "upToDate", "{checked}");
    assert_eq!(checked["data"]["results"][0]["status"]["notModified"], true);
    assert_eq!(rpc(&core, "source_pack.status", json!({})).await["data"]["version"], "2026.12.1");

    let search = rpc(&core, "sources.search", json!({
        "query":"样本剧",
        "siteKeys":["sample"],
        "seasonNumber":4,
        "episodeNumber":8,
        "episodeTitle":"不要传给源包",
        "catalogId":"tmdb:movie:1"
    })).await;
    assert_eq!(search["ok"], true, "{search}");
    assert_eq!(search["data"]["rawQuery"], "样本剧");
    assert!(search["data"].get("seasonNumber").is_none());
    assert!(search["data"].get("episodeTitle").is_none());
}

#[tokio::test]
async fn check_updates_reports_newer_manifest_and_only_applies_verified_artifacts() {
    let directory = tempfile::tempdir().unwrap();
    let http = Arc::new(UpdatedFixture::default());
    let core = open(directory.path(), Arc::default(), http.clone());
    let installed = rpc(&core, "source_pack.install_or_update", json!({"subscriptionUrl":UPDATE_URL})).await;
    assert_eq!(installed["data"]["status"]["version"], "2026.12.1");
    http.0.store(true, Ordering::Relaxed);
    let check = rpc(&core, "sources.check_updates", json!({"packId":"community.example"})).await;
    assert_eq!(check["data"]["results"][0]["status"], json!({"state":"updateAvailable","version":"2026.12.2"}));
    assert_eq!(rpc(&core, "source_pack.status", json!({})).await["data"]["version"], "2026.12.1");
    let manifest_dir = directory.path().join("source-packs/packs/community.example/2026.12.2");
    assert!(!manifest_dir.exists());
    http.1.store(true, Ordering::Relaxed);
    let rejected = rpc(&core, "sources.check_updates", json!({"autoApply":true})).await;
    assert_eq!(rejected["data"]["results"][0]["status"]["state"], "failed", "{rejected}");
    assert_eq!(rpc(&core, "source_pack.status", json!({})).await["data"]["version"], "2026.12.1");
    http.1.store(false, Ordering::Relaxed);
    let applied = rpc(&core, "sources.check_updates", json!({"autoApply":true})).await;
    assert_eq!(applied["data"]["results"][0]["status"]["state"], "updated", "{applied}");
    assert_eq!(rpc(&core, "source_pack.status", json!({})).await["data"]["version"], "2026.12.2");
}

#[tokio::test]
async fn sources_switch_and_remove_return_managed_pack_state() {
    let directory = tempfile::tempdir().unwrap();
    let core = open(directory.path(), Arc::default(), Arc::new(UpdatedFixture::default()));
    rpc(&core, "source_pack.install_fixture", json!({})).await;
    let switched = rpc(&core, "sources.switch_pack", json!({"packId":"community.example"})).await;
    assert_eq!(switched["data"]["switched"], true, "{switched}");
    let removed = rpc(&core, "sources.remove_pack", json!({"packId":"community.example"})).await;
    assert_eq!(removed["data"]["removed"], true, "{removed}");
    assert!(rpc(&core, "sources.list_packs", json!({})).await["data"]["packs"].as_array().unwrap().is_empty());
}

#[derive(Default)]
struct RetryAdapter(AtomicBool);

#[async_trait::async_trait]
impl iris_source_pack::SearchAdapter for RetryAdapter {
    async fn search_site(
        &self,
        site: &SourceSite,
        query: &str,
        page: u32,
        _: bool,
        cancel: CancellationToken,
    ) -> Result<PageResult<SearchCard>, IrisError> {
        if site.key == "slow" {
            cancel.cancelled().await;
            return Err(IrisError::invalid_input("cancelled"));
        }
        if !self.0.swap(true, Ordering::Relaxed) {
            return Err(IrisError::invalid_input("first attempt"));
        }
        Ok(PageResult {
            page,
            page_count: Some(1),
            next_cursor: None,
            items: vec![SearchCard {
                vod_pic_landscape: None,
                vod_pic_hd: None,
                media_key: MediaKey {
                    config_id: "config".into(),
                    site_key: site.key.clone(),
                    item_id: "item".into(),
                },
                title: query.into(),
                poster_url: None,
                year: None,
                remarks: None,
                site_name: None,
                pack_name: None,
            }],
        })
    }
}

#[tokio::test]
async fn active_retry_streams_ranked_site_on_original_request() {
    let directory = tempfile::tempdir().unwrap();
    let core = open(directory.path(), Arc::default(), Arc::default());
    let sites = ["fast", "slow"].map(|key| {
        serde_json::from_value::<SourceSite>(json!({
            "key":key,"name":key,"searchable":true,"irisMeta":{"group":"Drama"}
        })).unwrap()
    });
    let mut events = core.events.subscribe();
    let handle = core.packs.search.submit_with_adapter(
        VodPackIdentity {
            config_id: "config".into(),
            pack_id: "pack".into(),
            subscription_fingerprint: vec![0; 32],
            pack_name: "Pack".into(),
        },
        &sites,
        Arc::new(RetryAdapter::default()),
        "样本剧".into(),
        false,
    );
    let id = handle.request_id();
    let cancel = CancellationToken::new();
    *core.packs.active_search.lock() = Some((id, cancel.clone()));
    core.spawn_search(handle, cancel.clone());
    let mut next = async || {
        let raw = tokio::time::timeout(std::time::Duration::from_secs(2), events.recv())
            .await.unwrap().unwrap();
        serde_json::from_str::<Value>(&raw).unwrap()
    };
    assert_eq!(next().await["event"]["status"]["status"], "failed");
    let params = json!({"requestId":id,"siteKey":"fast"});
    let reply = rpc(&core, "sources.retry_site", params).await;
    assert_eq!(reply["data"]["scheduled"], true, "{reply}");
    let message = next().await;
    cancel.cancel();
    assert_eq!(message["kind"], "search_site_finished");
    assert_eq!(message["requestId"], id);
    let site = &message["event"];
    assert_eq!(site["siteGroup"], "Drama");
    assert_eq!(site["bestTier"], 0);
    assert_eq!(site["items"][0]["titleTier"], 0);
    assert_eq!(site["items"][0]["title"], "样本剧");
}

async fn rpc(core: &IrisCore, method: &str, params: Value) -> Value {
    serde_json::from_str(&core.call_json(method, &params.to_string()).await).unwrap()
}

async fn subscribe(core: &IrisCore, url: &str) -> Value {
    rpc(core, "source_pack.install_or_update", json!({"subscriptionUrl":url})).await
}

#[tokio::test]
async fn legacy_cache_migrates_to_the_database_directory() {
    let directory = tempfile::tempdir().unwrap();
    let cache = directory.path().join("cache");
    let files = directory.path().join("files");
    fs::create_dir(&cache).unwrap();
    fs::create_dir(&files).unwrap();
    let secure = Arc::new(MemorySecureStore::default());
    let http = Arc::new(UpdatedFixture::default());
    let legacy = IrisCore::open(&cache.join("legacy.sqlite"), cache.clone(), secure.clone(), http.clone()).unwrap();
    let installed = rpc(&legacy, "source_pack.install_or_update", json!({"subscriptionUrl":UPDATE_URL})).await;
    assert_eq!(installed["ok"], true, "{installed}");
    drop(legacy);

    let core = IrisCore::open(&files.join("irisoptic.sqlite"), cache.clone(), secure, http).unwrap();
    for name in ["active.json", "packs.json"] {
        assert!(files.join("source-packs").join(name).is_file());
        assert!(cache.join("source-packs").join(name).is_file());
    }
    assert!(cache.join("titles.sqlite").is_file());
    assert_eq!(rpc(&core, "source_pack.status", json!({})).await["data"], installed["data"]["status"]);
    let listed = rpc(&core, "sources.list_packs", json!({})).await;
    assert_eq!(listed["data"]["packs"][0]["packId"], "community.example");
}

#[tokio::test]
async fn reinstall_after_cache_loss_recovers_historical_media_keys() {
    let directory = tempfile::tempdir().unwrap();
    let secure = Arc::new(MemorySecureStore::default());
    let core = open(directory.path(), secure.clone(), Arc::default());
    let config_id = core.store.register_vod_pack("community.example", "Legacy", UPDATE_URL, b"legacy").unwrap().config_id;
    let key = MediaKey { config_id, site_key: "sample".into(), item_id: "series-7".into() };
    let load_token = core.store.begin_vod_attempt(&VodAttemptTarget {
        file_id: None,
        file_name: None,
        season_number: None,
        episode_number: None,
        catalog_key: None,
        media_key: key.clone(), title: "Fixture".into(), poster_url: None, site_name: None,
        pack_name: None, line_key: "line".into(), line_name: "Fixture".into(),
        episode_key: "episode".into(), episode_name: "Episode".into(), history_scope: None,
    }).unwrap();
    assert!(core.store.commit_vod_started(&VodCommitStarted { checkpoint: VodCheckpoint {
        media_key: key.clone(), load_token, seq: 0, position_ms: 1000, duration_ms: Some(5000),
        checkpoint_id: "fixture-checkpoint".into(), updated_at_ms: 1,
    }}).unwrap());
    core.store.upsert_source_favorite(&SourceFavoriteRecord {
        media_key: key.clone(), title: "Fixture".into(), poster_url: None, site_name: None,
        pack_name: None, remarks: None, added_at_ms: 1,
    }).unwrap();
    drop(core);
    let path = write_local_fixture(directory.path());
    let root = directory.path().join("source-packs");
    for (method, params, result_key) in [
        ("source_pack.install_or_update", json!({"subscriptionUrl":UPDATE_URL}), "status"),
        ("sources.import_local", json!({"path":path,"activate":true}), "pack"),
    ] {
        assert!(!root.exists());
        let core = open(directory.path(), secure.clone(), Arc::default());
        let installed = rpc(&core, method, params).await;
        assert_eq!(installed["data"][result_key]["configId"], key.config_id, "{installed}");
        assert_eq!(core.store.find_vod_pack_config_id("community.example").unwrap(), Some(key.config_id.clone()));
        assert_eq!(core.store.get_watch_history(&key).unwrap().unwrap().position_ms, 1000);
        assert!(core.store.is_source_favorite(&key).unwrap());
        let detail = rpc(&core, "source_pack.site_detail", json!({"mediaKey":key})).await;
        assert_eq!(detail["ok"], true, "{detail}");
        assert_eq!(detail["data"]["detail"]["card"]["media_key"], json!(key));
        drop(core);
        fs::remove_dir_all(&root).unwrap();
    }
}

fn write_local_fixture(directory: &Path) -> std::path::PathBuf {
    let path = directory.join("local");
    fs::create_dir_all(path.join("2026.12.1")).unwrap();
    let fixture = FixturePack::default();
    fs::write(path.join("manifest.json"), serde_json::to_vec(&fixture.manifest).unwrap()).unwrap();
    fs::write(path.join("2026.12.1/bundle.js"), fixture.bundle).unwrap();
    fs::write(path.join("2026.12.1/sites.json"), fixture.sites).unwrap();
    path
}

#[tokio::test]
async fn artifact_timeout_leaves_the_active_subscription_and_registry_intact() {
    let directory = tempfile::tempdir().unwrap();
    let http = Arc::new(UpdatedFixture::default());
    let secure = Arc::new(MemorySecureStore::default());
    let core = open(directory.path(), secure.clone(), http.clone());
    let installed = rpc(&core, "source_pack.install_or_update", json!({"subscriptionUrl":UPDATE_URL})).await;
    assert_eq!(installed["data"]["status"]["subscriptionUrl"], UPDATE_URL);
    let root = directory.path().join("source-packs");
    let paths = ["active.json", "packs.json"].map(|name| root.join(name));
    let before = paths.each_ref().map(|path| fs::read(path).unwrap());
    http.0.store(true, Ordering::Relaxed);
    http.2.store(true, Ordering::Relaxed);
    let failed = rpc(&core, "source_pack.check_update", json!({})).await;
    assert_eq!(failed["error"]["code"], "TIMEOUT", "{failed}");
    assert_eq!(paths.map(|path| fs::read(path).unwrap()), before);
    drop(core);
    let core = open(directory.path(), secure, http.clone());
    assert_eq!(rpc(&core, "source_pack.status", json!({})).await["data"], installed["data"]["status"]);
    http.0.store(false, Ordering::Relaxed);
    let retry = rpc(&core, "source_pack.check_update", json!({})).await;
    assert_eq!(retry["data"]["unchanged304"], true, "{retry}");
}

fn open(directory: &Path, secure: Arc<MemorySecureStore>, http: Arc<UpdatedFixture>) -> IrisCore {
    IrisCore::open(&directory.join("core.sqlite"), directory.join("cache"), secure, http).unwrap()
}

#[derive(Default)]
struct UpdatedFixture(AtomicBool, AtomicBool, AtomicBool);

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
            "/2026.12.1/bundle.js" if self.2.load(Ordering::Relaxed) => {
                assert_eq!(request.timeout.unwrap().as_millis(), u128::from(iris_source_pack::ARTIFACT_TIMEOUT_MS));
                return Err(IrisError::new(ErrorCode::Timeout, "Fixture artifact timeout"));
            }
            "/2026.12.1/bundle.js" if self.1.load(Ordering::Relaxed) => b"invalid bundle".to_vec(),
            "/2026.12.1/bundle.js" => fixture.bundle,
            "/2026.12.1/sites.json" => fixture.sites,
            _ => return Ok(HttpResponse::new(404, Vec::new())),
        };
        Ok(HttpResponse::new(200, bytes))
    }
}
