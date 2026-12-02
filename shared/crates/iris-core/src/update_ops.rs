use std::cmp::Ordering;
use std::fs::{self, File};
use std::io::Read;
use std::path::Path;
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use iris_model::IrisError;
use iris_net::DownloadProgress;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use tokio_util::sync::CancellationToken;

use crate::IrisCore;

pub const APP_UPDATE_MANIFEST_URL_KEY: &str = "app_update_manifest_url";
pub const APP_UPDATE_MIRROR_URLS_KEY: &str = "app_update_mirror_urls";
pub const APP_UPDATE_IGNORED_VERSION_KEY: &str = "app_update_ignored_version";

const MANIFEST_FETCH_TIMEOUT: Duration = Duration::from_secs(12);
const SHA256_HEX_LEN: usize = 64;
const HASH_BUFFER_SIZE: usize = 64 * 1024;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct AppUpdateConfig {
    pub manifest_url: String,
    pub mirror_urls: Vec<String>,
    pub ignored_version: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct AppUpdatePackage {
    pub platform: String,
    pub arch: String,
    #[serde(rename = "packageType", alias = "package_type")]
    pub package_type: String,
    pub url: String,
    #[serde(default)]
    pub mirrors: Vec<String>,
    pub sha256: String,
    #[serde(default)]
    pub size: u64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct AppUpdateCheckResult {
    pub has_update: bool,
    pub is_ignored: bool,
    pub current_version: String,
    pub latest_version: String,
    pub version_code: u64,
    pub channel: String,
    pub published_at: String,
    pub release_notes: String,
    pub mandatory: bool,
    pub source_url: String,
    pub package: Option<AppUpdatePackage>,
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum AppUpdateDownloadState {
    #[default]
    Idle,
    Downloading,
    Verifying,
    Ready,
    Failed,
    Cancelled,
}

impl AppUpdateDownloadState {
    pub fn as_str(&self) -> &'static str {
        match self {
            Self::Idle => "idle", Self::Downloading => "downloading", Self::Verifying => "verifying",
            Self::Ready => "ready", Self::Failed => "failed", Self::Cancelled => "cancelled",
        }
    }
}

#[derive(Debug, Default, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct AppUpdateDownloadStatus {
    pub state: AppUpdateDownloadState,
    pub version: String,
    pub package_type: String,
    pub downloaded_bytes: u64,
    pub total_bytes: u64,
    pub percent: u8,
    pub speed_bytes_per_sec: u64,
    pub local_path: Option<String>,
    pub error: Option<String>,
}

#[derive(Debug, Default)]
pub(crate) struct AppUpdateRuntime {
    pub(crate) status: AppUpdateDownloadStatus,
    pub(crate) cancel: Option<CancellationToken>,
    pub(crate) active_id: u64,
}

#[derive(Debug, Deserialize)]
struct ParsedManifest {
    #[serde(rename = "schemaVersion", alias = "schema_version", default = "default_schema_version")]
    schema_version: u32,
    #[serde(default = "default_channel")]
    channel: String,
    version: String,
    #[serde(rename = "versionCode", alias = "version_code", default)]
    version_code: u64,
    #[serde(rename = "publishedAt", alias = "published_at", default)]
    published_at: String,
    #[serde(rename = "releaseNotes", alias = "release_notes", default)]
    release_notes: String,
    #[serde(default)]
    mandatory: bool,
    packages: Vec<AppUpdatePackage>,
}

struct SpeedTracker { started_at: Instant, window_at: Instant, window_bytes: u64, last_speed: u64 }
impl SpeedTracker {
    fn new() -> Self { let now = Instant::now(); Self { started_at: now, window_at: now, window_bytes: 0, last_speed: 0 } }
    fn record(&mut self, downloaded: u64) -> u64 {
        let elapsed = self.window_at.elapsed();
        if elapsed >= Duration::from_millis(250) {
            let instant = (downloaded.saturating_sub(self.window_bytes) as f64 / elapsed.as_secs_f64()) as u64;
            self.last_speed = if self.last_speed == 0 { instant } else { (self.last_speed * 3 + instant * 7) / 10 };
            self.window_at = Instant::now();
            self.window_bytes = downloaded;
        } else if self.last_speed == 0 && downloaded > 0 {
            let secs = self.started_at.elapsed().as_secs_f64();
            if secs > 0.001 { self.last_speed = (downloaded as f64 / secs) as u64; }
        }
        self.last_speed
    }
}

struct DownloadResetGuard { runtime: Arc<Mutex<AppUpdateRuntime>>, download_id: u64, armed: bool }
impl Drop for DownloadResetGuard {
    fn drop(&mut self) {
        if !self.armed { return; }
        if let Some(mut guard) = self.runtime.lock().ok().filter(|g| g.active_id == self.download_id) {
            guard.cancel = None;
            if matches!(guard.status.state, AppUpdateDownloadState::Downloading | AppUpdateDownloadState::Verifying) {
                guard.status.state = AppUpdateDownloadState::Cancelled;
                guard.status.speed_bytes_per_sec = 0;
            }
        }
    }
}

impl IrisCore {
    pub fn get_app_update_config(&self) -> Result<AppUpdateConfig, IrisError> {
        let manifest_url = self.store.get_setting(APP_UPDATE_MANIFEST_URL_KEY)?.unwrap_or_default().trim().to_string();
        let mirror_urls = self.store.get_setting(APP_UPDATE_MIRROR_URLS_KEY)?.map(|raw| parse_stored_mirror_urls(&raw)).transpose()?.unwrap_or_default();
        let ignored_version = self.store.get_setting(APP_UPDATE_IGNORED_VERSION_KEY)?.unwrap_or_default().trim().to_string();
        Ok(AppUpdateConfig { manifest_url, mirror_urls, ignored_version })
    }

    pub fn save_app_update_config(&self, manifest_url: &str, mirror_urls: &[String]) -> Result<AppUpdateConfig, IrisError> {
        let trimmed_manifest = manifest_url.trim().to_string();
        if !trimmed_manifest.is_empty() && !is_valid_http_url(&trimmed_manifest) {
            return Err(IrisError::InvalidInput("更新源地址必须是有效的 http(s) URL".to_string()));
        }
        let cleaned_mirrors = dedup_http_urls(mirror_urls.iter().map(String::as_str), "备用镜像地址")?;
        let mirrors_json = serde_json::to_string(&cleaned_mirrors).map_err(|e| IrisError::Internal(format!("serialize mirror_urls failed: {e}")))?;
        self.store.set_setting(APP_UPDATE_MANIFEST_URL_KEY, &trimmed_manifest)?;
        self.store.set_setting(APP_UPDATE_MIRROR_URLS_KEY, &mirrors_json)?;
        let ignored_version = self.store.get_setting(APP_UPDATE_IGNORED_VERSION_KEY)?.unwrap_or_default().trim().to_string();
        Ok(AppUpdateConfig { manifest_url: trimmed_manifest, mirror_urls: cleaned_mirrors, ignored_version })
    }

    pub fn set_ignored_update_version(&self, version: &str) -> Result<(), IrisError> {
        self.store.set_setting(APP_UPDATE_IGNORED_VERSION_KEY, version.trim())
    }

    pub fn compare_semver(current: &str, latest: &str) -> Ordering {
        let ((maj_a, min_a, pat_a, pre_a), (maj_b, min_b, pat_b, pre_b)) = (parse_semver_parts(current), parse_semver_parts(latest));
        let core_cmp = (maj_a, min_a, pat_a).cmp(&(maj_b, min_b, pat_b));
        if core_cmp != Ordering::Equal { return core_cmp; }
        match (pre_a, pre_b) {
            (None, None) => Ordering::Equal,
            (Some(_), None) => Ordering::Less,
            (None, Some(_)) => Ordering::Greater,
            (Some(a), Some(b)) => compare_prerelease(a, b),
        }
    }

    pub async fn check_app_update(&self, current_version: &str, current_version_code: u64, platform: &str, arch: &str, include_ignored: bool) -> Result<AppUpdateCheckResult, IrisError> {
        let config = self.get_app_update_config()?;
        let mut candidates = Vec::new();
        if !config.manifest_url.is_empty() { candidates.push(config.manifest_url.clone()); }
        for m in &config.mirror_urls { if !m.is_empty() && !candidates.contains(m) { candidates.push(m.clone()); } }
        if candidates.is_empty() { return Err(IrisError::InvalidInput("未配置在线更新源地址".to_string())); }

        let (source_url, manifest) = self.fetch_first_valid_manifest(&candidates, platform, arch).await?;
        let package = select_matching_package(&manifest.packages, platform, arch)?;
        let is_newer = match Self::compare_semver(current_version, &manifest.version) {
            Ordering::Less => true,
            Ordering::Equal => manifest.version_code > 0 && current_version_code > 0 && manifest.version_code > current_version_code,
            Ordering::Greater => false,
        };
        let version_ignored = is_newer && !manifest.mandatory && !config.ignored_version.is_empty() && config.ignored_version == manifest.version;
        let has_update = is_newer && package.is_some() && (include_ignored || !version_ignored);
        Ok(AppUpdateCheckResult {
            has_update, is_ignored: version_ignored, current_version: current_version.trim().to_string(),
            latest_version: manifest.version, version_code: manifest.version_code, channel: manifest.channel,
            published_at: manifest.published_at, release_notes: manifest.release_notes, mandatory: manifest.mandatory,
            source_url, package,
        })
    }

    pub async fn download_app_update(&self, version: &str, package: &AppUpdatePackage, cache_dir: &Path) -> Result<AppUpdateDownloadStatus, IrisError> {
        let version = version.trim();
        if version.is_empty() { return Err(IrisError::InvalidInput("更新版本号不能为空".to_string())); }
        let expected_sha256 = validate_sha256_hex(&package.sha256)?;
        let mut raw_urls = vec![package.url.as_str()];
        raw_urls.extend(package.mirrors.iter().map(String::as_str));
        let download_urls = dedup_http_urls(raw_urls.into_iter().filter(|s| !s.trim().is_empty()), "安装包地址")?;
        if download_urls.is_empty() { return Err(IrisError::InvalidInput("安装包地址不能为空".to_string())); }

        let updates_dir = cache_dir.join("updates");
        let filename = sanitize_package_filename(&package.url, version, &package.package_type);
        let final_path = updates_dir.join(&filename);
        let part_path = updates_dir.join(format!("{filename}.part"));
        let (cancel, download_id) = self.acquire_download_slot(version, package)?;
        let mut drop_guard = DownloadResetGuard { runtime: Arc::clone(&self.app_update), download_id, armed: true };

        if final_path.is_file() {
            let (p, exp) = (final_path.clone(), expected_sha256.clone());
            if let Ok(Ok((true, size))) = tokio::task::spawn_blocking(move || verify_file_sha256_blocking(&p, &exp)).await {
                drop_guard.armed = false;
                return Ok(self.finish_download_ready(size, &final_path));
            }
        }
        if let Err(err) = fs::create_dir_all(&updates_dir) {
            drop_guard.armed = false;
            return Err(self.fail_download(IrisError::Storage(format!("创建更新目录失败: {err}"))));
        }
        if let Err(err) = self.download_with_mirrors(&download_urls, &part_path, package.size, &cancel).await {
            let _ = fs::remove_file(&part_path);
            drop_guard.armed = false;
            if matches!(err, IrisError::Cancelled) || cancel.is_cancelled() {
                self.set_terminal_state(AppUpdateDownloadState::Cancelled, None);
                return Err(IrisError::Cancelled);
            }
            return Err(self.fail_download(err));
        }
        let result = self.verify_and_promote_package(&part_path, &final_path, &expected_sha256, &cancel).await;
        drop_guard.armed = false;
        result
    }

    pub fn get_app_update_download_status(&self) -> AppUpdateDownloadStatus { self.app_update.lock().expect("app_update lock").status.clone() }
    pub fn cancel_app_update_download(&self) -> bool { self.app_update.lock().expect("app_update lock").cancel.as_ref().is_some_and(|t| { t.cancel(); true }) }
    pub fn reset_app_update_download_status(&self) {
        let mut guard = self.app_update.lock().expect("app_update lock");
        if let Some(token) = guard.cancel.take() { token.cancel(); }
        guard.status = AppUpdateDownloadStatus::default();
    }

    async fn fetch_first_valid_manifest(&self, candidates: &[String], platform: &str, arch: &str) -> Result<(String, ParsedManifest), IrisError> {
        let mut last_err = IrisError::Network("未能获取到有效的更新清单".to_string());
        for url in candidates {
            if !is_valid_http_url(url) { last_err = IrisError::InvalidInput(format!("非法更新源地址: {url}")); continue; }
            let cancel = CancellationToken::new();
            let raw_json = match tokio::time::timeout(MANIFEST_FETCH_TIMEOUT, self.fetcher.get_text(url, &[], cancel.clone())).await {
                Ok(Ok(text)) => text,
                Ok(Err(err)) => { tracing::warn!(url = %url, error = %err, "manifest fetch failed"); last_err = err; continue; }
                Err(_) => { cancel.cancel(); tracing::warn!(url = %url, "manifest fetch timed out"); last_err = IrisError::Network(format!("获取更新清单超时: {url}")); continue; }
            };
            match parse_remote_manifest(&raw_json, platform, arch) {
                Ok(parsed) => return Ok((url.clone(), parsed)),
                Err(err) => { tracing::warn!(url = %url, error = %err, "manifest parse failed"); last_err = err; }
            }
        }
        Err(last_err)
    }

    fn acquire_download_slot(&self, version: &str, package: &AppUpdatePackage) -> Result<(CancellationToken, u64), IrisError> {
        let mut guard = self.app_update.lock().expect("app_update lock");
        if matches!(guard.status.state, AppUpdateDownloadState::Downloading | AppUpdateDownloadState::Verifying) {
            return Err(IrisError::InvalidInput("已有更新正在下载".to_string()));
        }
        let cancel = CancellationToken::new();
        guard.active_id = guard.active_id.wrapping_add(1);
        let id = guard.active_id;
        guard.cancel = Some(cancel.clone());
        guard.status = AppUpdateDownloadStatus { state: AppUpdateDownloadState::Downloading, version: version.to_string(), package_type: package.package_type.clone(), total_bytes: package.size, ..AppUpdateDownloadStatus::default() };
        Ok((cancel, id))
    }

    async fn download_with_mirrors(&self, urls: &[String], part_path: &Path, expected_size: u64, cancel: &CancellationToken) -> Result<u64, IrisError> {
        let mut last_err = IrisError::Network("所有下载地址均失败".to_string());
        for url in urls {
            if cancel.is_cancelled() { return Err(IrisError::Cancelled); }
            let _ = fs::remove_file(part_path);
            let runtime = Arc::clone(&self.app_update);
            let tracker = Arc::new(Mutex::new(SpeedTracker::new()));
            let on_progress = Arc::new(move |progress: DownloadProgress| {
                let speed = tracker.lock().map(|mut t| t.record(progress.downloaded_bytes)).unwrap_or(0);
                if let Ok(mut guard) = runtime.lock() {
                    let total = progress.total_bytes.unwrap_or(expected_size);
                    guard.status.downloaded_bytes = progress.downloaded_bytes;
                    guard.status.total_bytes = total;
                    guard.status.percent = if total == 0 { 0 } else { ((progress.downloaded_bytes.saturating_mul(100)) / total).min(100) as u8 };
                    guard.status.speed_bytes_per_sec = speed;
                }
            });
            match self.fetcher.download_to_file(url, &[], part_path, on_progress, cancel.clone()).await {
                Ok(written) => return Ok(written),
                Err(IrisError::Cancelled) => return Err(IrisError::Cancelled),
                Err(err) => { tracing::warn!(url = %url, error = %err, "package download failed, trying mirror"); let _ = fs::remove_file(part_path); last_err = err; }
            }
        }
        Err(last_err)
    }

    async fn verify_and_promote_package(&self, part_path: &Path, final_path: &Path, expected_sha256: &str, cancel: &CancellationToken) -> Result<AppUpdateDownloadStatus, IrisError> {
        {
            let mut guard = self.app_update.lock().expect("app_update lock");
            guard.status.state = AppUpdateDownloadState::Verifying;
            guard.status.speed_bytes_per_sec = 0;
        }

        let (p, exp) = (part_path.to_path_buf(), expected_sha256.to_string());
        let verify_res = tokio::task::spawn_blocking(move || verify_file_sha256_blocking(&p, &exp))
            .await
            .map_err(|err| IrisError::Internal(format!("SHA-256 verification task failed: {err}")))?;
        let outcome = (|| -> Result<u64, IrisError> {
            if cancel.is_cancelled() { return Err(IrisError::Cancelled); }
            let (matched, file_size) = verify_res?;
            if !matched { return Err(IrisError::InvalidInput("SHA-256 校验失败，已清理损坏安装包".to_string())); }
            promote_part_file(part_path, final_path)?;
            Ok(file_size)
        })();
        match outcome {
            Ok(file_size) => Ok(self.finish_download_ready(file_size, final_path)),
            Err(IrisError::Cancelled) => { let _ = fs::remove_file(part_path); self.set_terminal_state(AppUpdateDownloadState::Cancelled, None); Err(IrisError::Cancelled) }
            Err(err) => { let _ = fs::remove_file(part_path); Err(self.fail_download(err)) }
        }
    }

    fn finish_download_ready(&self, file_size: u64, final_path: &Path) -> AppUpdateDownloadStatus {
        let mut guard = self.app_update.lock().expect("app_update lock");
        guard.cancel = None;
        guard.status = AppUpdateDownloadStatus {
            state: AppUpdateDownloadState::Ready, downloaded_bytes: file_size, total_bytes: file_size,
            percent: 100, speed_bytes_per_sec: 0, local_path: Some(final_path.to_string_lossy().into_owned()),
            error: None, ..std::mem::take(&mut guard.status)
        };
        guard.status.clone()
    }

    fn fail_download(&self, err: IrisError) -> IrisError { self.set_terminal_state(AppUpdateDownloadState::Failed, Some(err.to_string())); err }
    fn set_terminal_state(&self, state: AppUpdateDownloadState, error: Option<String>) {
        let mut guard = self.app_update.lock().expect("app_update lock");
        guard.cancel = None;
        guard.status.state = state;
        guard.status.speed_bytes_per_sec = 0;
        guard.status.error = error;
    }
}

fn parse_semver_parts(raw: &str) -> (u64, u64, u64, Option<&str>) {
    let t = raw.trim();
    let s = t.strip_prefix(['v', 'V']).unwrap_or(t).split('+').next().unwrap_or("");
    let (core, pre) = s.split_once('-').filter(|(_, p)| !p.is_empty()).map_or((s, None), |(c, p)| (c, Some(p)));
    let mut n = core.split('.').map(|x| x.trim().parse::<u64>().unwrap_or(0));
    (n.next().unwrap_or(0), n.next().unwrap_or(0), n.next().unwrap_or(0), pre)
}

fn compare_prerelease(a: &str, b: &str) -> Ordering {
    let (mut iter_a, mut iter_b) = (a.split('.'), b.split('.'));
    loop {
        match (iter_a.next(), iter_b.next()) {
            (None, None) => return Ordering::Equal,
            (None, Some(_)) => return Ordering::Less,
            (Some(_), None) => return Ordering::Greater,
            (Some(sa), Some(sb)) => {
                let (an, bn) = (!sa.is_empty() && sa.bytes().all(|c| c.is_ascii_digit()), !sb.is_empty() && sb.bytes().all(|c| c.is_ascii_digit()));
                let cmp = match (an, bn) {
                    (true, true) => sa.parse::<u64>().unwrap_or(0).cmp(&sb.parse::<u64>().unwrap_or(0)),
                    (true, false) => Ordering::Less,
                    (false, true) => Ordering::Greater,
                    (false, false) => sa.cmp(sb),
                };
                if cmp != Ordering::Equal { return cmp; }
            }
        }
    }
}

fn default_schema_version() -> u32 { 1 }
fn default_channel() -> String { "stable".to_string() }

fn parse_stored_mirror_urls(raw: &str) -> Result<Vec<String>, IrisError> {
    let trimmed = raw.trim();
    if trimmed.is_empty() { return Ok(Vec::new()); }
    if trimmed.starts_with('[') {
        let urls: Vec<String> = serde_json::from_str(trimmed).map_err(|e| IrisError::Parse(format!("invalid mirror_urls setting: {e}")))?;
        return Ok(urls.into_iter().map(|u| u.trim().to_string()).filter(|u| !u.is_empty()).collect());
    }
    Ok(trimmed.lines().map(str::trim).filter(|u| !u.is_empty()).map(ToOwned::to_owned).collect())
}

fn dedup_http_urls<'a>(urls: impl Iterator<Item = &'a str>, label: &str) -> Result<Vec<String>, IrisError> {
    let mut cleaned = Vec::new();
    for raw in urls.map(str::trim).filter(|s| !s.is_empty()) {
        if !is_valid_http_url(raw) { return Err(IrisError::InvalidInput(format!("{label}必须是有效的 http(s) URL: {raw}"))); }
        if !cleaned.iter().any(|u: &String| u == raw) { cleaned.push(raw.to_string()); }
    }
    Ok(cleaned)
}

