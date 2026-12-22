use std::collections::BTreeMap;
use std::sync::atomic::{AtomicU64, Ordering};

use super::share_pages::{self, MAX_PAGES, SharePages};

use crate::driver::HeaderEntry;
use base64::Engine;
use iris_model::{HttpMethod, HttpRequest};
use serde_json::{Value, json};
use url::Url;

use crate::detect::is_video_filename;
use crate::driver::{
    PanContext, PanDriver, PanEpisodeToken, PanError, PanPlayResolved, PanResolvedStream,
    PanShareFile, PanShareListOutcome, PanShareRef, PanVerifyOutcome, cred_str, http_text_request,
    now_millis,
};
use crate::drivers::crypto_util;

const P123_LOGIN_URL: &str = "https://login.123pan.com/api/user/sign_in";
const P123_API_BASE: &str = "https://yun.123pan.com/b/api";
const P123_ORIGIN: &str = "https://yun.123pan.com";
const P123_REFERER: &str = "https://yun.123pan.com/";
const P123_LOGIN_UA: &str = "Dart/2.19(dart:io)-irisoptic";
const CHROME_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

static SIGN_RAND_SEQ: AtomicU64 = AtomicU64::new(1);

/// Native driver for 123 Cloud Drive (`123pan.com` / `123865.com` / `123684.com` / etc.).
pub struct P123Driver;

struct ResolvedTarget {
    fid: String,
    name: String,
    size: u64,
    etag: String,
    s3_key_flag: String,
}

