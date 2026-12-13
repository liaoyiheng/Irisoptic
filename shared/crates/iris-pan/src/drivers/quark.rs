use std::collections::{BTreeMap, HashSet};
use std::sync::Mutex;
use std::time::Duration;

use crate::driver::HeaderEntry;
use serde_json::{Value, json};
use url::form_urlencoded::byte_serialize;

use crate::cache;
use crate::cleanup::{TempDirOps, TempEntry, prepare_temp_and_save};
use crate::driver::{
    PanContext, PanDriver, PanEpisodeToken, PanError, PanPlayResolved, PanResolvedStream,
    PanShareFile, PanShareListOutcome, PanShareRef, PanVerifyOutcome, TEMP_DIR_NAME, cred_str,
    http_json_request, merge_set_cookies, now_millis,
};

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
const STREAM_TTL_SECS: u64 = 1800;

/// Native driver for Quark Cloud Drive (`pan.quark.cn`).
pub struct QuarkDriver;

#[async_trait::async_trait]
impl PanDriver for QuarkDriver {
    fn id(&self) -> &'static str {
        "quark"
    }

    async fn delete_owned_file(
        &self,
        ctx: &PanContext<'_>,
        remote_file_id: &str,
    ) -> Result<(), PanError> {
        delete_with_profile(&QUARK_PROFILE, ctx, remote_file_id).await
    }
    async fn verify_creds(&self, ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError> {
        verify_with_profile(&QUARK_PROFILE, ctx).await
    }
    async fn expand_share(
        &self,
        ctx: &PanContext<'_>,
        share: &PanShareRef,
        dir_fid: Option<&str>,
    ) -> Result<PanShareListOutcome, PanError> {
        list_share_with_profile(&QUARK_PROFILE, ctx, share, dir_fid).await
    }
    async fn resolve_file(
        &self,
        ctx: &PanContext<'_>,
        token: &PanEpisodeToken,
    ) -> Result<PanPlayResolved, PanError> {
        resolve_play_with_profile(&QUARK_PROFILE, ctx, token).await
    }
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
        let cookie =
            cred_str(ctx.creds, &["cookie", "Cookie"]).ok_or_else(|| PanError::AuthRequired {
                pan: profile.pan.into(),
                message: "缺少 Cookie 凭证".into(),
            })?;
        Ok(Self {
            profile,
            ctx,
            cookie: Mutex::new(cookie.to_string()),
            changed: Mutex::new(false),
        })
    }

    fn current_cookie(&self) -> String {
        self.cookie.lock().map(|g| g.clone()).unwrap_or_default()
    }

    fn updated_creds(&self) -> Option<BTreeMap<String, String>> {
        let changed = self.changed.lock().map(|g| *g).unwrap_or(false);
        changed.then(|| BTreeMap::from([("cookie".to_string(), self.current_cookie())]))
    }

    fn play_headers(&self) -> Vec<HeaderEntry> {
        vec![
            hdr("Cookie", &self.current_cookie()),
            hdr("User-Agent", self.profile.ua),
            hdr("Referer", self.profile.referer),
        ]
    }

    async fn request_json(
        &self,
        method: &str,
        url: &str,
        body: Option<Value>,
    ) -> Result<Value, PanError> {
        let bytes = body.map(|v| serde_json::to_vec(&v).unwrap_or_default());
        let mut headers = self.play_headers();
        headers.push(hdr("Accept", "application/json"));
        if bytes.is_some() {
            headers.push(hdr("Content-Type", "application/json"));
        }
        let (status, resp_headers, json) =
            http_json_request(self.ctx, method, url, headers, bytes, self.profile.pan).await?;
        self.apply_set_cookies(&resp_headers);
        check_api_error(self.profile.pan, status, &json)?;
        Ok(json)
    }

    fn apply_set_cookies(&self, resp_headers: &[HeaderEntry]) {
        let Ok(mut guard) = self.cookie.lock() else {
            return;
        };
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
            format!(
                "{}{path}?{}&{extra_query}",
                self.profile.base, self.profile.query
            )
        }
    }
}

pub(crate) async fn verify_with_profile(
    profile: &CloudProfile,
    ctx: &PanContext<'_>,
) -> Result<PanVerifyOutcome, PanError> {
    let session = CloudSession::new(profile, ctx)?;
    let url = session.url(
        "/member",
        "fetch_subscribe=true&_ch=home&fetch_identity=true",
    );
    let json = session.request_json("GET", &url, None).await?;
    let data = payload_obj(&json);
    Ok(PanVerifyOutcome {
        nickname: data
            .get("nickname")
            .and_then(Value::as_str)
            .map(str::to_string),
        updated_creds: session.updated_creds(),
    })
}

