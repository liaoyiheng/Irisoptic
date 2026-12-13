use std::{sync::Arc, time::Duration};

use iris_model::{
    CancellationToken, ErrorCode, HttpFetcher, HttpRequest, HttpResponse, IrisError, MediaKey,
    MemorySecureStore, PanAuthRequirement, PanId, PanTempCopyRecord, PanTempCopyState,
    ProxyRegistryPort, ProxyStreamSpec, ProxyStreamStats, ProxyTaskHandle, ShareResolveOutcome,
};
use parking_lot::Mutex;
use serde_json::{Value, json};
use tokio::sync::Notify;

use crate::{
    PanAuthManager, PanCredentials, PanEngine, PanTempCopyManager,
    auth::{
        AuthChallenge, AuthEntry, AuthInput, AuthState, Continuation, PanAuthBackend, PkceStart,
        PlaybackContinuation, PlaybackRequirement, ProviderInput, ProviderProgress, ProviderStart,
    },
    capabilities::{ALL_PANS, AuthMethod, AuthPlatform, capabilities},
    credentials::CredentialFields,
    detect_share,
    driver::{PanEpisodeToken, encode_pan_token},
};

const QUARK: &str = "https://pan.quark.cn/s/f263-fixture";

#[test]
fn all_nine_original_links_and_tokens_are_recognized() {
    let links = [
        "https://pan.quark.cn/s/aabb?pwd=AB12",
        "https://drive.uc.cn/s/aabb",
        "https://www.alipan.com/s/aabb",
        "https://pan.baidu.com/s/1aabb",
        "https://115.com/s/aabb",
        "https://cloud.189.cn/t/aabb",
        "https://www.123pan.com/s/aabb",
        "https://yun.139.com/w/i/aabb",
        "https://pan.xunlei.com/s/aabb",
    ];
    for (pan, raw) in ALL_PANS.into_iter().zip(links) {
        assert_eq!(
            detect_share(raw).map(|share| share.pan_id),
            Some(pan),
            "{raw}"
        );
        assert_eq!(
            capabilities(pan).credential_scope,
            format!("pan_creds:{}", pan.as_str())
        );
    }
    assert_eq!(
        detect_share(links[0]).unwrap().passcode.as_deref(),
        Some("AB12")
    );
    assert!(detect_share("https://pan.quark.cn.example.invalid/s/aabb").is_none());
    let token = encode_pan_token(&PanEpisodeToken {
        pan: "quark".into(),
        share_id: "aabb".into(),
        pwd: None,
        fid: Some("E02".into()),
        name: None,
        size: 0,
        fid_token: None,
        pdir_fid: None,
        extra: Default::default(),
    });
    for raw in [&token, token.strip_prefix("iris-pan:").unwrap()] {
        assert_eq!(detect_share(raw).unwrap().file_id.as_deref(), Some("E02"));
    }
}

#[derive(Default)]
struct QuarkFixture {
    saved: Mutex<Vec<String>>,
    deleted: Mutex<Vec<String>>,
}

#[async_trait::async_trait]
impl HttpFetcher for QuarkFixture {
    async fn send(&self, req: HttpRequest) -> Result<HttpResponse, IrisError> {
        let url = req.resolved_url()?;
        assert_eq!(url.host_str(), Some("drive-pc.quark.cn"));
        assert!(
            req.headers
                .iter()
                .any(|(key, value)| key.eq_ignore_ascii_case("cookie") && value == "sid=test-only")
        );
        let body: Value = req
            .body
            .as_ref()
            .map(|raw| serde_json::from_slice(raw).unwrap())
            .unwrap_or_default();
        let data = match url.path().strip_prefix("/1/clouddrive").unwrap() {
            "/member" => json!({"nickname":"fixture"}),
            "/share/sharepage/token" => json!({"stoken":"share-token"}),
            "/share/sharepage/detail" => json!({"list":[
                {"fid":"E01", "file_name":"E01.mp4", "share_fid_token":"t1"},
                {"fid":"E02", "file_name":"E02.mp4", "share_fid_token":"t2"}
            ]}),
            "/file/sort" => {
                json!({"list":[{"fid":"temp", "file_name":"IrisopticTemp", "dir":true}, {"fid":"user_added", "file_name":"E02.mp4", "dir":false}]})
            }
            "/share/sharepage/save" => {
                let fid = body["fid_list"][0].as_str().unwrap();
                self.saved.lock().push(fid.into());
                json!({"save_as":{"save_as_top_fids":[format!("owned_{fid}")]}})
            }
            "/file/download" => json!([{"download_url":"http://127.0.0.1:11111/E02.mp4"}]),
            "/file/v2/play" => json!({"video_list":[]}),
            "/file/delete" => {
                self.deleted.lock().extend(
                    body["filelist"]
                        .as_array()
                        .unwrap()
                        .iter()
                        .map(|item| item.as_str().unwrap().to_owned()),
                );
                json!({})
            }
            path => panic!("unexpected provider endpoint {path}"),
        };
        Ok(HttpResponse::new(
            200,
            json!({"code":0,"data":data}).to_string(),
        ))
    }
}

