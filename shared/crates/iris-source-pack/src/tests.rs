use std::{
    collections::HashMap,
    sync::Arc,
    time::Duration,
};

use iris_model::{
    CancellationToken, ErrorCode, HttpFetcher, HttpRequest, HttpResponse, IrisError, MediaKey,
    PageResult, PanId, SearchCard, ShareResolveOutcome, SiteSearchEvent, SiteSearchStatus,
    SourceSite,
};
use parking_lot::Mutex;
use sha2::{Digest, Sha256};

use crate::{
    fixture_pack::{FixturePack, SHARE, SUBSCRIPTION},
    manager::{InstallOutcome, SourcePackManager},
    play_lines::parse_play_lines,
    runtime::{
        HostPlatform, PanHost, PanResolveRequest, PanScope, RuntimeHost, SourcePackRuntime,
        parse_play,
    },
    search::{SearchAdapter, SearchCoordinator, SearchHandle, title_tier},
};

fn host() -> RuntimeHost {
    RuntimeHost {
        version: "1".into(),
        platform: HostPlatform::Windows,
        pan: None,
        http: None,
        proxy: None,
    }
}

#[tokio::test]
async fn fixture_calls_all_five_methods_and_plays_selected_episode() {
    let fixture = FixturePack::default();
    let runtime = SourcePackRuntime::new(&fixture.bundle, &fixture.sites, host()).unwrap();
    let cancel = CancellationToken::new();
    runtime.init(cancel.clone()).await.unwrap();
    assert_eq!(
        runtime.get_sites(cancel.clone()).await.unwrap()[0].key,
        "sample"
    );
    let search = runtime
        .search("sample", "样本剧", 1, false, cancel.clone())
        .await
        .unwrap();
    let ids = [search["list"][0]["vod_id"].as_str().unwrap().to_owned()];
    let detail = runtime
        .detail("sample", &ids, None, None, cancel.clone())
        .await
        .unwrap();
    let item = &detail["list"][0];
    let lines = parse_play_lines(
        item["vod_play_from"].as_str().unwrap(),
        item["vod_play_url"].as_str().unwrap(),
    );
    assert_eq!(lines[0].key, "主线");
    assert_eq!(lines[0].episodes[1].name, "第2集");
    assert_eq!(lines[0].episodes[1].token, "ep2");
    let reordered = parse_play_lines("备用$$$主线", "第2集$b2#第1集$b1$$$第2集$ep2#第1集$ep1");
    assert_eq!(reordered[1].episodes[0].key, lines[0].episodes[1].key);
    assert_eq!(
        parse_play_lines("x", "a$opaque$tail")[0].episodes[0].token,
        "opaque$tail"
    );
    let play = parse_play(
        runtime
            .play(
                "sample",
                &lines[0].key,
                &lines[0].episodes[1].token,
                None,
                None,
                cancel,
            )
            .await
            .unwrap(),
    )
    .unwrap();
    assert_eq!(play.url, "https://media.example.invalid/ep2.m3u8");
}

#[derive(Default)]
struct LockedPan {
    files: Mutex<Vec<String>>,
}

#[async_trait::async_trait]
impl PanHost for LockedPan {
    async fn resolve_share(
        &self,
        request: PanResolveRequest,
        cancel: CancellationToken,
    ) -> ShareResolveOutcome {
        assert!(!cancel.is_cancelled());
        assert_eq!(request.share_url, SHARE);
        self.files.lock().push(request.file_id.unwrap());
        ShareResolveOutcome::Error {
            error_code: ErrorCode::PanAuthRequired,
            pan: request.pan,
            message: "需要登录".into(),
        }
    }
}

