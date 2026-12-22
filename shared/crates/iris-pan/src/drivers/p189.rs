use std::collections::BTreeMap;

use super::share_pages::{self, MAX_PAGES, SharePages};

use crate::driver::HeaderEntry;
use serde_json::Value;
use url::Url;

use crate::detect::is_video_filename;
use crate::driver::{
    PanContext, PanDriver, PanEpisodeToken, PanError, PanPlayResolved, PanResolvedStream,
    PanShareFile, PanShareListOutcome, PanShareRef, PanVerifyOutcome, cred_str, http_text_request,
};
use crate::drivers::p189_tv::{TvSession, tv_get_download_url, verify_tv_session};

const P189_API_BASE: &str = "https://cloud.189.cn/api";
const P189_REFERER: &str = "https://cloud.189.cn/";
const CHROME_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

/// Native driver for China Telecom Cloud Drive (`cloud.189.cn`).
pub struct P189Driver;

struct ShareMeta {
    share_id: String,
    file_id: String,
    file_name: String,
    file_size: u64,
    is_folder: bool,
    share_mode: String,
    access_code: String,
}

#[async_trait::async_trait]
impl PanDriver for P189Driver {
    fn id(&self) -> &'static str {
        "p189"
    }

    fn requires_auth_for_list(&self) -> bool {
        false
    }

    async fn verify_creds(&self, ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError> {
        if let Some(tv) = TvSession::from_creds(ctx.creds) {
            return verify_tv_session(ctx, tv).await;
        }
        let cookie = cred_str(ctx.creds, &["cookie"]).ok_or_else(|| PanError::AuthRequired {
            pan: "p189".into(),
            message: "未配置天翼云盘登录凭证，请扫码或填写 Cookie".into(),
        })?;

        let brief_url = format!("{P189_API_BASE}/portal/v2/getUserBriefInfo.action");
        let brief = p189_get_json(ctx, &brief_url, Some(cookie)).await?;
        if is_invalid_session(&brief) || !is_res_ok(&brief) {
            return Err(auth_error(true));
        }

        let session_key = json_str(&brief, &["sessionKey"]);
        let nickname = json_str(&brief, &["nickname", "userAccount"]);
        if session_key.is_none() && nickname.is_none() {
            return Err(auth_error(true));
        }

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
        let cookie = cred_str(ctx.creds, &["cookie"]);
        let meta = fetch_share_meta(ctx, share, cookie).await?;

        if !meta.is_folder && dir_fid.is_none() {
            let extra = BTreeMap::from([
                ("shareId".into(), meta.share_id),
                ("shareMode".into(), meta.share_mode),
            ]);
            let name = if meta.file_name.is_empty() {
                meta.file_id.clone()
            } else {
                meta.file_name
            };
            return Ok(PanShareListOutcome {
                next_cursor: None,
                files: vec![PanShareFile {
                    fid: meta.file_id,
                    name,
                    is_dir: false,
                    size: meta.file_size,
                    fid_token: None,
                    pdir_fid: None,
                    extra,
                }],
                updated_creds: None,
            });
        }

        let target_fid = dir_fid.unwrap_or(&meta.file_id);
        const PAGE_SIZE: usize = 100;
        let mut pages = SharePages::default();
        let mut received = 0;
        for page in 1..=MAX_PAGES {
            let list_url = build_url(
                &format!("{P189_API_BASE}/open/share/listShareDir.action"),
                &[
                    ("pageNum", &page.to_string()),
                    ("pageSize", &PAGE_SIZE.to_string()),
                    ("fileId", target_fid),
                    ("shareDirFileId", target_fid),
                    ("isFolder", "true"),
                    ("shareId", &meta.share_id),
                    ("shareMode", &meta.share_mode),
                    ("iconOption", "5"),
                    ("orderBy", "filename"),
                    ("descending", "false"),
                    ("accessCode", &meta.access_code),
                ],
            )?;
            let json = p189_get_json(ctx, &list_url, cookie).await?;
            ensure_share_ok(&json, cookie.is_some())?;
            let list = &json["fileListAO"];
            let count = share_pages::array(&list["folderList"]).len()
                + share_pages::array(&list["fileList"]).len();
            received += count;
            let total = share_pages::count(&list["recordCount"]);
            let has_more = count > 0 && total.map_or(count >= PAGE_SIZE, |total| received < total);
            pages.append(
                self.id(),
                parse_share_dir(&json, &meta.share_id, &meta.share_mode, target_fid),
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
        Err(share_pages::limit_error(self.id()))
    }

    async fn resolve_file(
        &self,
        ctx: &PanContext<'_>,
        token: &PanEpisodeToken,
    ) -> Result<PanPlayResolved, PanError> {
        let cookie = cred_str(ctx.creds, &["cookie"]);
        let mut tv = TvSession::from_creds(ctx.creds);
        let (fid, name, share_id) = self.ensure_play_target(ctx, token).await?;

        let json = if cookie.is_none() && tv.is_some() {
            let tv_ref = tv.as_mut().unwrap();
            tv_get_download_url(ctx, tv_ref, &fid, &share_id).await?
        } else {
            let dl_url = build_url(
                &format!("{P189_API_BASE}/open/file/getFileDownloadUrl.action"),
                &[("fileId", &fid), ("dt", "1"), ("shareId", &share_id)],
            )?;
            let web_json = p189_get_json(ctx, &dl_url, cookie).await?;
            if is_invalid_session(&web_json) {
                if let Some(tv_ref) = tv.as_mut() {
                    tv_get_download_url(ctx, tv_ref, &fid, &share_id).await?
                } else {
                    return Err(auth_error(cookie.is_some()));
                }
            } else {
                web_json
            }
        };
        if is_invalid_session(&json) {
            return Err(auth_error(cookie.is_some() || tv.is_some()));
        }
        if !is_res_ok(&json) {
            return Err(share_err(api_err_msg(&json, "获取天翼云盘下载直链失败")));
        }

        let raw_url = json_str(&json, &["fileDownloadUrl"])
            .ok_or_else(|| share_err("未获取到天翼云盘下载直链"))?;
        Ok(PanPlayResolved {
            pan: "p189".into(),
            streams: vec![PanResolvedStream {
                quality: "original".into(),
                label: "原画".into(),
                url: raw_url.replace("&amp;", "&"),
                headers: p189_headers(cookie, false),
                format: name.as_deref().and_then(video_ext),
                adaptive: false,
                needs_proxy: true,
                ttl_seconds: 1800,
            }],
            updated_creds: tv.as_ref().and_then(|s| s.updated_creds(ctx.creds)),
        })
    }
}

impl P189Driver {
    async fn ensure_play_target(
        &self,
        ctx: &PanContext<'_>,
        token: &PanEpisodeToken,
    ) -> Result<(String, Option<String>, String), PanError> {
        let existing_fid = token.fid.as_deref().filter(|s| !s.is_empty());
        let existing_sid = token
            .extra
            .get("shareId")
            .map(String::as_str)
            .filter(|s| !s.is_empty());
        if let (Some(fid), Some(sid)) = (existing_fid, existing_sid) {
            return Ok((fid.into(), token.name.clone(), sid.into()));
        }

        let share = PanShareRef {
            pan: "p189".into(),
            share_id: token.share_id.clone(),
            pwd: token.pwd.clone(),
            raw_url: String::new(),
        };
        let listed = self.expand_share(ctx, &share, None).await?;
        let picked = existing_fid
            .and_then(|t| listed.files.iter().find(|f| !f.is_dir && f.fid == t))
            .or_else(|| {
                listed
                    .files
                    .iter()
                    .find(|f| !f.is_dir && is_video_filename(&f.name))
            })
            .or_else(|| listed.files.iter().find(|f| !f.is_dir))
            .ok_or_else(|| share_err("分享中未找到可播放文件"))?;

        let share_id = picked
            .extra
            .get("shareId")
            .cloned()
            .filter(|s| !s.is_empty())
            .ok_or_else(|| share_err("天翼云盘分享缺少 shareId"))?;
        Ok((picked.fid.clone(), Some(picked.name.clone()), share_id))
    }
}

async fn fetch_share_meta(
    ctx: &PanContext<'_>,
    share: &PanShareRef,
    cookie: Option<&str>,
) -> Result<ShareMeta, PanError> {
    let info_url = build_url(
        &format!("{P189_API_BASE}/open/share/getShareInfoByCodeV2.action"),
        &[("shareCode", &share.share_id)],
    )?;
    let info = p189_get_json(ctx, &info_url, cookie).await?;
    ensure_share_ok(&info, cookie.is_some())?;

    let mut share_id = json_str(&info, &["shareId"]).unwrap_or_default();
    let share_mode = json_str(&info, &["shareMode"]).unwrap_or_default();
    let pwd = share.pwd.as_deref().unwrap_or("").trim().to_string();
    let explicit_need = info.get("needAccessCode").is_some_and(is_truthy_json);

    if !pwd.is_empty() && (explicit_need || share_id.is_empty() || share_mode == "1") {
        let check_url = build_url(
            &format!("{P189_API_BASE}/open/share/checkAccessCode.action"),
            &[("shareCode", &share.share_id), ("accessCode", &pwd)],
        )?;
        let checked = p189_get_json(ctx, &check_url, cookie).await?;
        ensure_share_ok(&checked, cookie.is_some()).map_err(|error| match error {
            PanError::ShareInvalid { .. } => super::password_required("p189"),
            other => other,
        })?;
        if let Some(checked_id) = json_str(&checked, &["shareId"]) {
            share_id = checked_id;
        }
    } else if explicit_need && pwd.is_empty() {
        return Err(super::password_required("p189"));
    }

    if share_id.is_empty() {
        return Err(share_err("天翼云盘分享缺少 shareId"));
    }
    let access_code = if !pwd.is_empty() {
        pwd
    } else {
        json_str(&info, &["accessCode"]).unwrap_or_default()
    };

    Ok(ShareMeta {
        share_id,
        file_id: json_str(&info, &["fileId"]).unwrap_or_default(),
        file_name: json_str(&info, &["fileName", "name"]).unwrap_or_default(),
        file_size: json_u64(&info, "fileSize")
            .or_else(|| json_u64(&info, "size"))
            .unwrap_or(0),
        is_folder: info
            .get("isFolder")
            .and_then(Value::as_bool)
            .unwrap_or(true),
        share_mode,
        access_code,
    })
}

fn parse_share_dir(
    json: &Value,
    share_id: &str,
    share_mode: &str,
    parent_fid: &str,
) -> Vec<PanShareFile> {
    let ao = json.get("fileListAO").unwrap_or(&Value::Null);
    let mut out = Vec::new();
    collect_entries(
        ao.get("folderList"),
        true,
        share_id,
        share_mode,
        parent_fid,
        &mut out,
    );
    collect_entries(
        ao.get("fileList"),
        false,
        share_id,
        share_mode,
        parent_fid,
        &mut out,
    );
    out
}

fn collect_entries(
    arr: Option<&Value>,
    is_dir: bool,
    share_id: &str,
    share_mode: &str,
    parent_fid: &str,
    out: &mut Vec<PanShareFile>,
) {
    let Some(items) = arr.and_then(Value::as_array) else {
        return;
    };
    for item in items {
        let (Some(fid), Some(name)) = (
            json_str(item, &["id", "fileId"]),
            json_str(item, &["name", "fileName"]),
        ) else {
            continue;
        };
        let mut extra = BTreeMap::from([("shareId".into(), share_id.into())]);
        if !share_mode.is_empty() {
            extra.insert("shareMode".into(), share_mode.into());
        }
        out.push(PanShareFile {
            fid,
            name,
            is_dir,
            size: if is_dir {
                0
            } else {
                json_u64(item, "size").unwrap_or(0)
            },
            fid_token: None,
            pdir_fid: Some(parent_fid.into()),
            extra,
        });
    }
}

async fn p189_get_json(
    ctx: &PanContext<'_>,
    url: &str,
    cookie: Option<&str>,
) -> Result<Value, PanError> {
    let (status, _, text) =
        http_text_request(ctx, "GET", url, p189_headers(cookie, true), None, "p189").await?;
    let json = super::parse_provider_response("p189", status, &text)?;
    if status == 403 {
        return Err(PanError::PermissionDenied {
            pan: "p189".into(),
            message: "网盘拒绝当前操作".into(),
        });
    }
    if status == 401 {
        return Err(auth_error(cookie.is_some()));
    }
    if status >= 400 {
        if is_invalid_session(&json) {
            return Err(auth_error(cookie.is_some()));
        }
        return Err(PanError::Network {
            pan: "p189".into(),
            message: format!("天翼云盘接口 HTTP {status}"),
        });
    }
    Ok(json)
}

fn ensure_share_ok(json: &Value, has_cookie: bool) -> Result<(), PanError> {
    if is_invalid_session(json) {
        return Err(auth_error(has_cookie));
    }
    if !is_res_ok(json) {
        return Err(share_err(api_err_msg(json, "天翼云盘分享不可用或已失效")));
    }
    Ok(())
}

fn share_err(msg: impl Into<String>) -> PanError {
    PanError::ShareInvalid {
        pan: "p189".into(),
        message: msg.into(),
    }
}

fn auth_error(has_cookie: bool) -> PanError {
    if has_cookie {
        PanError::AuthExpired {
            pan: "p189".into(),
            message: "天翼云盘 Cookie 已失效，请重新登录".into(),
        }
    } else {
        PanError::AuthRequired {
            pan: "p189".into(),
            message: "该天翼云盘分享需要登录 Cookie 才能获取下载直链".into(),
        }
    }
}

fn hdr(name: &str, value: &str) -> HeaderEntry {
    HeaderEntry {
        name: name.into(),
        value: value.into(),
    }
}

fn p189_headers(cookie: Option<&str>, include_accept: bool) -> Vec<HeaderEntry> {
    let mut headers = vec![hdr("User-Agent", CHROME_UA), hdr("Referer", P189_REFERER)];
    if include_accept {
        headers.push(hdr("Accept", "application/json;charset=UTF-8"));
    }
    if let Some(c) = cookie {
        headers.push(hdr("Cookie", c));
    }
    headers
}

fn build_url(base: &str, params: &[(&str, &str)]) -> Result<String, PanError> {
    Url::parse_with_params(base, params)
        .map(|u| u.to_string())
        .map_err(|err| PanError::Network {
            pan: "p189".into(),
            message: format!("构造请求 URL 失败: {err}"),
        })
}

fn is_invalid_session(json: &Value) -> bool {
    ["errorCode", "res_code", "code", "errorMsg", "res_message"]
        .iter()
        .filter_map(|k| json.get(*k).and_then(Value::as_str))
        .any(|v| v.contains("InvalidSessionKey"))
}

fn is_res_ok(json: &Value) -> bool {
    match json.get("res_code") {
        None | Some(Value::Null) => json.get("errorCode").is_none(),
        Some(Value::Number(n)) => n.as_i64() == Some(0),
        Some(Value::String(s)) => s == "0" || s.is_empty(),
        _ => false,
    }
}

fn api_err_msg(json: &Value, fallback: &str) -> String {
    json_str(json, &["res_message", "errorMsg", "message"]).unwrap_or_else(|| fallback.into())
}

fn is_truthy_json(val: &Value) -> bool {
    match val {
        Value::Bool(b) => *b,
        Value::Number(n) => n.as_i64().unwrap_or(0) != 0,
        Value::String(s) => s == "1" || s.eq_ignore_ascii_case("true"),
        _ => false,
    }
}

fn json_str(obj: &Value, keys: &[&str]) -> Option<String> {
    for key in keys {
        match obj.get(*key) {
            Some(Value::String(s)) if !s.trim().is_empty() => return Some(s.trim().into()),
            Some(Value::Number(n)) => return Some(n.to_string()),
            _ => {}
        }
    }
    None
}

fn json_u64(obj: &Value, key: &str) -> Option<u64> {
    match obj.get(key) {
        Some(Value::Number(n)) => n.as_u64(),
        Some(Value::String(s)) => s.trim().parse::<u64>().ok(),
        _ => None,
    }
}

fn video_ext(name: &str) -> Option<String> {
    is_video_filename(name)
        .then(|| {
            name.trim()
                .rsplit_once('.')
                .map(|(_, e)| e.to_ascii_lowercase())
        })
        .flatten()
}
