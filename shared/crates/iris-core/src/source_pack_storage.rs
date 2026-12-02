#[cfg(feature = "js-runtime")]
use std::fs;
#[cfg(feature = "js-runtime")]
use std::path::{Path, PathBuf};
#[cfg(feature = "js-runtime")]
use std::time::{SystemTime, UNIX_EPOCH};

use iris_model::{IrisError, SourcePackStatus};
#[cfg(feature = "js-runtime")]
use iris_model::{HeaderEntry, SourcePackManifest, SourcePackSiteDescriptor};
#[cfg(feature = "js-runtime")]
use iris_net::{HttpFetcher, RichHttpRequest, RichHttpResponse};
use iris_store::IrisStore;
use serde::{Deserialize, Serialize};
#[cfg(feature = "js-runtime")]
use sha2::{Digest, Sha256};
#[cfg(feature = "js-runtime")]
use tokio_util::sync::CancellationToken;

pub(crate) const SOURCE_PACK_STATE_SETTING_KEY: &str = "source_pack_state_json";
#[cfg(feature = "js-runtime")]
const MAX_ASSET_FETCH_BYTES: usize = 32 * 1024 * 1024;
#[cfg(feature = "js-runtime")]
const HTTP_TIMEOUT_MS: u64 = 15_000;

/// Persisted pointer to an installed source-pack version on disk.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub(crate) struct SourcePackVersionPointer {
    pub pack_id: String,
    pub version: String,
    pub dir: String,
    pub manifest_url: String,
    pub etag: Option<String>,
    pub bundle_sha256: String,
    pub sites_version: String,
    pub updated_at_ms: i64,
}

/// Persisted current/previous pointers stored in `app_settings`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
pub(crate) struct SourcePackPersistedState {
    pub current: Option<SourcePackVersionPointer>,
    pub previous: Option<SourcePackVersionPointer>,
}

#[cfg(feature = "js-runtime")]
pub(crate) fn now_epoch_ms() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

pub(crate) fn default_uninstalled_status() -> SourcePackStatus {
    SourcePackStatus {
        installed: false,
        manifest_url: String::new(),
        pack_id: String::new(),
        name: String::new(),
        version: String::new(),
        sites_version: String::new(),
        enabled_site_count: 0,
        host_api_version: 0,
        min_host_version: String::new(),
        host_version_warning: None,
        updated_at_ms: 0,
        last_error: None,
    }
}

pub(crate) fn read_persisted_state(store: &IrisStore) -> Result<SourcePackPersistedState, IrisError> {
    let Some(raw) = store.get_setting(SOURCE_PACK_STATE_SETTING_KEY)? else {
        return Ok(SourcePackPersistedState::default());
    };
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Ok(SourcePackPersistedState::default());
    }
    serde_json::from_str(trimmed).map_err(|e| {
        IrisError::Parse(format!(
            "invalid persisted source pack state JSON: {e}"
        ))
    })
}

#[cfg(feature = "js-runtime")]
pub(crate) fn write_persisted_state(
    store: &IrisStore,
    state: &SourcePackPersistedState,
) -> Result<(), IrisError> {
    let json = serde_json::to_string(state)
        .map_err(|e| IrisError::Internal(format!("serialize source pack state failed: {e}")))?;
    store.set_setting(SOURCE_PACK_STATE_SETTING_KEY, &json)
}

pub(crate) fn clear_persisted_state(store: &IrisStore) -> Result<(), IrisError> {
    store.set_setting(SOURCE_PACK_STATE_SETTING_KEY, "")
}

#[cfg(feature = "js-runtime")]
pub(crate) fn sha256_lower_hex(bytes: &[u8]) -> String {
    let digest = Sha256::digest(bytes);
    let mut out = String::with_capacity(digest.len() * 2);
    for b in digest {
        use std::fmt::Write;
        let _ = write!(&mut out, "{b:02x}");
    }
    out
}

#[cfg(feature = "js-runtime")]
pub(crate) fn verify_bytes_sha256(
    bytes: &[u8],
    expected_hex: &str,
    expected_size: Option<u64>,
    label: &str,
) -> Result<(), IrisError> {
    let normalized_expected = expected_hex.trim().to_ascii_lowercase();
    if normalized_expected.is_empty() {
        return Err(IrisError::InvalidInput(format!(
            "{label} sha256 must not be empty"
        )));
    }
    if let Some(size) = expected_size.filter(|&s| s > 0) {
        if bytes.len() as u64 != size {
            return Err(IrisError::InvalidInput(format!(
                "{label} byte size mismatch: expected {size}, got {}",
                bytes.len()
            )));
        }
    }
    let actual = sha256_lower_hex(bytes);
    if actual != normalized_expected {
        return Err(IrisError::InvalidInput(format!(
            "{label} sha256 mismatch: expected {normalized_expected}, got {actual}"
        )));
    }
    Ok(())
}

