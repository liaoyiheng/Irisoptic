use std::{fs, future::pending, path::Path, time::Duration};

use parking_lot::Mutex;
use serde_json::{Value, json};
use tokio::sync::Notify;

use super::*;
use crate::{fixture_pack::{FixturePack, SUBSCRIPTION}, runtime::HostPlatform};

const METADATA: [&str; 3] = [ACTIVE, registry::REGISTRY, registry::PREVIOUS];

fn manager(root: &Path, fetcher: Arc<dyn HttpFetcher>) -> SourcePackManager {
    SourcePackManager::new(root, b"fixture-local-key".to_vec(), fetcher, RuntimeHost {
        version: "test".into(), platform: HostPlatform::Windows, http: None, pan: None, proxy: None,
    })
}

async fn install(manager: &SourcePackManager) -> Arc<ActivePack> {
    let InstallOutcome::Installed(pack) = manager.install(SUBSCRIPTION, CancellationToken::new()).await.unwrap() else {
        panic!("expected fresh installation");
    };
    pack
}

fn local_package(path: &Path, fixture: &FixturePack) {
    let version = path.join("2026.12.1");
    fs::create_dir_all(&version).unwrap();
    fs::write(version.join("bundle.js"), &fixture.bundle).unwrap();
    fs::write(version.join("sites.json"), &fixture.sites).unwrap();
    fs::write(path.join("manifest.json"), serde_json::to_vec(&fixture.manifest).unwrap()).unwrap();
}

fn json_at(root: &Path, name: &str) -> Value {
    serde_json::from_slice(&fs::read(root.join(name)).unwrap()).unwrap()
}

fn write_json(root: &Path, name: &str, value: &Value) {
    fs::write(root.join(name), serde_json::to_vec(value).unwrap()).unwrap();
}

fn active_snapshot(root: &Path) -> Vec<Option<Vec<u8>>> {
    let active = json_at(root, ACTIVE);
    let directory = root.join(active["directory"].as_str().unwrap());
    METADATA.into_iter().map(|name| fs::read(root.join(name)).ok())
        .chain(["bundle.js", "sites.json", PACK_RECORD].map(|name| Some(fs::read(directory.join(name)).unwrap())))
        .collect()
}

#[derive(Clone, Copy)]
enum Failure { Timeout, Network, Hash, Manifest, Trial }

#[derive(Default)]
struct Downloads {
    failure: Mutex<Option<Failure>>,
    requests: Mutex<Vec<(String, Duration)>>,
}

#[async_trait::async_trait]
impl HttpFetcher for Downloads {
    async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
        let url = request.resolved_url()?;
        self.requests.lock().push((url.path().into(), request.timeout.unwrap()));
        let Some(failure) = *self.failure.lock() else { return FixturePack::default().send(request).await };
        let mut fixture = FixturePack::default();
        fixture.manifest.version = "2026.12.2".into();
        if url.path() == "/manifest.json" {
            if matches!(failure, Failure::Manifest) {
                return Ok(HttpResponse::new(200, b"{".to_vec()));
            }
            if matches!(failure, Failure::Hash) {
                fixture.manifest.bundle.sha256 = "0".repeat(64);
            }
            if matches!(failure, Failure::Trial) {
                fixture.bundle = b"throw new Error('fixture');".to_vec();
                fixture.manifest.bundle.size = fixture.bundle.len() as u64;
                fixture.manifest.bundle.sha256 = hex::encode(Sha256::digest(&fixture.bundle));
            }
            return Ok(HttpResponse::new(200, serde_json::to_vec(&fixture.manifest).unwrap()));
        }
        match (url.path(), failure) {
            ("/2026.12.1/bundle.js", Failure::Timeout) => Err(IrisError::new(ErrorCode::Timeout, "fixture timeout")),
            ("/2026.12.1/bundle.js", Failure::Network) => Err(IrisError::new(ErrorCode::Network, "fixture offline")),
            ("/2026.12.1/bundle.js", Failure::Trial) => Ok(HttpResponse::new(200, b"throw new Error('fixture');".to_vec())),
            _ => fixture.send(request).await,
        }
    }
}

#[tokio::test]
async fn uses_distinct_manifest_and_artifact_deadlines() {
    let root = tempfile::tempdir().unwrap();
    let fetcher = Arc::new(Downloads::default());
    install(&manager(root.path(), fetcher.clone())).await;
    let requests = fetcher.requests.lock();
    assert_eq!(requests.len(), 3);
    for (path, timeout) in requests.iter() {
        if path == "/manifest.json" {
            assert_eq!(*timeout, Duration::from_millis(MANIFEST_TIMEOUT_MS));
        } else {
            assert_eq!(*timeout, Duration::from_millis(ARTIFACT_TIMEOUT_MS));
            assert!(*timeout >= Duration::from_secs(90));
        }
    }
}