pub(crate) async fn list_share_with_profile(
    profile: &CloudProfile,
    ctx: &PanContext<'_>,
    share: &PanShareRef,
    dir_fid: Option<&str>,
) -> Result<PanShareListOutcome, PanError> {
    let session = CloudSession::new(profile, ctx)?;
    let stoken = fetch_stoken(&session, &share.share_id, share.pwd.as_deref()).await?;
    let (dir, page) = parse_page_cursor(dir_fid, "0")?;
    let (files, has_next) =
        fetch_share_detail(&session, &share.share_id, &stoken, dir, page).await?;
    let next_cursor = has_next.then(|| format!("page:{}:{dir}", page + 1));
    Ok(PanShareListOutcome {
        next_cursor,
        files,
        updated_creds: session.updated_creds(),
    })
}

pub(crate) async fn resolve_play_with_profile(
    profile: &CloudProfile,
    ctx: &PanContext<'_>,
    token: &PanEpisodeToken,
) -> Result<PanPlayResolved, PanError> {
    let session = CloudSession::new(profile, ctx)?;
    let target = resolve_token_target(&session, token).await?;
    let ops = CloudTempOps {
        session: &session,
        target: &target,
    };
    let saved_fid = prepare_temp_and_save(ctx, &ops).await?;
    let streams = collect_streams(&session, &saved_fid, &target.name).await?;
    Ok(PanPlayResolved {
        pan: profile.pan.into(),
        streams,
        updated_creds: session.updated_creds(),
    })
}

struct SaveTarget {
    share_id: String,
    fid: String,
    fid_token: String,
    pdir_fid: String,
    stoken: String,
    name: String,
}
struct CloudTempOps<'a> {
    session: &'a CloudSession<'a>,
    target: &'a SaveTarget,
}

#[async_trait::async_trait]
impl TempDirOps for CloudTempOps<'_> {
    async fn ensure_temp_dir(&self) -> Result<String, PanError> {
        let cookie_key = self.session.current_cookie();
        if let Some(cached) = cache::get_temp_dir(self.session.profile.pan, &cookie_key) {
            return Ok(cached);
        }
        let entries = list_drive_dir(self.session, "0").await?;
        let fid = if let Some(dir) = entries
            .into_iter()
            .find(|e| e.is_dir && e.name == TEMP_DIR_NAME)
        {
            dir.fid
        } else {
            let body = json!({ "pdir_fid": "0", "file_name": TEMP_DIR_NAME, "dir_path": "", "dir_init_lock": false });
            let resp = self
                .session
                .request_json("POST", &self.session.url("/file", ""), Some(body))
                .await?;
            resp.pointer("/data/fid")
                .or_else(|| resp.get("fid"))
                .and_then(Value::as_str)
                .map(str::to_string)
                .ok_or_else(|| net_err(self.session.profile.pan, "创建临时目录失败"))?
        };
        cache::put_temp_dir(self.session.profile.pan, &cookie_key, fid.clone());
        Ok(fid)
    }

    async fn save_to_dir(&self, dir_fid: &str) -> Result<String, PanError> {
        let url = self
            .session
            .url("/share/sharepage/save", &format!("__t={}", now_millis()));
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
        Err(net_err(self.session.profile.pan, "转存未返回新文件 fid"))
    }
}

async fn fetch_stoken(
    session: &CloudSession<'_>,
    share_id: &str,
    pwd: Option<&str>,
) -> Result<String, PanError> {
    let url = session.url("/share/sharepage/token", &format!("__t={}", now_millis()));
    let resp = session
        .request_json(
            "POST",
            &url,
            Some(json!({ "pwd_id": share_id, "passcode": pwd.unwrap_or("") })),
        )
        .await?;
    resp.pointer("/data/stoken")
        .or_else(|| resp.get("stoken"))
        .and_then(Value::as_str)
        .filter(|s| !s.is_empty())
        .map(str::to_string)
        .ok_or_else(|| share_err(session.profile.pan, "分享 stoken 缺失或提取码无效"))
}