/// Returns `true` if semantic version `required` is strictly greater than `current`.
#[cfg(feature = "js-runtime")]
pub(crate) fn is_version_greater(required: &str, current: &str) -> bool {
    let Some(req) = parse_semver_tuple(required) else {
        return false;
    };
    let Some(cur) = parse_semver_tuple(current) else {
        return false;
    };
    req > cur
}

#[cfg(feature = "js-runtime")]
fn parse_semver_tuple(raw: &str) -> Option<(u64, u64, u64)> {
    let trimmed = raw.trim().trim_start_matches(['v', 'V']);
    if trimmed.is_empty() {
        return None;
    }
    let core = trimmed
        .split(['-', '+'])
        .next()
        .unwrap_or_default()
        .trim();
    let mut parts = core.split('.');
    let major = parts.next()?.parse::<u64>().ok()?;
    let minor = parts.next().unwrap_or("0").parse::<u64>().ok()?;
    let patch = parts.next().unwrap_or("0").parse::<u64>().ok()?;
    Some((major, minor, patch))
}

#[cfg(feature = "js-runtime")]
pub(crate) fn validate_safe_path_segment(value: &str, field: &str) -> Result<(), IrisError> {
    let trimmed = value.trim();
    if trimmed.is_empty()
        || trimmed == "."
        || trimmed == ".."
        || trimmed.contains('/')
        || trimmed.contains('\\')
        || trimmed.contains("..")
    {
        return Err(IrisError::InvalidInput(format!(
            "invalid {field} path segment: '{value}'"
        )));
    }
    Ok(())
}

#[cfg(feature = "js-runtime")]
pub(crate) fn extract_header_ignore_case(headers: &[HeaderEntry], name: &str) -> Option<String> {
    headers
        .iter()
        .find(|h| h.name.eq_ignore_ascii_case(name))
        .map(|h| h.value.trim().to_string())
        .filter(|v| !v.is_empty())
}

#[cfg(feature = "js-runtime")]
pub(crate) async fn send_checked_rich_get(
    fetcher: &dyn HttpFetcher,
    url: &str,
    headers: Vec<HeaderEntry>,
    max_bytes: Option<usize>,
    allow_not_modified: bool,
    cancel: CancellationToken,
) -> Result<RichHttpResponse, IrisError> {
    let req = RichHttpRequest {
        method: "GET".to_string(),
        url: url.to_string(),
        headers,
        body: None,
        follow_redirects: true,
        timeout_ms: Some(HTTP_TIMEOUT_MS),
        max_bytes: Some(max_bytes.unwrap_or(MAX_ASSET_FETCH_BYTES)),
    };
    let resp = fetcher.send_rich_request(req, cancel).await;
    if let Some(kind) = resp.error_kind {
        let msg = resp
            .error_message
            .unwrap_or_else(|| format!("HTTP error ({})", kind.as_str()));
        return Err(IrisError::Network(msg));
    }
    if allow_not_modified && resp.status == 304 {
        return Ok(resp);
    }
    if !(200..300).contains(&resp.status) {
        return Err(IrisError::Network(format!(
            "unexpected HTTP status {} for {url}",
            resp.status
        )));
    }
    if resp.truncated {
        return Err(IrisError::Network(format!(
            "response payload truncated for {url}"
        )));
    }
    Ok(resp)
}

#[cfg(feature = "js-runtime")]
pub(crate) fn pack_version_dir(cache_root: &Path, pack_id: &str, version: &str) -> PathBuf {
    cache_root
        .join("source_packs")
        .join(pack_id.trim())
        .join(version.trim())
}

