use std::cmp::Ordering;
use std::collections::HashMap;
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicUsize, Ordering as AtomicOrdering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use iris_model::{HeaderEntry, IrisError};
use iris_net::{BoxFuture, DownloadProgress, HttpFetcher};
use iris_store::IrisStore;
use sha2::{Digest, Sha256};
use tokio_util::sync::CancellationToken;

use crate::tests::{MemorySecureStore, TestPlatform};
use crate::{
    AppUpdateDownloadState, AppUpdatePackage, IrisCore,
};

type DownloadHandler = Box<
    dyn Fn(&str, &Path, Arc<dyn Fn(DownloadProgress) + Send + Sync>, CancellationToken) -> BoxFuture<'static, Result<u64, IrisError>>
        + Send
        + Sync,
>;

struct UpdateTestFetcher {
    text_routes: Mutex<HashMap<String, Result<String, IrisError>>>,
    download_handler: Option<DownloadHandler>,
    download_calls: AtomicUsize,
}

impl UpdateTestFetcher {
    fn from_texts(routes: Vec<(&str, Result<String, IrisError>)>) -> Arc<Self> {
        let map = routes.into_iter().map(|(k, v)| (k.to_string(), v)).collect();
        Arc::new(Self {
            text_routes: Mutex::new(map),
            download_handler: None,
            download_calls: AtomicUsize::new(0),
        })
    }

    fn with_downloader<F>(handler: F) -> Arc<Self>
    where
        F: Fn(&str, &Path, Arc<dyn Fn(DownloadProgress) + Send + Sync>, CancellationToken) -> BoxFuture<'static, Result<u64, IrisError>>
            + Send
            + Sync
            + 'static,
    {
        Arc::new(Self {
            text_routes: Mutex::new(HashMap::new()),
            download_handler: Some(Box::new(handler)),
            download_calls: AtomicUsize::new(0),
        })
    }
}

impl HttpFetcher for UpdateTestFetcher {
    fn get_text<'a>(&'a self, url: &'a str, _headers: &'a [HeaderEntry], cancel: CancellationToken) -> BoxFuture<'a, Result<String, IrisError>> {
        let res = if cancel.is_cancelled() {
            Err(IrisError::Cancelled)
        } else {
            self.text_routes
                .lock()
                .expect("lock")
                .get(url)
                .cloned()
                .unwrap_or_else(|| Err(IrisError::Network(format!("unexpected url: {url}"))))
        };
        Box::pin(async move { res })
    }

    fn download_to_file<'a>(
        &'a self,
        url: &'a str,
        _headers: &'a [HeaderEntry],
        dest_path: &'a Path,
        on_progress: Arc<dyn Fn(DownloadProgress) + Send + Sync>,
        cancel: CancellationToken,
    ) -> BoxFuture<'a, Result<u64, IrisError>> {
        self.download_calls.fetch_add(1, AtomicOrdering::SeqCst);
        let url_owned = url.to_string();
        let dest_owned = dest_path.to_path_buf();
        Box::pin(async move {
            if let Some(handler) = &self.download_handler {
                handler(&url_owned, &dest_owned, on_progress, cancel).await
            } else {
                Err(IrisError::Network("no download handler configured".to_string()))
            }
        })
    }
}

fn build_core(fetcher: Arc<dyn HttpFetcher>) -> IrisCore {
    let store = Arc::new(IrisStore::open_in_memory().expect("in-memory store"));
    IrisCore::with_dependencies(store, fetcher, TestPlatform::desktop(), Arc::new(MemorySecureStore::default()))
}

fn sha256_hex(bytes: &[u8]) -> String {
    Sha256::digest(bytes).iter().map(|b| format!("{b:02x}")).collect()
}

fn unique_temp_dir(label: &str) -> PathBuf {
    let nanos = SystemTime::now().duration_since(UNIX_EPOCH).expect("time").as_nanos();
    std::env::temp_dir().join(format!("iris_update_test_{label}_{nanos}"))
}

#[test]
fn compare_semver_covers_prerelease_numeric_and_prefix_rules() {
    assert_eq!(IrisCore::compare_semver("0.1.0-alpha.1", "0.1.0"), Ordering::Less);
    assert_eq!(IrisCore::compare_semver("0.1.0-alpha.1", "0.1.0-beta.1"), Ordering::Less);
    assert_eq!(IrisCore::compare_semver("0.1.9", "0.1.10"), Ordering::Less);
    assert_eq!(IrisCore::compare_semver("v1.2.0", "1.2.0"), Ordering::Equal);
    assert_eq!(IrisCore::compare_semver("V1.2.0+build.9", "1.2.0"), Ordering::Equal);
    assert_eq!(IrisCore::compare_semver("0.2.0-beta.2", "0.2.0-beta.10"), Ordering::Less);
    assert_eq!(IrisCore::compare_semver("0.2.0", "0.1.9"), Ordering::Greater);
    assert_eq!(AppUpdateDownloadState::Verifying.as_str(), "verifying");
}

