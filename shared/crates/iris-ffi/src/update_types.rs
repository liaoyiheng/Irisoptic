use iris_core::{
    AppUpdateCheckResult, AppUpdateConfig, AppUpdateDownloadStatus, AppUpdatePackage,
};

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiAppUpdateConfig {
    pub manifest_url: String,
    pub mirror_urls: Vec<String>,
    pub ignored_version: String,
}

impl From<AppUpdateConfig> for FfiAppUpdateConfig {
    fn from(value: AppUpdateConfig) -> Self {
        Self {
            manifest_url: value.manifest_url,
            mirror_urls: value.mirror_urls,
            ignored_version: value.ignored_version,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiAppUpdatePackage {
    pub platform: String,
    pub arch: String,
    pub package_type: String,
    pub url: String,
    pub mirrors: Vec<String>,
    pub sha256: String,
    pub size: u64,
}

impl From<AppUpdatePackage> for FfiAppUpdatePackage {
    fn from(value: AppUpdatePackage) -> Self {
        Self {
            platform: value.platform,
            arch: value.arch,
            package_type: value.package_type,
            url: value.url,
            mirrors: value.mirrors,
            sha256: value.sha256,
            size: value.size,
        }
    }
}

impl From<FfiAppUpdatePackage> for AppUpdatePackage {
    fn from(value: FfiAppUpdatePackage) -> Self {
        Self {
            platform: value.platform,
            arch: value.arch,
            package_type: value.package_type,
            url: value.url,
            mirrors: value.mirrors,
            sha256: value.sha256,
            size: value.size,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiAppUpdateCheckResult {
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
    pub package: Option<FfiAppUpdatePackage>,
}

impl From<AppUpdateCheckResult> for FfiAppUpdateCheckResult {
    fn from(value: AppUpdateCheckResult) -> Self {
        Self {
            has_update: value.has_update,
            is_ignored: value.is_ignored,
            current_version: value.current_version,
            latest_version: value.latest_version,
            version_code: value.version_code,
            channel: value.channel,
            published_at: value.published_at,
            release_notes: value.release_notes,
            mandatory: value.mandatory,
            source_url: value.source_url,
            package: value.package.map(Into::into),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiAppUpdateDownloadStatus {
    pub state: String,
    pub version: String,
    pub package_type: String,
    pub downloaded_bytes: u64,
    pub total_bytes: u64,
    pub percent: u8,
    pub speed_bytes_per_sec: u64,
    pub local_path: Option<String>,
    pub error: Option<String>,
}

impl From<AppUpdateDownloadStatus> for FfiAppUpdateDownloadStatus {
    fn from(value: AppUpdateDownloadStatus) -> Self {
        Self {
            state: value.state.as_str().to_string(),
            version: value.version,
            package_type: value.package_type,
            downloaded_bytes: value.downloaded_bytes,
            total_bytes: value.total_bytes,
            percent: value.percent,
            speed_bytes_per_sec: value.speed_bytes_per_sec,
            local_path: value.local_path,
            error: value.error,
        }
    }
}

#[cfg(test)]
mod tests {
    use iris_core::{
        AppUpdateCheckResult, AppUpdateConfig, AppUpdateDownloadState, AppUpdateDownloadStatus,
        AppUpdatePackage,
    };

    use super::{
        FfiAppUpdateCheckResult, FfiAppUpdateConfig, FfiAppUpdateDownloadStatus,
        FfiAppUpdatePackage,
    };

    #[test]
    fn app_update_config_and_package_roundtrip() {
        let core_cfg = AppUpdateConfig {
            manifest_url: "https://example.com/update-manifest.json".to_string(),
            mirror_urls: vec!["https://mirror.example.com/update-manifest.json".to_string()],
            ignored_version: "0.2.0".to_string(),
        };
        let ffi_cfg = FfiAppUpdateConfig::from(core_cfg.clone());
        assert_eq!(ffi_cfg.manifest_url, core_cfg.manifest_url);
        assert_eq!(ffi_cfg.mirror_urls, core_cfg.mirror_urls);
        assert_eq!(ffi_cfg.ignored_version, core_cfg.ignored_version);

        let core_pkg = AppUpdatePackage {
            platform: "android-mobile".to_string(),
            arch: "arm64-v8a".to_string(),
            package_type: "apk".to_string(),
            url: "https://cdn.example.com/app.apk".to_string(),
            mirrors: vec!["https://mirror.example.com/app.apk".to_string()],
            sha256: "a".repeat(64),
            size: 12_345_678,
        };
        let ffi_pkg = FfiAppUpdatePackage::from(core_pkg.clone());
        let back_pkg = AppUpdatePackage::from(ffi_pkg);
        assert_eq!(back_pkg, core_pkg);
    }

    #[test]
    fn app_update_check_result_and_download_status_roundtrip() {
        let core_pkg = AppUpdatePackage {
            platform: "windows".to_string(),
            arch: "x64".to_string(),
            package_type: "installer".to_string(),
            url: "https://cdn.example.com/setup.exe".to_string(),
            mirrors: vec![],
            sha256: "b".repeat(64),
            size: 42_000,
        };
        let check_result = AppUpdateCheckResult {
            has_update: true,
            is_ignored: false,
            current_version: "0.1.0".to_string(),
            latest_version: "0.2.0".to_string(),
            version_code: 2,
            channel: "stable".to_string(),
            published_at: "2026-12-02T14:00:00Z".to_string(),
            release_notes: "- bugfixes".to_string(),
            mandatory: true,
            source_url: "https://example.com/update-manifest.json".to_string(),
            package: Some(core_pkg.clone()),
        };
        let ffi_check = FfiAppUpdateCheckResult::from(check_result);
        assert!(ffi_check.has_update);
        assert!(!ffi_check.is_ignored);
        assert_eq!(ffi_check.latest_version, "0.2.0");
        assert_eq!(ffi_check.version_code, 2);
        assert!(ffi_check.mandatory);
        assert_eq!(
            ffi_check.package,
            Some(FfiAppUpdatePackage::from(core_pkg))
        );

        let states = [
            (AppUpdateDownloadState::Idle, "idle"),
            (AppUpdateDownloadState::Downloading, "downloading"),
            (AppUpdateDownloadState::Verifying, "verifying"),
            (AppUpdateDownloadState::Ready, "ready"),
            (AppUpdateDownloadState::Failed, "failed"),
            (AppUpdateDownloadState::Cancelled, "cancelled"),
        ];
        for (state, expected) in states {
            let status = AppUpdateDownloadStatus {
                state,
                version: "0.2.0".to_string(),
                package_type: "apk".to_string(),
                downloaded_bytes: 50,
                total_bytes: 100,
                percent: 50,
                speed_bytes_per_sec: 1024,
                local_path: Some("/tmp/app.apk".to_string()),
                error: Some("sample".to_string()),
            };
            let ffi_status = FfiAppUpdateDownloadStatus::from(status);
            assert_eq!(ffi_status.state, expected);
            assert_eq!(ffi_status.percent, 50);
            assert_eq!(ffi_status.local_path.as_deref(), Some("/tmp/app.apk"));
            assert_eq!(ffi_status.error.as_deref(), Some("sample"));
        }
    }
}