struct ProxyFixture;

#[async_trait::async_trait]
impl ProxyRegistryPort for ProxyFixture {
    async fn register_stream(&self, spec: ProxyStreamSpec) -> Result<ProxyTaskHandle, IrisError> {
        assert!(
            spec.headers
                .keys()
                .any(|name| name.eq_ignore_ascii_case("cookie"))
        );
        Ok(ProxyTaskHandle {
            task_id: "E02".into(),
            engine_uri: "http://127.0.0.1:22222/E02.mp4".into(),
            expires_at_ms: 0,
        })
    }
    async fn release_stream(&self, task: &str) -> Result<(), IrisError> {
        assert_eq!(task, "E02");
        Ok(())
    }
    async fn get_stream_stats(&self, _: &str) -> Result<ProxyStreamStats, IrisError> {
        unreachable!()
    }
    async fn register_lan_relay(&self, _: &str) -> Result<ProxyTaskHandle, IrisError> {
        unreachable!()
    }
}

#[derive(Default)]
pub(super) struct QrFixture {
    pause: bool,
    verifying: Notify,
    finish: Notify,
    polls: Mutex<u32>,
}

#[async_trait::async_trait]
impl PanAuthBackend for QrFixture {
    fn available(&self, _: AuthPlatform, _: &AuthEntry, method: AuthMethod) -> bool {
        matches!(method, AuthMethod::ProviderQr | AuthMethod::Manual)
    }
    async fn begin(
        &self,
        pan: PanId,
        method: AuthMethod,
        _: Option<PkceStart>,
        _: CancellationToken,
    ) -> Result<ProviderStart, IrisError> {
        assert_eq!(pan, PanId::Quark);
        assert_eq!(method, AuthMethod::ProviderQr);
        Ok(ProviderStart {
            challenge: AuthChallenge::Qr {
                scan_url: "https://auth.example.invalid/qr".into(),
            },
            session_ref: "test-session".into(),
            callback: None,
            issuer: None,
            expires_in: Duration::from_secs(60),
        })
    }
    async fn advance(
        &self,
        pan: PanId,
        _: AuthMethod,
        session_ref: &str,
        input: ProviderInput,
        _: CancellationToken,
    ) -> Result<ProviderProgress, IrisError> {
        assert_eq!(pan, PanId::Quark);
        assert_eq!(session_ref, "test-session");
        assert!(matches!(input, ProviderInput::Poll));
        *self.polls.lock() += 1;
        Ok(ProviderProgress::Confirmed(CredentialFields::from([(
            "cookie".into(),
            "sid=test-only".into(),
        )])))
    }
    async fn verify(
        &self,
        _: PanId,
        fields: CredentialFields,
        _: CancellationToken,
    ) -> Result<CredentialFields, IrisError> {
        if self.pause {
            self.verifying.notify_one();
            self.finish.notified().await;
        }
        Ok(fields)
    }
}

