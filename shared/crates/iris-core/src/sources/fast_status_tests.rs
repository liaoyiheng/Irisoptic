use std::{fs, path::Path, sync::Arc, time::Duration};

use iris_model::MemorySecureStore;
use serde_json::{Value, json};

use super::{FixturePack, IrisCore};

fn open(path: &Path) -> IrisCore {
    IrisCore::open(
        &path.join("iris.sqlite"),
        path.join("cache"),
        Arc::new(MemorySecureStore::default()),
        Arc::new(FixturePack::default()),
    )
    .unwrap()
}

async fn installed_root() -> tempfile::TempDir {
    let root = tempfile::tempdir().unwrap();
    let core = open(root.path());
    assert!(!core.packs.has_registered_pack_fast().unwrap());
    core.dispatch("source_pack.install_fixture", &json!({}))
        .await
        .unwrap();
    root
}

async fn status(core: &IrisCore) -> Value {
    let start = std::time::Instant::now();
    let result = tokio::time::timeout(
        Duration::from_millis(100),
        core.call_json("core.status", "{}"),
    )
    .await
    .expect("status waited for the source pack manager");
    assert!(start.elapsed() < Duration::from_millis(100));
    let envelope: Value = serde_json::from_str(&result).unwrap();
    assert_eq!(envelope["ok"], true, "{envelope}");
    envelope["data"].clone()
}

#[tokio::test]
async fn corrupt_bundle_does_not_block_status_or_reinstallation() {
    let root = installed_root().await;
    let packs = root.path().join("source-packs");
    let pointer: Value =
        serde_json::from_slice(&fs::read(packs.join("active.json")).unwrap()).unwrap();
    let directory = packs.join(pointer["directory"].as_str().unwrap());
    fs::write(directory.join("bundle.js"), [0xff]).unwrap();
    let core = open(root.path());
    assert!(core.packs.manager.try_lock().is_err());
    let initial = status(&core).await;
    assert_eq!(initial["activePackInstalled"], true);
    assert_eq!(initial["darkTheme"], true);
    assert_eq!(initial["reducedMotion"], false);
    assert_eq!(initial["tvSoundFxEnabled"], true);
    let (first, second) = tokio::join!(core.packs.active(), core.packs.active());
    assert!(first.is_err() && second.is_err());
    assert!(core.packs.warmup.lock().is_none());

    core.store.set_setting("dark_theme", "false").unwrap();
    core.store.set_setting("reduced_motion", "true").unwrap();
    core.store
        .set_setting("tv_sound_fx_enabled", "false")
        .unwrap();
    let changed = status(&core).await;
    assert_eq!(changed["activePackInstalled"], true);
    assert_eq!(changed["darkTheme"], false);
    assert_eq!(changed["reducedMotion"], true);
    assert_eq!(changed["tvSoundFxEnabled"], false);
    core.dispatch("source_pack.install_fixture", &json!({}))
        .await
        .unwrap();
    assert!(core.packs.active().await.unwrap().is_some());
    core.dispatch("source_pack.uninstall", &json!({}))
        .await
        .unwrap();
    assert_eq!(status(&core).await["activePackInstalled"], false);
}

#[tokio::test]
async fn concurrent_warmups_and_access_reuse_the_first_recovered_runtime() {
    let root = installed_root().await;
    let core = open(root.path());
    let packs = &core.packs;
    assert!(packs.manager.try_lock().is_err());
    let observe_warmup = async { packs.manager.lock().await.active().unwrap() };
    let access = async {
        packs.prewarm();
        packs.active().await.unwrap().unwrap()
    };
    let (warmed, first, second, sites) = tokio::join!(
        biased;
        observe_warmup,
        access,
        packs.active(),
        core.call_json("source_pack.list_sites", "{}"),
    );
    assert!(Arc::ptr_eq(&warmed, &first));
    assert!(Arc::ptr_eq(&warmed, &second.unwrap().unwrap()));
    let response: Value = serde_json::from_str(&sites).unwrap();
    assert_eq!(
        response["data"]["sites"].as_array().unwrap().len(),
        warmed.sites.len()
    );
    packs.prewarm();
    assert!(Arc::ptr_eq(
        &warmed,
        &packs.active().await.unwrap().unwrap()
    ));
}