fn parse_remote_manifest(raw_json: &str, platform: &str, arch: &str) -> Result<ParsedManifest, IrisError> {
    let value: serde_json::Value = serde_json::from_str(raw_json).map_err(|e| IrisError::Parse(format!("invalid update manifest json: {e}")))?;
    let obj = value.as_object().ok_or_else(|| IrisError::Parse("update manifest must be a JSON object".to_string()))?;
    if obj.contains_key("packages") {
        let mut v1: ParsedManifest = serde_json::from_value(value).map_err(|e| IrisError::Parse(format!("invalid v1 update manifest: {e}")))?;
        if v1.schema_version != 1 { return Err(IrisError::InvalidInput(format!("unsupported update manifest schemaVersion: {}", v1.schema_version))); }
        v1.version = v1.version.trim().to_string();
        if v1.version.is_empty() { return Err(IrisError::InvalidInput("update manifest version must not be empty".to_string())); }
        return Ok(v1);
    }
    let legacy = IrisCore::parse_update_manifest(raw_json)?;
    let clean_url = legacy.download_url.split(['?', '#']).next().unwrap_or(&legacy.download_url).to_ascii_lowercase();
    let package_type = if clean_url.ends_with(".apk") { "apk" } else if clean_url.ends_with(".zip") { "portable_zip" } else { "installer" }.to_string();
    let pkg = AppUpdatePackage { platform: platform.trim().to_string(), arch: arch.trim().to_string(), package_type, url: legacy.download_url, mirrors: Vec::new(), sha256: legacy.sha256_hex, size: 0 };
    Ok(ParsedManifest { schema_version: 1, channel: default_channel(), version: legacy.version, version_code: 0, published_at: String::new(), release_notes: legacy.release_notes, mandatory: legacy.mandatory, packages: vec![pkg] })
}