#[tokio::test]
async fn javascript_host_keeps_credentials_private_and_only_resolves_its_file() {
    let fixture = FixturePack::default();
    let host_pan = Arc::new(LockedPan::default());
    let host = RuntimeHost {
        pan: Some(host_pan.clone()),
        ..host()
    };
    let bundle = format!(
        "{}\nconst original = __IRIS_SOURCES__.play; __IRIS_SOURCES__.play = async function (...args) {{\n        const outcome = await original(...args);\n        return {{...outcome, hidden: typeof irisHost.credentials === 'undefined' && typeof globalThis.SecureStore === 'undefined', argCount: args.length}};\n    }};",
        crate::fixture_pack::BUNDLE
    );
    let runtime = SourcePackRuntime::new(bundle.as_bytes(), &fixture.sites, host).unwrap();
    let scope = PanScope {
        pan: PanId::Quark,
        share_url: SHARE.into(),
        file_id: Some("E02".into()),
    };
    let success = runtime
        .play(
            "pan",
            "网盘",
            "E02",
            Some(scope.clone()),
            None,
            CancellationToken::new(),
        )
        .await
        .unwrap();
    assert_eq!(success["error_code"], "PAN_AUTH_REQUIRED");
    assert_eq!(success["pan"], "quark");
    assert_eq!(success["hidden"], true);
    assert_eq!(success["argCount"], 3);
    let wrong_file = runtime
        .play("pan", "网盘", "E01", Some(scope), None, CancellationToken::new())
        .await
        .unwrap();
    assert_eq!(wrong_file["error_code"], "PAN_PERMISSION_DENIED");
    assert_eq!(*host_pan.files.lock(), ["E02"]);
}

#[tokio::test]
async fn local_import_registers_multiple_packs_and_switches_and_removes_one() {
    let root = tempfile::tempdir().unwrap();
    let source_a = tempfile::tempdir().unwrap();
    let source_b = tempfile::tempdir().unwrap();
    let fetcher = Arc::new(FixturePack::default());
    let manager = SourcePackManager::new(root.path(), b"fixture-local-key".to_vec(), fetcher, host());
    for (directory, pack_id) in [(source_a.path(), "local.alpha"), (source_b.path(), "local.beta")] {
        let fixture = FixturePack::default();
        std::fs::create_dir_all(directory.join("2026.12.1")).unwrap();
        std::fs::write(directory.join("2026.12.1/bundle.js"), &fixture.bundle).unwrap();
        std::fs::write(directory.join("2026.12.1/sites.json"), &fixture.sites).unwrap();
        let mut manifest = fixture.manifest;
        manifest.pack_id = pack_id.into();
        std::fs::write(directory.join("manifest.json"), serde_json::to_vec(&manifest).unwrap()).unwrap();
    }
    manager.import_local(source_a.path(), true, CancellationToken::new()).await.unwrap();
    manager.import_local(source_b.path().join("manifest.json"), false, CancellationToken::new()).await.unwrap();
    let packs = manager.list_packs().unwrap();
    assert_eq!(packs.len(), 2);
    assert_eq!(packs.iter().filter(|pack| pack.is_active).count(), 1);
    assert!(matches!(manager.check_update("local.beta", CancellationToken::new()).await, crate::manager::UpdateStatus::SkippedLocal));
    manager.switch_active("local.beta", CancellationToken::new()).await.unwrap();
    manager.rollback_to_previous(CancellationToken::new()).await.unwrap();
    assert_eq!(manager.active().unwrap().manifest.pack_id, "local.alpha");
    manager.remove_pack("local.beta").unwrap();
    assert_eq!(manager.list_packs().unwrap().len(), 1);
}

#[test]
fn parses_published_manifest_extension_fields_and_md5_artifacts() {
    let raw = br#"{"packId":"irisoptic-sources-official","name":"Irisoptic Official Sources","version":"2026.12.9","requires":[],"hostApiVersion":2,"publishedAt":"2026-12-09T01:15:36Z","releaseNotes":"sites=181 enabled=181","bundle":{"url":"./2026.12.9/bundle.js","sha256":"2c6b148b7783f1c8d0987f96c06f39af25d4639fc3591de98b6fd4bcaa1dbaa5","md5":"d75077f0ed7e7c11ee5d120f6d8a8d94","size":2549653},"sitesConfig":{"url":"./2026.12.9/sites.json","sha256":"d6c087050f152987693a7c8261da1d7c5d89ee37d1f4ebccf34e6601d90be488","md5":"c7b87bb39159b557643165417198b557","size":179331,"version":"2026.12.09.3"}}"#;
    let manifest: iris_model::SourcePackManifest = serde_json::from_slice(raw).unwrap();
    assert_eq!(manifest.host_api_version, Some(2));
    assert_eq!(manifest.published_at.as_deref(), Some("2026-12-09T01:15:36Z"));
    assert_eq!(manifest.release_notes.as_deref(), Some("sites=181 enabled=181"));
    assert_eq!(manifest.bundle.md5.as_deref(), Some("d75077f0ed7e7c11ee5d120f6d8a8d94"));
    assert_eq!(manifest.sites_config.md5.as_deref(), Some("c7b87bb39159b557643165417198b557"));
}

