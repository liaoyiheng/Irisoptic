use std::{
    collections::{BTreeMap, HashMap},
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
async fn fixture_calls_all_seven_methods_and_plays_selected_episode() {
    let fixture = FixturePack::default();
    let runtime = SourcePackRuntime::new(&fixture.bundle, &fixture.sites, host()).unwrap();
    let cancel = CancellationToken::new();
    runtime.init(cancel.clone()).await.unwrap();
    assert_eq!(
        runtime.get_sites(cancel.clone()).await.unwrap()[0].key,
        "sample"
    );
    assert_eq!(
        runtime.home("sample", false, cancel.clone()).await.unwrap()["class"][0]["type_id"],
        "tv"
    );
    assert_eq!(
        runtime
            .category("sample", "tv", 1, false, &BTreeMap::new(), cancel.clone())
            .await
            .unwrap()["list"][0]["vod_id"],
        "series-7"
    );
    let search = runtime
        .search("sample", "样本剧", 1, false, cancel.clone())
        .await
        .unwrap();
    let ids = [search["list"][0]["vod_id"].as_str().unwrap().to_owned()];
    let detail = runtime
        .detail("sample", &ids, None, cancel.clone())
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
            CancellationToken::new(),
        )
        .await
        .unwrap();
    assert_eq!(success["error_code"], "PAN_AUTH_REQUIRED");
    assert_eq!(success["pan"], "quark");
    assert_eq!(success["hidden"], true);
    assert_eq!(success["argCount"], 3);
    let wrong_file = runtime
        .play("pan", "网盘", "E01", Some(scope), CancellationToken::new())
        .await
        .unwrap();
    assert_eq!(wrong_file["error_code"], "PAN_PERMISSION_DENIED");
    assert_eq!(*host_pan.files.lock(), ["E02"]);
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
            "星空之旅",
            "极地日记",
            "雨夜日记"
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
        ("星空之旅", 3),
        ("星夜晚歌", 4),
    ] {
        assert_eq!(title_tier(input, title), tier);
    }
    for segment in ["..", "a/b", "a\\b", "CON.txt", "x.", "..%2fetc"] {
        assert!(!crate::manifest::safe_path_segment(segment));
    }
    assert!(crate::manifest::safe_path_segment("community.example"));
}
