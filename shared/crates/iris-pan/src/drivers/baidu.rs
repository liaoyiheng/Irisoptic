use std::collections::BTreeMap;
use std::sync::Mutex;

use crate::driver::HeaderEntry;
use serde_json::Value;
use url::form_urlencoded::Serializer;

use crate::cache;
use crate::cleanup::{TempDirOps, prepare_temp_and_save};
use crate::detect::is_video_filename;
use crate::driver::{
    PanContext, PanDriver, PanEpisodeToken, PanError, PanPlayResolved, PanResolvedStream,
    PanShareFile, PanShareListOutcome, PanShareRef, PanVerifyOutcome, cred_str,
    extract_cookie_value, http_json_request,
};

const PAN_ID: &str = "baidu";
const REFERER: &str = "https://pan.baidu.com/";
const CHROME_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
const NETDISK_UA: &str = "netdisk";
const DLINK_UA: &str = "netdisk;P2SP;3.0.0.8";
const TEMP_DIR_PATH: &str = "/IrisopticTemp";
const STREAM_TTL_SECS: u64 = 1800;

/// Native driver for Baidu Netdisk (`pan.baidu.com`).
pub struct BaiduDriver;

#[async_trait::async_trait]
impl PanDriver for BaiduDriver {
    fn id(&self) -> &'static str {
        PAN_ID
    }

    async fn verify_creds(&self, ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError> {
        let cookie = require_cookie(ctx)?;
        let url = "https://pan.baidu.com/rest/2.0/xpan/nas?method=uinfo";
        let (status, _, uinfo) = call_json(ctx, "GET", url, &cookie, CHROME_UA, None).await?;
        let (mut nickname, is_vip) = match check_baidu_resp(status, &uinfo, "校验账号失败") {
            Ok(()) => (
                json_str(&uinfo, "baidu_name")
                    .or_else(|| json_str(&uinfo, "netdisk_name"))
                    .map(str::to_string),
                uinfo.get("vip_type").and_then(json_i64).map(|vip| vip > 0),
            ),
            Err(err @ PanError::AuthExpired { .. }) => return Err(err),
            Err(primary_err) => {
                let status_url =
                    "https://pan.baidu.com/api/loginStatus?clienttype=0&app_id=250528&web=1";
                let (s2, _, login_json) =
                    call_json(ctx, "GET", status_url, &cookie, CHROME_UA, None).await?;
                if check_baidu_resp(s2, &login_json, "校验账号失败").is_err() {
                    return Err(primary_err);
                }
                let info = login_json.get("login_info").unwrap_or(&Value::Null);
                if json_str(info, "username").is_none()
                    && json_str(info, "uk").is_none()
                    && info.get("uk").and_then(json_i64).is_none()
                {
                    return Err(PanError::AuthExpired {
                        pan: PAN_ID.into(),
                        message: "百度网盘登录已过期，请重新扫码登录".into(),
                    });
                }
                (
                    json_str(info, "username")
                        .or_else(|| json_str(info, "displayname"))
                        .map(str::to_string),
                    info.get("vip_identity").and_then(json_i64).map(|v| v > 0),
                )
            }
        };
        if nickname.is_none() {
            nickname = json_str(&uinfo, "uk").map(str::to_string);
        }
        if is_vip.is_none() {}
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
        let base_cookie = require_cookie(ctx)?;
        let surl = normalize_surl(&share.share_id);
        let (cookie, randsk) =
            verify_share_pwd(ctx, &base_cookie, surl, share.pwd.as_deref()).await?;
        let dir = dir_fid.unwrap_or("");
        let root = if dir.is_empty() { 1 } else { 0 };
        let pwd = share.pwd.as_deref().unwrap_or("");

        let (shareid, uk, items) = match fetch_wxlist(ctx, &cookie, surl, pwd, dir, root).await {
            Ok(res) => res,
            Err(
                err @ (PanError::AuthExpired { .. }
                | PanError::SharePasswordRequired { .. }
                | PanError::QuotaFull { .. }
                | PanError::Cancelled),
            ) => return Err(err),
            Err(_) => fetch_share_list(ctx, &cookie, surl, dir, root).await?,
        };
        Ok(PanShareListOutcome {
            next_cursor: None,
            files: map_share_items(&items, dir_fid, &shareid, &uk, randsk.as_deref()),
            updated_creds: None,
        })
    }

    async fn resolve_file(
        &self,
        ctx: &PanContext<'_>,
        token: &PanEpisodeToken,
    ) -> Result<PanPlayResolved, PanError> {
        let base_cookie = require_cookie(ctx)?;
        let resolved = self.resolve_token_target(ctx, token).await?;
        let file_fid = resolved
            .fid
            .clone()
            .ok_or_else(|| share_err("缺少文件 fid"))?;
        let shareid = resolved.extra.get("shareid").cloned().unwrap_or_default();
        let uk = resolved.extra.get("uk").cloned().unwrap_or_default();
        if shareid.is_empty() || uk.is_empty() {
            return Err(share_err("缺少百度分享 shareid 或 uk"));
        }

        let randsk = resolved
            .extra
            .get("randsk")
            .cloned()
            .filter(|s| !s.is_empty());
        let transfer_cookie = match randsk.as_deref() {
            Some(sk) => upsert_cookie(&base_cookie, "BDCLND", sk),
            None => base_cookie.clone(),
        };
        let bdstoken = fetch_bdstoken(ctx, &base_cookie).await?;
        let ops = BaiduTempOps {
            ctx,
            cookie: &base_cookie,
            transfer_cookie: &transfer_cookie,
            bdstoken: &bdstoken,
            shareid: &shareid,
            uk: &uk,
            file_fid: &file_fid,
            fid_paths: Mutex::new(BTreeMap::new()),
        };

        let saved_fid = prepare_temp_and_save(ctx, &ops).await?;
        let saved_path = ops.fid_paths.lock().unwrap().get(&saved_fid).cloned();
        let streams = build_streams(
            ctx,
            &base_cookie,
            &saved_fid,
            saved_path.as_deref(),
            resolved.name.as_deref(),
        )
        .await?;
        Ok(PanPlayResolved {
            pan: PAN_ID.to_string(),
            streams,
            updated_creds: None,
        })
    }
}