#[tokio::test]
async fn local_import_rejects_invalid_artifact_digest_and_offline_updates_keep_active_cache() {
    let root = tempfile::tempdir().unwrap();
    let source = tempfile::tempdir().unwrap();
    let fixture = FixturePack::default();
    let artifacts = source.path().join("2026.12.1");
    std::fs::create_dir_all(&artifacts).unwrap();
    std::fs::write(artifacts.join("bundle.js"), &fixture.bundle).unwrap();
    std::fs::write(artifacts.join("sites.json"), &fixture.sites).unwrap();
    let mut invalid = fixture.manifest.clone();
    invalid.bundle.sha256 = "0".repeat(64);
    std::fs::write(source.path().join("manifest.json"), serde_json::to_vec(&invalid).unwrap()).unwrap();

    let manager = SourcePackManager::new(root.path(), b"fixture-local-key".to_vec(), Arc::new(fixture), host());
    let error = match manager.import_local(source.path(), true, CancellationToken::new()).await {
        Ok(_) => panic!("invalid local artifact was accepted"),
        Err(error) => error,
    };
    assert_eq!(error.code, ErrorCode::PackVerificationFailed);
    assert!(manager.active().is_none());

    let releases = FixturePack::default();
    std::fs::write(source.path().join("manifest.json"), serde_json::to_vec(&releases.manifest).unwrap()).unwrap();
    manager.import_local(source.path(), true, CancellationToken::new()).await.unwrap();
    let subscribed = manager.install(SUBSCRIPTION, CancellationToken::new()).await.unwrap();
    let active = match subscribed {
        InstallOutcome::Installed(pack) | InstallOutcome::NotModified(pack) => pack,
    };
    assert_eq!(active.manifest.pack_id, releases.manifest.pack_id);
    let offline = SourcePackManager::new(root.path(), b"fixture-local-key".to_vec(), Arc::new(OfflineFetcher), host());
    let recovered = offline.recover(CancellationToken::new()).await.unwrap().unwrap();
    assert_eq!(recovered.manifest.pack_id, active.manifest.pack_id);
    let status = offline.check_update(&active.manifest.pack_id, CancellationToken::new()).await;
    assert!(matches!(status, crate::manager::UpdateStatus::Failed { .. }));
    assert_eq!(offline.active().unwrap().manifest.version, active.manifest.version);
}

struct OfflineFetcher;

#[async_trait::async_trait]
impl HttpFetcher for OfflineFetcher {
    async fn send(&self, _: HttpRequest) -> Result<HttpResponse, IrisError> {
        Err(IrisError::new(ErrorCode::Network, "offline fixture"))
    }
}

#[derive(Clone, Copy)]
enum InstallCase {
    Good,
    BadHash,
    Missing,
    BadScript,
    UnknownCapability,
    Update,
}
struct Releases {
    case: Mutex<InstallCase>,
    arguments: Mutex<Vec<Option<String>>>,
}

#[async_trait::async_trait]
impl HttpFetcher for Releases {
    async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
        let mut fixture = FixturePack::default();
        let case = *self.case.lock();
        let url = request.resolved_url()?;
        if url.path() == "/manifest.json" {
            self.arguments
                .lock()
                .push(request.headers.get("If-None-Match").cloned());
        }
        match case {
            InstallCase::Good => return fixture.send(request).await,
            InstallCase::BadHash => fixture.manifest.bundle.sha256 = "0".repeat(64),
            InstallCase::Missing => {
                fixture.manifest.sites_config.url = "./missing/sites.json".into()
            }
            InstallCase::BadScript => {
                fixture.bundle.extend_from_slice(
                    b"\n__IRIS_SOURCES__.init = async () => { throw new Error('fixture') };",
                );
                fixture.manifest.bundle.size = fixture.bundle.len() as u64;
                fixture.manifest.bundle.sha256 = hex::encode(Sha256::digest(&fixture.bundle));
            }
            InstallCase::UnknownCapability => {
                fixture.manifest.requires.push("unknown.capability".into())
            }
            InstallCase::Update => fixture.manifest.version = "2026.12.2".into(),
        }
        if url.path() == "/manifest.json" {
            return Ok(HttpResponse::new(
                200,
                serde_json::to_vec(&fixture.manifest).unwrap(),
            ));
        }
        fixture.send(request).await
    }
}

