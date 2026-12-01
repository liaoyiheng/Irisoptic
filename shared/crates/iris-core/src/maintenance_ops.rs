use iris_account::redact_sensitive_text;
use iris_model::{ConfigRecord, FavoriteRecord, IrisError, WatchHistoryRecord};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};

use crate::IrisCore;

/// Current local backup JSON schema version.
pub const LOCAL_BACKUP_SCHEMA_VERSION: u32 = 1;

const BACKUP_EXPORT_LIMIT: u32 = u32::MAX;
const SHA256_HEX_LEN: usize = 64;

/// Portable local backup payload (strictly excludes all `SecureStore` secrets/tokens).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct LocalBackupPayload {
    pub schema_version: u32,
    pub app_version: String,
    pub exported_at_ms: i64,
    pub configs: Vec<ConfigRecord>,
    pub favorites: Vec<FavoriteRecord>,
    pub watch_history: Vec<WatchHistoryRecord>,
    pub search_history: Vec<String>,
}

/// Summary of records restored from a local backup payload.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct RestoreSummary {
    pub favorites_restored: usize,
    pub history_restored: usize,
    pub search_history_restored: usize,
}

/// Redacted diagnostic snapshot safe to share for troubleshooting.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct DiagnosticBundle {
    pub app_version: String,
    pub platform_name: String,
    pub supports_jar_spider: bool,
    pub active_config_count: usize,
    pub favorite_count: usize,
    pub history_count: usize,
    pub redacted_logs: Vec<String>,
}

/// Self-update release manifest parsed from remote or local JSON.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct UpdateManifest {
    pub version: String,
    pub download_url: String,
    pub sha256_hex: String,
    pub release_notes: String,
    pub mandatory: bool,
}

impl IrisCore {
    /// Exports non-sensitive local state (configs metadata, favorites, watch history, search history)
    /// as JSON. Never reads `SecureStore` and redacts any accidental sensitive fragments.
    pub fn export_local_backup_json(&self, now_ms: i64) -> Result<String, IrisError> {
        let configs = self
            .store
            .list_configs()?
            .into_iter()
            .map(sanitize_config_record)
            .collect();
        let favorites = self
            .store
            .list_favorites(BACKUP_EXPORT_LIMIT)?
            .into_iter()
            .map(sanitize_favorite_record)
            .collect();
        let watch_history = self
            .store
            .list_watch_history(BACKUP_EXPORT_LIMIT)?
            .into_iter()
            .map(sanitize_watch_history_record)
            .collect();
        let search_history = self
            .store
            .list_search_history(BACKUP_EXPORT_LIMIT)?
            .into_iter()
            .map(|kw| redact_sensitive_text(&kw))
            .collect();

        let payload = LocalBackupPayload {
            schema_version: LOCAL_BACKUP_SCHEMA_VERSION,
            app_version: self.core_version(),
            exported_at_ms: now_ms,
            configs,
            favorites,
            watch_history,
            search_history,
        };

        serde_json::to_string_pretty(&payload)
            .map_err(|err| IrisError::Internal(format!("serialize local backup failed: {err}")))
    }

    /// Restores favorites, watch history, and search history from a local backup JSON document.
    pub fn restore_local_backup_json(
        &self,
        json: &str,
        overwrite_existing: bool,
    ) -> Result<RestoreSummary, IrisError> {
        let payload: LocalBackupPayload = serde_json::from_str(json)
            .map_err(|err| IrisError::Parse(format!("invalid local backup json: {err}")))?;

        if payload.schema_version == 0 || payload.schema_version > LOCAL_BACKUP_SCHEMA_VERSION {
            return Err(IrisError::InvalidInput(format!(
                "unsupported local backup schema_version: {}",
                payload.schema_version
            )));
        }

        if overwrite_existing {
            self.store.clear_favorites()?;
            self.store.clear_watch_history()?;
            self.store.clear_search_history()?;
        }

        let mut favorites_restored = 0usize;
        for fav in &payload.favorites {
            self.store.upsert_favorite(fav)?;
            favorites_restored += 1;
        }

        let mut history_restored = 0usize;
        for rec in &payload.watch_history {
            self.store.upsert_watch_history(rec)?;
            history_restored += 1;
        }

        let mut search_history_restored = 0usize;
        let total_keywords = payload.search_history.len();
        for (idx, keyword) in payload.search_history.iter().enumerate() {
            let trimmed = keyword.trim();
            if trimmed.is_empty() {
                continue;
            }
            let offset = i64::try_from(total_keywords.saturating_sub(idx)).unwrap_or(0);
            let ts = payload.exported_at_ms.saturating_add(offset);
            self.store.record_search_keyword(trimmed, ts)?;
            search_history_restored += 1;
        }

        Ok(RestoreSummary {
            favorites_restored,
            history_restored,
            search_history_restored,
        })
    }