impl BaiduDriver {
    async fn resolve_token_target(
        &self,
        ctx: &PanContext<'_>,
        token: &PanEpisodeToken,
    ) -> Result<PanEpisodeToken, PanError> {
        let has_fid = token.fid.as_deref().is_some_and(|s| !s.is_empty());
        let has_meta = token.extra.contains_key("shareid") && token.extra.contains_key("uk");
        if has_fid && has_meta {
            return Ok(token.clone());
        }
        let share = PanShareRef {
            pan: PAN_ID.into(),
            share_id: token.share_id.clone(),
            pwd: token.pwd.clone(),
            raw_url: String::new(),
        };
        let list = self.expand_share(ctx, &share, None).await?;
        let chosen = if let Some(fid) = token.fid.as_deref().filter(|s| !s.is_empty()) {
            list.files.into_iter().find(|f| !f.is_dir && f.fid == fid)
        } else {
            list.files
                .iter()
                .find(|f| !f.is_dir && is_video_filename(&f.name))
                .cloned()
                .or_else(|| list.files.into_iter().find(|f| !f.is_dir))
        };
        let file = chosen.ok_or_else(|| share_err("分享中未找到可播放视频文件"))?;
        let mut next = token.clone();
        next.fid = Some(file.fid);
        next.name = Some(file.name);
        next.size = file.size;
        next.extra = file.extra;
        Ok(next)
    }
}

struct BaiduTempOps<'a> {
    ctx: &'a PanContext<'a>,
    cookie: &'a str,
    transfer_cookie: &'a str,
    bdstoken: &'a str,
    shareid: &'a str,
    uk: &'a str,
    file_fid: &'a str,
    fid_paths: Mutex<BTreeMap<String, String>>,
}

#[async_trait::async_trait]
impl TempDirOps for BaiduTempOps<'_> {
    async fn ensure_temp_dir(&self) -> Result<String, PanError> {
        if let Some(cached) = cache::get_temp_dir(PAN_ID, self.cookie) {
            return Ok(cached);
        }
        let url = format!(
            "https://pan.baidu.com/api/list?dir={}&num=100&page=1",
            encode_param(TEMP_DIR_PATH)
        );
        let (status, _, json) =
            call_json(self.ctx, "GET", &url, self.cookie, CHROME_UA, None).await?;
        if status == 200 && json.get("errno").and_then(json_i64) == Some(-9) {
            let create_url = format!(
                "https://pan.baidu.com/api/create?a=commit&bdstoken={}",
                encode_param(self.bdstoken)
            );
            let body = encode_form(&[
                ("path", TEMP_DIR_PATH),
                ("isdir", "1"),
                ("block_list", "[]"),
            ]);
            let (cs, _, cj) = call_json(
                self.ctx,
                "POST",
                &create_url,
                self.cookie,
                CHROME_UA,
                Some(body),
            )
            .await?;
            check_baidu_resp(cs, &cj, "创建临时目录失败")?;
        } else {
            check_baidu_resp(status, &json, "检查临时目录失败")?;
        }
        cache::put_temp_dir(PAN_ID, self.cookie, TEMP_DIR_PATH.to_string());
        Ok(TEMP_DIR_PATH.to_string())
    }

    async fn save_to_dir(&self, dir_fid: &str) -> Result<String, PanError> {
        let url = format!(
            "https://pan.baidu.com/share/transfer?shareid={}&from={}&ondup=newcopy&async=0&channel=chunlei&web=1&app_id=250528&clienttype=0&bdstoken={}",
            encode_param(self.shareid),
            encode_param(self.uk),
            encode_param(self.bdstoken)
        );
        let fsidlist = format!("[{}]", self.file_fid);
        let body = encode_form(&[("fsidlist", &fsidlist), ("path", dir_fid)]);
        let (status, _, json) = call_json(
            self.ctx,
            "POST",
            &url,
            self.transfer_cookie,
            CHROME_UA,
            Some(body),
        )
        .await?;
        check_baidu_resp(status, &json, "转存文件失败")?;

        let target_to = json
            .pointer("/extra/list/0/to")
            .and_then(Value::as_str)
            .map(str::to_string);
        if let Some(fid) = json.pointer("/extra/list/0/to_fs_id").and_then(val_to_id) {
            if let Some(path) = target_to {
                self.fid_paths.lock().unwrap().insert(fid.clone(), path);
            }
            return Ok(fid);
        }

        Err(share_err("转存结果未返回目标文件 ID"))
    }
}