#[tokio::test]
async fn check_update_handles_not_modified_and_installs_verified_new_version() {
    let releases = Arc::new(Releases {
        case: Mutex::new(InstallCase::Good),
        arguments: Mutex::default(),
    });
    let root = tempfile::tempdir().unwrap();
    let manager = SourcePackManager::new(root.path(), b"fixture-local-key".to_vec(), releases.clone(), host());
    let installed = manager.install(SUBSCRIPTION, CancellationToken::new()).await.unwrap();
    let InstallOutcome::Installed(initial) = installed else { panic!("initial package install") };
    assert_eq!(
        manager.check_update(&initial.manifest.pack_id, CancellationToken::new()).await,
        crate::manager::UpdateStatus::UpToDate,
    );
    *releases.case.lock() = InstallCase::Update;
    assert_eq!(
        manager.check_update(&initial.manifest.pack_id, CancellationToken::new()).await,
        crate::manager::UpdateStatus::Updated {
            previous_version: "2026.12.1".into(),
            new_version: "2026.12.2".into(),
        },
    );
    assert_eq!(manager.active().unwrap().manifest.version, "2026.12.2");
}

#[tokio::test]
async fn install_304_all_rejected_candidates_and_restart_preserve_active_pack() {
    let releases = Arc::new(Releases {
        case: Mutex::new(InstallCase::Good),
        arguments: Mutex::default(),
    });
    let root = tempfile::tempdir().unwrap();
    let manager = || {
        SourcePackManager::new(
            root.path(),
            b"fixture-local-key".to_vec(),
            releases.clone(),
            host(),
        )
    };
    let current = manager();
    let cancel = CancellationToken::new();
    let InstallOutcome::Installed(first) =
        current.install(SUBSCRIPTION, cancel.clone()).await.unwrap()
    else {
        panic!("first install")
    };
    assert!(first.identity.config_id.starts_with("pack:"));
    assert!(matches!(
        current.install(SUBSCRIPTION, cancel.clone()).await.unwrap(),
        InstallOutcome::NotModified(_)
    ));
    assert_eq!(
        *releases.arguments.lock(),
        [None, Some(crate::fixture_pack::ETAG.into())]
    );
    for (case, error) in [
        (InstallCase::BadHash, ErrorCode::PackVerificationFailed),
        (InstallCase::Missing, ErrorCode::PackVerificationFailed),
        (InstallCase::BadScript, ErrorCode::SiteUnavailable),
        (InstallCase::UnknownCapability, ErrorCode::PackIncompatible),
    ] {
        *releases.case.lock() = case;
        let Err(failure) = current.install(SUBSCRIPTION, cancel.clone()).await else {
            panic!("invalid update activated")
        };
        assert_eq!(failure.code, error);
        assert!(Arc::ptr_eq(&first, &current.active().unwrap()));
        let recovered = manager().recover(cancel.clone()).await.unwrap().unwrap();
        assert_eq!(recovered.identity, first.identity);
        assert_eq!(recovered.manifest.version, "2026.12.1");
        assert_eq!(
            recovered
                .runtime
                .search("sample", "样本剧", 1, false, cancel.clone())
                .await
                .unwrap()["list"][0]["vod_id"],
            "series-7"
        );
    }
    *releases.case.lock() = InstallCase::Update;
    let InstallOutcome::Installed(upgrade) = current.install(SUBSCRIPTION, cancel).await.unwrap()
    else {
        panic!("valid update")
    };
    assert_eq!(upgrade.manifest.version, "2026.12.2");
    assert_eq!(upgrade.identity.config_id, first.identity.config_id);
}