fn playback(epoch: u64) -> AuthEntry {
    AuthEntry::Playback(PlaybackRequirement {
        requirement: PanAuthRequirement {
            pan: PanId::Quark,
            account_ref: None,
            error: IrisError::new(ErrorCode::PanAuthRequired, "需要账户"),
        },
        continuation: PlaybackContinuation {
            media_key: MediaKey {
                config_id: "pack:fixture".into(),
                site_key: "site".into(),
                item_id: "series".into(),
            },
            line_key: "网盘".into(),
            episode_key: Some("E02".into()),
            episode_token: QUARK.into(),
            file_id: Some("E02".into()),
            position_ms: 42_000,
            selection_epoch: epoch,
        },
    })
}

#[tokio::test]
async fn quark_qr_only_resumes_selected_episode_once() {
    let credentials = PanCredentials::new(Arc::new(MemorySecureStore::default()));
    let http = Arc::new(QuarkFixture::default());
    let ledger = PanTempCopyManager::default();
    let engine = Arc::new(
        PanEngine::new(http.clone(), credentials.clone(), ledger.clone())
            .with_proxy(Arc::new(ProxyFixture)),
    );
    let selection = engine.selection(CancellationToken::new());
    let outcome = selection
        .resolve_share(PanId::Quark, QUARK, Some("E02"), None)
        .await;
    assert!(matches!(
        outcome,
        ShareResolveOutcome::Error {
            error_code: ErrorCode::PanAuthRequired,
            ..
        }
    ));
    assert!(http.saved.lock().is_empty());
    let backend = Arc::new(QrFixture::default());
    let auth = PanAuthManager::new(AuthPlatform::Windows, credentials.clone(), backend.clone());
    let request = auth.open_pan_authorization(playback(2)).unwrap();
    let id = auth
        .start_pan_authorization(request.request_id, AuthMethod::ProviderQr)
        .await
        .unwrap()
        .auth_attempt_id;
    assert_eq!(
        auth.start_pan_authorization(request.request_id, AuthMethod::ProviderQr)
            .await
            .unwrap()
            .auth_attempt_id,
        id
    );
    for _ in 0..2 {
        assert_eq!(
            auth.advance_pan_authorization(id, AuthInput::Poll)
                .await
                .unwrap()
                .state,
            AuthState::Authorized
        );
    }
    assert_eq!(
        (
            *backend.polls.lock(),
            credentials.load(PanId::Quark).unwrap().credential_revision
        ),
        (1, 1)
    );
    let Continuation::Once(target) = auth.take_continuation_once(id, 2).unwrap() else {
        panic!("missing E02 continuation")
    };
    assert_eq!(
        (target.episode_key.as_deref(), target.position_ms),
        (Some("E02"), 42_000)
    );
    for _ in 0..2 {
        let result = selection
            .resolve_share(
                PanId::Quark,
                &target.episode_token,
                target.file_id.as_deref(),
                None,
            )
            .await;
        let ShareResolveOutcome::Media { play } = result else {
            if let ShareResolveOutcome::Error { message, .. } = result {
                panic!("{message}");
            }
            panic!("E02 must resolve to media");
        };
        assert_eq!(play.url, "http://127.0.0.1:22222/E02.mp4");
        assert!(play.header.is_empty());
    }
    assert!(matches!(
        auth.take_continuation_once(id, 2).unwrap(),
        Continuation::Stale
    ));
    assert_eq!(*http.saved.lock(), ["E02"]);
    assert_eq!(ledger.records()[0].active_leases, 1);
    selection.close().await;
    assert_eq!(ledger.records()[0].active_leases, 0);
}

