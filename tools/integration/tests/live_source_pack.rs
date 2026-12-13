use std::{
    collections::{BTreeMap, BTreeSet},
    path::Path,
    sync::{Arc, Mutex},
    time::Duration,
};

use iris_core::IrisCore;
use iris_model::{
    CancellationToken, ErrorCode, HttpFetcher, HttpRequest, HttpResponse, IrisError, MediaDetail,
    MemorySecureStore, PanId, RankedSearchHit, ShareResolveOutcome, SiteSearchEvent,
    SiteSearchStatus, SourceSite,
};
use iris_net::ReqwestHttpFetcher;
use iris_pan::{PanCredentials, PanEngine, PanTempCopyManager, detect_share};
use serde_json::{Value, json};
use tokio::{
    task::JoinSet,
    time::{Instant, timeout, timeout_at},
};

const SUBSCRIPTION: &str =
    "https://cdn.jsdelivr.net/gh/liaoyiheng/Iris-sources@main/dist/manifest.json";
const BUNDLE: &str = "https://cdn.jsdelivr.net/gh/liaoyiheng/Iris-sources@main/dist/bundle.js";
const SITES: &str = "https://cdn.jsdelivr.net/gh/liaoyiheng/Iris-sources@main/dist/sites.json";
const PANS: [(PanId, &str, &[&str]); 6] = [
    (PanId::Aliyun, "aliyun", &["refresh_token"]),
    (PanId::Baidu, "baidu", &["cookie"]),
    (PanId::P115, "p115", &["cookie"]),
    (
        PanId::P189,
        "p189",
        &[
            "access_token",
            "family_session_key",
            "family_session_secret",
            "session_key",
            "session_secret",
        ],
    ),
    (PanId::Quark, "quark", &["cookie"]),
    (PanId::Uc, "uc", &["cookie"]),
];

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct ManifestRequest {
    conditional: bool,
    status: u16,
}

struct LiveFetcher {
    upstream: ReqwestHttpFetcher,
    manifest: Mutex<Vec<ManifestRequest>>,
    artifacts: Mutex<BTreeMap<&'static str, usize>>,
    source_statuses: Mutex<BTreeMap<String, BTreeMap<String, usize>>>,
}

#[async_trait::async_trait]
impl HttpFetcher for LiveFetcher {
    async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
        let manifest = request.url == SUBSCRIPTION;
        let conditional = request.headers.contains_key("If-None-Match");
        let artifact = match request.url.as_str() {
            BUNDLE => Some("bundle.js"),
            SITES => Some("sites.json"),
            _ => None,
        };
        let host = request
            .resolved_url()
            .ok()
            .and_then(|url| url.host_str().map(str::to_owned));
        let result = self.upstream.send(request).await;
        if let Ok(response) = &result {
            if manifest {
                self.manifest.lock().unwrap().push(ManifestRequest {
                    conditional,
                    status: response.status,
                });
            } else if let Some(artifact) = artifact {
                self.artifacts
                    .lock()
                    .unwrap()
                    .insert(artifact, response.body.len());
            }
        }
        if !manifest
            && artifact.is_none()
            && let Some(host) = host
        {
            let status = match &result {
                Ok(response) => response.status.to_string(),
                Err(error) => error.code.as_wire_code().into(),
            };
            *self
                .source_statuses
                .lock()
                .unwrap()
                .entry(host)
                .or_default()
                .entry(status)
                .or_default() += 1;
        }
        result
    }
}

#[tokio::test]
#[ignore = "requires the official CDN and live upstream sites"]
async fn live_published_source_pack_install_search_and_pan_verify() {
    let cache = tempfile::tempdir().expect("create live-test cache");
    let store = Arc::new(MemorySecureStore::default());
    let credentials = PanCredentials::new(store.clone());
    let pans = load_credentials(&credentials);
    let http = Arc::new(LiveFetcher {
        upstream: ReqwestHttpFetcher::new().expect("create live HTTP client"),
        manifest: Mutex::default(),
        artifacts: Mutex::default(),
        source_statuses: Mutex::default(),
    });
    let core = Arc::new(
        IrisCore::open_in_memory(cache.path().into(), store, http.clone())
            .expect("open live test core with in-memory SQLite"),
    );
    verify_pans(&core, &pans).await;
    http.source_statuses.lock().unwrap().clear();
    if let Some((pan, token)) = install_and_search(&core, &http, &pans).await {
        let engine = PanEngine::new(
            Arc::new(http.upstream.clone()),
            credentials,
            PanTempCopyManager::default(),
        );
        check_share(&engine, pan, &token).await;
    }
}