#[tokio::test]
async fn check_app_update_falls_back_to_mirror_and_rejects_invalid_schemes() {
    let fetcher = UpdateTestFetcher::from_texts(vec![
        ("https://primary.example.invalid/update.json", Err(IrisError::Network("503 unavailable".to_string()))),
        (
            "https://mirror.example.invalid/update.json",
            Ok(format!(
                r#"{{
                    "schemaVersion": 1,
                    "channel": "stable",
                    "version": "0.2.0",
                    "versionCode": 2,
                    "publishedAt": "2026-12-02T14:00:00Z",
                    "releaseNotes": "Mirror release",
                    "mandatory": false,
                    "packages": [
                        {{
                            "platform": "windows",
                            "arch": "x64",
                            "packageType": "installer",
                            "url": "https://cdn.example.invalid/Irisoptic-Setup-0.2.0-x64.exe",
                            "mirrors": ["https://mirror-dl.example.invalid/Irisoptic-Setup-0.2.0-x64.exe"],
                            "sha256": "{}",
                            "size": 1024
                        }}
                    ]
                }}"#,
                "a".repeat(64)
            )),
        ),
    ]);
    let core = build_core(fetcher);

    let err = core.save_app_update_config("file:///etc/passwd", &[]).expect_err("file:// rejected");
    assert!(matches!(err, IrisError::InvalidInput(_)));

    let cfg = core
        .save_app_update_config(
            "https://primary.example.invalid/update.json",
            &["https://mirror.example.invalid/update.json".to_string()],
        )
        .expect("save valid config");
    assert_eq!(cfg.manifest_url, "https://primary.example.invalid/update.json");

    let check = core.check_app_update("0.1.0", 1, "windows", "x64", false).await.expect("fallback succeeds");
    assert!(check.has_update);
    assert_eq!(check.source_url, "https://mirror.example.invalid/update.json");
    assert_eq!(check.latest_version, "0.2.0");
    assert_eq!(check.package.as_ref().expect("pkg").package_type, "installer");

    let code_newer = core.check_app_update("0.2.0", 1, "windows", "x64", false).await.expect("versionCode tie-break");
    assert!(code_newer.has_update);
    let code_same = core.check_app_update("0.2.0", 2, "windows", "x64", false).await.expect("same versionCode");
    assert!(!code_same.has_update);
}

#[tokio::test]
async fn check_app_update_matches_exact_universal_and_legacy_manifest() {
    let hash = "b".repeat(64);
    let v1_json = format!(
        r#"{{
            "schemaVersion": 1,
            "version": "0.2.0",
            "packages": [
                {{"platform": "android-mobile", "arch": "universal", "packageType": "apk", "url": "https://cdn.example.invalid/app-uni.apk", "sha256": "{hash}", "size": 500}},
                {{"platform": "android-mobile", "arch": "arm64-v8a", "packageType": "apk", "url": "https://cdn.example.invalid/app-arm64.apk", "sha256": "{hash}", "size": 400}}
            ]
        }}"#
    );
    let legacy_json = format!(
        r#"{{"version": "0.3.0", "download_url": "https://cdn.example.invalid/Irisoptic-0.3.0.zip", "sha256_hex": "{hash}", "release_notes": "legacy", "mandatory": false}}"#
    );
    let fetcher = UpdateTestFetcher::from_texts(vec![
        ("https://v1.example.invalid/update.json", Ok(v1_json)),
        ("https://legacy.example.invalid/update.json", Ok(legacy_json)),
    ]);
    let core = build_core(fetcher);

    core.save_app_update_config("https://v1.example.invalid/update.json", &[]).expect("save v1");
    let exact = core.check_app_update("0.1.0", 1, "android-mobile", "arm64-v8a", false).await.expect("exact");
    assert_eq!(exact.package.expect("pkg").url, "https://cdn.example.invalid/app-arm64.apk");

    let universal = core.check_app_update("0.1.0", 1, "android-mobile", "armeabi-v7a", false).await.expect("universal");
    assert_eq!(universal.package.expect("pkg").url, "https://cdn.example.invalid/app-uni.apk");

    let none_match = core.check_app_update("0.1.0", 1, "android-tv", "arm64-v8a", false).await.expect("no match");
    assert!(!none_match.has_update);
    assert!(none_match.package.is_none());

    core.save_app_update_config("https://legacy.example.invalid/update.json", &[]).expect("save legacy");
    let legacy = core.check_app_update("0.1.0", 1, "windows", "x64", false).await.expect("legacy");
    assert!(legacy.has_update);
    let legacy_pkg = legacy.package.expect("legacy pkg");
    assert_eq!(legacy_pkg.package_type, "portable_zip");
    assert_eq!(legacy_pkg.arch, "x64");
}