#[async_trait::async_trait]
impl PanDriver for P123Driver {
    fn id(&self) -> &'static str {
        "p123"
    }

    fn requires_auth_for_list(&self) -> bool {
        false
    }

    async fn verify_creds(&self, ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError> {
        let (mut token, mut updated_creds) = resolve_token(ctx).await?;
        let url = sign_api_url(&format!("{P123_API_BASE}/user/info"))?;
        let json = match p123_request(ctx, "GET", &url, Some(&token), None).await {
            Ok(v) if ensure_api_ok(&v, true).is_ok() => v,
            Ok(_) | Err(PanError::AuthExpired { .. }) => {
                // Stored token expired — retry sign_in if passport+password are present.
                let (Some(passport), Some(password)) = (
                    cred_str(ctx.creds, &["passport", "account"]),
                    cred_str(ctx.creds, &["password"]),
                ) else {
                    return Err(auth_error(true));
                };
                let (fresh_tok, fresh_creds) = sign_in(ctx, passport, password).await?;
                token = fresh_tok;
                updated_creds = fresh_creds;
                let retry_url = sign_api_url(&format!("{P123_API_BASE}/user/info"))?;
                let retry_json = p123_request(ctx, "GET", &retry_url, Some(&token), None).await?;
                ensure_api_ok(&retry_json, true)?;
                retry_json
            }
            Err(err) => return Err(err),
        };

        let data = json.get("data").unwrap_or(&Value::Null);
        let nickname = json_str(data, &["Nickname", "nickname"]);

        Ok(PanVerifyOutcome {
            nickname,
            updated_creds,
        })
    }

    async fn expand_share(
        &self,
        ctx: &PanContext<'_>,
        share: &PanShareRef,
        dir_fid: Option<&str>,
    ) -> Result<PanShareListOutcome, PanError> {
        let (token, updated_creds) = optional_token(ctx).await;
        let parent_id = dir_fid.unwrap_or("0");
        let pwd = share.pwd.as_deref().unwrap_or("");
        const PAGE_SIZE: usize = 100;
        let mut pages = SharePages::default();
        for page in 1..=MAX_PAGES {
            let raw_url = build_url(
                &format!("{P123_API_BASE}/share/get"),
                &[
                    ("limit", &PAGE_SIZE.to_string()),
                    ("next", "0"),
                    ("orderBy", "file_name"),
                    ("orderDirection", "asc"),
                    ("shareKey", &share.share_id),
                    ("SharePwd", pwd),
                    ("ParentFileId", parent_id),
                    ("Page", &page.to_string()),
                ],
            )?;
            let url = sign_api_url(&raw_url)?;
            let json = p123_request(ctx, "GET", &url, token.as_deref(), None).await?;
            ensure_api_ok(&json, token.is_some())?;
            let data = &json["data"];
            let count = share_pages::array(&data["InfoList"]).len();
            let next = json_str(data, &["Next"]);
            let has_more = count > 0
                && next
                    .as_deref()
                    .map_or(count >= PAGE_SIZE, |next| next != "-1");
            pages.append(self.id(), parse_info_list(&json, parent_id), has_more)?;
            if !has_more {
                return Ok(PanShareListOutcome {
                    next_cursor: None,
                    files: pages.files,
                    updated_creds,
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
        let target = self.ensure_play_target(ctx, token).await?;
        let (auth_token, updated_creds) = optional_token(ctx).await;
        let pwd = token.pwd.as_deref().unwrap_or("");
        let size_str = target.size.to_string();

        let raw_share_dl = build_url(
            &format!("{P123_API_BASE}/share/download/info"),
            &[
                ("shareKey", &token.share_id),
                ("SharePwd", pwd),
                ("fileId", &target.fid),
                ("etag", &target.etag),
                ("s3KeyFlag", &target.s3_key_flag),
                ("size", &size_str),
            ],
        )?;
        let share_dl_url = sign_api_url(&raw_share_dl)?;

        let (dl_url, stream_referer) =
            match fetch_download_url(ctx, &share_dl_url, auth_token.as_deref()).await {
                Ok(pair) => pair,
                Err(e @ PanError::SharePasswordRequired { .. }) => return Err(e),
                Err(first_err) => {
                    let raw_fb = build_url(
                        &format!("{P123_API_BASE}/file/download_info"),
                        &[
                            ("driveId", "0"),
                            ("etag", &target.etag),
                            ("fileId", &target.fid),
                            ("fileName", &target.name),
                            ("type", "0"),
                        ],
                    )?;
                    let fb_url = sign_api_url(&raw_fb)?;
                    fetch_download_url(ctx, &fb_url, auth_token.as_deref())
                        .await
                        .map_err(|_| first_err)?
                }
            };

        Ok(PanPlayResolved {
            pan: "p123".into(),
            streams: vec![PanResolvedStream {
                quality: "original".into(),
                label: "原画".into(),
                url: dl_url,
                headers: vec![
                    hdr("Referer", &stream_referer),
                    hdr("User-Agent", CHROME_UA),
                ],
                format: video_ext(&target.name),
                adaptive: false,
                needs_proxy: true,
                ttl_seconds: 1800,
            }],
            updated_creds,
        })
    }
}

impl P123Driver {
    async fn ensure_play_target(
        &self,
        ctx: &PanContext<'_>,
        token: &PanEpisodeToken,
    ) -> Result<ResolvedTarget, PanError> {
        if let Some(fid) = token.fid.as_deref().filter(|s| !s.is_empty()) {
            return Ok(ResolvedTarget {
                fid: fid.into(),
                name: token.name.clone().unwrap_or_default(),
                size: token.size,
                etag: token.extra.get("etag").cloned().unwrap_or_default(),
                s3_key_flag: token.extra.get("s3_key_flag").cloned().unwrap_or_default(),
            });
        }

        let share = PanShareRef {
            pan: "p123".into(),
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
                pan: "p123".into(),
                message: "分享中未找到可播放文件".into(),
            })?;

        Ok(ResolvedTarget {
            fid: picked.fid.clone(),
            name: picked.name.clone(),
            size: picked.size,
            etag: picked.extra.get("etag").cloned().unwrap_or_default(),
            s3_key_flag: picked.extra.get("s3_key_flag").cloned().unwrap_or_default(),
        })
    }
}

include!("p123_wire.rs");
