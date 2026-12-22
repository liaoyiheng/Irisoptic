use super::*;
use iris_model::CancellationToken;
use std::fs;
use std::io::Write;
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};
use tokio::runtime::{Builder, Handle, RuntimeFlavor};

const DISK_DETAIL_CAPACITY: usize = 24;
static TEMP_FILE_SEQUENCE: AtomicU64 = AtomicU64::new(0);
#[derive(Serialize, Deserialize)]
struct DiskEntry<T> {
    saved_at_unix_secs: u64,
    config_hash: [u8; 32],
    value: T,
}

#[derive(Deserialize)]
struct DiskHeader {
    config_hash: [u8; 32],
}

fn remove_files(dir: &Path, keep_config_hash: Option<[u8; 32]>) {
    for entry in directory_entries(dir) {
        if !is_cache_file(&entry.file_name().to_string_lossy()) {
            continue;
        }
        let path = entry.path();
        if let Some(keep) = keep_config_hash
            && fs::read(&path)
                .ok()
                .and_then(|bytes| serde_json::from_slice::<DiskHeader>(&bytes).ok())
                .is_some_and(|header| header.config_hash == keep)
        {
            continue;
        }
        let _ = fs::remove_file(path);
    }
}

fn read_disk<T: DeserializeOwned>(
    dir: &Path,
    name: &str,
    config_hash: [u8; 32],
    ttl: u64,
) -> Option<(T, u64)> {
    let bytes = fs::read(dir.join(name)).ok()?;
    let entry: DiskEntry<T> = serde_json::from_slice(&bytes).ok()?;
    let age = unix_seconds()?.checked_sub(entry.saved_at_unix_secs)?;
    (entry.config_hash == config_hash && age <= ttl).then_some((entry.value, age))
}

fn write_disk<T: Serialize>(
    dir: &Path,
    name: &str,
    config_hash: [u8; 32],
    value: &T,
) -> Option<()> {
    let entry = DiskEntry {
        saved_at_unix_secs: unix_seconds()?,
        config_hash,
        value,
    };
    let bytes = serde_json::to_vec(&entry).ok()?;
    fs::create_dir_all(dir).ok()?;
    let seq = TEMP_FILE_SEQUENCE.fetch_add(1, Ordering::Relaxed);
    let temp = dir.join(format!("{name}.tmp.{}.{seq}", std::process::id()));
    let mut file = fs::OpenOptions::new()
        .write(true)
        .create_new(true)
        .open(&temp)
        .ok()?;
    let written = file.write_all(&bytes);
    drop(file);
    let result = written.and_then(|()| fs::rename(&temp, dir.join(name)));
    if result.is_err() {
        let _ = fs::remove_file(temp);
    }
    result.ok()
}

fn unix_seconds() -> Option<u64> {
    Some(SystemTime::now().duration_since(UNIX_EPOCH).ok()?.as_secs())
}

pub(super) fn directory_entries(dir: &Path) -> impl Iterator<Item = fs::DirEntry> {
    fs::read_dir(dir)
        .into_iter()
        .flatten()
        .filter_map(Result::ok)
}

fn is_subject_file(name: &str) -> bool {
    name.strip_prefix("subject_")
        .and_then(|id| id.strip_suffix(".json"))
        .is_some_and(is_numeric_id)
}

pub(super) fn is_numeric_id(id: &str) -> bool {
    !id.is_empty() && id.bytes().all(|byte| byte.is_ascii_digit())
}

fn is_cache_file(name: &str) -> bool {
    matches!(
        name,
        "calendar.json" | "browse_default.json" | "browse_rank.json"
    ) || is_subject_file(name)
}

fn prune_subjects(dir: &Path) {
    let mut subjects: Vec<_> = directory_entries(dir)
        .filter(|entry| is_subject_file(&entry.file_name().to_string_lossy()))
        .map(|entry| {
            let modified = entry
                .metadata()
                .and_then(|metadata| metadata.modified())
                .ok();
            (modified, entry.path())
        })
        .collect();
    subjects.sort_unstable();
    let excess = subjects.len().saturating_sub(DISK_DETAIL_CAPACITY);
    for (_, path) in subjects.into_iter().take(excess) {
        let _ = fs::remove_file(path);
    }
}

// Fence stale writes against config cleanup, including detached blocking tasks.
static MUTATIONS: parking_lot::Mutex<()> = parking_lot::Mutex::new(());

pub(crate) fn remove_disk_cache(dir: &Path, keep: Option<TokenHash>) {
    let dir = dir.to_owned();
    let clear = move || {
        let _guard = MUTATIONS.lock();
        remove_files(&dir, keep);
    };
    // set_config is synchronous and guarantees deletion before returning.
    // An isolated blocking pool avoids waiting on the caller's own pool when
    // set_config itself is invoked from a blocking worker with limited capacity.
    static CLEANUP: std::sync::LazyLock<std::io::Result<tokio::runtime::Runtime>> =
        std::sync::LazyLock::new(|| {
            Builder::new_current_thread()
                .max_blocking_threads(1)
                .build()
        });
    let Ok(runtime) = CLEANUP.as_ref() else {
        return;
    };
    let (tx, rx) = std::sync::mpsc::channel();
    runtime.spawn_blocking(move || {
        clear();
        let _ = tx.send(());
    });
    let wait = || {
        let _ = rx.recv();
    };
    if Handle::try_current().is_ok_and(|h| h.runtime_flavor() == RuntimeFlavor::MultiThread) {
        tokio::task::block_in_place(wait);
    } else {
        wait();
    }
}

pub(super) async fn read<T: DeserializeOwned + Send + 'static>(
    dir: &Path,
    name: &str,
    hash: TokenHash,
    ttl: u64,
) -> Option<(T, u64)> {
    let dir = dir.to_owned();
    let name = name.to_owned();
    tokio::task::spawn_blocking(move || read_disk(&dir, &name, hash, ttl))
        .await
        .ok()?
}

pub(super) async fn write<T: Serialize + Send + 'static>(
    dir: PathBuf,
    name: String,
    hash: TokenHash,
    value: T,
    cancel: CancellationToken,
) -> Option<()> {
    tokio::task::spawn_blocking(move || {
        let _guard = MUTATIONS.lock();
        if cancel.is_cancelled() {
            return None;
        }
        write_disk(&dir, &name, hash, &value)?;
        if is_subject_file(&name) {
            prune_subjects(&dir);
        }
        Some(())
    })
    .await
    .ok()?
}
