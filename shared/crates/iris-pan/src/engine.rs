use std::{collections::HashMap, sync::Arc};

use iris_model::{
    CancellationToken, ErrorCode, HttpFetcher, IrisError, PanAccountState, PanAccountSummary,
    PanId, PanVerifyResult, ProxyRegistryPort, ShareResolveOutcome,
};

use crate::{
    capabilities::parse_pan_id,
    cleanup::PanTempCopyManager,
    credentials::{AccountCredentials, CredentialFields, PanCredentials},
    driver::{PanContext, PanDriver, PanError},
    drivers::all_drivers,
};

mod native_login;
pub use native_login::PanSmsSendResult;
mod selection;
pub use selection::PanSelection;

#[derive(Clone)]
pub struct PanEngine {
    fetcher: Arc<dyn HttpFetcher>,
    credentials: PanCredentials,
    ledger: PanTempCopyManager,
    drivers: HashMap<PanId, Arc<dyn PanDriver>>,
    proxy: Option<Arc<dyn ProxyRegistryPort>>,
}

impl PanEngine {
    pub fn new(
        fetcher: Arc<dyn HttpFetcher>,
        credentials: PanCredentials,
        ledger: PanTempCopyManager,
    ) -> Self {
        Self::with_drivers(fetcher, credentials, ledger, all_drivers())
    }

    pub fn with_drivers(
        fetcher: Arc<dyn HttpFetcher>,
        credentials: PanCredentials,
        ledger: PanTempCopyManager,
        drivers: Vec<Arc<dyn PanDriver>>,
    ) -> Self {
        Self {
            fetcher,
            credentials,
            ledger,
            drivers: drivers
                .into_iter()
                .filter_map(|driver| Some((parse_pan_id(driver.id())?, driver)))
                .collect(),
            proxy: None,
        }
    }

    pub fn with_proxy(mut self, proxy: Arc<dyn ProxyRegistryPort>) -> Self {
        self.proxy = Some(proxy);
        self
    }
    pub fn credentials(&self) -> &PanCredentials {
        &self.credentials
    }
    pub fn temporary_copies(&self) -> &PanTempCopyManager {
        &self.ledger
    }

    pub fn selection(&self, cancel: CancellationToken) -> PanSelection {
        PanSelection::new(Arc::new(self.clone()), cancel.child_token())
    }

    pub async fn verify_creds(
        &self,
        pan: PanId,
        cancel: CancellationToken,
    ) -> Result<PanVerifyResult, IrisError> {
        let account = self.credentials.load(pan)?;
        let Some(account_ref) = account.account_ref.as_ref() else {
            return Err(missing());
        };
        let verified = self
            .driver(pan)?
            .verify_creds(&self.context(&account, cancel.clone()))
            .await
            .map_err(pan_error)?;
        self.finish_request(pan, &account, verified.updated_creds, &cancel)?;
        Ok(PanVerifyResult {
            account: PanAccountSummary {
                pan,
                account_ref: account_ref.clone(),
                label: verified.nickname.unwrap_or_default(),
                state: PanAccountState::Ready,
                verified_at_ms: Some(crate::driver::now_millis() as i64),
            },
            notices: Vec::new(),
        })
    }

    pub async fn verify_draft(
        &self,
        pan: PanId,
        fields: CredentialFields,
        cancel: CancellationToken,
    ) -> Result<CredentialFields, IrisError> {
        let draft = AccountCredentials {
            fields,
            ..Default::default()
        };
        let verified = self
            .driver(pan)?
            .verify_creds(&self.context(&draft, cancel))
            .await
            .map_err(pan_error)?;
        Ok(verified.updated_creds.unwrap_or(draft.fields))
    }

    pub async fn clean_temporary_copies(
        &self,
        pan: PanId,
        cancel: CancellationToken,
    ) -> Result<usize, IrisError> {
        let account = self.credentials.load(pan)?;
        self.clean_account_copies(pan, &account, cancel).await
    }

