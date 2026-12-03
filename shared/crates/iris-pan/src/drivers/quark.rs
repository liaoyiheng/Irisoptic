use std::collections::{BTreeMap, HashSet};
use std::sync::Mutex;
use std::time::Duration;

use iris_model::{HeaderEntry, PanCapability, PanVerifyResult};
use serde_json::{Value, json};
use url::form_urlencoded::byte_serialize;

use crate::cache;
use crate::cleanup::{TempDirOps, TempEntry, prepare_temp_and_save};
use crate::detect::is_video_filename;
use crate::driver::{
    PanContext, PanDriver, PanEpisodeToken, PanError, PanPlayResolved, PanResolvedStream,
    PanShareFile, PanShareListOutcome, PanShareRef, PanVerifyOutcome, TEMP_DIR_NAME, cred_str,
    http_json_request, merge_set_cookies, now_millis,
};
use crate::drivers::{capability, field};

const QUARK_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) quark-cloud-drive/2.5.20 Chrome/100.0.4896.160 Electron/18.3.5.4-b478491100 Safari/537.36 Channel/pckk_other_ch";
const QUARK_PROFILE: CloudProfile = CloudProfile {
    pan: "quark",
    base: "https://drive-pc.quark.cn/1/clouddrive",
    query: "pr=ucpro&fr=pc&uc_param_str=",
    ua: QUARK_UA,
    referer: "https://pan.quark.cn/",
};
const TASK_POLL_LIMIT: usize = 20;
const TASK_POLL_DELAY: Duration = Duration::from_millis(150);
const SOFT_DELETE_POLL_LIMIT: usize = 4;
const STREAM_TTL_SECS: u64 = 1800;

/// Native driver for Quark Cloud Drive (`pan.quark.cn`).
pub struct QuarkDriver;

