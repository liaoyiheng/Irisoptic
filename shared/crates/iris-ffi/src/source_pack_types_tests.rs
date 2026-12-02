use std::collections::HashMap;
use std::sync::Mutex;

use iris_core::ImportConfigOrPackResult;
use iris_model::{
    ConfigCandidate, ConfigDocumentKind, ConfigRecord, MediaDetail, MediaKey, PanAccountSummary,
    PanCapability, PanCleanupResult, PanErrorCode, PanFieldSchema, PanNotice, PanQrLoginState,
    PanQrPollResult, PanQrSessionInfo, PanVerifyResult, PlayRequest, QualityOption, ResolveOutcome,
    SourcePackBenchmarkReport, SourcePackDetailOutcome, SourcePackPlayOutcome,
    SourcePackSiteTiming, SourcePackStatus,
};

use crate::config_types::FfiConfigDocumentKind;
use crate::playback_types::FfiEpisodeItem;
use crate::source_pack_types::{
    FfiImportUrlOutcome, FfiPanCapability, FfiPanCleanupResult, FfiPanNotice, FfiPanQrPollResult,
    FfiPanQrSession, FfiPanVerifyResult, FfiSourcePackBenchmarkReport, FfiSourcePackDetailOutcome,
    FfiSourcePackPlayOutcome, FfiSourcePackStatus,
};
use crate::types::{FfiError, FfiPlatformInfo, FfiSecureStore};
use crate::vod_types::FfiResolveOutcome;
use crate::FfiIrisCore;

struct DummyPlatform;

impl FfiPlatformInfo for DummyPlatform {
    fn platform_name(&self) -> String {
        "android-test".to_string()
    }

    fn supports_jar_spider(&self) -> bool {
        false
    }
}

#[derive(Default)]
struct MemorySecureStore(Mutex<HashMap<String, String>>);

impl FfiSecureStore for MemorySecureStore {
    fn get(&self, key: String) -> Result<Option<String>, FfiError> {
        Ok(self.0.lock().expect("lock").get(&key).cloned())
    }

    fn set(&self, key: String, value: String) -> Result<(), FfiError> {
        self.0.lock().expect("lock").insert(key, value);
        Ok(())
    }

    fn delete(&self, key: String) -> Result<(), FfiError> {
        self.0.lock().expect("lock").remove(&key);
        Ok(())
    }
}

fn test_core() -> std::sync::Arc<FfiIrisCore> {
    FfiIrisCore::new(Box::new(DummyPlatform), Box::new(MemorySecureStore::default()))
}

