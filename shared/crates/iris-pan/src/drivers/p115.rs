use std::collections::BTreeMap;

use crate::driver::HeaderEntry;
use serde_json::Value;
use url::form_urlencoded::Serializer;

use super::share_pages::{self, MAX_PAGES, SharePages};
use crate::cache;
use crate::cleanup::{TempDirOps, prepare_temp_and_save};
use crate::detect::is_video_filename;
use crate::driver::{
    PanContext, PanDriver, PanEpisodeToken, PanError, PanPlayResolved, PanResolvedStream,
    PanShareFile, PanShareListOutcome, PanShareRef, PanVerifyOutcome, TEMP_DIR_NAME, cred_str,
    http_json_request, now_millis,
};
use crate::drivers::p115_crypto;

const PAN_ID: &str = "p115";
const WEBAPI: &str = "https://webapi.115.com";
const PROAPI: &str = "https://proapi.115.com";
const MYAPI: &str = "https://my.115.com";
const REFERER: &str = "https://115.com/";
const CHROME_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36 115Browser/27.0.5.7";
const STREAM_TTL_SECS: u64 = 1800;

/// Native driver for 115 Cloud Drive (`115.com` / `anxia.com` / `115cdn.com`).
pub struct P115Driver;

#[async_trait::async_trait]
impl PanDriver for P115Driver {
    fn id(&self) -> &'static str {
        PAN_ID
    }

    async fn delete_owned_file(
        &self,
        ctx: &PanContext<'_>,
        remote_file_id: &str,
    ) -> Result<(), PanError> {
        let cookie = require_cookie(ctx)?;
        let body = encode_form(&[("fid[0]", remote_file_id)]);
        let (status, _, json) = call_json(
            ctx,
            "POST",
            &format!("{WEBAPI}/rb/delete"),
            &cookie,
            Some(body),
        )
        .await?;
        check_p115_resp(status, &json, "清理临时文件失败")
    }

    async fn verify_creds(&self, ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError> {
        let cookie = require_cookie(ctx)?;
        let url = format!("{MYAPI}/?ct=ajax&ac=nav");
        let (status, _, json) = call_json(ctx, "GET", &url, &cookie, None).await?;
        let data = match check_p115_resp(status, &json, "校验账号失败") {
            Ok(()) if json.get("data").is_some() => json["data"].clone(),
            Ok(()) => fetch_index_get(ctx, &cookie).await?,
            Err(
                err @ (PanError::AuthExpired { .. }
                | PanError::QuotaFull { .. }
                | PanError::Cancelled),
            ) => return Err(err),
            Err(_) => fetch_index_get(ctx, &cookie).await?,
        };
        Ok(PanVerifyOutcome {
            nickname: val_str(data.get("user_name")).map(str::to_string),
            updated_creds: None,
        })
    }

    async fn expand_share(
        &self,
        ctx: &PanContext<'_>,
        share: &PanShareRef,
        dir_fid: Option<&str>,
    ) -> Result<PanShareListOutcome, PanError> {
        let cookie = require_cookie(ctx)?;
        let cid = dir_fid.filter(|s| !s.is_empty()).unwrap_or("0");
        let pwd = share.pwd.as_deref().unwrap_or("");
        const LIMIT: usize = 200;
        let base = format!(
            "{WEBAPI}/share/snap?share_code={}&receive_code={}&cid={}&limit={LIMIT}",
            encode_param(&share.share_id),
            encode_param(pwd),
            encode_param(cid)
        );
        let mut pages = SharePages::default();
        let mut offset = 0;
        for _ in 0..MAX_PAGES {
            let url = format!("{base}&offset={offset}");
            let (status, _, json) = call_json(ctx, "GET", &url, &cookie, None).await?;
            check_p115_resp(status, &json, "获取分享列表失败")?;
            let data = &json["data"];
            let items = share_pages::array(&data["list"]);
            offset += items.len();
            let has_more = !items.is_empty()
                && share_pages::count(&data["count"])
                    .map_or(items.len() >= LIMIT, |total| offset < total);
            pages.append(
                PAN_ID,
                items
                    .iter()
                    .filter_map(|item| map_share_item(item, dir_fid))
                    .collect(),
                has_more,
            )?;
            if !has_more {
                return Ok(PanShareListOutcome {
                    next_cursor: None,
                    files: pages.files,
                    updated_creds: None,
                });
            }
        }
        Err(share_pages::limit_error(PAN_ID))
    }

    async fn resolve_file(
        &self,
        ctx: &PanContext<'_>,
        token: &PanEpisodeToken,
    ) -> Result<PanPlayResolved, PanError> {
        let cookie = require_cookie(ctx)?;
        let resolved = self.resolve_token_target(ctx, token).await?;
        let file_id = resolved
            .extra
            .get("file_id")
            .cloned()
            .or_else(|| resolved.fid.clone())
            .filter(|s| !s.is_empty())
            .ok_or_else(|| share_err("缺少 115 文件 file_id"))?;

        let ops = P115TempOps {
            ctx,
            cookie: &cookie,
            share_id: &resolved.share_id,
            pwd: resolved.pwd.as_deref().unwrap_or(""),
            file_id: &file_id,
        };
        let remote_id = prepare_temp_and_save(ctx, &ops).await?;
        let url = format!(
            "{WEBAPI}/files/get_info?file_id={}",
            encode_param(&remote_id)
        );
        let (status, _, meta) = call_json(ctx, "GET", &url, &cookie, None).await?;
        check_p115_resp(status, &meta, "读取新副本失败")?;
        let saved_pc = val_id(meta.pointer("/data/0/pick_code"))
            .or_else(|| val_id(meta.pointer("/data/0/pc")))
            .ok_or_else(|| share_err("新副本未返回 pickcode"))?;
        let file_name = val_str(meta.pointer("/data/0/file_name"))
            .or_else(|| val_str(meta.pointer("/data/0/n")))
            .or(resolved.name.as_deref());
        let streams = build_streams(ctx, &cookie, &saved_pc, file_name).await?;
        Ok(PanPlayResolved {
            pan: PAN_ID.to_string(),
            streams,
            updated_creds: None,
        })
    }
}