#[async_trait::async_trait]
impl PanDriver for QuarkDriver {
    fn id(&self) -> &'static str { "quark" }
    fn display_name(&self) -> &'static str { "夸克网盘" }
    fn capability(&self) -> PanCapability { capability(self.id(), self.display_name(), vec![field("cookie", "Cookie", "password", true, "")]) }
    async fn verify(&self, ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError> { verify_with_profile(&QUARK_PROFILE, ctx).await }
    async fn list_share(&self, ctx: &PanContext<'_>, share: &PanShareRef, dir_fid: Option<&str>) -> Result<PanShareListOutcome, PanError> { list_share_with_profile(&QUARK_PROFILE, ctx, share, dir_fid).await }
    async fn resolve_play(&self, ctx: &PanContext<'_>, token: &PanEpisodeToken) -> Result<PanPlayResolved, PanError> { resolve_play_with_profile(&QUARK_PROFILE, ctx, token).await }
}

#[derive(Clone, Copy)]
pub(crate) struct CloudProfile {
    pub pan: &'static str,
    pub base: &'static str,
    pub query: &'static str,
    pub ua: &'static str,
    pub referer: &'static str,
}

struct CloudSession<'a> {
    profile: &'a CloudProfile,
    ctx: &'a PanContext<'a>,
    cookie: Mutex<String>,
    changed: Mutex<bool>,
}

impl<'a> CloudSession<'a> {
    fn new(profile: &'a CloudProfile, ctx: &'a PanContext<'a>) -> Result<Self, PanError> {
        let cookie = cred_str(ctx.creds, &["cookie", "Cookie"]).ok_or_else(|| PanError::AuthRequired {
            pan: profile.pan.into(),
            message: "缺少 Cookie 凭证".into(),
        })?;
        Ok(Self { profile, ctx, cookie: Mutex::new(cookie.to_string()), changed: Mutex::new(false) })
    }

    fn current_cookie(&self) -> String {
        self.cookie.lock().map(|g| g.clone()).unwrap_or_default()
    }

    fn updated_creds(&self) -> Option<BTreeMap<String, String>> {
        let changed = self.changed.lock().map(|g| *g).unwrap_or(false);
        changed.then(|| BTreeMap::from([("cookie".to_string(), self.current_cookie())]))
    }

    fn play_headers(&self) -> Vec<HeaderEntry> {
        vec![hdr("Cookie", &self.current_cookie()), hdr("User-Agent", self.profile.ua), hdr("Referer", self.profile.referer)]
    }

    async fn request_json(&self, method: &str, url: &str, body: Option<Value>) -> Result<Value, PanError> {
        let bytes = body.map(|v| serde_json::to_vec(&v).unwrap_or_default());
        let mut headers = self.play_headers();
        headers.push(hdr("Accept", "application/json"));
        if bytes.is_some() {
            headers.push(hdr("Content-Type", "application/json"));
        }
        let (status, resp_headers, json) = http_json_request(self.ctx, method, url, headers, bytes, self.profile.pan).await?;
        self.apply_set_cookies(&resp_headers);
        check_api_error(self.profile.pan, status, &json)?;
        Ok(json)
    }

    fn apply_set_cookies(&self, resp_headers: &[HeaderEntry]) {
        let Ok(mut guard) = self.cookie.lock() else { return };
        if let Some(merged) = merge_set_cookies(&guard, resp_headers) {
            *guard = merged;
            if let Ok(mut flag) = self.changed.lock() {
                *flag = true;
            }
        }
    }

    fn url(&self, path: &str, extra_query: &str) -> String {
        if extra_query.is_empty() {
            format!("{}{path}?{}", self.profile.base, self.profile.query)
        } else {
            format!("{}{path}?{}&{extra_query}", self.profile.base, self.profile.query)
        }
    }
}

pub(crate) async fn verify_with_profile(profile: &CloudProfile, ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError> {
    let session = CloudSession::new(profile, ctx)?;
    let url = session.url("/member", "fetch_subscribe=true&_ch=home&fetch_identity=true");
    let json = session.request_json("GET", &url, None).await?;
    let data = payload_obj(&json);
    let mt = data.get("member_type").and_then(Value::as_str).unwrap_or("").to_ascii_uppercase();
    let is_vip = mt.contains("SUPER_VIP") || mt.contains("SVIP") || (profile.pan == "uc" && mt.contains("VIP"));
    Ok(PanVerifyOutcome {
        result: PanVerifyResult {
            valid: true, nickname: data.get("nickname").and_then(Value::as_str).map(str::to_string),
            is_vip: Some(is_vip), vip_expire_at: None, used_bytes: parse_u64(data.get("use_capacity")),
            total_bytes: parse_u64(data.get("total_capacity")), error_code: None, message: None,
        },
        updated_creds: session.updated_creds(),
    })
}

pub(crate) async fn list_share_with_profile(profile: &CloudProfile, ctx: &PanContext<'_>, share: &PanShareRef, dir_fid: Option<&str>) -> Result<PanShareListOutcome, PanError> {
    let session = CloudSession::new(profile, ctx)?;
    let stoken = fetch_stoken(&session, &share.share_id, share.pwd.as_deref()).await?;
    let files = fetch_share_detail(&session, &share.share_id, &stoken, dir_fid.unwrap_or("0")).await?;
    Ok(PanShareListOutcome { files, updated_creds: session.updated_creds() })
}

pub(crate) async fn resolve_play_with_profile(profile: &CloudProfile, ctx: &PanContext<'_>, token: &PanEpisodeToken) -> Result<PanPlayResolved, PanError> {
    let session = CloudSession::new(profile, ctx)?;
    let target = resolve_token_target(&session, token).await?;
    let ops = CloudTempOps { session: &session, target: &target };
    let saved_fid = prepare_temp_and_save(&ops, &target.name, target.size).await?;
    let streams = collect_streams(&session, &saved_fid, &target.name).await?;
    Ok(PanPlayResolved { pan: profile.pan.into(), streams, updated_creds: session.updated_creds() })
}

struct SaveTarget { share_id: String, fid: String, fid_token: String, pdir_fid: String, stoken: String, name: String, size: u64 }
struct CloudTempOps<'a> { session: &'a CloudSession<'a>, target: &'a SaveTarget }

#[async_trait::async_trait]
impl TempDirOps for CloudTempOps<'_> {
    async fn ensure_temp_dir(&self) -> Result<String, PanError> {
        let cookie_key = self.session.current_cookie();
        if let Some(cached) = cache::get_temp_dir(self.session.profile.pan, &cookie_key) {
            return Ok(cached);
        }
        let entries = list_drive_dir(self.session, "0").await?;
        let fid = if let Some(dir) = entries.into_iter().find(|e| e.is_dir && e.name == TEMP_DIR_NAME) {
            dir.fid
        } else {
            let body = json!({ "pdir_fid": "0", "file_name": TEMP_DIR_NAME, "dir_path": "", "dir_init_lock": false });
            let resp = self.session.request_json("POST", &self.session.url("/file", ""), Some(body)).await?;
            resp.pointer("/data/fid").or_else(|| resp.get("fid")).and_then(Value::as_str).map(str::to_string)
                .ok_or_else(|| net_err(self.session.profile.pan, "创建临时目录失败"))?
        };
        cache::put_temp_dir(self.session.profile.pan, &cookie_key, fid.clone());
        Ok(fid)
    }

    fn invalidate_temp_dir(&self) {
        cache::invalidate_temp_dir(self.session.profile.pan, &self.session.current_cookie());
    }

    async fn list_temp_dir(&self, dir_fid: &str) -> Result<Vec<TempEntry>, PanError> {
        list_drive_dir(self.session, dir_fid).await
    }

    async fn delete_entries(&self, fids: &[String], permanent: bool) -> Result<(), PanError> {
        if fids.is_empty() {
            return Ok(());
        }
        let body = json!({ "action_type": 2, "filelist": fids, "exclude_fids": [] });
        let resp = self.session.request_json("POST", &self.session.url("/file/delete", ""), Some(body)).await?;
        if let Some(task_id) = extract_task_id(&resp) {
            let polls = if permanent { 12 } else { SOFT_DELETE_POLL_LIMIT };
            let _ = poll_task(self.session, &task_id, polls).await?;
        }
        if permanent {
            let _ = purge_recycle_entries(self.session, Some(fids)).await;
        }
        Ok(())
    }

    async fn purge_recycle_bin(&self) -> Result<(), PanError> {
        purge_recycle_entries(self.session, None).await
    }

    async fn save_to_dir(&self, dir_fid: &str) -> Result<String, PanError> {
        let url = self.session.url("/share/sharepage/save", &format!("__t={}", now_millis()));
        let body = json!({
            "fid_list": [&self.target.fid], "fid_token_list": [&self.target.fid_token],
            "to_pdir_fid": dir_fid, "pwd_id": &self.target.share_id,
            "stoken": &self.target.stoken, "pdir_fid": &self.target.pdir_fid, "scene": "link"
        });
        let resp = self.session.request_json("POST", &url, Some(body)).await?;
        if let Some(fid) = extract_saved_fid(&resp) {
            return Ok(fid);
        }
        if let Some(task_id) = extract_task_id(&resp) {
            let task_resp = poll_task(self.session, &task_id, TASK_POLL_LIMIT).await?;
            if let Some(fid) = extract_saved_fid(&task_resp) {
                return Ok(fid);
            }
        }
        list_drive_dir(self.session, dir_fid).await?.into_iter()
            .find(|e| !e.is_dir && e.name == self.target.name).map(|e| e.fid)
            .ok_or_else(|| net_err(self.session.profile.pan, "转存未返回新文件 fid"))
    }
}

async fn fetch_stoken(session: &CloudSession<'_>, share_id: &str, pwd: Option<&str>) -> Result<String, PanError> {
    let url = session.url("/share/sharepage/token", &format!("__t={}", now_millis()));
    let resp = session.request_json("POST", &url, Some(json!({ "pwd_id": share_id, "passcode": pwd.unwrap_or("") }))).await?;
    resp.pointer("/data/stoken").or_else(|| resp.get("stoken")).and_then(Value::as_str)
        .filter(|s| !s.is_empty()).map(str::to_string)
        .ok_or_else(|| share_err(session.profile.pan, "分享 stoken 缺失或提取码无效"))
}

async fn fetch_share_detail(session: &CloudSession<'_>, share_id: &str, stoken: &str, pdir: &str) -> Result<Vec<PanShareFile>, PanError> {
    let q = format!(
        "pwd_id={}&stoken={}&pdir_fid={}&force=0&_page=1&_size=200&_fetch_total=1&_sort=file_type:asc,file_name:asc",
        enc(share_id), enc(stoken), enc(pdir)
    );
    let resp = session.request_json("GET", &session.url("/share/sharepage/detail", &q), None).await?;
    Ok(payload_list(&resp).iter().filter_map(|item| {
        Some(PanShareFile {
            fid: item.get("fid").and_then(Value::as_str)?.into(),
            name: item.get("file_name").and_then(Value::as_str)?.into(),
            is_dir: item.get("dir").and_then(Value::as_bool).unwrap_or(false),
            size: parse_u64(item.get("size")).unwrap_or(0),
            fid_token: item.get("share_fid_token").and_then(Value::as_str).map(str::to_string),
            pdir_fid: item.get("pdir_fid").and_then(Value::as_str).map(str::to_string).or_else(|| Some(pdir.into())),
            extra: BTreeMap::from([("stoken".into(), stoken.into())]),
        })
    }).collect())
}

async fn resolve_token_target(session: &CloudSession<'_>, token: &PanEpisodeToken) -> Result<SaveTarget, PanError> {
    let pan = session.profile.pan;
    let non_empty = |v: &Option<String>| v.clone().filter(|s| !s.is_empty());
    let (mut fid, mut fid_token, mut pdir_fid) = (non_empty(&token.fid), non_empty(&token.fid_token), non_empty(&token.pdir_fid));
    let (mut name, mut size) = (non_empty(&token.name), token.size);
    let mut stoken = token.extra.get("stoken").cloned().filter(|s| !s.is_empty());
    if fid.is_none() || fid_token.is_none() {
        let stok = match stoken.take() {
            Some(s) => s,
            None => fetch_stoken(session, &token.share_id, token.pwd.as_deref()).await?,
        };
        let files = fetch_share_detail(session, &token.share_id, &stok, "0").await?;
        let picked = files.iter().find(|f| !f.is_dir && is_video_filename(&f.name))
            .or_else(|| files.iter().find(|f| !f.is_dir))
            .ok_or_else(|| share_err(pan, "分享目录内未找到可播放文件"))?;
        (fid, fid_token, pdir_fid, name, size, stoken) =
            (Some(picked.fid.clone()), picked.fid_token.clone(), picked.pdir_fid.clone(), Some(picked.name.clone()), picked.size, Some(stok));
    }
    let final_stoken = match stoken {
        Some(s) => s,
        None => fetch_stoken(session, &token.share_id, token.pwd.as_deref()).await?,
    };
    Ok(SaveTarget {
        share_id: token.share_id.clone(),
        fid: fid.ok_or_else(|| share_err(pan, "缺少目标文件 fid"))?,
        fid_token: fid_token.ok_or_else(|| share_err(pan, "缺少目标文件 fid_token"))?,
        pdir_fid: pdir_fid.unwrap_or_else(|| "0".into()),
        stoken: final_stoken,
        name: name.unwrap_or_else(|| "video.mp4".into()),
        size,
    })
}

async fn list_drive_dir(session: &CloudSession<'_>, dir_fid: &str) -> Result<Vec<TempEntry>, PanError> {
    let mut out = Vec::new();
    for page in 1..=5 {
        let q = format!("pdir_fid={}&_page={page}&_size=100&_fetch_total=1&_fetch_sub_dirs=0", enc(dir_fid));
        let resp = session.request_json("GET", &session.url("/file/sort", &q), None).await?;
        let batch = payload_list(&resp);
        if batch.is_empty() {
            break;
        }
        for item in batch {
            if let (Some(fid), Some(name)) = (item.get("fid").and_then(Value::as_str), item.get("file_name").and_then(Value::as_str)) {
                out.push(TempEntry { fid: fid.into(), name: name.into(), size: parse_u64(item.get("size")).unwrap_or(0), is_dir: item.get("dir").and_then(Value::as_bool).unwrap_or(false) });
            }
        }
        if batch.len() < 100 {
            break;
        }
    }
    Ok(out)
}

async fn purge_recycle_entries(session: &CloudSession<'_>, filter_fids: Option<&[String]>) -> Result<(), PanError> {
    let fid_set: Option<HashSet<&str>> = filter_fids.map(|s| s.iter().map(String::as_str).collect());
    let mut total_purged = 0usize;
    for _ in 0..5 {
        let resp = session.request_json("GET", &session.url("/file/recycle/list", "_page=1&_size=100"), None).await?;
        let records: Vec<String> = payload_list(&resp).iter().filter_map(|item| {
            let rec_id = item.get("record_id").or_else(|| item.get("fid")).and_then(Value::as_str)?.trim();
            if rec_id.is_empty() { return None; }
            if let Some(ref set) = fid_set {
                let fid = item.get("fid").and_then(Value::as_str).unwrap_or("");
                if !set.contains(fid) { return None; }
            }
            Some(rec_id.to_string())
        }).collect();
        if records.is_empty() {
            break;
        }
        total_purged += records.len();
        let body = json!({ "select_mode": 2, "record_list": records });
        let del_resp = session.request_json("POST", &session.url("/file/recycle/remove", ""), Some(body)).await?;
        if let Some(task_id) = extract_task_id(&del_resp) {
            let _ = poll_task(session, &task_id, 15).await;
        }
        if fid_set.is_some() {
            break;
        }
    }
    tracing::info!(pan = session.profile.pan, purged_recycle_count = total_purged, filtered = fid_set.is_some(), "pan recycle bin purge finished");
    Ok(())
}

async fn poll_task(session: &CloudSession<'_>, task_id: &str, max_polls: usize) -> Result<Value, PanError> {
    for retry_index in 0..max_polls {
        if retry_index > 0 {
            tokio::time::sleep(TASK_POLL_DELAY).await;
        }
        let url = session.url("/task", &format!("task_id={}&retry_index={retry_index}", enc(task_id)));
        let resp = session.request_json("GET", &url, None).await?;
        let data = payload_obj(&resp);
        let status = data.get("status").and_then(Value::as_i64).unwrap_or(0);
        if status == 3 {
            check_api_error(session.profile.pan, 400, data)?;
            return Err(net_err(session.profile.pan, "异步任务执行失败"));
        }
        if status == 2 || extract_saved_fid(&resp).is_some() {
            return Ok(resp);
        }
    }
    Ok(Value::Null)
}

async fn collect_streams(session: &CloudSession<'_>, saved_fid: &str, file_name: &str) -> Result<Vec<PanResolvedStream>, PanError> {
    let headers = session.play_headers();
    let dl_url = session.url("/file/download", "");
    let play_url = session.url("/file/v2/play", "");
    let play_body = json!({ "fid": saved_fid, "resolutions": "normal,low,high,super,2k,4k", "supports": "fmp4,m3u8" });
    let (dl_res, play_res) = tokio::join!(
        session.request_json("POST", &dl_url, Some(json!({ "fids": [saved_fid] }))),
        session.request_json("POST", &play_url, Some(play_body)),
    );
    let mut streams = Vec::new();
    if let Ok(resp) = &dl_res
        && let Some(url) = extract_download_url(resp)
    {
        streams.push(PanResolvedStream {
            quality: "original".into(), label: "原画".into(), url, headers: headers.clone(),
            format: infer_format(file_name), adaptive: false, needs_proxy: true, ttl_seconds: STREAM_TTL_SECS,
        });
    }
    if let Ok(resp) = &play_res {
        append_transcoded_streams(resp, &headers, &mut streams);
    }
    if !streams.is_empty() {
        return Ok(streams);
    }
    Err(dl_res.err().or_else(|| play_res.err()).unwrap_or_else(|| net_err(session.profile.pan, "未获取到有效播放地址")))
}

fn append_transcoded_streams(resp: &Value, headers: &[HeaderEntry], out: &mut Vec<PanResolvedStream>) {
    let mut seen: HashSet<String> = out.iter().map(|s| s.url.clone()).collect();
    let mut ranked: Vec<(u8, PanResolvedStream)> = Vec::new();
    let list = resp.pointer("/data/video_list").or_else(|| resp.get("video_list")).and_then(Value::as_array);
    for item in list.into_iter().flatten() {
        let Some(url) = item.pointer("/video_info/url").or_else(|| item.get("url")).and_then(Value::as_str).filter(|u| !u.is_empty()) else {
            continue;
        };
        if !seen.insert(url.to_string()) {
            continue;
        }
        let (rank, quality, label) = map_quark_quality(item.get("resolution").and_then(Value::as_str).unwrap_or(""));
        ranked.push((rank, PanResolvedStream {
            quality: quality.into(), label: label.into(), url: url.into(), headers: headers.to_vec(),
            format: Some("hls".into()), adaptive: true, needs_proxy: true, ttl_seconds: STREAM_TTL_SECS,
        }));
    }
    ranked.sort_by(|a, b| b.0.cmp(&a.0));
    out.extend(ranked.into_iter().map(|(_, s)| s));
}

fn map_quark_quality(raw: &str) -> (u8, &'static str, &'static str) {
    let lower = raw.to_ascii_lowercase();
    if lower.contains("4k") || lower.contains("2160") { (5, "4k", "4K") }
    else if lower.contains("2k") || lower.contains("1440") { (4, "2k", "2K") }
    else if lower.contains("super") || lower.contains("1080") { (3, "1080p", "超清 1080P") }
    else if lower.contains("high") || lower.contains("720") { (2, "720p", "高清 720P") }
    else { (1, "480p", "流畅 480P") }
}

fn check_api_error(pan: &str, http_status: u16, json: &Value) -> Result<(), PanError> {
    let json_status = json.get("status").and_then(Value::as_i64);
    let code = json.get("code").and_then(Value::as_i64);
    let msg = json.get("message").or_else(|| json.get("msg")).and_then(Value::as_str).unwrap_or("");
    if (200..300).contains(&http_status) && !json_status.is_some_and(|s| s >= 400) && !code.is_some_and(|c| c != 0) {
        return Ok(());
    }
    let lower = msg.to_ascii_lowercase();
    if matches!(http_status, 401 | 403) || matches!(json_status, Some(401 | 403))
        || msg.contains("登录") || msg.contains("未登录") || lower.contains("auth") || lower.contains("token")
    {
        return Err(PanError::AuthExpired { pan: pan.into(), message: if msg.is_empty() { "登录凭证已过期".into() } else { msg.into() } });
    }
    if matches!(code, Some(31008 | 41008)) || msg.contains("容量") || msg.contains("空间不足")
        || msg.contains("空间已满") || msg.contains("已满") || lower.contains("space")
        || lower.contains("quota") || lower.contains("capacity")
    {
        return Err(PanError::QuotaFull { pan: pan.into(), message: if msg.is_empty() { "网盘空间已满".into() } else { msg.into() } });
    }
    Err(net_err(pan, if msg.is_empty() { format!("HTTP {http_status} 接口调用失败") } else { msg.into() }))
}

fn hdr(name: &str, value: &str) -> HeaderEntry { HeaderEntry { name: name.into(), value: value.into() } }
fn net_err(pan: &str, msg: impl Into<String>) -> PanError { PanError::Network { pan: pan.into(), message: msg.into() } }
fn share_err(pan: &str, msg: impl Into<String>) -> PanError { PanError::ShareInvalid { pan: pan.into(), message: msg.into() } }
fn payload_obj(json: &Value) -> &Value { json.get("data").filter(|v| v.is_object()).unwrap_or(json) }
fn payload_list(json: &Value) -> &[Value] { json.pointer("/data/list").or_else(|| json.get("list")).and_then(Value::as_array).map(Vec::as_slice).unwrap_or(&[]) }
fn extract_task_id(resp: &Value) -> Option<String> { resp.pointer("/data/task_id").or_else(|| resp.get("task_id")).and_then(Value::as_str).filter(|s| !s.is_empty()).map(str::to_string) }
fn extract_saved_fid(resp: &Value) -> Option<String> {
    ["/data/task_resp/save_as/save_as_top_fids/0", "/data/save_as/save_as_top_fids/0", "/task_resp/save_as/save_as_top_fids/0", "/save_as/save_as_top_fids/0"]
        .iter().find_map(|p| resp.pointer(p).and_then(Value::as_str)).filter(|s| !s.is_empty()).map(str::to_string)
}
fn extract_download_url(resp: &Value) -> Option<String> {
    let data = resp.get("data").unwrap_or(resp);
    data.as_array().and_then(|a| a.first()).unwrap_or(data).get("download_url").and_then(Value::as_str).filter(|s| !s.is_empty()).map(str::to_string)
}
fn parse_u64(val: Option<&Value>) -> Option<u64> { val.and_then(|v| v.as_u64().or_else(|| v.as_str().and_then(|s| s.parse().ok()))) }
fn infer_format(name: &str) -> Option<String> { let e = name.rsplit_once('.')?.1.trim().to_ascii_lowercase(); (!e.is_empty()).then_some(e) }
fn enc(raw: &str) -> String { byte_serialize(raw.as_bytes()).collect() }

#[cfg(test)]
mod tests {
    use super::*;
    use iris_model::IrisError;
    use iris_net::{BoxFuture, HttpFetcher, HttpRequest, HttpResponse};
    use std::sync::{Arc, Mutex};
    use tokio_util::sync::CancellationToken;