#[derive(Default)]
struct SearchFixture {
    config: String,
    calls: Mutex<HashMap<(String, u32), u32>>,
}

#[async_trait::async_trait]
impl SearchAdapter for SearchFixture {
    async fn search_site(
        &self,
        site: &SourceSite,
        _: &str,
        page: u32,
        _: bool,
        _: CancellationToken,
    ) -> Result<PageResult<SearchCard>, IrisError> {
        let key = site.key.as_str();
        let count = {
            let mut calls = self.calls.lock();
            let count = calls.entry((site.key.clone(), page)).or_default();
            *count += 1;
            *count
        };
        let (delay, titles): (u64, &[(&str, &str)]) = match (key, page) {
            ("a", 1) => (5, &[("1", "极地日记"), ("2", "星空旅行第二季")]),
            ("a", 2) => (5, &[("2", "星空旅行第二季")]),
            ("b", _) => (
                30,
                &[
                    ("1", "重看星空旅行特辑"),
                    ("2", "星空旅行（2024）"),
                    ("3", "星空之旅"),
                ],
            ),
            ("c", _) => (15, &[("1", "雨夜日记")]),
            ("d", _) if count == 1 => (500, &[]),
            ("d", _) => (5, &[]),
            ("e", _) => (20, &[]),
            _ => panic!("ineligible site received request: {key}"),
        };
        tokio::time::sleep(Duration::from_millis(delay)).await;
        let items = titles
            .iter()
            .map(|(id, title)| SearchCard {
                media_key: MediaKey {
                    config_id: self.config.clone(),
                    site_key: key.into(),
                    item_id: (*id).into(),
                },
                title: (*title).into(),
                vod_pic_landscape: None,
                vod_pic_hd: None,
                poster_url: None,
                remarks: None,
                year: None,
                site_name: None,
                pack_name: None,
            })
            .collect();
        Ok(PageResult {
            items,
            page,
            page_count: Some(if key == "a" { 2 } else { 1 }),
            next_cursor: None,
        })
    }
}

async fn collect(search: &mut SearchHandle) -> Vec<SiteSearchEvent> {
    tokio::time::timeout(Duration::from_secs(2), async {
        let mut events = Vec::new();
        while let Some(event) = search.recv().await {
            let finished = matches!(event, SiteSearchEvent::SearchFinished { .. });
            events.push(event);
            if finished {
                break;
            }
        }
        events
    })
    .await
    .unwrap()
}

fn search_identity() -> iris_model::VodPackIdentity {
    iris_model::VodPackIdentity {
        config_id: "pack:fixture".into(),
        pack_id: "test".into(),
        subscription_fingerprint: Vec::new(),
        pack_name: "test".into(),
    }
}

#[tokio::test]
async fn streamed_fixture_orders_sites_and_hits_and_isolates_retries() {
    let fixture = FixturePack::default();
    let sites = SourcePackRuntime::new(&fixture.bundle, &fixture.sites, host())
        .unwrap()
        .get_sites(CancellationToken::new())
        .await
        .unwrap();
    let sites: Vec<_> = sites
        .into_iter()
        .filter(|site| site.key.len() == 1)
        .collect();
    let identity = search_identity();
    let adapter = Arc::new(SearchFixture {
        config: identity.config_id.clone(),
        ..Default::default()
    });
    let coordinator = SearchCoordinator::new(5, Duration::from_millis(150));
    let mut search = coordinator.submit_with_adapter(
        identity,
        &sites,
        adapter.clone(),
        "星空旅行".into(),
        false,
    );
    let events = collect(&mut search).await;
    let order: Vec<_> = events
        .iter()
        .filter_map(|entry| match entry {
            SiteSearchEvent::SiteFinished { site_key, .. } => Some(site_key.as_str()),
            _ => None,
        })
        .collect();
    assert_eq!(order, ["a", "c", "e", "b", "d"]);
    assert!(events.iter().any(|event| matches!(event, SiteSearchEvent::SiteFinished { site_key, status: SiteSearchStatus::TimedOut, .. } if site_key == "d")));
    assert_eq!(
        search
            .sites()
            .iter()
            .map(|site| site.site_key.as_str())
            .collect::<Vec<_>>(),
        ["a", "b", "c", "e", "d"]
    );
    let ranked = search.hits();
    assert_eq!(
        ranked
            .iter()
            .map(|hit| hit.card.title.as_str())
            .collect::<Vec<_>>(),
        [
            "星空旅行（2024）",
            "星空旅行第二季",
            "重看星空旅行特辑",
            "极地日记",
            "雨夜日记",
            "星空之旅"
        ]
    );
    assert!(search.retry_failed(None));
    assert!(
        matches!(collect(&mut search).await.as_slice(), [SiteSearchEvent::SiteFinished { site_key, .. }, SiteSearchEvent::SearchFinished { .. }] if site_key == "d")
    );
    assert_eq!(search.hits(), ranked);
    assert!(search.next_page("a"));
    collect(&mut search).await;
    assert_eq!(search.hits(), ranked);
    assert_eq!(
        *adapter.calls.lock(),
        HashMap::from([
            (("a".into(), 1), 1),
            (("a".into(), 2), 1),
            (("b".into(), 1), 1),
            (("c".into(), 1), 1),
            (("d".into(), 1), 2),
            (("e".into(), 1), 1)
        ])
    );
}