#[test]
fn source_pack_status_and_pan_account_summary_roundtrip() {
    let core = test_core();
    let initial = core.source_pack_status();
    assert!(!initial.installed);
    assert_eq!(initial.enabled_site_count, 0);
    core.uninstall_source_pack().expect("uninstall empty pack");

    let model_status = SourcePackStatus {
        installed: true,
        manifest_url: "https://example.com/manifest.json".to_string(),
        pack_id: "official-v2".to_string(),
        name: "Official".to_string(),
        version: "2.0.1".to_string(),
        sites_version: "2026.12".to_string(),
        enabled_site_count: 100,
        host_api_version: 1,
        min_host_version: "0.1.0".to_string(),
        host_version_warning: Some("upgrade soon".to_string()),
        updated_at_ms: 1_700_000_000,
        last_error: None,
    };
    let ffi_status = FfiSourcePackStatus::from(model_status);
    assert!(ffi_status.installed);
    assert_eq!(ffi_status.pack_id, "official-v2");
    assert_eq!(ffi_status.enabled_site_count, 100);
    assert_eq!(ffi_status.host_version_warning.as_deref(), Some("upgrade soon"));

    let saved = core
        .save_pan_creds_json(
            "quark".to_string(),
            r#"{"cookie":"abcdef123456","note":"main"}"#.to_string(),
        )
        .expect("save creds");
    assert_eq!(saved.pan_id, "quark");
    assert!(saved.configured);
    assert_eq!(saved.field_keys, vec!["cookie", "note"]);
    assert_eq!(saved.masked_hint, "ab****56");

    let list = core.list_pan_account_summaries().expect("list summaries");
    assert_eq!(list, vec![saved]);

    core.delete_pan_creds("quark".to_string())
        .expect("delete creds");
    assert!(core
        .list_pan_account_summaries()
        .expect("empty list")
        .is_empty());

    assert!(matches!(
        core.save_pan_creds_json("quark".to_string(), "   ".to_string()),
        Err(FfiError::InvalidInput { .. })
    ));
    assert!(matches!(
        core.save_pan_creds_json("quark".to_string(), r#"["not-an-object"]"#.to_string()),
        Err(FfiError::InvalidInput { .. })
    ));
    assert!(matches!(
        core.save_pan_creds_json("quark".to_string(), r#"{"cookie":123}"#.to_string()),
        Err(FfiError::InvalidInput { .. })
    ));
}

#[test]
fn pan_notice_play_outcome_and_benchmark_conversions() {
    let notice = PanNotice {
        error_code: PanErrorCode::PanAuthExpired,
        pan: Some("quark".to_string()),
        message: "cookie expired".to_string(),
    };
    let ffi_notice = FfiPanNotice::from(notice.clone());
    assert_eq!(ffi_notice.error_code, "PAN_AUTH_EXPIRED");
    assert_eq!(ffi_notice.pan.as_deref(), Some("quark"));

    let play = SourcePackPlayOutcome {
        outcome: ResolveOutcome::Direct(PlayRequest {
            media_key: MediaKey {
                config_id: "cfg".to_string(),
                site_key: "quark_site".to_string(),
                item_id: "100".to_string(),
            },
            episode_key: "ep1".to_string(),
            line_key: "line1".to_string(),
            url: "https://cdn.example.invalid/1080p.m3u8".to_string(),
            headers: Vec::new(),
            subtitles: Vec::new(),
            start_position_ms: 0,
            format_hint: None,
            request_generation: 1,
            danmaku_url: None,
            format_hint_override: None,
        }),
        quality_options: vec![QualityOption {
            quality: "4k".to_string(),
            label: "4K".to_string(),
            url: "https://cdn.example.invalid/4k.m3u8".to_string(),
            format: Some("m3u8".to_string()),
            adaptive: false,
        }],
        pan_notice: Some(notice),
        pan: Some("quark".to_string()),
    };
    let ffi_play = FfiSourcePackPlayOutcome::from(play);
    assert!(matches!(ffi_play.outcome, FfiResolveOutcome::Direct { .. }));
    assert_eq!(ffi_play.quality_options.len(), 1);
    assert_eq!(ffi_play.quality_options[0].quality, "4k");
    assert_eq!(ffi_play.quality_options[0].label, "4K");
    assert_eq!(ffi_play.quality_options[0].format.as_deref(), Some("m3u8"));
    assert!(!ffi_play.quality_options[0].adaptive);
    assert_eq!(ffi_play.pan.as_deref(), Some("quark"));
    assert_eq!(
        ffi_play.pan_notice.as_ref().map(|n| n.error_code.as_str()),
        Some("PAN_AUTH_EXPIRED")
    );

    let detail_outcome = SourcePackDetailOutcome {
        detail: MediaDetail {
            media_key: MediaKey {
                config_id: "cfg".to_string(),
                site_key: "s".to_string(),
                item_id: "i".to_string(),
            },
            title: "Demo".to_string(),
            poster_url: None,
            remarks: None,
            year: None,
            area: None,
            actors: None,
            director: None,
            description: None,
            lines: Vec::new(),
            backdrop_url: Some("https://cdn.example.invalid/landscape.jpg".to_string()),
        },
        pan_notice: None,
    };
    let ffi_detail_outcome = FfiSourcePackDetailOutcome::from(detail_outcome);
    assert_eq!(ffi_detail_outcome.detail.title, "Demo");
    assert_eq!(
        ffi_detail_outcome.detail.backdrop_url.as_deref(),
        Some("https://cdn.example.invalid/landscape.jpg")
    );

    let cap = FfiPanCapability::from(PanCapability {
        id: "quark".to_string(),
        name: "Quark".to_string(),
        fields: vec![PanFieldSchema {
            key: "cookie".to_string(),
            label: "Cookie".to_string(),
            field_type: "password".to_string(),
            required: true,
            placeholder: "paste".to_string(),
            help_text: "help".to_string(),
        }],
        supports_cleanup: true,
    });
    assert_eq!(cap.fields[0].field_type, "password");

    let verify = FfiPanVerifyResult::from(PanVerifyResult {
        valid: false,
        nickname: None,
        is_vip: Some(false),
        vip_expire_at: None,
        used_bytes: Some(10),
        total_bytes: Some(100),
        error_code: Some(PanErrorCode::PanAuthRequired),
        message: Some("login required".to_string()),
    });
    assert_eq!(verify.error_code.as_deref(), Some("PAN_AUTH_REQUIRED"));

    let cleanup = FfiPanCleanupResult::from(PanCleanupResult {
        deleted_count: 3,
        freed_bytes: Some(2048),
        error_code: Some(PanErrorCode::PanQuotaFull),
        message: None,
    });
    assert_eq!(cleanup.error_code.as_deref(), Some("PAN_QUOTA_FULL"));

    let bench = FfiSourcePackBenchmarkReport::from(SourcePackBenchmarkReport {
        keyword: "test".to_string(),
        total_sites: 100,
        completed_sites: 100,
        succeeded_sites: 99,
        failed_sites: 1,
        cancelled_sites: 0,
        total_elapsed_ms: 420,
        cancel_latency_ms: None,
        peak_js_memory_bytes: 1024,
        current_js_memory_bytes: 512,
        timings: vec![SourcePackSiteTiming {
            site_key: "s1".to_string(),
            status: "ok".to_string(),
            elapsed_ms: 12,
            result_count: 5,
        }],
    });
    assert_eq!(bench.timings.len(), 1);
    assert_eq!(bench.timings[0].site_key, "s1");

    let summary_model = PanAccountSummary {
        pan_id: "uc".to_string(),
        configured: false,
        field_keys: Vec::new(),
        masked_hint: String::new(),
    };
    assert_eq!(summary_model.pan_id, "uc");
}

#[tokio::test]
async fn site_detail_rich_and_resolve_episode_rich_error_without_active_site() {
    let core = test_core();
    let detail_err = core
        .site_detail_rich("missing_site".to_string(), "item-1".to_string())
        .await
        .expect_err("missing site should return FfiError");
    assert!(matches!(detail_err, FfiError::InvalidInput { .. }));

    let play_err = core
        .resolve_episode_rich(
            "missing_site".to_string(),
            "item-1".to_string(),
            "line-1".to_string(),
            FfiEpisodeItem {
                key: "ep-1".to_string(),
                name: "Ep 1".to_string(),
                token: "tok".to_string(),
            },
        )
        .await
        .expect_err("missing site should return FfiError");
    assert!(matches!(play_err, FfiError::InvalidInput { .. }));
}

#[test]
fn pan_qr_and_import_url_conversions_and_sync_qr_methods() {
    let session = FfiPanQrSession::from(PanQrSessionInfo {
        session_id: "sess-1".to_string(),
        pan_id: "quark".to_string(),
        qr_url: "https://example.invalid/qr".to_string(),
        qr_size: 21,
        qr_bits: "1010".to_string(),
        expires_in_sec: 120,
        tip: "Scan with Quark".to_string(),
    });
    assert_eq!(session.session_id, "sess-1");
    assert_eq!(session.pan_id, "quark");
    assert_eq!(session.qr_size, 21);
    assert_eq!(session.expires_in_sec, 120);

    let poll = FfiPanQrPollResult::from(PanQrPollResult {
        session_id: "sess-1".to_string(),
        pan_id: "quark".to_string(),
        state: PanQrLoginState::Confirmed,
        nickname: Some("alice".to_string()),
        message: Some("ok".to_string()),
        account_summary: Some(PanAccountSummary {
            pan_id: "quark".to_string(),
            configured: true,
            field_keys: vec!["cookie".to_string()],
            masked_hint: "ab****yz".to_string(),
        }),
    });
    assert_eq!(poll.state, "confirmed");
    assert_eq!(poll.nickname.as_deref(), Some("alice"));
    assert_eq!(
        poll.account_summary.as_ref().map(|s| s.masked_hint.as_str()),
        Some("ab****yz")
    );

    let tvbox_outcome = FfiImportUrlOutcome::from(ImportConfigOrPackResult::TvboxConfig {
        record: ConfigRecord {
            id: "cfg-1".to_string(),
            name: "Main".to_string(),
            source_url: "https://example.invalid/config.json".to_string(),
            kind: ConfigDocumentKind::TvboxConfig,
            active: true,
            updated_at_ms: 1_700_000_000,
            last_error: None,
        },
        candidate: ConfigCandidate {
            source_url: "https://example.invalid/config.json".to_string(),
            kind: ConfigDocumentKind::TvboxConfig,
            repos: Vec::new(),
            sites: Vec::new(),
            parses: Vec::new(),
            lives: Vec::new(),
            spider: None,
            wallpaper: None,
            warnings: Vec::new(),
            flags: Vec::new(),
        },
    });
    assert!(!tvbox_outcome.is_source_pack);
    assert_eq!(
        tvbox_outcome.config_record.as_ref().map(|r| r.kind),
        Some(FfiConfigDocumentKind::TvboxConfig)
    );
    assert!(tvbox_outcome.config_candidate.is_some());
    assert!(tvbox_outcome.source_pack_status.is_none());

    let pack_outcome = FfiImportUrlOutcome::from(ImportConfigOrPackResult::SourcePack {
        status: SourcePackStatus {
            installed: true,
            manifest_url: "https://example.invalid/manifest.json".to_string(),
            pack_id: "official".to_string(),
            name: "Official".to_string(),
            version: "2.0.0".to_string(),
            sites_version: "2026.12".to_string(),
            enabled_site_count: 10,
            host_api_version: 2,
            min_host_version: "0.1.0".to_string(),
            host_version_warning: None,
            updated_at_ms: 1_700_000_001,
            last_error: None,
        },
    });
    assert!(pack_outcome.is_source_pack);
    assert!(pack_outcome.config_record.is_none());
    assert!(pack_outcome.config_candidate.is_none());
    assert_eq!(
        pack_outcome
            .source_pack_status
            .as_ref()
            .map(|s| s.pack_id.as_str()),
        Some("official")
    );

    let core = test_core();
    let supported = core.supported_pan_qr_ids();
    assert!(!supported.is_empty());
    assert!(supported.iter().any(|id| id == "quark"));
    assert!(!core.cancel_pan_qr_login("missing-session".to_string()));
    assert!(!core.cancel_pan_qr_login("   ".to_string()));
}