#[tokio::test]
async fn ignored_version_behavior_for_silent_manual_and_mandatory_checks() {
    let hash = "c".repeat(64);
    let optional_json = format!(
        r#"{{"schemaVersion": 1, "version": "0.2.0", "mandatory": false, "packages": [{{"platform": "windows", "arch": "x64", "packageType": "installer", "url": "https://cdn.example.invalid/setup.exe", "sha256": "{hash}"}}]}}"#
    );
    let mandatory_json = format!(
        r#"{{"schemaVersion": 1, "version": "0.2.0", "mandatory": true, "packages": [{{"platform": "windows", "arch": "x64", "packageType": "installer", "url": "https://cdn.example.invalid/setup.exe", "sha256": "{hash}"}}]}}"#
    );
    let fetcher = UpdateTestFetcher::from_texts(vec![
        ("https://opt.example.invalid/update.json", Ok(optional_json)),
        ("https://req.example.invalid/update.json", Ok(mandatory_json)),
    ]);
    let core = build_core(fetcher);
    core.set_ignored_update_version("0.2.0").expect("ignore 0.2.0");

    core.save_app_update_config("https://opt.example.invalid/update.json", &[]).expect("save opt");
    let silent = core.check_app_update("0.1.0", 1, "windows", "x64", false).await.expect("silent");
    assert!(!silent.has_update);
    assert!(silent.is_ignored);

    let manual = core.check_app_update("0.1.0", 1, "windows", "x64", true).await.expect("manual");
    assert!(manual.has_update);
    assert!(manual.is_ignored);

    core.save_app_update_config("https://req.example.invalid/update.json", &[]).expect("save req");
    let mandatory = core.check_app_update("0.1.0", 1, "windows", "x64", false).await.expect("mandatory");
    assert!(mandatory.has_update);
    assert!(!mandatory.is_ignored);
}

#[tokio::test]
async fn download_mirrors_progress_and_cached_sha256_reuse() {
    let payload = b"irisoptic-installer-binary-v0.2.0".to_vec();
    let expected_sha = sha256_hex(&payload);
    let payload_clone = payload.clone();
    let observed_states = Arc::new(Mutex::new(Vec::<AppUpdateDownloadState>::new()));
    let core_slot: Arc<Mutex<Option<Arc<IrisCore>>>> = Arc::new(Mutex::new(None));
    let states_ref = Arc::clone(&observed_states);
    let core_ref = Arc::clone(&core_slot);

    let fetcher = UpdateTestFetcher::with_downloader(move |url, dest, on_progress, _cancel| {
        let url = url.to_string();
        let dest = dest.to_path_buf();
        let payload_clone = payload_clone.clone();
        let states_ref = Arc::clone(&states_ref);
        let core_ref = Arc::clone(&core_ref);
        Box::pin(async move {
            if url.contains("primary.example") {
                return Err(IrisError::Network("primary cdn 502".to_string()));
            }
            fs::create_dir_all(dest.parent().expect("parent")).expect("mkdir");
            let mid = payload_clone.len() / 2;
            fs::write(&dest, &payload_clone[..mid]).expect("write part 1");
            on_progress(DownloadProgress { downloaded_bytes: mid as u64, total_bytes: Some(payload_clone.len() as u64) });
            if let Some(core) = core_ref.lock().expect("lock").as_ref() {
                states_ref.lock().expect("lock").push(core.get_app_update_download_status().state);
            }
            fs::write(&dest, &payload_clone).expect("write full");
            on_progress(DownloadProgress { downloaded_bytes: payload_clone.len() as u64, total_bytes: Some(payload_clone.len() as u64) });
            Ok(payload_clone.len() as u64)
        })
    });

    let core = Arc::new(build_core(Arc::clone(&fetcher) as Arc<dyn HttpFetcher>));
    *core_slot.lock().expect("lock") = Some(Arc::clone(&core));

    let pkg = AppUpdatePackage {
        platform: "windows".to_string(),
        arch: "x64".to_string(),
        package_type: "installer".to_string(),
        url: "https://primary.example.invalid/Irisoptic-0.2.0.exe".to_string(),
        mirrors: vec!["https://mirror.example.invalid/Irisoptic-0.2.0.exe".to_string()],
        sha256: expected_sha.clone(),
        size: payload.len() as u64,
    };

    let cache_dir = unique_temp_dir("mirror_cache");
    let ready = core.download_app_update("0.2.0", &pkg, &cache_dir).await.expect("download ok");
    assert_eq!(ready.state, AppUpdateDownloadState::Ready);
    assert_eq!(ready.percent, 100);
    assert_eq!(fetcher.download_calls.load(AtomicOrdering::SeqCst), 2);
    assert_eq!(*observed_states.lock().expect("lock"), vec![AppUpdateDownloadState::Downloading]);

    let final_path = PathBuf::from(ready.local_path.as_ref().expect("local_path"));
    assert!(final_path.is_file());
    assert!(!cache_dir.join("updates").join("Irisoptic-0.2.0.exe.part").exists());

    // Second call with identical SHA-256 reuses local cache without calling fetcher
    let cached = core.download_app_update("0.2.0", &pkg, &cache_dir).await.expect("cache reuse");
    assert_eq!(cached.state, AppUpdateDownloadState::Ready);
    assert_eq!(fetcher.download_calls.load(AtomicOrdering::SeqCst), 2);

    let _ = fs::remove_dir_all(&cache_dir);
}