async fn install_and_search(
    core: &IrisCore,
    http: &LiveFetcher,
    pans: &[PanId],
) -> Option<(PanId, String)> {
    let params = json!({"subscriptionUrl":SUBSCRIPTION});
    let installed = required(core, "source_pack.install_or_update", &params).await;
    let status = &installed["status"];
    assert_eq!(status["installed"], true);
    assert_eq!(status["packId"], "irisoptic-sources-official");
    let sites: Vec<SourceSite> =
        serde_json::from_value(status["sites"].clone()).expect("decode site list");
    assert_eq!(sites.len(), 9);
    assert!(sites.iter().all(|site| site.iris_meta.enabled));
    println!(
        "installed pack={} version={} siteCount={} verifiedArtifactBytes={:?}",
        status["packId"],
        status["version"],
        sites.len(),
        http.artifacts.lock().unwrap()
    );
    println!(
        "sites={:?}",
        sites.iter().map(|site| &site.key).collect::<Vec<_>>()
    );

    let updated = required(core, "source_pack.install_or_update", &params).await;
    let requests = http.manifest.lock().unwrap().clone();
    println!(
        "manifest requests={requests:?} reused304={}",
        updated["unchanged304"]
    );
    assert_eq!(
        requests,
        [
            ManifestRequest {
                conditional: false,
                status: 200
            },
            ManifestRequest {
                conditional: true,
                status: 304
            }
        ]
    );
    assert_eq!(updated["unchanged304"], true);
    assert_eq!(updated["status"]["configId"], status["configId"]);

    let search = timeout(
        Duration::from_secs(20),
        required(
            core,
            "source_pack.search_sync",
            &json!({"query":"流浪地球"}),
        ),
    )
    .await
    .expect("cross-site search exceeded 20 seconds");
    let events: Vec<SiteSearchEvent> =
        serde_json::from_value(search["siteResults"].clone()).expect("decode site search results");
    let hits: Vec<RankedSearchHit> =
        serde_json::from_value(search["rankedHits"].clone()).expect("decode ranked search hits");
    let mut finished = 0;
    for event in events {
        if let SiteSearchEvent::SiteFinished {
            site_key,
            status,
            items,
            ..
        } = event
        {
            finished += 1;
            let outcome = match status {
                SiteSearchStatus::Ready => "ready",
                SiteSearchStatus::Empty => "empty",
                SiteSearchStatus::Failed { error } => error.code.as_wire_code(),
                SiteSearchStatus::TimedOut => "timeout",
                SiteSearchStatus::Cancelled => "cancelled",
            };
            println!(
                "search site={site_key} status={outcome} hits={}",
                items.len()
            );
        }
    }
    assert!(
        finished > 0,
        "cross-site search produced no site completions"
    );
    println!(
        "search outcome={} sites={finished} rankedHits={}",
        search["outcome"],
        hits.len()
    );
    let share = check_site_detail(core, &hits, pans).await;
    println!(
        "site HTTP statuses={:?}",
        http.source_statuses.lock().unwrap()
    );
    share
}

async fn check_site_detail(
    core: &IrisCore,
    hits: &[RankedSearchHit],
    pans: &[PanId],
) -> Option<(PanId, String)> {
    let deadline = Instant::now() + Duration::from_secs(20);
    let mut sites = BTreeSet::new();
    let first_per_site = hits
        .iter()
        .filter(|hit| sites.insert(&hit.card.media_key.site_key));
    for hit in first_per_site.take(4) {
        let key = &hit.card.media_key;
        let result = timeout_at(
            deadline,
            rpc(core, "source_pack.site_detail", &json!({"mediaKey": key})),
        )
        .await;
        match result {
            Ok(response) if response["ok"] == true => {
                let detail: MediaDetail =
                    serde_json::from_value(response["data"]["detail"].clone())
                        .expect("decode detail lines and episodes");
                let episodes: usize = detail.lines.iter().map(|line| line.episodes.len()).sum();
                println!(
                    "site_detail site={} lines={} episodes={episodes}",
                    key.site_key,
                    detail.lines.len()
                );
                if let Some(share) = detail
                    .lines
                    .iter()
                    .flat_map(|line| &line.episodes)
                    .find_map(|episode| {
                        let share = detect_share(&episode.token)?;
                        (share.file_id.is_none() && pans.contains(&share.pan_id))
                            .then(|| (share.pan_id, episode.token.clone()))
                    })
                {
                    return Some(share);
                }
            }
            Ok(response) => println!(
                "site_detail site={} errorCode={}",
                key.site_key,
                error_code(&response)
            ),
            Err(_) => break,
        }
    }
    println!(
        "share listing skipped: no available detail with a share-level link for a configured pan"
    );
    None
}