impl P115Driver {
    async fn resolve_token_target(
        &self,
        ctx: &PanContext<'_>,
        token: &PanEpisodeToken,
    ) -> Result<PanEpisodeToken, PanError> {
        if token.fid.as_deref().is_some_and(|s| !s.is_empty()) {
            return Ok(token.clone());
        }
        let share = PanShareRef {
            pan: PAN_ID.into(),
            share_id: token.share_id.clone(),
            pwd: token.pwd.clone(),
            raw_url: String::new(),
        };
        let list = self.expand_share(ctx, &share, None).await?;
        let file = list
            .files
            .iter()
            .find(|f| !f.is_dir && is_video_filename(&f.name))
            .cloned()
            .or_else(|| list.files.into_iter().find(|f| !f.is_dir))
            .ok_or_else(|| share_err("分享中未找到可播放视频文件"))?;
        let mut next = token.clone();
        next.fid = Some(file.fid);
        next.name = Some(file.name);
        next.size = file.size;
        next.extra = file.extra;
        Ok(next)
    }
}

struct P115TempOps<'a> {
    ctx: &'a PanContext<'a>,
    cookie: &'a str,
    share_id: &'a str,
    pwd: &'a str,
    file_id: &'a str,
}

#[async_trait::async_trait]
impl TempDirOps for P115TempOps<'_> {
    async fn ensure_temp_dir(&self) -> Result<String, PanError> {
        if let Some(cached) = cache::get_temp_dir(PAN_ID, self.cookie) {
            return Ok(cached);
        }
        let url = format!("{WEBAPI}/files?aid=1&cid=0&offset=0&limit=200&show_dir=1");
        let (status, _, json) = call_json(self.ctx, "GET", &url, self.cookie, None).await?;
        check_p115_resp(status, &json, "列出根目录失败")?;
        let cid = if let Some(cid) = find_temp_dir_cid(&json) {
            cid
        } else {
            let body = encode_form(&[("pid", "0"), ("cname", TEMP_DIR_NAME)]);
            let (cs, _, cj) = call_json(
                self.ctx,
                "POST",
                &format!("{WEBAPI}/files/add"),
                self.cookie,
                Some(body),
            )
            .await?;
            check_p115_resp(cs, &cj, "创建临时目录失败")?;
            val_id(cj.get("cid"))
                .or_else(|| val_id(cj.pointer("/data/cid")))
                .ok_or_else(|| share_err("创建临时目录未返回 cid"))?
        };
        cache::put_temp_dir(PAN_ID, self.cookie, cid.clone());
        Ok(cid)
    }

    async fn save_to_dir(&self, dir_fid: &str) -> Result<String, PanError> {
        let body = encode_form(&[
            ("share_code", self.share_id),
            ("receive_code", self.pwd),
            ("file_id", self.file_id),
            ("cid", dir_fid),
        ]);
        let (status, _, json) = call_json(
            self.ctx,
            "POST",
            &format!("{WEBAPI}/share/receive"),
            self.cookie,
            Some(body),
        )
        .await?;
        check_p115_resp(status, &json, "转存文件失败")?;
        val_id(json.pointer("/data/file_id"))
            .or_else(|| val_id(json.pointer("/data/fid")))
            .ok_or_else(|| share_err("转存结果未返回目标文件 ID"))
    }
}

async fn fetch_index_get(ctx: &PanContext<'_>, cookie: &str) -> Result<Value, PanError> {
    let (status, _, json) =
        call_json(ctx, "GET", &format!("{WEBAPI}/index/get"), cookie, None).await?;
    check_p115_resp(status, &json, "校验账号失败")?;
    Ok(json.get("data").cloned().unwrap_or(json))
}

include!("p115_wire.rs");