#[cfg(feature = "js-runtime")]
pub(crate) fn stage_pack_files(
    cache_root: &Path,
    pack_id: &str,
    version: &str,
    manifest_bytes: &[u8],
    bundle_bytes: &[u8],
    sites_bytes: &[u8],
) -> Result<PathBuf, IrisError> {
    let pack_root = cache_root.join("source_packs").join(pack_id.trim());
    fs::create_dir_all(&pack_root)
        .map_err(|e| IrisError::Storage(format!("create source pack dir failed: {e}")))?;

    let staged_name = format!(
        ".staging-{}-{}",
        version.trim(),
        now_epoch_ms().max(0)
    );
    let staged_dir = pack_root.join(staged_name);
    if staged_dir.exists() {
        let _ = fs::remove_dir_all(&staged_dir);
    }
    fs::create_dir_all(&staged_dir)
        .map_err(|e| IrisError::Storage(format!("create staging dir failed: {e}")))?;

    let write_res = (|| -> Result<(), IrisError> {
        write_atomic_file(&staged_dir.join("manifest.json"), manifest_bytes)?;
        write_atomic_file(&staged_dir.join("bundle.js"), bundle_bytes)?;
        write_atomic_file(&staged_dir.join("sites.json"), sites_bytes)?;
        Ok(())
    })();

    if let Err(err) = write_res {
        let _ = fs::remove_dir_all(&staged_dir);
        return Err(err);
    }
    Ok(staged_dir)
}

#[cfg(feature = "js-runtime")]
pub(crate) fn promote_staged_dir(staged_dir: &Path, target_dir: &Path) -> Result<(), IrisError> {
    if let Some(parent) = target_dir.parent() {
        fs::create_dir_all(parent)
            .map_err(|e| IrisError::Storage(format!("create target parent dir failed: {e}")))?;
    }
    if target_dir.exists() {
        fs::remove_dir_all(target_dir)
            .map_err(|e| IrisError::Storage(format!("replace existing pack dir failed: {e}")))?;
    }
    fs::rename(staged_dir, target_dir)
        .map_err(|e| IrisError::Storage(format!("promote staged pack dir failed: {e}")))?;
    Ok(())
}

#[cfg(feature = "js-runtime")]
pub(crate) fn read_pack_files_from_dir(
    dir: &Path,
) -> Result<(SourcePackManifest, String, String), IrisError> {
    let manifest_bytes = fs::read(dir.join("manifest.json"))
        .map_err(|e| IrisError::Storage(format!("read cached manifest.json failed: {e}")))?;
    let manifest: SourcePackManifest = serde_json::from_slice(&manifest_bytes)
        .map_err(|e| IrisError::Parse(format!("parse cached manifest.json failed: {e}")))?;

    let bundle_bytes = fs::read(dir.join("bundle.js"))
        .map_err(|e| IrisError::Storage(format!("read cached bundle.js failed: {e}")))?;
    verify_bytes_sha256(
        &bundle_bytes,
        &manifest.bundle.sha256,
        Some(manifest.bundle.size),
        "cached bundle.js",
    )?;

    let sites_bytes = fs::read(dir.join("sites.json"))
        .map_err(|e| IrisError::Storage(format!("read cached sites.json failed: {e}")))?;
    verify_bytes_sha256(
        &sites_bytes,
        &manifest.sites_config.sha256,
        None,
        "cached sites.json",
    )?;

    let bundle_js = String::from_utf8(bundle_bytes)
        .map_err(|e| IrisError::Parse(format!("cached bundle.js is not valid UTF-8: {e}")))?;
    let sites_json = String::from_utf8(sites_bytes)
        .map_err(|e| IrisError::Parse(format!("cached sites.json is not valid UTF-8: {e}")))?;
    Ok((manifest, bundle_js, sites_json))
}

#[cfg(feature = "js-runtime")]
pub(crate) fn validate_manifest_basics(
    manifest: &SourcePackManifest,
    max_host_api_version: u32,
) -> Result<(), IrisError> {
    if manifest.host_api_version == 0 || manifest.host_api_version > max_host_api_version {
        return Err(IrisError::InvalidInput(format!(
            "unsupported source pack hostApiVersion {} (supported: 1..={max_host_api_version})",
            manifest.host_api_version
        )));
    }
    validate_safe_path_segment(&manifest.pack_id, "packId")?;
    validate_safe_path_segment(&manifest.version, "version")?;
    Ok(())
}