    /// Builds a redacted diagnostic bundle containing platform/store counts and sanitized logs.
    pub fn build_diagnostic_bundle(
        &self,
        raw_logs: &[String],
    ) -> Result<DiagnosticBundle, IrisError> {
        let active_config_count = self
            .store
            .list_configs()?
            .into_iter()
            .filter(|cfg| cfg.active)
            .count();
        let favorite_count = self.store.list_favorites(BACKUP_EXPORT_LIMIT)?.len();
        let history_count = self.store.list_watch_history(BACKUP_EXPORT_LIMIT)?.len();
        let redacted_logs = raw_logs
            .iter()
            .map(|line| redact_sensitive_text(line))
            .collect();

        Ok(DiagnosticBundle {
            app_version: self.core_version(),
            platform_name: self.platform.platform_name(),
            supports_jar_spider: self.platform.supports_jar_spider(),
            active_config_count,
            favorite_count,
            history_count,
            redacted_logs,
        })
    }

    /// Parses and validates a self-update manifest JSON string.
    pub fn parse_update_manifest(raw_json: &str) -> Result<UpdateManifest, IrisError> {
        let mut manifest: UpdateManifest = serde_json::from_str(raw_json)
            .map_err(|err| IrisError::Parse(format!("invalid update manifest json: {err}")))?;

        let version = manifest.version.trim();
        if version.is_empty() {
            return Err(IrisError::InvalidInput(
                "update manifest version must not be empty".to_string(),
            ));
        }

        let download_url = manifest.download_url.trim();
        if !is_valid_http_url(download_url) {
            return Err(IrisError::InvalidInput(
                "update manifest download_url must be a valid http(s) URL".to_string(),
            ));
        }

        let normalized_sha256 = validate_sha256_hex(&manifest.sha256_hex)?;

        manifest.version = version.to_string();
        manifest.download_url = download_url.to_string();
        manifest.sha256_hex = normalized_sha256;
        Ok(manifest)
    }

    /// Verifies `bytes` against an expected 64-character SHA-256 hex digest (case-insensitive).
    pub fn verify_update_bytes(
        bytes: &[u8],
        expected_sha256_hex: &str,
    ) -> Result<bool, IrisError> {
        let expected = validate_sha256_hex(expected_sha256_hex)?;
        let digest = Sha256::digest(bytes);
        let actual = encode_hex_lower(&digest);
        Ok(actual.eq_ignore_ascii_case(&expected))
    }
}

fn sanitize_config_record(mut record: ConfigRecord) -> ConfigRecord {
    record.source_url = redact_sensitive_text(&record.source_url);
    record.last_error = record.last_error.map(|err| redact_sensitive_text(&err));
    record
}

fn sanitize_favorite_record(mut record: FavoriteRecord) -> FavoriteRecord {
    record.poster_url = record.poster_url.map(|url| redact_sensitive_text(&url));
    record.remarks = record.remarks.map(|text| redact_sensitive_text(&text));
    record
}

fn sanitize_watch_history_record(mut record: WatchHistoryRecord) -> WatchHistoryRecord {
    record.poster_url = record.poster_url.map(|url| redact_sensitive_text(&url));
    record
}