async fn call_json(
    ctx: &PanContext<'_>,
    method: &str,
    url: &str,
    cookie: &str,
    ua: &str,
    body: Option<Vec<u8>>,
) -> Result<(u16, Vec<HeaderEntry>, Value), PanError> {
    let headers = baidu_headers(cookie, ua, body.is_some());
    http_json_request(ctx, method, url, headers, body, PAN_ID).await
}

fn require_cookie(ctx: &PanContext<'_>) -> Result<String, PanError> {
    cred_str(ctx.creds, &["cookie"])
        .filter(|cookie| extract_cookie_value(cookie, "BDUSS").is_some())
        .map(str::to_string)
        .ok_or_else(|| PanError::AuthRequired {
            pan: PAN_ID.to_string(),
            message: "请配置含 BDUSS 的百度网盘 Cookie".to_string(),
        })
}

fn hdr(name: &str, value: &str) -> HeaderEntry {
    HeaderEntry {
        name: name.to_string(),
        value: value.to_string(),
    }
}

fn baidu_headers(cookie: &str, ua: &str, form: bool) -> Vec<HeaderEntry> {
    let mut h = vec![
        hdr("Cookie", cookie),
        hdr("User-Agent", ua),
        hdr("Referer", REFERER),
    ];
    if form {
        h.push(hdr("Content-Type", "application/x-www-form-urlencoded"));
    }
    h
}

fn check_baidu_resp(status: u16, json: &Value, context: &str) -> Result<(), PanError> {
    super::check_share_password(PAN_ID, json)?;
    if status == 403 {
        return Err(PanError::PermissionDenied {
            pan: "baidu".into(),
            message: "网盘拒绝当前操作".into(),
        });
    }
    if status == 401 {
        return Err(PanError::AuthExpired {
            pan: PAN_ID.into(),
            message: format!("百度网盘登录已失效 (HTTP {status})"),
        });
    }
    if !(200..300).contains(&status) {
        return Err(PanError::Network {
            pan: PAN_ID.into(),
            message: format!("{context} (HTTP {status})"),
        });
    }
    let errno = json.get("errno").and_then(json_i64).unwrap_or(0);
    if errno == 0 {
        return Ok(());
    }
    let msg = json_str(json, "errmsg")
        .or_else(|| json_str(json, "show_msg"))
        .unwrap_or("");
    if errno == -6 {
        return Err(PanError::AuthExpired {
            pan: PAN_ID.into(),
            message: "百度网盘登录已过期，请重新登录".into(),
        });
    }
    if matches!(errno, -30 | -32 | 111) || msg.contains("空间") || msg.contains("容量") {
        return Err(PanError::QuotaFull {
            pan: PAN_ID.into(),
            message: "百度网盘存储空间不足或超出转存限制".into(),
        });
    }
    Err(share_err(&format!("{context} (errno={errno})")))
}

async fn verify_share_pwd(
    ctx: &PanContext<'_>,
    cookie: &str,
    surl: &str,
    pwd: Option<&str>,
) -> Result<(String, Option<String>), PanError> {
    let Some(pwd) = pwd.map(str::trim).filter(|s| !s.is_empty()) else {
        return Ok((cookie.to_string(), None));
    };
    let url = format!(
        "https://pan.baidu.com/share/verify?surl={}&channel=chunlei&web=1&app_id=250528&clienttype=0",
        encode_param(surl)
    );
    let (status, resp_headers, json) = call_json(
        ctx,
        "POST",
        &url,
        cookie,
        CHROME_UA,
        Some(encode_form(&[("pwd", pwd)])),
    )
    .await?;
    check_baidu_resp(status, &json, "提取码验证失败").map_err(|e| match e {
        PanError::ShareInvalid { .. } => super::password_required(PAN_ID),
        other => other,
    })?;
    let mut randsk = json_str(&json, "randsk").map(str::to_string);
    if randsk.is_none() {
        for h in &resp_headers {
            if h.name.eq_ignore_ascii_case("set-cookie")
                && let Some(val) =
                    extract_cookie_value(h.value.split(';').next().unwrap_or(""), "BDCLND")
            {
                randsk = Some(val);
                break;
            }
        }
    }
    let next_cookie = randsk.as_deref().map_or_else(
        || cookie.to_string(),
        |sk| upsert_cookie(cookie, "BDCLND", sk),
    );
    Ok((next_cookie, randsk))
}

include!("baidu_wire.rs");
