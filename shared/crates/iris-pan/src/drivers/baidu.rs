use std::collections::BTreeMap;
use std::sync::Mutex;

use iris_model::{HeaderEntry, PanCapability, PanVerifyResult};
use serde_json::Value;
use url::form_urlencoded::Serializer;

use crate::cache;
use crate::cleanup::{TempDirOps, TempEntry, prepare_temp_and_save};
use crate::detect::is_video_filename;
use crate::driver::{
    PanContext, PanDriver, PanEpisodeToken, PanError, PanPlayResolved, PanResolvedStream,
    PanShareFile, PanShareListOutcome, PanShareRef, PanVerifyOutcome, cred_str,
    extract_cookie_value, http_json_request,
};
use crate::drivers::{capability, field};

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
    fn id(&self) -> &'static str { PAN_ID }
    fn display_name(&self) -> &'static str { "百度网盘" }

    fn capability(&self) -> PanCapability {
        capability(
            self.id(),
            self.display_name(),
            vec![field("cookie", "Cookie", "password", true, "支持扫码自动获取，或粘贴包含 BDUSS 与 STOKEN 的百度网盘 Cookie")],
        )
    }

    async fn verify(&self, ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError> {
        let cookie = require_cookie(ctx)?;
        let url = "https://pan.baidu.com/rest/2.0/xpan/nas?method=uinfo";
        let (status, _, uinfo) = call_json(ctx, "GET", url, &cookie, CHROME_UA, None).await?;
        let (mut nickname, mut is_vip) = match check_baidu_resp(status, &uinfo, "校验账号失败") {
            Ok(()) => (
                json_str(&uinfo, "baidu_name").or_else(|| json_str(&uinfo, "netdisk_name")).map(str::to_string),
                uinfo.get("vip_type").and_then(json_i64).map(|vip| vip > 0),
            ),
            Err(err @ PanError::AuthExpired { .. }) => return Err(err),
            Err(primary_err) => {
                let status_url = "https://pan.baidu.com/api/loginStatus?clienttype=0&app_id=250528&web=1";
                let (s2, _, login_json) = call_json(ctx, "GET", status_url, &cookie, CHROME_UA, None).await?;
                if check_baidu_resp(s2, &login_json, "校验账号失败").is_err() {
                    return Err(primary_err);
                }
                let info = login_json.get("login_info").unwrap_or(&Value::Null);
                if json_str(info, "username").is_none() && json_str(info, "uk").is_none() && info.get("uk").and_then(json_i64).is_none() {
                    return Err(PanError::AuthExpired { pan: PAN_ID.into(), message: "百度网盘登录已过期，请重新扫码登录".into() });
                }
                (
                    json_str(info, "username").or_else(|| json_str(info, "displayname")).map(str::to_string),
                    info.get("vip_identity").and_then(json_i64).map(|v| v > 0),
                )
            }
        };
        if nickname.is_none() {
            nickname = json_str(&uinfo, "uk").map(str::to_string);
        }
        if is_vip.is_none() {
            is_vip = uinfo.get("vip_type").and_then(json_i64).map(|vip| vip > 0);
        }
        let (used_bytes, total_bytes) = fetch_quota(ctx, &cookie).await;
        Ok(PanVerifyOutcome {
            result: PanVerifyResult {
                valid: true, nickname, is_vip, vip_expire_at: None, used_bytes, total_bytes,
                error_code: None, message: None,
            },
            updated_creds: None,
        })
    }

    async fn list_share(&self, ctx: &PanContext<'_>, share: &PanShareRef, dir_fid: Option<&str>) -> Result<PanShareListOutcome, PanError> {
        let base_cookie = require_cookie(ctx)?;
        let surl = normalize_surl(&share.share_id);
        let (cookie, randsk) = verify_share_pwd(ctx, &base_cookie, surl, share.pwd.as_deref()).await?;
        let dir = dir_fid.unwrap_or("");
        let root = if dir.is_empty() { 1 } else { 0 };
        let pwd = share.pwd.as_deref().unwrap_or("");

        let (shareid, uk, items) = match fetch_wxlist(ctx, &cookie, surl, pwd, dir, root).await {
            Ok(res) => res,
            Err(err @ (PanError::AuthExpired { .. } | PanError::QuotaFull { .. } | PanError::Cancelled)) => return Err(err),
            Err(_) => fetch_share_list(ctx, &cookie, surl, dir, root).await?,
        };
        Ok(PanShareListOutcome {
            files: map_share_items(&items, dir_fid, &shareid, &uk, randsk.as_deref()),
            updated_creds: None,
        })
    }

    async fn resolve_play(&self, ctx: &PanContext<'_>, token: &PanEpisodeToken) -> Result<PanPlayResolved, PanError> {
        let base_cookie = require_cookie(ctx)?;
        let resolved = self.resolve_token_target(ctx, token).await?;
        let file_fid = resolved.fid.clone().ok_or_else(|| share_err("缺少文件 fid"))?;
        let file_name = resolved.name.clone().unwrap_or_else(|| "video.mp4".to_string());
        let shareid = resolved.extra.get("shareid").cloned().unwrap_or_default();
        let uk = resolved.extra.get("uk").cloned().unwrap_or_default();
        if shareid.is_empty() || uk.is_empty() {
            return Err(share_err("缺少百度分享 shareid 或 uk"));
        }

        let randsk = resolved.extra.get("randsk").cloned().filter(|s| !s.is_empty());
        let transfer_cookie = match randsk.as_deref() {
            Some(sk) => upsert_cookie(&base_cookie, "BDCLND", sk),
            None => base_cookie.clone(),
        };
        let bdstoken = fetch_bdstoken(ctx, &base_cookie).await?;
        let ops = BaiduTempOps {
            ctx, cookie: &base_cookie, transfer_cookie: &transfer_cookie, bdstoken: &bdstoken,
            shareid: &shareid, uk: &uk, file_fid: &file_fid, file_name: &file_name,
            fid_paths: Mutex::new(BTreeMap::new()),
        };

        let saved_fid = prepare_temp_and_save(&ops, &file_name, resolved.size).await?;
        let saved_path = ops.fid_paths.lock().unwrap().get(&saved_fid).cloned();
        let streams = build_streams(ctx, &base_cookie, &saved_fid, saved_path.as_deref()).await?;
        Ok(PanPlayResolved { pan: PAN_ID.to_string(), streams, updated_creds: None })
    }
}

