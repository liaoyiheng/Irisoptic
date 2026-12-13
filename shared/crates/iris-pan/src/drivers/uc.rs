use crate::driver::{
    PanContext, PanDriver, PanEpisodeToken, PanError, PanPlayResolved, PanShareListOutcome,
    PanShareRef, PanVerifyOutcome,
};
use crate::drivers::quark::{
    CloudProfile, list_share_with_profile, resolve_play_with_profile, verify_with_profile,
};

const UC_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) uc-cloud-drive/1.8.6 Chrome/100.0.4896.160 Electron/18.3.5.4-b478491100 Safari/537.36";
const UC_PROFILE: CloudProfile = CloudProfile {
    pan: "uc",
    base: "https://pc-api.uc.cn/1/clouddrive",
    query: "pr=UCBrowser&fr=pc&uc_param_str=",
    ua: UC_UA,
    referer: "https://drive.uc.cn/",
};

/// Native driver for UC Cloud Drive (`drive.uc.cn`).
pub struct UcDriver;

#[async_trait::async_trait]
impl PanDriver for UcDriver {
    fn id(&self) -> &'static str {
        "uc"
    }

    async fn delete_owned_file(
        &self,
        ctx: &PanContext<'_>,
        remote_file_id: &str,
    ) -> Result<(), PanError> {
        super::quark::delete_with_profile(&UC_PROFILE, ctx, remote_file_id).await
    }
    async fn verify_creds(&self, ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError> {
        verify_with_profile(&UC_PROFILE, ctx).await
    }

    async fn expand_share(
        &self,
        ctx: &PanContext<'_>,
        share: &PanShareRef,
        dir_fid: Option<&str>,
    ) -> Result<PanShareListOutcome, PanError> {
        list_share_with_profile(&UC_PROFILE, ctx, share, dir_fid).await
    }

    async fn resolve_file(
        &self,
        ctx: &PanContext<'_>,
        token: &PanEpisodeToken,
    ) -> Result<PanPlayResolved, PanError> {
        resolve_play_with_profile(&UC_PROFILE, ctx, token).await
    }
}