#[cfg(feature = "js-runtime")]
pub(crate) async fn load_or_fetch_bundle_bytes(
    fetcher: &dyn HttpFetcher,
    bundle_url: &str,
    expected_sha256: &str,
    expected_size: u64,
    prev_bundle_sha: Option<&str>,
    prev_dir: Option<&Path>,
    cancel: CancellationToken,
) -> Result<Vec<u8>, IrisError> {
    if prev_bundle_sha == Some(expected_sha256) {
        if let Some(dir) = prev_dir {
            let candidate_path = dir.join("bundle.js");
            if let Ok(cached_bytes) = fs::read(&candidate_path) {
                if verify_bytes_sha256(
                    &cached_bytes,
                    expected_sha256,
                    Some(expected_size),
                    "cached bundle.js",
                )
                .is_ok()
                {
                    return Ok(cached_bytes);
                }
            }
        }
    }

    let resp = send_checked_rich_get(fetcher, bundle_url, Vec::new(), None, false, cancel).await?;
    verify_bytes_sha256(&resp.body, expected_sha256, Some(expected_size), "bundle.js")?;
    Ok(resp.body)
}

#[cfg(feature = "js-runtime")]
pub(crate) async fn fetch_verified_sites_bytes(
    fetcher: &dyn HttpFetcher,
    sites_url: &str,
    expected_sha256: &str,
    cancel: CancellationToken,
) -> Result<(Vec<u8>, String), IrisError> {
    let resp = send_checked_rich_get(fetcher, sites_url, Vec::new(), None, false, cancel).await?;
    verify_bytes_sha256(&resp.body, expected_sha256, None, "sites.json")?;
    let sites_json = String::from_utf8(resp.body.clone())
        .map_err(|e| IrisError::Parse(format!("sites.json is not valid UTF-8: {e}")))?;
    Ok((resp.body, sites_json))
}

#[cfg(feature = "js-runtime")]
pub(crate) fn update_not_modified_timestamp(
    store: &IrisStore,
    manifest_url: &str,
    updated_at_ms: i64,
) {
    if let Ok(mut persisted) = read_persisted_state(store) {
        if let Some(ref mut cur) = persisted.current {
            if cur.manifest_url == manifest_url {
                cur.updated_at_ms = updated_at_ms;
                let _ = write_persisted_state(store, &persisted);
            }
        }
    }
}

#[cfg(feature = "js-runtime")]
pub(crate) fn persist_activated_pointer(
    store: &IrisStore,
    new_pointer: SourcePackVersionPointer,
) -> Result<(), IrisError> {
    let mut persisted = read_persisted_state(store).unwrap_or_default();
    if let Some(prev_cur) = persisted.current.take() {
        if prev_cur.version != new_pointer.version || prev_cur.dir != new_pointer.dir {
            persisted.previous = Some(prev_cur);
        }
    }
    persisted.current = Some(new_pointer);
    write_persisted_state(store, &persisted)
}

#[cfg(feature = "js-runtime")]
pub(crate) fn build_installed_status(
    manifest: &SourcePackManifest,
    manifest_url: &str,
    core_version: &str,
    sites: &[SourcePackSiteDescriptor],
    updated_at_ms: i64,
    last_error: Option<String>,
) -> SourcePackStatus {
    let host_version_warning = if !manifest.min_host_version.trim().is_empty()
        && is_version_greater(&manifest.min_host_version, core_version)
    {
        Some(format!(
            "source pack requires host version >= {} (current: {core_version})",
            manifest.min_host_version
        ))
    } else {
        None
    };
    let enabled_site_count = sites.iter().filter(|s| s.iris_meta.enabled).count() as u32;
    SourcePackStatus {
        installed: true,
        manifest_url: manifest_url.to_string(),
        pack_id: manifest.pack_id.clone(),
        name: manifest.name.clone(),
        version: manifest.version.clone(),
        sites_version: manifest.sites_config.version.clone(),
        enabled_site_count,
        host_api_version: manifest.host_api_version,
        min_host_version: manifest.min_host_version.clone(),
        host_version_warning,
        updated_at_ms,
        last_error,
    }
}

#[cfg(feature = "js-runtime")]
fn write_atomic_file(path: &Path, bytes: &[u8]) -> Result<(), IrisError> {
    let file_name = path
        .file_name()
        .and_then(|s| s.to_str())
        .unwrap_or("asset");
    let tmp_path = path.with_file_name(format!(".{file_name}.tmp"));
    fs::write(&tmp_path, bytes)
        .map_err(|e| IrisError::Storage(format!("write temp file {} failed: {e}", tmp_path.display())))?;
    fs::rename(&tmp_path, path)
        .map_err(|e| IrisError::Storage(format!("rename temp file {} failed: {e}", path.display())))?;
    Ok(())
}