fn is_valid_http_url(url: &str) -> bool {
    let rest = if url.len() >= 7 && url[..7].eq_ignore_ascii_case("http://") {
        &url[7..]
    } else if url.len() >= 8 && url[..8].eq_ignore_ascii_case("https://") {
        &url[8..]
    } else {
        return false;
    };

    let host = rest.split(['/', '?', '#']).next().unwrap_or_default();
    !host.is_empty() && !host.chars().any(char::is_whitespace)
}

fn validate_sha256_hex(raw: &str) -> Result<String, IrisError> {
    let trimmed = raw.trim();
    if trimmed.len() != SHA256_HEX_LEN || !trimmed.bytes().all(|b| b.is_ascii_hexdigit()) {
        return Err(IrisError::InvalidInput(format!(
            "sha256_hex must be exactly {SHA256_HEX_LEN} hexadecimal characters"
        )));
    }
    Ok(trimmed.to_ascii_lowercase())
}

fn encode_hex_lower(bytes: &[u8]) -> String {
    const HEX: &[u8; 16] = b"0123456789abcdef";
    let mut out = String::with_capacity(bytes.len() * 2);
    for &b in bytes {
        out.push(HEX[(b >> 4) as usize] as char);
        out.push(HEX[(b & 0x0f) as usize] as char);
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::tests::make_core;
    use iris_model::MediaKey;

    fn sample_key(item_id: &str) -> MediaKey {
        MediaKey {
            config_id: "cfg-main".to_string(),
            site_key: "site-vod".to_string(),
            item_id: item_id.to_string(),
        }
    }

    #[test]
    fn backup_export_never_leaks_secure_store_and_restores_all_collections() {
        let core = make_core();

        // Populate SecureStore with real-looking secrets.
        let secret_token = "super_secret_oauth_token_987654321";
        core.secure_store()
            .set("pan.quark.cookie", secret_token)
            .expect("store secret");

        let fav = FavoriteRecord {
            media_key: sample_key("fav-1"),
            title: "星际穿越".to_string(),
            poster_url: Some("https://img.example.invalid/poster.jpg?token=leak_me".to_string()),
            remarks: Some("4K HDR".to_string()),
            added_at_ms: 1_700_000_100,
        };
        let hist = WatchHistoryRecord {
            media_key: sample_key("hist-1"),
            title: "三体".to_string(),
            poster_url: Some("https://img.example.invalid/santi.jpg".to_string()),
            line_key: "line-a".to_string(),
            episode_key: "ep-3".to_string(),
            episode_name: "第3集".to_string(),
            position_ms: 123_456,
            duration_ms: Some(2_700_000),
            updated_at_ms: 1_700_000_200,
        };

        core.upsert_favorite(&fav).expect("upsert favorite");
        core.save_watch_history(&hist).expect("save watch history");
        core.store
            .record_search_keyword("科幻", 1_700_000_300)
            .expect("record keyword 1");
        core.store
            .record_search_keyword("纪录片", 1_700_000_400)
            .expect("record keyword 2");

        let exported = core
            .export_local_backup_json(1_700_000_500)
            .expect("export local backup");

        assert!(!exported.contains(secret_token));
        assert!(!exported.contains("leak_me"));
        assert!(exported.contains("***REDACTED***"));

        // Clear all local collections, then restore with overwrite_existing = true.
        core.clear_favorites().expect("clear favorites");
        core.clear_watch_history().expect("clear watch history");
        core.clear_search_history().expect("clear search history");
        assert!(core.list_favorites(10).expect("list").is_empty());
        assert!(core.list_watch_history(10).expect("list").is_empty());
        assert!(core.list_search_history(10).expect("list").is_empty());

        let summary = core
            .restore_local_backup_json(&exported, true)
            .expect("restore backup");
        assert_eq!(
            summary,
            RestoreSummary {
                favorites_restored: 1,
                history_restored: 1,
                search_history_restored: 2,
            }
        );

        let restored_favs = core.list_favorites(10).expect("list restored favs");
        assert_eq!(restored_favs.len(), 1);
        assert_eq!(restored_favs[0].media_key, fav.media_key);
        assert_eq!(restored_favs[0].title, fav.title);

        let restored_hist = core.list_watch_history(10).expect("list restored hist");
        assert_eq!(restored_hist, vec![hist]);

        let restored_search = core.list_search_history(10).expect("list restored search");
        assert_eq!(restored_search, vec!["纪录片".to_string(), "科幻".to_string()]);
    }

    #[test]
    fn backup_restore_rejects_unsupported_schema_version() {
        let core = make_core();
        let bad_json = r#"{
            "schema_version": 99,
            "app_version": "0.1.0",
            "exported_at_ms": 1700000000,
            "configs": [],
            "favorites": [],
            "watch_history": [],
            "search_history": []
        }"#;

        let err = core
            .restore_local_backup_json(bad_json, false)
            .expect_err("future schema version must fail");
        assert!(matches!(err, IrisError::InvalidInput(_)));
    }

    #[test]
    fn diagnostic_bundle_redacts_authorization_and_cookie_logs() {
        let core = make_core();
        let raw_logs = vec![
            "INFO request sent Authorization: Bearer secret123".to_string(),
            "WARN upstream Cookie: sid=abc; theme=dark".to_string(),
            "INFO playback started cleanly".to_string(),
        ];

        let bundle = core
            .build_diagnostic_bundle(&raw_logs)
            .expect("build diagnostic bundle");

        assert_eq!(bundle.app_version, core.core_version());
        assert_eq!(bundle.platform_name, "test-host");
        assert!(!bundle.supports_jar_spider);
        assert_eq!(bundle.active_config_count, 0);
        assert_eq!(bundle.favorite_count, 0);
        assert_eq!(bundle.history_count, 0);
        assert_eq!(bundle.redacted_logs.len(), 3);
        assert!(!bundle.redacted_logs[0].contains("secret123"));
        assert!(bundle.redacted_logs[0].contains("***REDACTED***"));
        assert!(!bundle.redacted_logs[1].contains("sid=abc"));
        assert!(bundle.redacted_logs[1].contains("***REDACTED***"));
        assert_eq!(bundle.redacted_logs[2], "INFO playback started cleanly");
    }

    #[test]
    fn update_manifest_parsing_and_sha256_verification() {
        let payload = b"irisoptic-release-binary-payload";
        let expected_lower = encode_hex_lower(&Sha256::digest(payload));
        let expected_upper = expected_lower.to_ascii_uppercase();

        let manifest_json = format!(
            r#"{{
                "version": "1.2.0",
                "download_url": "https://releases.example.invalid/irisoptic-1.2.0.msi",
                "sha256_hex": "{expected_upper}",
                "release_notes": "Bug fixes and performance improvements",
                "mandatory": false
            }}"#
        );

        let manifest =
            IrisCore::parse_update_manifest(&manifest_json).expect("valid manifest should parse");
        assert_eq!(manifest.version, "1.2.0");
        assert_eq!(manifest.sha256_hex, expected_lower);
        assert!(!manifest.mandatory);

        assert!(
            IrisCore::verify_update_bytes(payload, &expected_upper)
                .expect("case-insensitive hash match")
        );
        assert!(
            !IrisCore::verify_update_bytes(b"tampered-payload", &expected_lower)
                .expect("tampered payload returns false")
        );

        let bad_hash_err = IrisCore::verify_update_bytes(payload, "deadbeef")
            .expect_err("short hash must fail");
        assert!(matches!(bad_hash_err, IrisError::InvalidInput(_)));

        let bad_url_json = format!(
            r#"{{
                "version": "1.2.0",
                "download_url": "ftp://releases.example.invalid/app.msi",
                "sha256_hex": "{expected_lower}",
                "release_notes": "",
                "mandatory": false
            }}"#
        );
        let bad_url_err =
            IrisCore::parse_update_manifest(&bad_url_json).expect_err("ftp url must fail");
        assert!(matches!(bad_url_err, IrisError::InvalidInput(_)));
    }
}