fn select_matching_package(packages: &[AppUpdatePackage], platform: &str, arch: &str) -> Result<Option<AppUpdatePackage>, IrisError> {
    let (tp, ta) = (platform.trim(), arch.trim());
    let matched = packages.iter().find(|p| p.platform.trim().eq_ignore_ascii_case(tp) && p.arch.trim().eq_ignore_ascii_case(ta))
        .or_else(|| packages.iter().find(|p| p.platform.trim().eq_ignore_ascii_case(tp) && p.arch.trim().eq_ignore_ascii_case("universal")));
    let Some(mut pkg) = matched.cloned() else { return Ok(None); };
    pkg.url = pkg.url.trim().to_string();
    if !is_valid_http_url(&pkg.url) { return Err(IrisError::InvalidInput(format!("package url must be http(s): {}", pkg.url))); }
    pkg.sha256 = validate_sha256_hex(&pkg.sha256)?;
    pkg.mirrors = dedup_http_urls(pkg.mirrors.iter().map(String::as_str), "安装包镜像地址")?;
    Ok(Some(pkg))
}

fn validate_sha256_hex(raw: &str) -> Result<String, IrisError> {
    let trimmed = raw.trim();
    if trimmed.len() != SHA256_HEX_LEN || !trimmed.bytes().all(|b| b.is_ascii_hexdigit()) {
        return Err(IrisError::InvalidInput(format!("sha256 必须是 {SHA256_HEX_LEN} 位十六进制字符")));
    }
    Ok(trimmed.to_ascii_lowercase())
}