impl BaiduDriver {
    async fn resolve_token_target(&self, ctx: &PanContext<'_>, token: &PanEpisodeToken) -> Result<PanEpisodeToken, PanError> {
        let has_fid = token.fid.as_deref().is_some_and(|s| !s.is_empty());
        let has_meta = token.extra.contains_key("shareid") && token.extra.contains_key("uk");
        if has_fid && has_meta {
            return Ok(token.clone());
        }
        let share = PanShareRef { pan: PAN_ID.into(), share_id: token.share_id.clone(), pwd: token.pwd.clone(), raw_url: String::new() };
        let list = self.list_share(ctx, &share, None).await?;
        let chosen = if let Some(fid) = token.fid.as_deref().filter(|s| !s.is_empty()) {
            list.files.into_iter().find(|f| !f.is_dir && f.fid == fid)
        } else {
            list.files.iter().find(|f| !f.is_dir && is_video_filename(&f.name)).cloned()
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
    file_name: &'a str,
    fid_paths: Mutex<BTreeMap<String, String>>,
}

#[async_trait::async_trait]
impl TempDirOps for BaiduTempOps<'_> {
    async fn ensure_temp_dir(&self) -> Result<String, PanError> {
        if let Some(cached) = cache::get_temp_dir(PAN_ID, self.cookie) {
            return Ok(cached);
        }
        let url = format!("https://pan.baidu.com/api/list?dir={}&num=100&page=1", encode_param(TEMP_DIR_PATH));
        let (status, _, json) = call_json(self.ctx, "GET", &url, self.cookie, CHROME_UA, None).await?;
        if status == 200 && json.get("errno").and_then(json_i64) == Some(-9) {
            let create_url = format!("https://pan.baidu.com/api/create?a=commit&bdstoken={}", encode_param(self.bdstoken));
            let body = encode_form(&[("path", TEMP_DIR_PATH), ("isdir", "1"), ("block_list", "[]")]);
            let (cs, _, cj) = call_json(self.ctx, "POST", &create_url, self.cookie, CHROME_UA, Some(body)).await?;
            check_baidu_resp(cs, &cj, "创建临时目录失败")?;
        } else {
            check_baidu_resp(status, &json, "检查临时目录失败")?;
        }
        cache::put_temp_dir(PAN_ID, self.cookie, TEMP_DIR_PATH.to_string());
        Ok(TEMP_DIR_PATH.to_string())
    }

    fn invalidate_temp_dir(&self) {
        cache::invalidate_temp_dir(PAN_ID, self.cookie);
    }

    async fn list_temp_dir(&self, dir_fid: &str) -> Result<Vec<TempEntry>, PanError> {
        let url = format!("https://pan.baidu.com/api/list?dir={}&num=100&page=1", encode_param(dir_fid));
        let (status, _, json) = call_json(self.ctx, "GET", &url, self.cookie, CHROME_UA, None).await?;
        check_baidu_resp(status, &json, "列出临时目录失败")?;
        let items = json.get("list").and_then(Value::as_array).cloned().unwrap_or_default();
        let mut entries = Vec::with_capacity(items.len());
        let mut path_map = self.fid_paths.lock().unwrap();
        for item in &items {
            let Some(fid) = json_id_str(item, "fs_id") else { continue };
            let name = json_str(item, "server_filename").unwrap_or("").to_string();
            let path = json_str(item, "path").map(str::to_string).unwrap_or_else(|| format!("{dir_fid}/{name}"));
            path_map.insert(fid.clone(), path);
            entries.push(TempEntry {
                fid,
                name,
                size: item.get("size").and_then(json_u64).unwrap_or(0),
                is_dir: item.get("isdir").and_then(json_i64).unwrap_or(0) == 1,
            });
        }
        Ok(entries)
    }

    async fn delete_entries(&self, fids: &[String], _permanent: bool) -> Result<(), PanError> {
        let paths: Vec<String> = {
            let map = self.fid_paths.lock().unwrap();
            fids.iter().map(|fid| map.get(fid).cloned().unwrap_or_else(|| fid.clone())).collect()
        };
        let filelist = serde_json::to_string(&paths).unwrap_or_else(|_| "[]".to_string());
        let url = format!(
            "https://pan.baidu.com/api/filemanager?opera=delete&async=0&onnest=fail&channel=chunlei&web=1&app_id=250528&clienttype=0&bdstoken={}",
            encode_param(self.bdstoken)
        );
        let body = encode_form(&[("filelist", &filelist)]);
        let (status, _, json) = call_json(self.ctx, "POST", &url, self.cookie, CHROME_UA, Some(body)).await?;
        check_baidu_resp(status, &json, "清理临时文件失败")
    }

    async fn save_to_dir(&self, dir_fid: &str) -> Result<String, PanError> {
        let url = format!(
            "https://pan.baidu.com/share/transfer?shareid={}&from={}&ondup=newcopy&async=0&channel=chunlei&web=1&app_id=250528&clienttype=0&bdstoken={}",
            encode_param(self.shareid), encode_param(self.uk), encode_param(self.bdstoken)
        );
        let fsidlist = format!("[{}]", self.file_fid);
        let body = encode_form(&[("fsidlist", &fsidlist), ("path", dir_fid)]);
        let (status, _, json) = call_json(self.ctx, "POST", &url, self.transfer_cookie, CHROME_UA, Some(body)).await?;
        check_baidu_resp(status, &json, "转存文件失败")?;

        let target_to = json.pointer("/extra/list/0/to").and_then(Value::as_str).map(str::to_string);
        if let Some(fid) = json.pointer("/extra/list/0/to_fs_id").and_then(val_to_id)
            .or_else(|| json.pointer("/extra/list/0/fs_id").and_then(val_to_id))
        {
            if let Some(path) = target_to {
                self.fid_paths.lock().unwrap().insert(fid.clone(), path);
            }
            return Ok(fid);
        }

        let entries = self.list_temp_dir(dir_fid).await?;
        let expected_name = target_to.as_deref().and_then(|p| p.rsplit('/').next()).unwrap_or(self.file_name);
        entries.iter().find(|e| !e.is_dir && e.name == expected_name)
            .or_else(|| entries.iter().find(|e| !e.is_dir))
            .map(|e| e.fid.clone())
            .ok_or_else(|| share_err("转存成功但未找到目标文件"))
    }
}

async fn call_json(ctx: &PanContext<'_>, method: &str, url: &str, cookie: &str, ua: &str, body: Option<Vec<u8>>) -> Result<(u16, Vec<HeaderEntry>, Value), PanError> {
    let headers = baidu_headers(cookie, ua, body.is_some());
    http_json_request(ctx, method, url, headers, body, PAN_ID).await
}

fn require_cookie(ctx: &PanContext<'_>) -> Result<String, PanError> {
    cred_str(ctx.creds, &["cookie"]).map(str::to_string).ok_or_else(|| PanError::AuthRequired {
        pan: PAN_ID.to_string(),
        message: "请先配置百度网盘 Cookie".to_string(),
    })
}

fn hdr(name: &str, value: &str) -> HeaderEntry {
    HeaderEntry { name: name.to_string(), value: value.to_string() }
}

fn baidu_headers(cookie: &str, ua: &str, form: bool) -> Vec<HeaderEntry> {
    let mut h = vec![hdr("Cookie", cookie), hdr("User-Agent", ua), hdr("Referer", REFERER)];
    if form {
        h.push(hdr("Content-Type", "application/x-www-form-urlencoded"));
    }
    h
}

fn check_baidu_resp(status: u16, json: &Value, context: &str) -> Result<(), PanError> {
    if status == 401 || status == 403 {
        return Err(PanError::AuthExpired { pan: PAN_ID.into(), message: format!("百度网盘登录已失效 (HTTP {status})") });
    }
    if !(200..300).contains(&status) {
        return Err(PanError::Network { pan: PAN_ID.into(), message: format!("{context} (HTTP {status})") });
    }
    let errno = json.get("errno").and_then(json_i64).unwrap_or(0);
    if errno == 0 {
        return Ok(());
    }
    let msg = json_str(json, "errmsg").or_else(|| json_str(json, "show_msg")).unwrap_or("");
    if errno == -6 {
        return Err(PanError::AuthExpired { pan: PAN_ID.into(), message: "百度网盘登录已过期，请重新登录".into() });
    }
    if matches!(errno, -30 | -32 | 111) || msg.contains("空间") || msg.contains("容量") {
        return Err(PanError::QuotaFull { pan: PAN_ID.into(), message: "百度网盘存储空间不足或超出转存限制".into() });
    }
    Err(share_err(&format!("{context} (errno={errno})")))
}

async fn fetch_quota(ctx: &PanContext<'_>, cookie: &str) -> (Option<u64>, Option<u64>) {
    let url = "https://pan.baidu.com/api/quota?checkfree=1&checkexpire=1";
    let Ok((status, _, json)) = call_json(ctx, "GET", url, cookie, CHROME_UA, None).await else {
        return (None, None);
    };
    if !(200..300).contains(&status) || json.get("errno").and_then(json_i64).unwrap_or(0) != 0 {
        return (None, None);
    }
    (json.get("used").and_then(json_u64), json.get("total").and_then(json_u64))
}

async fn verify_share_pwd(ctx: &PanContext<'_>, cookie: &str, surl: &str, pwd: Option<&str>) -> Result<(String, Option<String>), PanError> {
    let Some(pwd) = pwd.map(str::trim).filter(|s| !s.is_empty()) else {
        return Ok((cookie.to_string(), None));
    };
    let url = format!("https://pan.baidu.com/share/verify?surl={}&channel=chunlei&web=1&app_id=250528&clienttype=0", encode_param(surl));
    let (status, resp_headers, json) = call_json(ctx, "POST", &url, cookie, CHROME_UA, Some(encode_form(&[("pwd", pwd)]))).await?;
    check_baidu_resp(status, &json, "提取码验证失败")?;
    let mut randsk = json_str(&json, "randsk").map(str::to_string);
    if randsk.is_none() {
        for h in &resp_headers {
            if h.name.eq_ignore_ascii_case("set-cookie")
                && let Some(val) = extract_cookie_value(h.value.split(';').next().unwrap_or(""), "BDCLND")
            {
                randsk = Some(val);
                break;
            }
        }
    }
    let next_cookie = randsk.as_deref().map_or_else(|| cookie.to_string(), |sk| upsert_cookie(cookie, "BDCLND", sk));
    Ok((next_cookie, randsk))
}

async fn fetch_wxlist(ctx: &PanContext<'_>, cookie: &str, surl: &str, pwd: &str, dir: &str, root: u8) -> Result<(String, String, Vec<Value>), PanError> {
    let url = format!(
        "https://pan.baidu.com/share/wxlist?channel=weixin&version=2.2.2&clienttype=25&web=1&shorturl={}&pwd={}&dir={}&root={root}&page=1&num=100",
        encode_param(surl), encode_param(pwd), encode_param(dir)
    );
    let (status, _, json) = call_json(ctx, "GET", &url, cookie, NETDISK_UA, None).await?;
    check_baidu_resp(status, &json, "获取分享列表失败")?;
    let data = json.get("data").ok_or_else(|| share_err("wxlist 缺少 data"))?;
    let list = data.get("list").and_then(Value::as_array).cloned().ok_or_else(|| share_err("wxlist 缺少 list"))?;
    Ok((json_id_str(data, "shareid").unwrap_or_default(), json_id_str(data, "uk").unwrap_or_default(), list))
}

async fn fetch_share_list(ctx: &PanContext<'_>, cookie: &str, surl: &str, dir: &str, root: u8) -> Result<(String, String, Vec<Value>), PanError> {
    let url = format!(
        "https://pan.baidu.com/share/list?shorturl={}&root={root}&dir={}&page=1&num=100&channel=chunlei&web=1&app_id=250528&clienttype=0",
        encode_param(surl), encode_param(dir)
    );
    let (status, _, json) = call_json(ctx, "GET", &url, cookie, CHROME_UA, None).await?;
    check_baidu_resp(status, &json, "获取分享列表失败")?;
    let list = json.get("list").and_then(Value::as_array).cloned().ok_or_else(|| share_err("分享列表为空"))?;
    let shareid = json_id_str(&json, "share_id").or_else(|| json_id_str(&json, "shareid")).unwrap_or_default();
    Ok((shareid, json_id_str(&json, "uk").unwrap_or_default(), list))
}

fn map_share_items(items: &[Value], dir_fid: Option<&str>, shareid: &str, uk: &str, randsk: Option<&str>) -> Vec<PanShareFile> {
    items.iter().filter_map(|item| {
        let fs_id = json_id_str(item, "fs_id")?;
        let name = json_str(item, "server_filename")?.to_string();
        let is_dir = item.get("isdir").and_then(json_i64).unwrap_or(0) == 1;
        let path = json_str(item, "path").unwrap_or("").to_string();
        let fid = if is_dir && !path.is_empty() { path.clone() } else { fs_id };
        let mut extra = BTreeMap::new();
        if !shareid.is_empty() { extra.insert("shareid".into(), shareid.into()); }
        if !uk.is_empty() { extra.insert("uk".into(), uk.into()); }
        if !path.is_empty() { extra.insert("path".into(), path); }
        if let Some(sk) = randsk.filter(|s| !s.is_empty()) { extra.insert("randsk".into(), sk.into()); }
        Some(PanShareFile {
            fid, name, is_dir, size: item.get("size").and_then(json_u64).unwrap_or(0),
            fid_token: None, pdir_fid: dir_fid.map(str::to_string), extra,
        })
    }).collect()
}

async fn fetch_bdstoken(ctx: &PanContext<'_>, cookie: &str) -> Result<String, PanError> {
    if let Some(cached) = cache::get_baidu_bdstoken(cookie) {
        return Ok(cached);
    }
    let url = "https://pan.baidu.com/api/gettemplatevariable?fields=%5B%22bdstoken%22%5D";
    let (status, _, json) = call_json(ctx, "GET", url, cookie, CHROME_UA, None).await?;
    if status == 401 || status == 403 || json.get("errno").and_then(json_i64) == Some(-6) {
        cache::invalidate_baidu_bdstoken(cookie);
        return Err(PanError::AuthExpired { pan: PAN_ID.into(), message: "百度网盘登录已过期".into() });
    }
    let mut token = json.pointer("/result/bdstoken").and_then(Value::as_str).or_else(|| json_str(&json, "bdstoken")).unwrap_or("").to_string();
    if token.is_empty() {
        let status_url = "https://pan.baidu.com/api/loginStatus?clienttype=0&app_id=250528&web=1";
        if let Ok((200, _, status_json)) = call_json(ctx, "GET", status_url, cookie, CHROME_UA, None).await {
            if let Some(t) = status_json.pointer("/login_info/bdstoken").and_then(Value::as_str).filter(|s| !s.is_empty()) {
                token = t.to_string();
            }
        }
    }
    cache::put_baidu_bdstoken(cookie, token.clone());
    Ok(token)
}

async fn build_streams(ctx: &PanContext<'_>, cookie: &str, saved_fid: &str, saved_path: Option<&str>) -> Result<Vec<PanResolvedStream>, PanError> {
    let meta_url = format!("https://pan.baidu.com/rest/2.0/xpan/multimedia?method=filemetas&fsids=[{}]&dlink=1", encode_param(saved_fid));
    let (status, _, meta_json) = call_json(ctx, "GET", &meta_url, cookie, CHROME_UA, None).await?;
    check_baidu_resp(status, &meta_json, "获取原画直链失败")?;

    let mut streams = Vec::new();
    if let Some(dlink) = meta_json.pointer("/list/0/dlink").and_then(Value::as_str).filter(|s| !s.is_empty()) {
        streams.push(PanResolvedStream {
            quality: "original".into(), label: "原画".into(), url: dlink.into(),
            headers: baidu_headers(cookie, DLINK_UA, false), format: None,
            adaptive: false, needs_proxy: true, ttl_seconds: STREAM_TTL_SECS,
        });
    }
    if let Some(path) = saved_path.filter(|s| !s.is_empty()) {
        let hls_headers = baidu_headers(cookie, CHROME_UA, false);
        for (t, q, l) in [("M3U8_AUTO_1080", "1080p", "超清 1080P"), ("M3U8_AUTO_720", "720p", "高清 720P"), ("M3U8_AUTO_480", "480p", "流畅 480P")] {
            streams.push(PanResolvedStream {
                quality: q.into(), label: l.into(),
                url: format!("https://pan.baidu.com/rest/2.0/xpan/file?method=streaming&path={}&type={t}", encode_param(path)),
                headers: hls_headers.clone(), format: Some("hls".into()),
                adaptive: true, needs_proxy: true, ttl_seconds: STREAM_TTL_SECS,
            });
        }
    }
    if streams.is_empty() {
        return Err(share_err("未获取到百度网盘可播放流"));
    }
    Ok(streams)
}

fn normalize_surl(share_id: &str) -> &str { share_id.strip_prefix('1').unwrap_or(share_id) }

fn upsert_cookie(cookie: &str, name: &str, value: &str) -> String {
    let mut parts: Vec<String> = cookie.split(';').map(str::trim).filter(|p| !p.is_empty())
        .filter(|p| p.split_once('=').map(|(k, _)| k.trim() != name).unwrap_or(true)).map(str::to_string).collect();
    parts.push(format!("{name}={value}"));
    parts.join("; ")
}

fn encode_param(val: &str) -> String { url::form_urlencoded::byte_serialize(val.as_bytes()).collect() }

fn encode_form(pairs: &[(&str, &str)]) -> Vec<u8> {
    let mut ser = Serializer::new(String::new());
    for (k, v) in pairs { ser.append_pair(k, v); }
    ser.finish().into_bytes()
}

fn json_str<'a>(val: &'a Value, key: &str) -> Option<&'a str> { val.get(key).and_then(Value::as_str).map(str::trim).filter(|s| !s.is_empty()) }
fn json_i64(val: &Value) -> Option<i64> { val.as_i64().or_else(|| val.as_str().and_then(|s| s.trim().parse().ok())) }
fn json_u64(val: &Value) -> Option<u64> { val.as_u64().or_else(|| val.as_str().and_then(|s| s.trim().parse().ok())) }
fn json_id_str(val: &Value, key: &str) -> Option<String> { val.get(key).and_then(val_to_id) }
fn val_to_id(val: &Value) -> Option<String> {
    val.as_str().map(str::trim).filter(|s| !s.is_empty()).map(str::to_string)
        .or_else(|| val.as_u64().map(|n| n.to_string())).or_else(|| val.as_i64().map(|n| n.to_string()))
}
fn share_err(message: &str) -> PanError { PanError::ShareInvalid { pan: PAN_ID.into(), message: message.into() } }

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::VecDeque;
    use iris_model::IrisError;
    use iris_net::{BoxFuture, HttpFetcher, HttpRequest, HttpResponse};
    use tokio_util::sync::CancellationToken;

    struct MockHttp(Mutex<VecDeque<(String, u16, String)>>);
    impl MockHttp {
        fn new(items: Vec<(&str, u16, &str)>) -> Self {
            Self(Mutex::new(items.into_iter().map(|(p, s, b)| (p.into(), s, b.into())).collect()))
        }
    }
    impl HttpFetcher for MockHttp {
        fn get_text<'a>(&'a self, _: &'a str, _: &'a [HeaderEntry], _: CancellationToken) -> BoxFuture<'a, Result<String, IrisError>> { Box::pin(async { Ok(String::new()) }) }
        fn send_request<'a>(&'a self, req: HttpRequest, _: CancellationToken) -> BoxFuture<'a, Result<HttpResponse, IrisError>> {
            let item = self.0.lock().unwrap().pop_front().unwrap();
            assert!(req.url.contains(&item.0), "expected `{}` in `{}`", item.0, req.url);
            Box::pin(async move { Ok(HttpResponse { status: item.1, headers: vec![], body: item.2.into_bytes() }) })
        }
    }

    fn ctx<'a>(fetcher: &'a MockHttp, creds: &'a BTreeMap<String, String>) -> PanContext<'a> {
        PanContext { fetcher, creds, cancel: CancellationToken::new() }
    }

    #[tokio::test]
    async fn verify_and_auth_expired_mapping() {
        let creds = BTreeMap::from([("cookie".into(), "BDUSS=abc; STOKEN=def".into())]);
        let http = MockHttp::new(vec![
            ("method=uinfo", 200, r#"{"errno":0,"baidu_name":"Alice","vip_type":2}"#),
            ("api/quota", 200, r#"{"errno":0,"used":100,"total":2000}"#),
        ]);
        let out = BaiduDriver.verify(&ctx(&http, &creds)).await.unwrap();
        assert_eq!(out.result.nickname.as_deref(), Some("Alice"));
        assert_eq!(out.result.is_vip, Some(true));
        assert_eq!(out.result.used_bytes, Some(100));

        let expired = MockHttp::new(vec![("method=uinfo", 200, r#"{"errno":-6}"#)]);
        assert!(matches!(BaiduDriver.verify(&ctx(&expired, &creds)).await, Err(PanError::AuthExpired { .. })));
    }

    #[tokio::test]
    async fn list_share_wxlist_and_share_list_fallback() {
        let creds = BTreeMap::from([("cookie".into(), "BDUSS=abc".into())]);
        let http = MockHttp::new(vec![
            ("share/verify?surl=abc123", 200, r#"{"errno":0,"randsk":"rk99"}"#),
            ("share/wxlist", 200, r#"{"errno":2}"#),
            ("share/list?shorturl=abc123", 200, r#"{"errno":0,"share_id":77,"uk":88,"list":[{"fs_id":101,"server_filename":"E01.mp4","isdir":0,"size":500,"path":"/E01.mp4"}]}"#),
        ]);
        let share = PanShareRef { pan: "baidu".into(), share_id: "1abc123".into(), pwd: Some("8888".into()), raw_url: String::new() };
        let out = BaiduDriver.list_share(&ctx(&http, &creds), &share, None).await.unwrap();
        assert_eq!(out.files[0].fid, "101");
        assert_eq!(out.files[0].extra.get("shareid").map(String::as_str), Some("77"));
        assert_eq!(out.files[0].extra.get("randsk").map(String::as_str), Some("rk99"));
    }

    #[tokio::test]
    async fn resolve_play_cleans_temp_retries_quota_and_returns_streams() {
        let creds = BTreeMap::from([("cookie".into(), "BDUSS=abc".into())]);
        let http = MockHttp::new(vec![
            ("gettemplatevariable", 200, r#"{"errno":0,"result":{"bdstoken":"bdt1"}}"#),
            ("api/list", 200, r#"{"errno":-9}"#),
            ("api/create", 200, r#"{"errno":0}"#),
            ("api/list", 200, r#"{"errno":0,"list":[{"fs_id":9,"server_filename":"old.mkv","isdir":0,"size":10,"path":"/IrisopticTemp/old.mkv"}]}"#),
            ("api/filemanager", 200, r#"{"errno":0}"#),
            ("share/transfer", 200, r#"{"errno":-30,"errmsg":"空间不足"}"#),
            ("api/list", 200, r#"{"errno":0,"list":[]}"#),
            ("share/transfer", 200, r#"{"errno":0,"extra":{"list":[{"to":"/IrisopticTemp/E01.mp4","to_fs_id":555}]}}"#),
            ("method=filemetas", 200, r#"{"errno":0,"list":[{"dlink":"https://d.baidu.com/raw"}]}"#),
        ]);
        let token = PanEpisodeToken {
            pan: "baidu".into(), share_id: "1abc".into(), pwd: None, fid: Some("101".into()),
            name: Some("E01.mp4".into()), size: 500, fid_token: None, pdir_fid: None,
            extra: BTreeMap::from([("shareid".into(), "77".into()), ("uk".into(), "88".into()), ("randsk".into(), "rk".into())]),
        };
        let resolved = BaiduDriver.resolve_play(&ctx(&http, &creds), &token).await.unwrap();
        assert_eq!(resolved.streams.len(), 4);
        assert_eq!(resolved.streams[0].quality, "original");
        assert!(resolved.streams[1].url.contains("M3U8_AUTO_1080"));
    }
}