    fn clean_account_copies<'a>(
        &'a self,
        pan: PanId,
        account: &'a AccountCredentials,
        cancel: CancellationToken,
    ) -> impl Future<Output = Result<usize, IrisError>> + 'a {
        async move {
            let account_ref = account.account_ref.as_deref().ok_or_else(missing)?;
            let driver = self.driver(pan)?;
            self.ledger
                .clean(pan, account_ref, |id| {
                    let ctx = self.context(account, cancel.clone());
                    async move {
                        self.finish_request(pan, account, None, &ctx.cancel)?;
                        driver.delete_owned_file(&ctx, &id).await.map_err(pan_error)
                    }
                })
                .await
        }
    }

    /// For a single native request. Cancel the token once its media is no longer in use.
    /// Use `selection` when native and script callers share a selected episode.
    pub async fn resolve_share(
        &self,
        pan: PanId,
        share_url: &str,
        file_id: Option<&str>,
        cursor: Option<&str>,
        cancel: CancellationToken,
    ) -> ShareResolveOutcome {
        let selection = self.selection(cancel.clone());
        let outcome = selection
            .resolve_share(pan, share_url, file_id, cursor)
            .await;
        if matches!(outcome, ShareResolveOutcome::Media { .. }) {
            tokio::spawn(async move {
                cancel.cancelled().await;
                selection.close().await;
            });
        }
        outcome
    }

    fn driver(&self, pan: PanId) -> Result<&dyn PanDriver, IrisError> {
        self.drivers
            .get(&pan)
            .map(AsRef::as_ref)
            .ok_or_else(|| IrisError::new(ErrorCode::SiteUnavailable, "网盘适配器不可用"))
    }

    fn context<'a>(
        &'a self,
        account: &'a AccountCredentials,
        cancel: CancellationToken,
    ) -> PanContext<'a> {
        PanContext {
            fetcher: self.fetcher.as_ref(),
            creds: &account.fields,
            cancel,
            transfer: None,
        }
    }

    fn finish_request(
        &self,
        pan: PanId,
        account: &AccountCredentials,
        updated: Option<CredentialFields>,
        cancel: &CancellationToken,
    ) -> Result<(), IrisError> {
        if cancel.is_cancelled() {
            return Err(cancelled());
        }
        if let Some(fields) = updated {
            if self
                .credentials
                .refresh(pan, account.credential_revision, fields)?
                .is_none()
            {
                return Err(cancelled());
            }
        } else if self.credentials.load(pan)?.credential_revision != account.credential_revision {
            return Err(cancelled());
        }
        Ok(())
    }
}

pub(crate) fn pan_error(error: PanError) -> IrisError {
    let code = error.error_code();
    let message = match code {
        ErrorCode::PanAuthRequired => "需要授权网盘账户",
        ErrorCode::PanAuthExpired if error.message() == crate::drivers::xunlei_auth::CHALLENGE => {
            crate::drivers::xunlei_auth::CHALLENGE
        }
        ErrorCode::PanAuthExpired => "网盘登录凭据已失效",
        ErrorCode::PanPermissionDenied => "网盘拒绝当前操作",
        ErrorCode::SharePasswordRequired => "请输入正确的分享提取码",
        ErrorCode::PanQuotaFull
            if error.pan() == Some("115") && error.message() == crate::drivers::VIP_QUOTA =>
        {
            crate::drivers::VIP_QUOTA
        }
        ErrorCode::PanQuotaFull => "网盘空间不足",
        ErrorCode::ShareInvalid => "网盘分享或指定文件不可用",
        ErrorCode::Cancelled => "网盘请求已取消",
        ErrorCode::Network => "网盘请求暂时未能完成",
        _ => "网盘操作当前不可用",
    };
    IrisError::new(code, message).retryable(code == ErrorCode::Network)
}

fn missing() -> IrisError {
    IrisError::new(ErrorCode::PanAuthRequired, "需要授权网盘账户")
}
fn cancelled() -> IrisError {
    IrisError::new(ErrorCode::Cancelled, "网盘请求已取消")
}