#[tokio::test]
async fn failed_downloads_updates_and_trial_leave_files_unchanged() {
    let root = tempfile::tempdir().unwrap();
    let source = tempfile::tempdir().unwrap();
    let fetcher = Arc::new(Downloads::default());
    let manager = manager(root.path(), fetcher.clone());
    let pack = install(&manager).await;
    let snapshot = active_snapshot(root.path());
    for failure in [Failure::Timeout, Failure::Network, Failure::Hash, Failure::Manifest, Failure::Trial] {
        *fetcher.failure.lock() = Some(failure);
        assert!(manager.install(SUBSCRIPTION, CancellationToken::new()).await.is_err());
        assert!(matches!(manager.check_update(&pack.manifest.pack_id, CancellationToken::new()).await, UpdateStatus::Failed { .. }));
        assert_eq!(active_snapshot(root.path()), snapshot);
        assert!(Arc::ptr_eq(&pack, &manager.active().unwrap()));
        assert_eq!(fs::read_dir(root.path()).unwrap().count(), 3);
    }
    let mut invalid = FixturePack::default();
    invalid.manifest.bundle.sha256 = "0".repeat(64);
    local_package(source.path(), &invalid);
    assert!(manager.import_local(source.path(), true, CancellationToken::new()).await.is_err());
    assert_eq!(active_snapshot(root.path()), snapshot);
}

#[derive(Default)]
struct BlockedArtifact {
    started: Notify,
    token: Mutex<Option<CancellationToken>>,
}

#[async_trait::async_trait]
impl HttpFetcher for BlockedArtifact {
    async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
        if request.url.ends_with("bundle.js") {
            *self.token.lock() = Some(request.cancel);
            self.started.notify_one();
            return pending().await;
        }
        FixturePack::default().send(request).await
    }
}

#[tokio::test]
async fn artifact_cancellation_interrupts_pending_fetch() {
    let root = tempfile::tempdir().unwrap();
    let fetcher = Arc::new(BlockedArtifact::default());
    let manager = manager(root.path(), fetcher.clone());
    let cancel = CancellationToken::new();
    let (result, ()) = tokio::time::timeout(Duration::from_secs(1), async {
        tokio::join!(manager.install(SUBSCRIPTION, cancel.clone()), async {
            fetcher.started.notified().await;
            cancel.cancel();
        })
    }).await.unwrap();
    assert!(matches!(result, Err(error) if error.code == ErrorCode::Cancelled));
    assert!(fetcher.token.lock().as_ref().unwrap().is_cancelled());
    assert!(!root.path().join(ACTIVE).exists());
}

#[tokio::test]
async fn config_id_survives_subscription_local_import_and_registry_loss() {
    let root = tempfile::tempdir().unwrap();
    let source = tempfile::tempdir().unwrap();
    local_package(source.path(), &FixturePack::default());
    let manager = manager(root.path(), Arc::new(FixturePack::default()));
    let first = manager.install_with_config_id(SUBSCRIPTION, Some("pack:legacy-config"), CancellationToken::new()).await.unwrap();
    let InstallOutcome::Installed(first) = first else { panic!("expected fresh installation") };
    fs::write(root.path().join(registry::REGISTRY), b" ").unwrap();
    let imported = manager.import_local_with_config_id(source.path(), true, Some("pack:do-not-use"), CancellationToken::new()).await.unwrap();
    assert_eq!(imported.identity.config_id, "pack:legacy-config");
    assert_eq!(imported.identity.config_id, first.identity.config_id);
    let resubscribed = install(&manager).await;
    assert_eq!(resubscribed.identity.config_id, first.identity.config_id);
}

#[tokio::test]
async fn recover_rebuilds_registry_from_active_pointer_and_verified_pack_records() {
    let root = tempfile::tempdir().unwrap();
    let source = tempfile::tempdir().unwrap();
    let open = || manager(root.path(), Arc::new(FixturePack::default()));
    let manager = open();
    let installed = install(&manager).await;
    let mut fixture = FixturePack::default();
    fixture.manifest.pack_id = "second-pack".into();
    local_package(source.path(), &fixture);
    manager.import_local(source.path(), false, CancellationToken::new()).await.unwrap();
    fs::remove_file(root.path().join(registry::REGISTRY)).unwrap();
    let cold = open();
    let active = cold.recover(CancellationToken::new()).await.unwrap().unwrap();
    assert_eq!(active.identity, installed.identity);
    let listed = cold.list_packs().unwrap();
    assert_eq!(listed.len(), 2);
    assert_eq!(listed.iter().find(|pack| pack.is_active).unwrap().pack_id, installed.identity.pack_id);
    assert_eq!(json_at(root.path(), registry::REGISTRY)["entries"].as_array().unwrap().len(), 2);
}

