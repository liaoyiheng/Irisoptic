use std::collections::HashMap;
use std::sync::Mutex;
#[cfg(not(test))]
use std::sync::OnceLock;
use std::time::{Duration, Instant};

const MAX_CACHE_ENTRIES: usize = 64;
const TEMP_DIR_TTL: Duration = Duration::from_secs(30 * 60);
const ALIYUN_AUTH_TTL: Duration = Duration::from_secs(90 * 60);
const BAIDU_TOKEN_TTL: Duration = Duration::from_secs(30 * 60);

/// Cached Aliyun Drive short-lived access token and drive metadata.
#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct CachedAliyunAuth {
    pub access_token: String,
    pub drive_id: Option<String>,
    pub nickname: Option<String>,
}

#[derive(Debug, Clone)]
struct TimedEntry<V> {
    value: V,
    expires_at: Instant,
}

#[derive(Debug, Default)]
pub(crate) struct PanRuntimeCache {
    temp_dirs: Mutex<HashMap<(String, u64), TimedEntry<String>>>,
    aliyun_auth: Mutex<HashMap<u64, TimedEntry<CachedAliyunAuth>>>,
    baidu_bdstoken: Mutex<HashMap<u64, TimedEntry<String>>>,
}

impl PanRuntimeCache {
    pub(crate) fn new() -> Self {
        Self::default()
    }

    pub(crate) fn get_temp_dir(&self, pan: &str, cred_key: &str) -> Option<String> {
        let key = (pan.to_string(), fingerprint(cred_key));
        get_entry(&self.temp_dirs, &key, Instant::now())
    }

    pub(crate) fn put_temp_dir(&self, pan: &str, cred_key: &str, dir_fid: String) {
        if dir_fid.is_empty() {
            return;
        }
        let key = (pan.to_string(), fingerprint(cred_key));
        put_entry(&self.temp_dirs, key, dir_fid, TEMP_DIR_TTL, Instant::now());
    }

    pub(crate) fn invalidate_temp_dir(&self, pan: &str, cred_key: &str) {
        let key = (pan.to_string(), fingerprint(cred_key));
        if let Ok(mut guard) = self.temp_dirs.lock() {
            guard.remove(&key);
        }
    }

    pub(crate) fn get_aliyun_auth(&self, refresh_token: &str) -> Option<CachedAliyunAuth> {
        get_entry(&self.aliyun_auth, &fingerprint(refresh_token), Instant::now())
    }

    pub(crate) fn put_aliyun_auth(&self, refresh_token: &str, auth: CachedAliyunAuth) {
        put_entry(
            &self.aliyun_auth,
            fingerprint(refresh_token),
            auth,
            ALIYUN_AUTH_TTL,
            Instant::now(),
        );
    }

    pub(crate) fn invalidate_aliyun_auth(&self, refresh_token: &str) {
        if let Ok(mut guard) = self.aliyun_auth.lock() {
            guard.remove(&fingerprint(refresh_token));
        }
    }

    pub(crate) fn get_baidu_bdstoken(&self, cookie: &str) -> Option<String> {
        get_entry(&self.baidu_bdstoken, &fingerprint(cookie), Instant::now())
    }

    pub(crate) fn put_baidu_bdstoken(&self, cookie: &str, token: String) {
        if token.is_empty() {
            return;
        }
        put_entry(
            &self.baidu_bdstoken,
            fingerprint(cookie),
            token,
            BAIDU_TOKEN_TTL,
            Instant::now(),
        );
    }

    pub(crate) fn invalidate_baidu_bdstoken(&self, cookie: &str) {
        if let Ok(mut guard) = self.baidu_bdstoken.lock() {
            guard.remove(&fingerprint(cookie));
        }
    }
}

fn get_entry<K, V>(map: &Mutex<HashMap<K, TimedEntry<V>>>, key: &K, now: Instant) -> Option<V>
where
    K: Eq + std::hash::Hash,
    V: Clone,
{
    let mut guard = map.lock().ok()?;
    let expired = guard
        .get(key)
        .is_some_and(|entry| entry.expires_at <= now);
    if expired {
        guard.remove(key);
        return None;
    }
    guard.get(key).map(|entry| entry.value.clone())
}

fn put_entry<K, V>(
    map: &Mutex<HashMap<K, TimedEntry<V>>>,
    key: K,
    value: V,
    ttl: Duration,
    now: Instant,
) where
    K: Eq + std::hash::Hash,
{
    let Ok(mut guard) = map.lock() else {
        return;
    };
    guard.retain(|_, entry| entry.expires_at > now);
    if guard.len() >= MAX_CACHE_ENTRIES && !guard.contains_key(&key) {
        guard.clear();
    }
    guard.insert(
        key,
        TimedEntry {
            value,
            expires_at: now + ttl,
        },
    );
}

fn fingerprint(raw: &str) -> u64 {
    let mut hash: u64 = 0xcbf29ce484222325;
    for byte in raw.as_bytes() {
        hash ^= u64::from(*byte);
        hash = hash.wrapping_mul(0x100000001b3);
    }
    hash
}

#[cfg(not(test))]
fn global() -> &'static PanRuntimeCache {
    static CACHE: OnceLock<PanRuntimeCache> = OnceLock::new();
    CACHE.get_or_init(PanRuntimeCache::new)
}

