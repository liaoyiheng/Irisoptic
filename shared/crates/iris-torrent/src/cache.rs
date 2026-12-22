use super::MIB;
use parking_lot::Mutex;
use std::{
    collections::HashMap,
    fs,
    path::{Path, PathBuf},
    sync::{Arc, OnceLock, Weak},
};

type Lease = tokio::sync::Mutex<()>;

pub(super) fn lease(root: &Path) -> Arc<Lease> {
    static ACTIVE: OnceLock<Mutex<HashMap<PathBuf, Weak<Lease>>>> = OnceLock::new();
    let mut roots = ACTIVE.get_or_init(Default::default).lock();
    roots.retain(|_, weak| weak.strong_count() > 0);
    let entry = roots.entry(root.to_owned()).or_default();
    if let Some(current) = entry.upgrade() {
        return current;
    }
    let next = Arc::new(Lease::new(()));
    *entry = Arc::downgrade(&next);
    next
}

pub async fn sweep_stale_cache(cache_root: &Path) -> u64 {
    let dir = cache_root.join("torrent");
    let Ok(guard) = lease(cache_root).try_lock_owned() else {
        return 0;
    };
    tokio::task::spawn_blocking(move || {
        let _guard = guard;
        sweep(&dir)
    })
    .await
    .unwrap_or_default()
}

pub const DEFAULT_CACHE_LIMIT_BYTES: u64 = 2 * 1024 * MIB;

fn sweep(dir: &Path) -> u64 {
    visit_parts(dir, true)
}

pub(crate) fn usage(dir: &Path) -> u64 {
    visit_parts(dir, false)
}

// Only the native layout torrent/<task>/<hex>.part belongs to this sweep.
// Leave unknown files, nested directories, links and the sibling DHT state alone.
fn visit_parts(dir: &Path, clear: bool) -> u64 {
    if !dir.symlink_metadata().is_ok_and(|m| m.is_dir()) {
        return 0;
    }
    let mut bytes = 0;
    for entry in dir.read_dir().into_iter().flatten().flatten() {
        if !entry.file_type().is_ok_and(|kind| kind.is_dir()) {
            continue;
        }
        let path = entry.path();
        for part in path.read_dir().into_iter().flatten().flatten() {
            let name = part.file_name();
            let Some(stem) = name.to_str().and_then(|name| name.strip_suffix(".part")) else {
                continue;
            };
            if stem.is_empty() || !stem.bytes().all(|b| b.is_ascii_hexdigit()) {
                continue;
            }
            let Ok(meta) = part.metadata() else { continue };
            if meta.is_file() && (!clear || fs::remove_file(part.path()).is_ok()) {
                bytes += meta.len();
            }
        }
        if clear {
            let _ = fs::remove_dir(&path);
        }
    }
    bytes
}