async fn fetch_share_detail(
    session: &CloudSession<'_>,
    share_id: &str,
    stoken: &str,
    pdir: &str,
    page: u32,
) -> Result<(Vec<PanShareFile>, bool), PanError> {
    let q = format!(
        "pwd_id={}&stoken={}&pdir_fid={}&force=0&_page={page}&_size=200&_fetch_total=1&_sort=file_type:asc,file_name:asc",
        enc(share_id),
        enc(stoken),
        enc(pdir)
    );
    let resp = session
        .request_json("GET", &session.url("/share/sharepage/detail", &q), None)
        .await?;
    let list = payload_list(&resp);
    let has_next = parse_u64(resp.pointer("/metadata/_total"))
        .map_or(list.len() == 200, |total| total > u64::from(page) * 200);
    let files = list
        .iter()
        .filter_map(|item| {
            Some(PanShareFile {
                fid: item.get("fid").and_then(Value::as_str)?.into(),
                name: item.get("file_name").and_then(Value::as_str)?.into(),
                is_dir: item.get("dir").and_then(Value::as_bool).unwrap_or(false),
                size: parse_u64(item.get("size")).unwrap_or(0),
                fid_token: item
                    .get("share_fid_token")
                    .and_then(Value::as_str)
                    .map(str::to_string),
                pdir_fid: item
                    .get("pdir_fid")
                    .and_then(Value::as_str)
                    .map(str::to_string)
                    .or_else(|| Some(pdir.into())),
                extra: BTreeMap::from([("stoken".into(), stoken.into())]),
            })
        })
        .collect();
    Ok((files, has_next))
}

async fn resolve_token_target(
    session: &CloudSession<'_>,
    token: &PanEpisodeToken,
) -> Result<SaveTarget, PanError> {
    let pan = session.profile.pan;
    let non_empty = |v: &Option<String>| v.clone().filter(|s| !s.is_empty());
    let (mut fid, mut fid_token, mut pdir_fid) = (
        non_empty(&token.fid),
        non_empty(&token.fid_token),
        non_empty(&token.pdir_fid),
    );
    let mut name = non_empty(&token.name);
    let mut stoken = token.extra.get("stoken").cloned().filter(|s| !s.is_empty());
    if fid.is_none() || fid_token.is_none() {
        let stok = match stoken.take() {
            Some(s) => s,
            None => fetch_stoken(session, &token.share_id, token.pwd.as_deref()).await?,
        };
        let dir = pdir_fid.as_deref().unwrap_or("0");
        let (files, _) = fetch_share_detail(session, &token.share_id, &stok, dir, 1).await?;
        let picked = files
            .iter()
            .filter(|file| !file.is_dir)
            .find(|file| fid.as_ref() == Some(&file.fid))
            .ok_or_else(|| share_err(pan, "分享目录内未找到可播放文件"))?;
        (fid, fid_token, pdir_fid, name, stoken) = (
            Some(picked.fid.clone()),
            picked.fid_token.clone(),
            picked.pdir_fid.clone(),
            Some(picked.name.clone()),
            Some(stok),
        );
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
    })
}

async fn list_drive_dir(
    session: &CloudSession<'_>,
    dir_fid: &str,
) -> Result<Vec<TempEntry>, PanError> {
    let mut out = Vec::new();
    for page in 1..=5 {
        let q = format!(
            "pdir_fid={}&_page={page}&_size=100&_fetch_total=1&_fetch_sub_dirs=0",
            enc(dir_fid)
        );
        let resp = session
            .request_json("GET", &session.url("/file/sort", &q), None)
            .await?;
        let batch = payload_list(&resp);
        if batch.is_empty() {
            break;
        }
        for item in batch {
            if let (Some(fid), Some(name)) = (
                item.get("fid").and_then(Value::as_str),
                item.get("file_name").and_then(Value::as_str),
            ) {
                out.push(TempEntry {
                    fid: fid.into(),
                    name: name.into(),
                    is_dir: item.get("dir").and_then(Value::as_bool).unwrap_or(false),
                });
            }
        }
        if batch.len() < 100 {
            break;
        }
    }
    Ok(out)
}

async fn poll_task(
    session: &CloudSession<'_>,
    task_id: &str,
    max_polls: usize,
) -> Result<Value, PanError> {
    for retry_index in 0..max_polls {
        if retry_index > 0 {
            tokio::time::sleep(TASK_POLL_DELAY).await;
        }
        let url = session.url(
            "/task",
            &format!("task_id={}&retry_index={retry_index}", enc(task_id)),
        );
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

include!("quark_wire.rs");