#[tokio::test(flavor = "current_thread")]
async fn pending_search_recv_wakes_when_superseded() {
    let coordinator = SearchCoordinator::new(1, Duration::from_secs(1));
    let adapter = Arc::new(SearchFixture::default());
    let mut old = coordinator.submit_with_adapter(
        search_identity(),
        &[],
        adapter.clone(),
        "old".into(),
        false,
    );
    assert!(matches!(
        collect(&mut old).await.as_slice(),
        [SiteSearchEvent::SearchFinished { .. }]
    ));

    // The current-thread runtime polls recv before running the spawned submit.
    let fresh = tokio::spawn(async move {
        coordinator.submit_with_adapter(search_identity(), &[], adapter, "fresh".into(), false)
    });
    assert!(
        tokio::time::timeout(Duration::from_millis(200), old.recv())
            .await
            .unwrap()
            .is_none()
    );
    let mut fresh = fresh.await.unwrap();
    let id = fresh.request_id();
    assert!(
        matches!(collect(&mut fresh).await.as_slice(), [SiteSearchEvent::SearchFinished { request_id, .. }] if *request_id == id)
    );
}

#[test]
fn validates_manifest_path_segments_and_all_title_tiers() {
    let input = "星空旅行";
    for (title, tier) in [
        ("星空旅行", 0),
        ("星空旅行番外", 1),
        ("重看星空旅行", 2),
        ("星空之旅行", 3),
        ("星空之旅", 4),
        ("星夜晚歌", 4),
    ] {
        assert_eq!(title_tier(input, title), tier);
    }
    for segment in ["..", "a/b", "a\\b", "CON.txt", "x.", "..%2fetc"] {
        assert!(!crate::manifest::safe_path_segment(segment));
    }
    assert!(crate::manifest::safe_path_segment("community.example"));
}

#[tokio::test]
async fn five_exports_stream_capabilities_only_site_with_tier_and_pictures() {
    let fixture = FixturePack::default();
    let runtime = SourcePackRuntime::new(&fixture.bundle, &fixture.sites, host()).unwrap();
    let token = CancellationToken::new();
    let sites = runtime.get_sites(token.clone()).await.unwrap();
    assert_eq!(sites[0].capabilities.detail, Some(true));
    assert_eq!(sites[0].capabilities.play, Some(true));
    assert_eq!(sites[1].tier, None);
    let creds = serde_json::json!({});
    assert_eq!(runtime.get_capabilities(token.clone()).await.unwrap(), None);
    assert_eq!(runtime.verify_pan_creds("p139", &creds, token.clone()).await.unwrap(), None);
    assert_eq!(runtime.cleanup_pan_temp("p139", &creds, token).await.unwrap(), None);
    let pack = Arc::new(crate::ActivePack {
        identity: search_identity(), manifest: fixture.manifest, subscription_url: None,
        sites: sites[..1].into(), runtime,
    });
    let coordinator = SearchCoordinator::new(1, Duration::from_secs(1));
    let mut search = coordinator.submit(pack, "样本剧".into(), false);
    let events = collect(&mut search).await;
    let SiteSearchEvent::SiteFinished { tier, items, .. } = &events[0] else { panic!("site missing") };
    assert_eq!(*tier, Some(1));
    assert_eq!(items[0].card.vod_pic_landscape.as_deref(), Some("wide.jpg"));
    assert_eq!(items[0].card.vod_pic_hd.as_deref(), Some("hd.jpg"));
}