    struct MockHttp(Box<dyn Fn(&HttpRequest) -> HttpResponse + Send + Sync>);
    impl HttpFetcher for MockHttp {
        fn get_text<'a>(&'a self, _: &'a str, _: &'a [HeaderEntry], _: CancellationToken) -> BoxFuture<'a, Result<String, IrisError>> { Box::pin(async { Ok(String::new()) }) }
        fn send_request<'a>(&'a self, req: HttpRequest, _: CancellationToken) -> BoxFuture<'a, Result<HttpResponse, IrisError>> {
            let resp = (self.0)(&req);
            Box::pin(async move { Ok(resp) })
        }
    }
    fn json_resp(status: u16, body: Value, cookies: &[&str]) -> HttpResponse {
        HttpResponse { status, headers: cookies.iter().map(|c| hdr("Set-Cookie", c)).collect(), body: serde_json::to_vec(&body).unwrap() }
    }

    #[tokio::test]
    async fn verify_parses_vip_quota_and_merges_cookie() {
        let http = MockHttp(Box::new(|req| {
            assert!(req.url.contains("/member?pr=ucpro"));
            json_resp(200, json!({ "code": 0, "data": { "nickname": "夸克用户", "member_type": "SUPER_VIP", "use_capacity": 1024, "total_capacity": 65536 } }), &["__puus=new; Path=/"])
        }));
        let creds = BTreeMap::from([("cookie".into(), "__puus=old; uid=1".into())]);
        let out = QuarkDriver.verify(&PanContext { fetcher: &http, creds: &creds, cancel: CancellationToken::new() }).await.unwrap();
        assert!(out.result.valid && out.result.is_vip == Some(true));
        assert_eq!(out.result.nickname.as_deref(), Some("夸克用户"));
        assert_eq!(out.result.used_bytes, Some(1024));
        assert_eq!(out.updated_creds.unwrap()["cookie"], "__puus=new; uid=1");
    }

    #[tokio::test]
    async fn list_share_returns_files_with_stoken() {
        let http = MockHttp(Box::new(|req| {
            if req.url.contains("/share/sharepage/token") {
                json_resp(200, json!({ "code": 0, "data": { "stoken": "stk+1" } }), &[])
            } else {
                assert!(req.url.contains("stoken=stk%2B1"));
                json_resp(200, json!({ "code": 0, "data": { "list": [{ "fid": "f1", "file_name": "E01.mp4", "dir": false, "size": 2048, "share_fid_token": "ftok1", "pdir_fid": "0" }] } }), &[])
            }
        }));
        let creds = BTreeMap::from([("cookie".into(), "k=v".into())]);
        let share = PanShareRef { pan: "quark".into(), share_id: "s1".into(), pwd: Some("1234".into()), raw_url: String::new() };
        let out = QuarkDriver.list_share(&PanContext { fetcher: &http, creds: &creds, cancel: CancellationToken::new() }, &share, None).await.unwrap();
        assert_eq!(out.files[0].fid_token.as_deref(), Some("ftok1"));
        assert_eq!(out.files[0].extra.get("stoken").map(String::as_str), Some("stk+1"));
    }

    #[tokio::test]
    async fn resolve_play_cleans_temp_retries_quota_and_returns_multi_streams() {
        let (attempts, deleted, purged, has_old) = (Arc::new(Mutex::new(0usize)), Arc::new(Mutex::new(Vec::<String>::new())), Arc::new(Mutex::new(Vec::<String>::new())), Arc::new(Mutex::new(true)));
        let (sa, del, prg, ho) = (Arc::clone(&attempts), Arc::clone(&deleted), Arc::clone(&purged), Arc::clone(&has_old));
        let http = MockHttp(Box::new(move |req| {
            if req.url.contains("/file/sort") && req.url.contains("pdir_fid=0") {
                json_resp(200, json!({ "code": 0, "data": { "list": [{ "fid": "tempdir", "file_name": "IrisopticTemp", "dir": true }] } }), &[])
            } else if req.url.contains("/file/sort") && req.url.contains("pdir_fid=tempdir") {
                let list = if *ho.lock().unwrap() { vec![json!({ "fid": "old1", "file_name": "old.mp4", "dir": false, "size": 999 })] } else { vec![] };
                json_resp(200, json!({ "code": 0, "data": { "list": list } }), &[])
            } else if req.url.contains("/file/delete") {
                let body: Value = serde_json::from_slice(req.body.as_ref().unwrap()).unwrap();
                assert_eq!(body["action_type"], 2);
                *ho.lock().unwrap() = false;
                del.lock().unwrap().push(body["filelist"][0].as_str().unwrap().into());
                json_resp(200, json!({ "code": 0 }), &[])
            } else if req.url.contains("/file/recycle/list") {
                let list = if prg.lock().unwrap().is_empty() { vec![json!({ "record_id": "rec_old1", "fid": "old1" })] } else { vec![] };
                json_resp(200, json!({ "code": 0, "data": { "list": list } }), &[])
            } else if req.url.contains("/file/recycle/remove") {
                let body: Value = serde_json::from_slice(req.body.as_ref().unwrap()).unwrap();
                assert_eq!(body["select_mode"], 2);
                prg.lock().unwrap().push(body["record_list"][0].as_str().unwrap().into());
                json_resp(200, json!({ "code": 0 }), &[])
            } else if req.url.contains("/share/sharepage/save") {
                let mut g = sa.lock().unwrap();
                *g += 1;
                if *g == 1 { json_resp(200, json!({ "code": 31008, "message": "容量不足" }), &[]) }
                else { json_resp(200, json!({ "code": 0, "data": { "task_id": "t99" } }), &[]) }
            } else if req.url.contains("/task") {
                json_resp(200, json!({ "code": 0, "data": { "status": 2, "save_as": { "save_as_top_fids": ["saved1"] } } }), &[])
            } else if req.url.contains("/file/download") {
                json_resp(200, json!({ "code": 0, "data": [{ "download_url": "https://dl.quark/raw.mp4" }] }), &[])
            } else {
                json_resp(200, json!({ "code": 0, "data": { "video_list": [{ "resolution": "high", "video_info": { "url": "https://hls.quark/720.m3u8" } }, { "resolution": "super", "video_info": { "url": "https://hls.quark/1080.m3u8" } }] } }), &[])
            }
        }));
        let creds = BTreeMap::from([("cookie".into(), "k=v".into())]);
        let token = PanEpisodeToken {
            pan: "quark".into(), share_id: "s1".into(), pwd: None, fid: Some("f1".into()),
            name: Some("E01.mp4".into()), size: 2048, fid_token: Some("ftok1".into()),
            pdir_fid: Some("0".into()), extra: BTreeMap::from([("stoken".into(), "stk1".into())]),
        };
        let out = QuarkDriver.resolve_play(&PanContext { fetcher: &http, creds: &creds, cancel: CancellationToken::new() }, &token).await.unwrap();
        assert_eq!(*attempts.lock().unwrap(), 2);
        assert_eq!(*deleted.lock().unwrap(), vec!["old1"]);
        assert_eq!(*purged.lock().unwrap(), vec!["rec_old1"]);
        assert_eq!(out.streams.iter().map(|s| s.quality.as_str()).collect::<Vec<_>>(), vec!["original", "1080p", "720p"]);
    }
}
