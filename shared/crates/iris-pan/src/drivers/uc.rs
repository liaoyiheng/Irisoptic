use iris_model::PanCapability;

use crate::driver::{
    PanContext, PanDriver, PanEpisodeToken, PanError, PanPlayResolved, PanShareListOutcome,
    PanShareRef, PanVerifyOutcome,
};
use crate::drivers::quark::{
    CloudProfile, list_share_with_profile, resolve_play_with_profile, verify_with_profile,
};
use crate::drivers::{capability, field};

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

    fn display_name(&self) -> &'static str {
        "UC 网盘"
    }

    fn capability(&self) -> PanCapability {
        capability(
            self.id(),
            self.display_name(),
            vec![field("cookie", "Cookie", "password", true, "")],
        )
    }

    async fn verify(&self, ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError> {
        verify_with_profile(&UC_PROFILE, ctx).await
    }

    async fn list_share(
        &self,
        ctx: &PanContext<'_>,
        share: &PanShareRef,
        dir_fid: Option<&str>,
    ) -> Result<PanShareListOutcome, PanError> {
        list_share_with_profile(&UC_PROFILE, ctx, share, dir_fid).await
    }

    async fn resolve_play(
        &self,
        ctx: &PanContext<'_>,
        token: &PanEpisodeToken,
    ) -> Result<PanPlayResolved, PanError> {
        resolve_play_with_profile(&UC_PROFILE, ctx, token).await
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use iris_model::{HeaderEntry, IrisError};
    use iris_net::{BoxFuture, HttpFetcher, HttpRequest, HttpResponse};
    use serde_json::{Value, json};
    use std::collections::BTreeMap;
    use tokio_util::sync::CancellationToken;

    struct MockHttp(Box<dyn Fn(&HttpRequest) -> HttpResponse + Send + Sync>);

    impl HttpFetcher for MockHttp {
        fn get_text<'a>(&'a self, _: &'a str, _: &'a [HeaderEntry], _: CancellationToken) -> BoxFuture<'a, Result<String, IrisError>> {
            Box::pin(async { Ok(String::new()) })
        }
        fn send_request<'a>(&'a self, req: HttpRequest, _: CancellationToken) -> BoxFuture<'a, Result<HttpResponse, IrisError>> {
            let resp = (self.0)(&req);
            Box::pin(async move { Ok(resp) })
        }
    }

    fn json_resp(body: Value, cookies: &[&str]) -> HttpResponse {
        HttpResponse {
            status: 200,
            headers: cookies.iter().map(|c| HeaderEntry { name: "Set-Cookie".into(), value: (*c).into() }).collect(),
            body: serde_json::to_vec(&body).unwrap(),
        }
    }

    #[tokio::test]
    async fn verify_uses_uc_endpoint_and_headers() {
        let http = MockHttp(Box::new(|req| {
            assert!(req.url.starts_with("https://pc-api.uc.cn/1/clouddrive/member?pr=UCBrowser"));
            assert!(req.headers.iter().any(|h| h.name == "Referer" && h.value == "https://drive.uc.cn/"));
            assert!(req.headers.iter().any(|h| h.name == "User-Agent" && h.value.contains("uc-cloud-drive/1.8.6")));
            json_resp(json!({ "code": 0, "data": { "nickname": "UC用户", "member_type": "SVIP", "use_capacity": 500, "total_capacity": 10000 } }), &["uc_sid=new; Path=/"])
        }));
        let creds = BTreeMap::from([("cookie".into(), "uc_sid=old".into())]);
        let out = UcDriver.verify(&PanContext { fetcher: &http, creds: &creds, cancel: CancellationToken::new() }).await.unwrap();
        assert!(out.result.valid && out.result.is_vip == Some(true));
        assert_eq!(out.result.nickname.as_deref(), Some("UC用户"));
        assert_eq!(out.updated_creds.unwrap()["cookie"], "uc_sid=new");
    }

    #[tokio::test]
    async fn list_share_uses_uc_endpoint_and_returns_stoken() {
        let http = MockHttp(Box::new(|req| {
            assert!(req.url.starts_with("https://pc-api.uc.cn/1/clouddrive/"));
            if req.url.contains("/share/sharepage/token") {
                json_resp(json!({ "code": 0, "data": { "stoken": "uc_stk" } }), &[])
            } else {
                json_resp(json!({ "code": 0, "data": { "list": [{ "fid": "uf1", "file_name": "movie.mkv", "dir": false, "size": 4096, "share_fid_token": "uft1", "pdir_fid": "0" }] } }), &[])
            }
        }));
        let creds = BTreeMap::from([("cookie".into(), "k=v".into())]);
        let share = PanShareRef { pan: "uc".into(), share_id: "us1".into(), pwd: None, raw_url: String::new() };
        let out = UcDriver.list_share(&PanContext { fetcher: &http, creds: &creds, cancel: CancellationToken::new() }, &share, None).await.unwrap();
        assert_eq!(out.files.len(), 1);
        assert_eq!(out.files[0].fid, "uf1");
        assert_eq!(out.files[0].extra.get("stoken").map(String::as_str), Some("uc_stk"));
    }

    #[tokio::test]
    async fn resolve_play_autofills_from_share_and_returns_streams() {
        let http = MockHttp(Box::new(|req| {
            assert!(req.url.starts_with("https://pc-api.uc.cn/1/clouddrive/"));
            if req.url.contains("/share/sharepage/token") {
                json_resp(json!({ "code": 0, "data": { "stoken": "uc_stk" } }), &[])
            } else if req.url.contains("/share/sharepage/detail") {
                json_resp(json!({ "code": 0, "data": { "list": [{ "fid": "uf1", "file_name": "ep1.mp4", "dir": false, "size": 8192, "share_fid_token": "uft1", "pdir_fid": "0" }] } }), &[])
            } else if req.url.contains("/file/sort") && req.url.contains("pdir_fid=0") {
                json_resp(json!({ "code": 0, "data": { "list": [] } }), &[])
            } else if req.url.ends_with("/file?pr=UCBrowser&fr=pc&uc_param_str=") {
                json_resp(json!({ "code": 0, "data": { "fid": "utemp" } }), &[])
            } else if req.url.contains("/file/sort") && req.url.contains("pdir_fid=utemp") {
                json_resp(json!({ "code": 0, "data": { "list": [] } }), &[])
            } else if req.url.contains("/share/sharepage/save") {
                json_resp(json!({ "code": 0, "data": { "task_resp": { "save_as": { "save_as_top_fids": ["usaved"] } } } }), &[])
            } else if req.url.contains("/file/download") {
                json_resp(json!({ "code": 0, "data": [{ "download_url": "https://dl.uc/ep1.mp4" }] }), &[])
            } else {
                json_resp(json!({ "code": 0, "data": { "video_list": [{ "resolution": "4k", "video_info": { "url": "https://hls.uc/4k.m3u8" } }] } }), &[])
            }
        }));
        let creds = BTreeMap::from([("cookie".into(), "k=v".into())]);
        let token = PanEpisodeToken {
            pan: "uc".into(), share_id: "us1".into(), pwd: None, fid: None, name: None,
            size: 0, fid_token: None, pdir_fid: None, extra: BTreeMap::new(),
        };
        let out = UcDriver.resolve_play(&PanContext { fetcher: &http, creds: &creds, cancel: CancellationToken::new() }, &token).await.unwrap();
        assert_eq!(out.pan, "uc");
        assert_eq!(out.streams.len(), 2);
        assert_eq!(out.streams[0].quality, "original");
        assert_eq!(out.streams[1].quality, "4k");
    }
}