async fn check_share(engine: &PanEngine, pan: PanId, token: &str) {
    assert!(
        detect_share(token).is_some_and(|share| share.file_id.is_none()),
        "share smoke test accepts listings only"
    );
    let cancel = CancellationToken::new();
    let _cancel_on_drop = cancel.clone().drop_guard();
    let result = timeout(
        Duration::from_secs(25),
        engine.resolve_share(pan, token, None, None, cancel),
    )
    .await;
    let pan = pan.as_str();
    match result {
        Ok(ShareResolveOutcome::Files { items, next_cursor }) => {
            println!(
                "share listing panId={pan} files={} hasNextPage={}",
                items.len(),
                next_cursor.is_some()
            );
        }
        Ok(ShareResolveOutcome::Error { error_code, .. }) => {
            println!(
                "share listing panId={pan} errorCode={}",
                error_code.as_wire_code()
            );
        }
        Err(_) => println!("share listing panId={pan} errorCode=TIMEOUT"),
        Ok(_) => panic!("share listing unexpectedly returned a non-listing outcome"),
    }
}

fn load_credentials(credentials: &PanCredentials) -> Vec<PanId> {
    let root = Path::new(env!("CARGO_MANIFEST_DIR")).join("../..");
    let bytes = match std::fs::read(root.join("irisoptic-pan-creds.json")) {
        Ok(bytes) => bytes,
        Err(error) if error.kind() == std::io::ErrorKind::NotFound => {
            println!("pan.verify skipped: local credential file absent");
            return Vec::new();
        }
        Err(_) => panic!("could not read local credential file"),
    };
    let document: Value =
        serde_json::from_slice(&bytes).unwrap_or_else(|_| panic!("invalid local credential JSON"));
    PANS.iter()
        .filter_map(|(pan, key, allowed)| {
            let fields: BTreeMap<_, _> = allowed
                .iter()
                .filter_map(|field| {
                    document[key][field]
                        .as_str()
                        .filter(|value| !value.trim().is_empty())
                        .map(|value| ((*field).to_owned(), value.to_owned()))
                })
                .collect();
            if fields.is_empty() {
                return None;
            }
            let saved = credentials
                .replace(*pan, 0, fields)
                .unwrap_or_else(|_| panic!("could not store test account in memory"));
            assert!(saved.is_some(), "could not initialize test account");
            Some(*pan)
        })
        .collect()
}

async fn verify_pans(core: &Arc<IrisCore>, pans: &[PanId]) {
    let mut requests = JoinSet::new();
    for &pan in pans {
        let core = core.clone();
        requests.spawn(async move {
            let response = timeout(
                Duration::from_secs(25),
                rpc(&core, "pan.verify", &json!({"panId":pan})),
            )
            .await;
            let report = match response {
                Ok(response) if response["ok"] == true => {
                    json!({"panId":pan,"valid":response["data"]["account"]["state"] == "ready"})
                }
                Ok(response) => {
                    json!({"panId":pan,"valid":false,"errorCode":error_code(&response)})
                }
                Err(_) => json!({"panId":pan,"valid":false,"errorCode":"TIMEOUT"}),
            };
            (pan, report)
        });
    }
    let mut reports = BTreeMap::new();
    while let Some(result) = requests.join_next().await {
        let (pan, report) = result.unwrap_or_else(|_| panic!("pan.verify task failed"));
        reports.insert(pan, report);
    }
    for report in reports.values() {
        println!("pan.verify {report}");
    }
}

async fn rpc(core: &IrisCore, method: &str, params: &Value) -> Value {
    serde_json::from_str(&core.call_json(method, &params.to_string()).await)
        .unwrap_or_else(|_| panic!("invalid JSON envelope from {method}"))
}

async fn required(core: &IrisCore, method: &str, params: &Value) -> Value {
    let response = rpc(core, method, params).await;
    assert!(
        response["ok"] == true,
        "{method} failed with {}",
        error_code(&response)
    );
    response["data"].clone()
}

fn error_code(response: &Value) -> &'static str {
    serde_json::from_value::<ErrorCode>(response["error"]["code"].clone())
        .map_or("UNKNOWN", ErrorCode::as_wire_code)
}