#[tokio::test]
async fn optional_exports_and_password_retry_keep_credentials_separate() {
    use serde_json::json;
    let fixture = FixturePack::default();
    let bundle = format!(r#"{}
        const retry = (creds, options) => options
            ? [creds, options.sharePassword, options.pwd]
            : {{error_code:'SHARE_PASSWORD_REQUIRED',message:'请输入提取码'}};
        Object.assign(__IRIS_SOURCES__, {{
            getCapabilities: () => ({{pans:['p139']}}),
            verifyPanCreds: async (id, creds) => [id, creds.session],
            cleanupPanTemp: (id, creds) => [id, creds.session],
            detail: (site, ids, creds, options) => retry(creds, options),
            play: (site, flag, token, creds, options) => retry(creds, options)
        }});"#, crate::fixture_pack::BUNDLE);
    let runtime = SourcePackRuntime::new(bundle.as_bytes(), &fixture.sites, host()).unwrap();
    let cancel = CancellationToken::new();
    let session = r#"{ "key": "value" }"#;
    let creds = json!({"session":session});
    assert_eq!(runtime.get_capabilities(cancel.clone()).await.unwrap(), Some(json!({"pans":["p139"]})));
    assert_eq!(runtime.verify_pan_creds("139", &creds, cancel.clone()).await.unwrap(),
        Some(json!(["p139", session])));
    assert_eq!(runtime.cleanup_pan_temp("xunlei", &creds, cancel.clone()).await.unwrap(),
        Some(json!(["thunder", session])));
    let ids = ["a".to_owned()];
    let first = runtime.detail("s", &ids, None, None, cancel.clone()).await.unwrap();
    assert_eq!(crate::output_error(&first).unwrap_err().code, ErrorCode::SharePasswordRequired);
    let password = Some("0123");
    let detail = runtime.detail("s", &ids, None, password, cancel.clone()).await.unwrap();
    let play = runtime.play("s", "flag", "ep", None, password, cancel).await.unwrap();
    assert_eq!(detail, json!([{}, "0123", "0123"]));
    assert_eq!(play, detail);
}

#[test]
fn source_error_codes_and_quota_message_survive() {
    for code in [
        ErrorCode::PanAuthRequired, ErrorCode::PanAuthExpired, ErrorCode::PanQuotaFull,
        ErrorCode::ShareInvalid, ErrorCode::SharePasswordRequired, ErrorCode::SiteUnavailable,
    ] {
        let message = "本月存储额度不足，升级VIP可继续接收";
        let value = serde_json::json!({"error_code":code.as_wire_code(), "message":message});
        let error = crate::output_error(&value).unwrap_err();
        assert_eq!(error.code, code);
        assert_eq!(error.message, message);
    }
}

#[test]
fn descriptor_capability_precedence_tier_range_and_source_pan_ids() {
    let sites = crate::manifest::parse_sites(serde_json::json!([
        {"key":"a","name":"A","searchable":true,"capabilities":{"search":false},"tier":5},
        {"key":"b","name":"B","searchable":false,"capabilities":{"search":true},"tier":4,
         "irisMeta":{"panDependencies":["p115","p123","p139","p189","thunder"]}},
        {"key":"c","name":"C","searchable":true}
    ])).unwrap();
    assert!(!sites[0].searchable);
    assert_eq!(sites[0].tier, None);
    assert!(sites[1].searchable && sites[2].searchable);
    assert_eq!(sites[1].tier, Some(4));
    assert_eq!(sites[1].iris_meta.pan_dependencies,
        [PanId::P115, PanId::P123, PanId::P139, PanId::P189, PanId::Xunlei]);
}