fn is_valid_http_url(raw: &str) -> bool {
    let url = raw.trim();
    let rest = if url.len() >= 7 && url[..7].eq_ignore_ascii_case("http://") { &url[7..] } else if url.len() >= 8 && url[..8].eq_ignore_ascii_case("https://") { &url[8..] } else { return false; };
    let host = rest.split(['/', '?', '#']).next().unwrap_or_default();
    !host.is_empty() && !host.chars().any(char::is_whitespace)
}

fn sanitize_package_filename(url: &str, version: &str, package_type: &str) -> String {
    let without_scheme = url.trim().split_once("://").map(|(_, r)| r).unwrap_or(url.trim());
    let path_only = without_scheme.split(['?', '#']).next().unwrap_or("");
    let candidate = path_only.split_once('/').map(|(_, p)| p.rsplit('/').find(|s| !s.is_empty()).unwrap_or("")).unwrap_or("");
    let sanitized = sanitize_filename_segment(candidate);
    if !sanitized.is_empty() { return sanitized; }
    let safe_version = sanitize_filename_segment(version);
    let ver_part = if safe_version.is_empty() { "latest" } else { &safe_version };
    let ext = match package_type.trim() { "apk" => "apk", "portable_zip" => "zip", _ => "exe" };
    format!("irisoptic-{ver_part}.{ext}")
}

