use std::collections::BTreeMap;

use super::share_pages::{self, MAX_PAGES, SharePages};

use crate::driver::HeaderEntry;
use base64::{Engine as _, engine::general_purpose::STANDARD as BASE64};
use serde_json::{Value, json};

use crate::detect::is_video_filename;
use crate::driver::{
    PanContext, PanDriver, PanEpisodeToken, PanError, PanPlayResolved, PanResolvedStream,
    PanShareFile, PanShareListOutcome, PanShareRef, PanVerifyOutcome, cred_str, http_text_request,
};
use crate::drivers::crypto_util::{md5_hex, now_cst_parts};

const P139_OUTLINK_BASE: &str =
    "https://share-kd-njs.yun.139.com/yun-share/richlifeApp/devapp/IOutLink";
const P139_QUOTA_URL: &str = "https://user-njs.yun.139.com/user/disk/quota/detail";
const P139_FILE_LIST_URL: &str = "https://personal-kd-njs.yun.139.com/hcy/file/list";
const P139_REFERER: &str = "https://yun.139.com/w/";
const P139_ORIGIN: &str = "https://yun.139.com";
const CHROME_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

/// Native driver for China Mobile Cloud Drive (`yun.139.com` / `caiyun.139.com`).
pub struct P139Driver;

#[async_trait::async_trait]
impl PanDriver for P139Driver {
    fn id(&self) -> &'static str {
        "p139"
    }

    fn requires_auth_for_list(&self) -> bool {
        false
    }

    async fn verify_creds(&self, ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError> {
        let (raw_auth, cookie) = read_creds(ctx);
        if raw_auth.is_none() && cookie.is_none() {
            return Err(PanError::AuthRequired {
                pan: "p139".into(),
                message: "未配置移动云盘 Authorization 或 Cookie".into(),
            });
        }
        let normalized_auth = raw_auth.as_deref().map(normalize_basic_auth);
        let parsed_meta = raw_auth.as_deref().and_then(decode_auth_meta);
        if let Some(meta) = &parsed_meta
            && meta.expired
        {
            return Err(PanError::AuthExpired {
                pan: "p139".into(),
                message: "移动云盘 Authorization 已过期，请重新从网页端获取".into(),
            });
        }

        let auth_ref = normalized_auth.as_deref();
        let json =
            match p139_signed_post_json(ctx, P139_QUOTA_URL, json!({}), auth_ref, cookie, true)
                .await
            {
                Ok(v) => v,
                Err(PanError::Network { .. }) => {
                    let fallback_body = json!({
                        "parentFileId": "/",
                        "pageInfo": { "pageSize": 1, "pageCursor": "" }
                    });
                    p139_signed_post_json(
                        ctx,
                        P139_FILE_LIST_URL,
                        fallback_body,
                        auth_ref,
                        cookie,
                        true,
                    )
                    .await?
                }
                Err(err) => return Err(err),
            };

        ensure_verify_ok(&json)?;
        let data = json.get("data").unwrap_or(&Value::Null);
        let user_info = data.get("userInfo").unwrap_or(&Value::Null);
        let nickname = json_str(data, &["userName", "nickName", "nickname", "account"])
            .or_else(|| json_str(user_info, &["userName", "nickName", "nickname"]))
            .or_else(|| parsed_meta.and_then(|m| m.masked_account));
        Ok(PanVerifyOutcome {
            nickname,
            updated_creds: None,
        })
    }

    async fn expand_share(
        &self,
        ctx: &PanContext<'_>,
        share: &PanShareRef,
        dir_fid: Option<&str>,
    ) -> Result<PanShareListOutcome, PanError> {
        let (raw_auth, cookie) = read_creds(ctx);
        let normalized_auth = raw_auth.as_deref().map(normalize_basic_auth);
        let has_creds = normalized_auth.is_some() || cookie.is_some();
        let account = session_field(ctx, "account")
            .or_else(|| cred_str(ctx.creds, &["user"]).map(str::to_owned))
            .unwrap_or_default();
        let p_ca_id = dir_fid.unwrap_or("root");
        let url = format!("{P139_OUTLINK_BASE}/getOutLinkInfoV6");
        const PAGE_SIZE: usize = 200;
        let mut pages = SharePages::default();
        for page in 0..MAX_PAGES {
            let body = json!({
                "getOutLinkInfoReq": {
                    "account": account,
                    "linkID": share.share_id,
                    "passwd": share.pwd.as_deref().unwrap_or(""),
                    "caSrt": 1,
                    "coSrt": 1,
                    "srtDr": 0,
                    "bNum": page * PAGE_SIZE + 1,
                    "pCaID": p_ca_id,
                    "eNum": (page + 1) * PAGE_SIZE,
                }
            });

            let json = p139_outlink_post_json(
                ctx,
                &url,
                body,
                normalized_auth.as_deref(),
                cookie,
                has_creds,
            )
            .await?;
            ensure_outlink_ok(&json, has_creds)?;
            let data = &json["data"];
            let folders = share_pages::array(&data["caLst"]).len();
            let files = share_pages::array(&data["coLst"]).len();
            let has_more = folders + files >= PAGE_SIZE
                || json_str(data, &["nextPageCursor"]).is_some_and(|cursor| !cursor.is_empty());
            pages.append(self.id(), parse_outlink_items(&json, p_ca_id), has_more)?;
            if !has_more {
                return Ok(PanShareListOutcome {
                    next_cursor: None,
                    files: pages.files,
                    updated_creds: None,
                });
            }
        }
        Err(share_pages::limit_error(self.id()))
    }

    async fn resolve_file(
        &self,
        ctx: &PanContext<'_>,
        token: &PanEpisodeToken,
    ) -> Result<PanPlayResolved, PanError> {
        let (raw_auth, cookie) = read_creds(ctx);
        let normalized_auth = raw_auth.as_deref().map(normalize_basic_auth);
        let has_creds = normalized_auth.is_some() || cookie.is_some();
        let (fid, name) = self.ensure_play_target(ctx, token).await?;

        let url = format!("{P139_OUTLINK_BASE}/dlGetDownloadUrl");
        let body = json!({
            "dlGetDownloadUrlReq": {
                "linkID": token.share_id,
                "passwd": token.pwd.as_deref().unwrap_or(""),
                "coIDLst": [fid],
                "caIDLst": [],
            }
        });

        let json = p139_outlink_post_json(
            ctx,
            &url,
            body,
            normalized_auth.as_deref(),
            cookie,
            has_creds,
        )
        .await?;
        ensure_outlink_ok(&json, has_creds)?;

        let data = json.get("data").unwrap_or(&Value::Null);
        let dl_url = json_str(data, &["redrUrl", "downloadUrl", "url"]).ok_or_else(|| {
            PanError::ShareInvalid {
                pan: "p139".into(),
                message: "未获取到移动云盘下载直链".into(),
            }
        })?;

        Ok(PanPlayResolved {
            pan: "p139".into(),
            streams: vec![PanResolvedStream {
                quality: "original".into(),
                label: "原画".into(),
                url: dl_url,
                headers: vec![hdr("Referer", P139_REFERER), hdr("User-Agent", CHROME_UA)],
                format: name.as_deref().and_then(video_ext),
                adaptive: false,
                needs_proxy: true,
                ttl_seconds: 1800,
            }],
            updated_creds: None,
        })
    }
}

impl P139Driver {
    async fn ensure_play_target(
        &self,
        ctx: &PanContext<'_>,
        token: &PanEpisodeToken,
    ) -> Result<(String, Option<String>), PanError> {
        if let Some(fid) = token.fid.as_deref().filter(|s| !s.is_empty()) {
            return Ok((fid.into(), token.name.clone()));
        }

        let share = PanShareRef {
            pan: "p139".into(),
            share_id: token.share_id.clone(),
            pwd: token.pwd.clone(),
            raw_url: String::new(),
        };
        let listed = self.expand_share(ctx, &share, None).await?;
        let picked = listed
            .files
            .iter()
            .find(|f| !f.is_dir && is_video_filename(&f.name))
            .or_else(|| listed.files.iter().find(|f| !f.is_dir))
            .ok_or_else(|| PanError::ShareInvalid {
                pan: "p139".into(),
                message: "分享中未找到可播放文件".into(),
            })?;

        Ok((picked.fid.clone(), Some(picked.name.clone())))
    }
}

struct DecodedAuthMeta {
    masked_account: Option<String>,
    expired: bool,
}

include!("p139_wire.rs");