#[cfg(not(test))]
pub(crate) fn get_temp_dir(pan: &str, cred_key: &str) -> Option<String> {
    global().get_temp_dir(pan, cred_key)
}

#[cfg(test)]
pub(crate) fn get_temp_dir(_pan: &str, _cred_key: &str) -> Option<String> {
    None
}

#[cfg(not(test))]
pub(crate) fn put_temp_dir(pan: &str, cred_key: &str, dir_fid: String) {
    global().put_temp_dir(pan, cred_key, dir_fid);
}

#[cfg(test)]
pub(crate) fn put_temp_dir(_pan: &str, _cred_key: &str, _dir_fid: String) {}

#[cfg(not(test))]
pub(crate) fn invalidate_temp_dir(pan: &str, cred_key: &str) {
    global().invalidate_temp_dir(pan, cred_key);
}

#[cfg(test)]
pub(crate) fn invalidate_temp_dir(_pan: &str, _cred_key: &str) {}

#[cfg(not(test))]
pub(crate) fn get_aliyun_auth(refresh_token: &str) -> Option<CachedAliyunAuth> {
    global().get_aliyun_auth(refresh_token)
}

#[cfg(test)]
pub(crate) fn get_aliyun_auth(_refresh_token: &str) -> Option<CachedAliyunAuth> {
    None
}

#[cfg(not(test))]
pub(crate) fn put_aliyun_auth(refresh_token: &str, auth: CachedAliyunAuth) {
    global().put_aliyun_auth(refresh_token, auth);
}

#[cfg(test)]
pub(crate) fn put_aliyun_auth(_refresh_token: &str, _auth: CachedAliyunAuth) {}

#[cfg(not(test))]
pub(crate) fn invalidate_aliyun_auth(refresh_token: &str) {
    global().invalidate_aliyun_auth(refresh_token);
}

#[cfg(test)]
pub(crate) fn invalidate_aliyun_auth(_refresh_token: &str) {}

#[cfg(not(test))]
pub(crate) fn get_baidu_bdstoken(cookie: &str) -> Option<String> {
    global().get_baidu_bdstoken(cookie)
}

#[cfg(test)]
pub(crate) fn get_baidu_bdstoken(_cookie: &str) -> Option<String> {
    None
}

#[cfg(not(test))]
pub(crate) fn put_baidu_bdstoken(cookie: &str, token: String) {
    global().put_baidu_bdstoken(cookie, token);
}

#[cfg(test)]
pub(crate) fn put_baidu_bdstoken(_cookie: &str, _token: String) {}

#[cfg(not(test))]
pub(crate) fn invalidate_baidu_bdstoken(cookie: &str) {
    global().invalidate_baidu_bdstoken(cookie);
}

#[cfg(test)]
pub(crate) fn invalidate_baidu_bdstoken(_cookie: &str) {}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn caches_and_invalidates_temp_dirs_by_pan_and_cred() {
        let cache = PanRuntimeCache::new();
        assert_eq!(cache.get_temp_dir("quark", "cookie-a"), None);

        cache.put_temp_dir("quark", "cookie-a", "fid-1".into());
        cache.put_temp_dir("uc", "cookie-a", "fid-2".into());
        assert_eq!(cache.get_temp_dir("quark", "cookie-a").as_deref(), Some("fid-1"));
        assert_eq!(cache.get_temp_dir("uc", "cookie-a").as_deref(), Some("fid-2"));
        assert_eq!(cache.get_temp_dir("quark", "cookie-b"), None);

        cache.invalidate_temp_dir("quark", "cookie-a");
        assert_eq!(cache.get_temp_dir("quark", "cookie-a"), None);
        assert_eq!(cache.get_temp_dir("uc", "cookie-a").as_deref(), Some("fid-2"));
    }

    #[test]
    fn caches_aliyun_auth_and_baidu_token() {
        let cache = PanRuntimeCache::new();
        let auth = CachedAliyunAuth {
            access_token: "at-1".into(),
            drive_id: Some("drv-1".into()),
            nickname: Some("User".into()),
        };
        cache.put_aliyun_auth("rt-1", auth.clone());
        assert_eq!(cache.get_aliyun_auth("rt-1"), Some(auth));
        cache.invalidate_aliyun_auth("rt-1");
        assert_eq!(cache.get_aliyun_auth("rt-1"), None);

        cache.put_baidu_bdstoken("BDUSS=1", "bdt-1".into());
        assert_eq!(cache.get_baidu_bdstoken("BDUSS=1").as_deref(), Some("bdt-1"));
        cache.invalidate_baidu_bdstoken("BDUSS=1");
        assert_eq!(cache.get_baidu_bdstoken("BDUSS=1"), None);
    }

    #[test]
    fn evicts_expired_entries_on_read() {
        let map: Mutex<HashMap<u64, TimedEntry<String>>> = Mutex::new(HashMap::new());
        let now = Instant::now();
        put_entry(&map, 1, "v".into(), Duration::from_millis(10), now);
        assert_eq!(get_entry(&map, &1, now + Duration::from_millis(5)).as_deref(), Some("v"));
        assert_eq!(get_entry(&map, &1, now + Duration::from_millis(15)), None);
    }
}
