use iris_model::CancellationToken;
use parking_lot::Mutex;
use reqwest::Client;
use std::{
    io,
    path::Path,
    sync::Arc,
    time::{Duration, Instant, SystemTime},
};
use tokio::{
    fs::{self, File, OpenOptions},
    io::{AsyncReadExt, AsyncWriteExt},
    sync::OnceCell,
};
use url::Url;

const FILE: &str = "torrent_trackers_cache.txt";
const TTL: Duration = Duration::from_secs(86_400);
const RETRY_DELAY: Duration = Duration::from_secs(300);
const REQUEST_TIMEOUT: Duration = Duration::from_secs(6);
const MAX_BODY: usize = 256 * 1024;
const MAX_TRACKERS: usize = 50;
const MIN_REFRESH_TRACKERS: usize = 5;

const SOURCES: &[&str] = &[
    "https://cf.trackerslist.com/best.txt",
    "https://fastly.jsdelivr.net/gh/XIU2/TrackersListCollection@master/best.txt",
    "https://gcore.jsdelivr.net/gh/XIU2/TrackersListCollection@master/best.txt",
    "https://cdn.jsdelivr.net/gh/XIU2/TrackersListCollection@master/best.txt",
    "https://fastly.jsdelivr.net/gh/ngosang/trackerslist@master/trackers_best.txt",
    "https://cdn.jsdelivr.net/gh/ngosang/trackerslist@master/trackers_best.txt",
    "https://raw.githubusercontent.com/XIU2/TrackersListCollection/master/best.txt",
    "https://raw.githubusercontent.com/ngosang/trackerslist/master/trackers_best.txt",
];

static REFRESH: tokio::sync::Mutex<()> = tokio::sync::Mutex::const_new(());

#[derive(Default)]
struct Snapshot {
    trackers: Option<Arc<[String]>>,
    modified: Option<SystemTime>,
    attempted: Option<Instant>,
}

#[derive(Default)]
pub(super) struct Cache {
    snapshot: OnceCell<Arc<Mutex<Snapshot>>>,
}

impl Cache {
    pub async fn pool(&self, root: &Path, lifetime: &CancellationToken) -> Option<Arc<[String]>> {
        let path = root.join(FILE);
        let snapshot = self
            .snapshot
            .get_or_init(|| async { Arc::new(Mutex::new(read(&path).await.unwrap_or_default())) })
            .await;
        let mut state = snapshot.lock();
        let pool = state.trackers.clone();
        let fresh = state
            .modified
            .and_then(|mtime| mtime.elapsed().ok())
            .is_some_and(|age| age < TTL);
        let cooling_down = state
            .attempted
            .is_some_and(|attempt| attempt.elapsed() < RETRY_DELAY);
        if fresh || cooling_down || lifetime.is_cancelled() {
            return pool;
        }
        let Ok(refresh) = REFRESH.try_lock() else {
            return pool;
        };
        state.attempted = Some(Instant::now());
        let snapshot = snapshot.clone();
        let lifetime = lifetime.clone();
        tokio::spawn(async move {
            let _refresh = refresh;
            let trackers = tokio::select! {
                biased;
                _ = lifetime.cancelled() => return,
                trackers = fetch() => trackers,
            };
            if let Some(trackers) = trackers {
                let _ = write(&path, &trackers).await;
                *snapshot.lock() = Snapshot {
                    trackers: Some(trackers.into()),
                    modified: Some(SystemTime::now()),
                    attempted: None,
                };
            }
        });
        pool
    }
}

async fn read(path: &Path) -> Option<Snapshot> {
    if !fs::symlink_metadata(path).await.ok()?.is_file() {
        return None;
    }
    let file = File::open(path).await.ok()?;
    let modified = file.metadata().await.ok()?.modified().ok();
    let mut bytes = Vec::new();
    file.take((MAX_BODY + 1) as u64)
        .read_to_end(&mut bytes)
        .await
        .ok()?;
    let trackers = parse(&bytes)?;
    (!trackers.is_empty()).then(|| Snapshot {
        trackers: Some(trackers.into()),
        modified,
        attempted: None,
    })
}

async fn write(path: &Path, trackers: &[String]) -> io::Result<()> {
    if let Some(dir) = path.parent().filter(|dir| !dir.as_os_str().is_empty()) {
        fs::create_dir_all(dir).await?;
    }
    let temp = path.with_extension(format!("{}.tmp", std::process::id()));
    let mut file = OpenOptions::new()
        .write(true)
        .create_new(true)
        .open(&temp)
        .await?;
    let contents = format!("{}\n", trackers.join("\n"));
    let written = async {
        file.write_all(contents.as_bytes()).await?;
        file.sync_all().await
    }
    .await;
    drop(file);
    let result = match written {
        Ok(()) => fs::rename(&temp, path).await,
        Err(error) => Err(error),
    };
    if result.is_err() {
        let _ = fs::remove_file(&temp).await;
    }
    result
}

async fn fetch() -> Option<Vec<String>> {
    let client = Client::builder()
        .https_only(true)
        .timeout(REQUEST_TIMEOUT)
        .build()
        .ok()?;
    for source in SOURCES {
        if let Some(trackers) = fetch_source(&client, source).await
            && trackers.len() >= MIN_REFRESH_TRACKERS
        {
            return Some(trackers);
        }
    }
    None
}

async fn fetch_source(client: &Client, source: &str) -> Option<Vec<String>> {
    let mut response = client
        .get(source)
        .send()
        .await
        .ok()?
        .error_for_status()
        .ok()?;
    let mut bytes = Vec::new();
    while let Some(chunk) = response.chunk().await.ok()? {
        if bytes.len() + chunk.len() > MAX_BODY {
            return None;
        }
        bytes.extend_from_slice(&chunk);
    }
    parse(&bytes)
}

pub(super) fn tracker_url(value: &str) -> Option<Url> {
    if value.len() > 4096 || value.chars().any(|c| c.is_whitespace() || c.is_control()) {
        return None;
    }
    let (scheme, _) = value.split_once("://")?;
    let url = Url::parse(value).ok()?;
    (scheme.eq_ignore_ascii_case(url.scheme())
        && matches!(url.scheme(), "udp" | "http" | "https" | "wss")
        && url.host().is_some()
        && url.username().is_empty()
        && url.password().is_none()
        && url.fragment().is_none()
        && url.as_str().len() <= 4096)
        .then_some(url)
}

fn parse(bytes: &[u8]) -> Option<Vec<String>> {
    if bytes.len() > MAX_BODY {
        return None;
    }
    let mut seen = std::collections::HashSet::new();
    Some(
        std::str::from_utf8(bytes)
            .ok()?
            .lines()
            .map(str::trim)
            .filter(|line| !line.is_empty() && !line.starts_with('#'))
            .filter_map(tracker_url)
            .filter_map(|url| {
                let url = String::from(url);
                seen.insert(url.clone()).then_some(url)
            })
            .take(MAX_TRACKERS)
            .collect(),
    )
}