#[tokio::test]
async fn migration_rewrites_legacy_paths_and_supports_cold_recovery_and_rollback() {
    let temp = tempfile::tempdir().unwrap();
    let legacy = temp.path().join("cache/source-packs");
    let target = temp.path().join("data/source-packs");
    let old = manager(&legacy, Arc::new(FixturePack::default()));
    let installed = install(&old).await;
    let source = tempfile::tempdir().unwrap();
    let mut fixture = FixturePack::default();
    fixture.manifest.pack_id = "second-pack".into();
    local_package(source.path(), &fixture);
    let active = old.import_local(source.path(), true, CancellationToken::new()).await.unwrap();
    let mut prior = json_at(&legacy, registry::PREVIOUS);
    let prior_directory = legacy.join(prior["directory"].as_str().unwrap());
    prior["directory"] = json!(prior_directory);
    prior["bundle_path"] = json!(prior_directory.join("bundle.js"));
    write_json(&legacy, registry::PREVIOUS, &prior);
    let mut pointer = json_at(&legacy, ACTIVE);
    let current_directory = legacy.join(pointer["directory"].as_str().unwrap());
    pointer["directory"] = json!(current_directory);
    let mut registry = json_at(&legacy, registry::REGISTRY);
    registry["active_directory"] = json!(current_directory);
    registry["entries"][1]["record"]["directory"] = json!(current_directory);
    write_json(&legacy, registry::REGISTRY, &registry);
    write_json(&legacy, ACTIVE, &pointer);
    fs::create_dir_all(legacy.join("packs/extra/v1")).unwrap();
    fs::write(legacy.join("packs/extra/v1/extra.bin"), b"preserved").unwrap();

    assert!(migrate_legacy_root(&legacy, &target).unwrap());
    assert!(!migrate_legacy_root(&legacy, &target).unwrap());
    assert!(!migrate_legacy_root(&legacy, &legacy.join(".")).unwrap());
    assert_eq!(json_at(&legacy, ACTIVE), pointer);
    assert_eq!(fs::read(target.join("packs/extra/v1/extra.bin")).unwrap(), b"preserved");
    let previous = json_at(&target, registry::PREVIOUS);
    assert_eq!(Path::new(previous["bundle_path"].as_str().unwrap()), target.join(previous["directory"].as_str().unwrap()).join("bundle.js"));
    let cold = manager(&target, Arc::new(FixturePack::default()));
    assert_eq!(cold.recover(CancellationToken::new()).await.unwrap().unwrap().identity, active.identity);
    for pack in cold.list_packs().unwrap() {
        assert!(Path::new(&pack.bundle_path).starts_with(&target));
        assert!(Path::new(&pack.sites_path).starts_with(&target));
        assert_eq!(fs::read(&pack.bundle_path).unwrap(), fixture.bundle);
        assert_eq!(fs::read(&pack.sites_path).unwrap(), fixture.sites);
    }
    let rolled_back = cold.rollback_to_previous(CancellationToken::new()).await.unwrap();
    assert_eq!(rolled_back.identity, installed.identity);
    let preserved = active_snapshot(&target);
    assert!(!migrate_legacy_root(&legacy, &target).unwrap());
    assert_eq!(active_snapshot(&target), preserved);
}

#[tokio::test]
async fn migration_can_replace_placeholders_but_respects_either_valid_target_pointer() {
    let temp = tempfile::tempdir().unwrap();
    let legacy = temp.path().join("legacy");
    let target = temp.path().join("target");
    install(&manager(&legacy, Arc::new(FixturePack::default()))).await;
    fs::create_dir(&target).unwrap();
    fs::write(target.join("unrelated"), b"keep").unwrap();
    fs::write(target.join(ACTIVE), b"null").unwrap();
    fs::write(target.join(registry::REGISTRY), b" ").unwrap();
    assert!(migrate_legacy_root(&legacy, &target).unwrap());
    assert_eq!(fs::read(target.join("unrelated")).unwrap(), b"keep");
    let reg = fs::read(target.join(registry::REGISTRY)).unwrap();
    let active = fs::read(target.join(ACTIVE)).unwrap();
    fs::remove_file(target.join(ACTIVE)).unwrap();
    assert!(!migrate_legacy_root(&legacy, &target).unwrap());
    assert!(!target.join(ACTIVE).exists());
    assert_eq!(fs::read(target.join(registry::REGISTRY)).unwrap(), reg);
    fs::write(target.join(ACTIVE), &active).unwrap();
    fs::remove_file(target.join(registry::REGISTRY)).unwrap();
    assert!(!migrate_legacy_root(&legacy, &target).unwrap());
    assert!(!target.join(registry::REGISTRY).exists());
    assert_eq!(fs::read(target.join(ACTIVE)).unwrap(), active);
    assert!(!migrate_legacy_root(&temp.path().join("absent"), &target).unwrap());
}