fn sanitize_filename_segment(raw: &str) -> String {
    let mapped: String = raw.trim().chars().map(|c| if c.is_ascii_alphanumeric() || matches!(c, '.' | '-' | '_') { c } else { '_' }).collect();
    let mut cleaned = mapped.trim_matches('.').trim_matches('_').to_string();
    while cleaned.contains("..") { cleaned = cleaned.replace("..", "."); }
    let trimmed = cleaned.trim_matches('.').to_string();
    if trimmed.is_empty() || trimmed == "." || trimmed == ".." { String::new() } else { trimmed }
}

fn verify_file_sha256_blocking(path: &Path, expected_sha256: &str) -> Result<(bool, u64), IrisError> {
    let mut file = File::open(path).map_err(|err| IrisError::Storage(format!("读取安装包校验文件失败 {}: {err}", path.display())))?;
    let mut hasher = Sha256::new();
    let mut buf = [0u8; HASH_BUFFER_SIZE];
    let mut total_size: u64 = 0;
    loop {
        let n = file.read(&mut buf).map_err(|err| IrisError::Storage(format!("读取安装包数据失败 {}: {err}", path.display())))?;
        if n == 0 { break; }
        hasher.update(&buf[..n]);
        total_size = total_size.saturating_add(n as u64);
    }
    let actual_hex: String = hasher.finalize().iter().map(|b| format!("{b:02x}")).collect();
    Ok((actual_hex.eq_ignore_ascii_case(expected_sha256), total_size))
}

fn promote_part_file(part_path: &Path, final_path: &Path) -> Result<(), IrisError> {
    if fs::rename(part_path, final_path).is_ok() { return Ok(()); }
    if final_path.exists() { let _ = fs::remove_file(final_path); }
    fs::rename(part_path, final_path).map_err(|err| IrisError::Storage(format!("重命名安装包失败 {} -> {}: {err}", part_path.display(), final_path.display())))
}