#[tokio::test]
async fn download_rejects_tampered_sha256_and_handles_cancel() {
    let fetcher = UpdateTestFetcher::with_downloader(|url, dest, on_progress, cancel| {
        let url = url.to_string();
        let dest = dest.to_path_buf();
        Box::pin(async move {
            fs::create_dir_all(dest.parent().expect("parent")).expect("mkdir");
            fs::write(&dest, b"corrupted-or-partial-bytes").expect("write");
            on_progress(DownloadProgress { downloaded_bytes: 26, total_bytes: Some(100) });
            if url.contains("slow") {
                tokio::select! {
                    _ = cancel.cancelled() => return Err(IrisError::Cancelled),
                    _ = tokio::time::sleep(Duration::from_secs(2)) => {}
                }
            }
            Ok(26)
        })
    });

    let core = Arc::new(build_core(fetcher));
    let cache_dir = unique_temp_dir("tamper_cancel");

    let bad_pkg = AppUpdatePackage {
        platform: "windows".to_string(),
        arch: "x64".to_string(),
        package_type: "installer".to_string(),
        url: "https://cdn.example.invalid/..%2F..%2Fevil.exe".to_string(),
        mirrors: Vec::new(),
        sha256: "f".repeat(64),
        size: 26,
    };
    let err = core.download_app_update("0.2.0", &bad_pkg, &cache_dir).await.expect_err("sha mismatch");
    assert!(err.to_string().contains("SHA-256"));
    let status = core.get_app_update_download_status();
    assert_eq!(status.state, AppUpdateDownloadState::Failed);
    assert!(!cache_dir.join("updates").join("_.._evil.exe.part").exists());

    let slow_pkg = AppUpdatePackage {
        platform: "windows".to_string(),
        arch: "x64".to_string(),
        package_type: "installer".to_string(),
        url: "https://cdn.example.invalid/slow-setup.exe".to_string(),
        mirrors: Vec::new(),
        sha256: "e".repeat(64),
        size: 100,
    };
    let core_cancel = Arc::clone(&core);
    tokio::spawn(async move {
        tokio::time::sleep(Duration::from_millis(60)).await;
        assert!(core_cancel.cancel_app_update_download());
    });
    let cancel_err = core.download_app_update("0.2.0", &slow_pkg, &cache_dir).await.expect_err("cancel");
    assert_eq!(cancel_err, IrisError::Cancelled);
    assert_eq!(core.get_app_update_download_status().state, AppUpdateDownloadState::Cancelled);
    assert!(!cache_dir.join("updates").join("slow-setup.exe.part").exists());

    core.reset_app_update_download_status();
    assert_eq!(core.get_app_update_download_status().state, AppUpdateDownloadState::Idle);
    let _ = fs::remove_dir_all(&cache_dir);
}