#[tokio::test]
async fn cancel_and_clear_fence_late_provider_results_and_refreshes() {
    for clear in [false, true] {
        let credentials = PanCredentials::new(Arc::new(MemorySecureStore::default()));
        let backend = Arc::new(QrFixture {
            pause: true,
            ..Default::default()
        });
        let auth = Arc::new(PanAuthManager::new(
            AuthPlatform::Windows,
            credentials.clone(),
            backend.clone(),
        ));
        let request = auth.open_pan_authorization(playback(2)).unwrap();
        let id = auth
            .start_pan_authorization(request.request_id, AuthMethod::ProviderQr)
            .await
            .unwrap()
            .auth_attempt_id;
        let task = tokio::spawn({
            let auth = auth.clone();
            async move { auth.advance_pan_authorization(id, AuthInput::Poll).await }
        });
        backend.verifying.notified().await;
        if clear {
            auth.clear_credentials(PanId::Quark).unwrap();
        } else {
            auth.cancel_pan_authorization(id);
        }
        backend.finish.notify_one();
        assert_eq!(task.await.unwrap().unwrap().state, AuthState::Cancelled);
        assert!(credentials.load(PanId::Quark).unwrap().fields.is_empty());
        assert!(matches!(
            auth.take_continuation_once(id, 2).unwrap(),
            Continuation::Stale
        ));
    }
    let credentials = PanCredentials::new(Arc::new(MemorySecureStore::default()));
    let old = credentials
        .replace(
            PanId::Quark,
            0,
            CredentialFields::from([("cookie".into(), "old".into())]),
        )
        .unwrap()
        .unwrap();
    credentials.clear(PanId::Quark).unwrap();
    assert!(
        credentials
            .refresh(PanId::Quark, old.credential_revision, old.fields)
            .unwrap()
            .is_none()
    );
}

#[tokio::test]
async fn changed_selection_invalidates_original_continuation() {
    let credentials = PanCredentials::new(Arc::new(MemorySecureStore::default()));
    let auth = PanAuthManager::new(
        AuthPlatform::Windows,
        credentials,
        Arc::new(QrFixture::default()),
    );
    let request = auth.open_pan_authorization(playback(2)).unwrap();
    let first = auth
        .start_pan_authorization(request.request_id, AuthMethod::Manual)
        .await
        .unwrap();
    let second = auth
        .start_pan_authorization(request.request_id, AuthMethod::ProviderQr)
        .await
        .unwrap();
    assert_eq!(
        auth.advance_pan_authorization(first.auth_attempt_id, AuthInput::Poll)
            .await
            .unwrap()
            .state,
        AuthState::Cancelled
    );
    auth.advance_pan_authorization(second.auth_attempt_id, AuthInput::Poll)
        .await
        .unwrap();
    for epoch in [3, 2] {
        assert!(matches!(
            auth.take_continuation_once(second.auth_attempt_id, epoch)
                .unwrap(),
            Continuation::Stale
        ));
    }
}

#[tokio::test]
async fn cleanup_only_sends_confirmed_finished_ids_in_current_account() {
    let credentials = PanCredentials::new(Arc::new(MemorySecureStore::default()));
    let account = credentials
        .replace(
            PanId::Quark,
            0,
            CredentialFields::from([("cookie".into(), "sid=test-only".into())]),
        )
        .unwrap()
        .unwrap()
        .account_ref
        .unwrap();
    let copy = |id: &str, account_ref: &str, ownership_confirmed| PanTempCopyRecord {
        pan: PanId::Quark,
        account_ref: account_ref.into(),
        remote_file_id: id.into(),
        request_id: "fixture".into(),
        share_file_id: "E02".into(),
        remote_dir_id: "temp".into(),
        state: PanTempCopyState::Finished,
        ownership_confirmed,
        active_leases: 0,
        updated_at_ms: 1,
    };
    let ledger = PanTempCopyManager::from_records([
        copy("owned_finished", &account, true),
        copy("owned_playing", &account, true),
        copy("user_added", &account, false),
        copy("owned_finished", "other-account", true),
        copy("user_recycle", &account, false),
    ]);
    let key = (PanId::Quark, account.clone(), "owned_playing".into());
    let playing = ledger.lease(&key).unwrap();
    let casting = ledger.lease(&key).unwrap();
    drop(playing);
    let http = Arc::new(QuarkFixture::default());
    let engine = PanEngine::new(http.clone(), credentials, ledger.clone());
    assert_eq!(
        engine
            .clean_temporary_copies(PanId::Quark, CancellationToken::new())
            .await
            .unwrap(),
        1
    );
    assert_eq!(*http.deleted.lock(), ["owned_finished"]);
    assert_eq!(ledger.records().len(), 2);
    drop(casting);
}
