use std::sync::Arc;

use async_trait::async_trait;
use tokio_util::sync::CancellationToken;

use super::*;

struct MockVerifier {
    outcome: SessionCheckOutcome,
}

#[async_trait]
impl SessionVerifier for MockVerifier {
    async fn refresh_or_check(
        &self,
        _key: &AccountKey,
        _current_secret: &str,
        _cancel: CancellationToken,
    ) -> SessionCheckOutcome {
        self.outcome.clone()
    }
}

#[tokio::test]
async fn transient_network_error_marks_pending_confirm_not_expired() {
    let vault = Arc::new(InMemorySecretVault::new());
    let mgr = AccountManager::new(vault.clone());
    let key = AccountKey::new("quark", "u1");

    mgr.store_login(key.clone(), "Quark Main", "cookie_secret_1", None, 1_000)
        .expect("store login");

    let verifier = MockVerifier {
        outcome: SessionCheckOutcome::TransientNetworkError(
            "timeout reaching api with Authorization: Bearer secret-xyz".to_string(),
        ),
    };

    let summary = mgr
        .check_or_refresh(&key, &verifier, 2_000, CancellationToken::new())
        .await
        .expect("check_or_refresh");

    assert_eq!(summary.status, SessionStatus::PendingConfirm);
    assert_ne!(summary.status, SessionStatus::Expired);
    assert_eq!(summary.last_checked_ms, Some(2_000));
    let err = summary.last_error.expect("last_error present");
    assert!(err.contains("***REDACTED***"));
    assert!(!err.contains("secret-xyz"));
    // Secret remains preserved in vault while PendingConfirm.
    assert_eq!(
        vault.get(&key.vault_key()).expect("vault get"),
        Some("cookie_secret_1".to_string())
    );
}

#[tokio::test]
async fn refresh_updates_vault_and_unauthorized_marks_expired() {
    let vault = Arc::new(InMemorySecretVault::new());
    let mgr = AccountManager::new(vault.clone());
    let key = AccountKey::new("aliyun", "a1");

    mgr.store_login(key.clone(), "Aliyun", "old_token", Some(5_000), 1_000)
        .expect("store login");

    let refresh_verifier = MockVerifier {
        outcome: SessionCheckOutcome::Refreshed {
            new_secret: "new_refreshed_token".to_string(),
            expires_at_ms: Some(90_000),
        },
    };
    let refreshed = mgr
        .check_or_refresh(&key, &refresh_verifier, 4_000, CancellationToken::new())
        .await
        .expect("refresh");
    assert_eq!(refreshed.status, SessionStatus::Valid);
    assert_eq!(
        vault.get(&key.vault_key()).expect("vault get"),
        Some("new_refreshed_token".to_string())
    );

    let unauth_verifier = MockVerifier {
        outcome: SessionCheckOutcome::Unauthorized("401 refresh_token=revoked123".to_string()),
    };
    let expired = mgr
        .check_or_refresh(&key, &unauth_verifier, 10_000, CancellationToken::new())
        .await
        .expect("unauthorized check");
    assert_eq!(expired.status, SessionStatus::Expired);
    assert!(!expired.last_error.unwrap().contains("revoked123"));
}

#[test]
fn logout_clears_vault_and_cross_platform_reuse_is_blocked() {
    let vault = Arc::new(InMemorySecretVault::new());
    let mgr = AccountManager::new(vault.clone());
    let quark_key = AccountKey::new("quark", "u1");
    let uc_key = AccountKey::new("uc", "u1");

    mgr.store_login(quark_key.clone(), "Quark", "q_secret", None, 100)
        .expect("store quark");
    mgr.store_login(uc_key.clone(), "UC", "uc_secret", None, 100)
        .expect("store uc");

    // Same platform reuse succeeds; cross-platform reuse fails.
    assert_eq!(
        mgr.get_secret_for_platform(&quark_key, "quark")
            .expect("same platform"),
        Some("q_secret".to_string())
    );
    assert!(mgr.get_secret_for_platform(&quark_key, "uc").is_err());

    // AccountSummary serialization contains zero secret strings.
    let summaries = mgr.list_summaries().expect("list summaries");
    let serialized = serde_json::to_string(&summaries).expect("serialize summaries");
    assert!(!serialized.contains("q_secret"));
    assert!(!serialized.contains("uc_secret"));

    // Logout clears secret and transitions to Unauthenticated without touching other accounts.
    let logged_out = mgr
        .logout(&quark_key)
        .expect("logout")
        .expect("summary present");
    assert_eq!(logged_out.status, SessionStatus::Unauthenticated);
    assert_eq!(vault.get(&quark_key.vault_key()).expect("vault get"), None);
    assert_eq!(
        vault.get(&uc_key.vault_key()).expect("uc untouched"),
        Some("uc_secret".to_string())
    );
}
