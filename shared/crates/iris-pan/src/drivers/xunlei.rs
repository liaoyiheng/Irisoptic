use std::collections::BTreeMap;
use std::time::Duration;

use iris_model::{HeaderEntry, PanCapability, PanVerifyResult};
use serde_json::{Value, json};
use tokio::sync::Mutex;

use crate::cleanup::{TempDirOps, TempEntry, prepare_temp_and_save};
use crate::detect::is_video_filename;
use crate::driver::{
    PanContext, PanDriver, PanEpisodeToken, PanError, PanPlayResolved, PanResolvedStream,
    PanShareFile, PanShareListOutcome, PanShareRef, PanVerifyOutcome, TEMP_DIR_NAME, cred_str,
    http_json_request,
};
use crate::drivers::{capability, field};

const PAN_ID: &str = "xunlei";
const DRIVE_BASE: &str = "https://api-pan.xunlei.com/drive/v1";
const AUTH_URL: &str = "https://xluser-ssl.xunlei.com/v1/auth/token";
const CLIENT_ID: &str = "Xqp0kJBXWhwaTPx6";
const REFERER: &str = "https://pan.xunlei.com/";
const CHROME_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
const STREAM_TTL_SECS: u64 = 1800;

/// Native driver for Xunlei Cloud Drive (`pan.xunlei.com`).
pub struct XunleiDriver;

#[async_trait::async_trait]
impl PanDriver for XunleiDriver {
    fn id(&self) -> &'static str { PAN_ID }
    fn display_name(&self) -> &'static str { "迅雷云盘" }

    fn capability(&self) -> PanCapability {
        capability(
            self.id(),
            self.display_name(),
            vec![
                field("refresh_token", "Refresh Token", "password", false, "填写迅雷云盘 refresh_token 或在下方填 Cookie"),
                field("cookie", "Cookie", "password", false, ""),
            ],
        )
    }

    async fn verify(&self, ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError> {
        let auth = XunleiAuth::init(ctx).await?;
        let about = auth.request("GET", &format!("{DRIVE_BASE}/about"), None, "校验账号失败").await?;
        let nickname = auth.nickname().await.or_else(|| {
            val_str(about.pointer("/user/name"))
                .or_else(|| val_str(about.get("nickname")))
                .or_else(|| val_str(about.get("name")))
                .map(str::to_string)
        });
        let quota = about.get("quota");
        Ok(PanVerifyOutcome {
            result: PanVerifyResult {
                valid: true,
                nickname,
                is_vip: None,
                vip_expire_at: None,
                used_bytes: quota.and_then(|q| q.get("usage")).and_then(val_u64),
                total_bytes: quota.and_then(|q| q.get("limit")).and_then(val_u64),
                error_code: None,
                message: None,
            },
            updated_creds: auth.updated_creds().await,
        })
    }

    async fn list_share(&self, ctx: &PanContext<'_>, share: &PanShareRef, dir_fid: Option<&str>) -> Result<PanShareListOutcome, PanError> {
        let auth = XunleiAuth::init(ctx).await?;
        let files = fetch_share_files(&auth, share, dir_fid).await?;
        Ok(PanShareListOutcome { files, updated_creds: auth.updated_creds().await })
    }

    async fn resolve_play(&self, ctx: &PanContext<'_>, token: &PanEpisodeToken) -> Result<PanPlayResolved, PanError> {
        let auth = XunleiAuth::init(ctx).await?;
        let resolved = resolve_token_target(&auth, token).await?;
        let file_fid = resolved.fid.clone().ok_or_else(|| share_err("缺少迅雷文件 id"))?;
        let file_name = resolved.name.clone().unwrap_or_else(|| "video.mp4".to_string());
        let ops = XunleiTempOps {
            auth: &auth, share_id: &resolved.share_id, pwd: resolved.pwd.as_deref().unwrap_or(""),
            file_fid: &file_fid, file_name: &file_name,
        };
        let saved_fid = prepare_temp_and_save(&ops, &file_name, resolved.size).await?;
        let streams = build_streams(&auth, &saved_fid).await?;
        Ok(PanPlayResolved { pan: PAN_ID.into(), streams, updated_creds: auth.updated_creds().await })
    }
}

struct AuthInner {
    access_token: Option<String>,
    refresh_token: Option<String>,
    cookie: Option<String>,
    nickname: Option<String>,
    refreshed: bool,
}

struct XunleiAuth<'a> {
    ctx: &'a PanContext<'a>,
    inner: Mutex<AuthInner>,
}

impl<'a> XunleiAuth<'a> {
    async fn init(ctx: &'a PanContext<'a>) -> Result<Self, PanError> {
        let refresh_token = cred_str(ctx.creds, &["refresh_token"]).map(str::to_string);
        let access_token = cred_str(ctx.creds, &["access_token", "token"]).map(str::to_string);
        let cookie = cred_str(ctx.creds, &["cookie"]).map(str::to_string);
        if refresh_token.is_none() && access_token.is_none() && cookie.is_none() {
            return Err(PanError::AuthRequired {
                pan: PAN_ID.into(), message: "请先配置迅雷云盘 refresh_token 或 Cookie".into(),
            });
        }
        let need_refresh = access_token.is_none() && cookie.is_none() && refresh_token.is_some();
        let auth = Self {
            ctx,
            inner: Mutex::new(AuthInner { access_token, refresh_token, cookie, nickname: None, refreshed: false }),
        };
        if need_refresh {
            auth.refresh_token_once().await?;
        }
        Ok(auth)
    }

    async fn headers(&self, json_body: bool) -> Vec<HeaderEntry> {
        let g = self.inner.lock().await;
        let mut h = vec![hdr("User-Agent", CHROME_UA), hdr("Referer", REFERER), hdr("Accept", "application/json")];
        if let Some(tok) = g.access_token.as_deref() {
            h.push(hdr("Authorization", &format!("Bearer {tok}")));
        }
        if let Some(ck) = g.cookie.as_deref() {
            h.push(hdr("Cookie", ck));
        }
        if json_body {
            h.push(hdr("Content-Type", "application/json"));
        }
        h
    }

    async fn request(&self, method: &str, url: &str, body: Option<Vec<u8>>, context: &str) -> Result<Value, PanError> {
        let has_body = body.is_some();
        let (status, _, json) = http_json_request(self.ctx, method, url, self.headers(has_body).await, body.clone(), PAN_ID).await?;
        match check_xunlei_resp(status, &json, context) {
            Ok(()) => Ok(json),
            Err(err @ PanError::AuthExpired { .. }) => {
                let can_refresh = {
                    let g = self.inner.lock().await;
                    !g.refreshed && g.refresh_token.is_some()
                };
                if !can_refresh { return Err(err); }
                self.refresh_token_once().await?;
                let (s2, _, j2) = http_json_request(self.ctx, method, url, self.headers(has_body).await, body, PAN_ID).await?;
                check_xunlei_resp(s2, &j2, context)?;
                Ok(j2)
            }
            Err(err) => Err(err),
        }
    }

    async fn refresh_token_once(&self) -> Result<(), PanError> {
        let rt = self.inner.lock().await.refresh_token.clone().ok_or_else(|| PanError::AuthExpired {
            pan: PAN_ID.into(), message: "迅雷云盘登录已过期".into(),
        })?;
        let payload = serde_json::to_vec(&json!({
            "grant_type": "refresh_token", "refresh_token": rt, "client_id": CLIENT_ID,
        })).unwrap_or_default();
        let headers = vec![hdr("User-Agent", CHROME_UA), hdr("Content-Type", "application/json")];
        let (status, _, resp) = http_json_request(self.ctx, "POST", AUTH_URL, headers, Some(payload), PAN_ID).await?;
        if matches!(status, 400 | 401 | 403) {
            return Err(PanError::AuthExpired { pan: PAN_ID.into(), message: format!("迅雷刷新令牌失败 (HTTP {status})") });
        }
        check_xunlei_resp(status, &resp, "迅雷刷新令牌失败")?;

        let new_at = val_str(resp.get("access_token")).ok_or_else(|| PanError::AuthExpired {
            pan: PAN_ID.into(), message: "迅雷刷新令牌未返回 access_token".into(),
        })?.to_string();
        let new_rt = val_str(resp.get("refresh_token")).map(str::to_string);
        let nick = val_str(resp.get("user_name")).or_else(|| val_str(resp.get("nickname")))
            .or_else(|| val_str(resp.get("name"))).map(str::to_string);

        let mut g = self.inner.lock().await;
        g.access_token = Some(new_at);
        if let Some(rt_next) = new_rt { g.refresh_token = Some(rt_next); }
        if nick.is_some() { g.nickname = nick; }
        g.refreshed = true;
        Ok(())
    }

    async fn nickname(&self) -> Option<String> { self.inner.lock().await.nickname.clone() }

    async fn updated_creds(&self) -> Option<BTreeMap<String, String>> {
        let g = self.inner.lock().await;
        if !g.refreshed { return None; }
        let mut next = self.ctx.creds.clone();
        if let Some(at) = &g.access_token { next.insert("access_token".into(), at.clone()); }
        if let Some(rt) = &g.refresh_token { next.insert("refresh_token".into(), rt.clone()); }
        Some(next)
    }
}

struct XunleiTempOps<'a> {
    auth: &'a XunleiAuth<'a>,
    share_id: &'a str,
    pwd: &'a str,
    file_fid: &'a str,
    file_name: &'a str,
}

#[async_trait::async_trait]
impl TempDirOps for XunleiTempOps<'_> {
    async fn ensure_temp_dir(&self) -> Result<String, PanError> {
        let url = format!("{DRIVE_BASE}/files?parent_id=&limit=100&filters=%7B%22trashed%22%3A%7B%22eq%22%3Afalse%7D%7D");
        let json = self.auth.request("GET", &url, None, "列出根目录失败").await?;
        if let Some(files) = json.get("files").and_then(Value::as_array) {
            for f in files {
                if val_str(f.get("kind")) == Some("drive#folder")
                    && val_str(f.get("name")) == Some(TEMP_DIR_NAME)
                    && let Some(id) = val_str(f.get("id"))
                {
                    return Ok(id.to_string());
                }
            }
        }
        let body = serde_json::to_vec(&json!({ "kind": "drive#folder", "name": TEMP_DIR_NAME, "parent_id": "" })).unwrap_or_default();
        let created = self.auth.request("POST", &format!("{DRIVE_BASE}/files"), Some(body), "创建临时目录失败").await?;
        val_str(created.pointer("/file/id")).or_else(|| val_str(created.get("id"))).map(str::to_string)
            .ok_or_else(|| share_err("创建迅雷临时目录未返回 id"))
    }

    async fn list_temp_dir(&self, dir_fid: &str) -> Result<Vec<TempEntry>, PanError> {
        let url = format!("{DRIVE_BASE}/files?parent_id={}&limit=100", encode_param(dir_fid));
        let json = self.auth.request("GET", &url, None, "列出临时目录失败").await?;
        let items = json.get("files").and_then(Value::as_array).cloned().unwrap_or_default();
        Ok(items.iter().filter_map(|f| {
            let fid = val_str(f.get("id"))?.to_string();
            let name = val_str(f.get("name")).unwrap_or("").to_string();
            let is_dir = val_str(f.get("kind")) == Some("drive#folder");
            Some(TempEntry { fid, name, size: f.get("size").and_then(val_u64).unwrap_or(0), is_dir })
        }).collect())
    }

    async fn delete_entries(&self, fids: &[String], _permanent: bool) -> Result<(), PanError> {
        if fids.is_empty() { return Ok(()); }
        let body = serde_json::to_vec(&json!({ "ids": fids })).unwrap_or_default();
        self.auth.request("POST", &format!("{DRIVE_BASE}/files:batchDelete"), Some(body), "清理临时文件失败").await?;
        Ok(())
    }

    async fn save_to_dir(&self, dir_fid: &str) -> Result<String, PanError> {
        let body = serde_json::to_vec(&json!({
            "share_id": self.share_id, "pass_code": self.pwd, "ancestor_ids": [],
            "file_ids": [self.file_fid], "specify_parent_id": true, "parent_id": dir_fid,
        })).unwrap_or_default();
        let resp = self.auth.request("POST", &format!("{DRIVE_BASE}/share/restore"), Some(body), "转存文件失败").await?;
        if let Some(task_id) = val_str(resp.get("restore_task_id"))
            && let Some(fid) = poll_restore_task(self.auth, task_id).await?
        {
            return Ok(fid);
        }
        let entries = self.list_temp_dir(dir_fid).await?;
        entries.iter().find(|e| !e.is_dir && e.name == self.file_name)
            .or_else(|| entries.iter().find(|e| !e.is_dir))
            .map(|e| e.fid.clone())
            .ok_or_else(|| share_err("转存成功但未找到目标文件"))
    }
}

async fn poll_restore_task(auth: &XunleiAuth<'_>, task_id: &str) -> Result<Option<String>, PanError> {
    let url = format!("{DRIVE_BASE}/tasks/{}", encode_param(task_id));
    for idx in 0..10 {
        if auth.ctx.cancel.is_cancelled() { return Err(PanError::Cancelled); }
        let task = auth.request("GET", &url, None, "查询转存任务失败").await?;
        let fid = val_str(task.pointer("/result/files/0/id"))
            .or_else(|| val_str(task.pointer("/params/target_file_id")))
            .or_else(|| val_str(task.get("file_id")));
        if let Some(id) = fid { return Ok(Some(id.to_string())); }
        let phase = val_str(task.get("phase")).unwrap_or("");
        if phase == "PHASE_TYPE_ERROR" { return Err(share_err("迅雷转存任务失败")); }
        if phase == "PHASE_TYPE_COMPLETE" { return Ok(None); }
        if idx < 9 { tokio::time::sleep(Duration::from_millis(200)).await; }
    }
    Ok(None)
}

async fn fetch_share_files(auth: &XunleiAuth<'_>, share: &PanShareRef, dir_fid: Option<&str>) -> Result<Vec<PanShareFile>, PanError> {
    let url = format!(
        "{DRIVE_BASE}/share?share_id={}&pass_code={}&parent_id={}&limit=100",
        encode_param(&share.share_id), encode_param(share.pwd.as_deref().unwrap_or("")), encode_param(dir_fid.unwrap_or(""))
    );
    let json = auth.request("GET", &url, None, "获取分享列表失败").await?;
    let root_status = val_str(json.get("restore_status")).map(str::to_string);
    let items = json.get("files").and_then(Value::as_array).cloned().unwrap_or_default();
    Ok(items.iter().filter_map(|item| {
        let fid = val_str(item.get("id"))?.to_string();
        let name = val_str(item.get("name"))?.to_string();
        let is_dir = val_str(item.get("kind")) == Some("drive#folder");
        let mut extra = BTreeMap::new();
        if let Some(st) = val_str(item.get("restore_status")).map(str::to_string).or_else(|| root_status.clone()) {
            extra.insert("restore_status".into(), st);
        }
        Some(PanShareFile {
            fid, name, is_dir, size: item.get("size").and_then(val_u64).unwrap_or(0),
            fid_token: None, pdir_fid: dir_fid.map(str::to_string), extra,
        })
    }).collect())
}

async fn resolve_token_target(auth: &XunleiAuth<'_>, token: &PanEpisodeToken) -> Result<PanEpisodeToken, PanError> {
    if token.fid.as_deref().is_some_and(|s| !s.is_empty()) { return Ok(token.clone()); }
    let share = PanShareRef { pan: PAN_ID.into(), share_id: token.share_id.clone(), pwd: token.pwd.clone(), raw_url: String::new() };
    let files = fetch_share_files(auth, &share, None).await?;
    let file = files.iter().find(|f| !f.is_dir && is_video_filename(&f.name)).cloned()
        .or_else(|| files.into_iter().find(|f| !f.is_dir))
        .ok_or_else(|| share_err("分享中未找到可播放视频文件"))?;
    let mut next = token.clone();
    next.fid = Some(file.fid);
    next.name = Some(file.name);
    next.size = file.size;
    next.extra = file.extra;
    Ok(next)
}

async fn build_streams(auth: &XunleiAuth<'_>, saved_fid: &str) -> Result<Vec<PanResolvedStream>, PanError> {
    let url = format!("{DRIVE_BASE}/files/{}", encode_param(saved_fid));
    let file = auth.request("GET", &url, None, "获取播放直链失败").await?;
    let headers = auth.headers(false).await;
    let mut streams = Vec::new();
    if let Some(raw_url) = val_str(file.get("web_content_link")) {
        streams.push(PanResolvedStream {
            quality: "original".into(), label: "原画".into(), url: raw_url.into(),
            headers: headers.clone(), format: None, adaptive: false, needs_proxy: true, ttl_seconds: STREAM_TTL_SECS,
        });
    }
    if let Some(medias) = file.get("medias").and_then(Value::as_array) {
        for media in medias {
            let Some(murl) = val_str(media.pointer("/link/url")) else { continue };
            if streams.iter().any(|s| s.url == murl) { continue; }
            let (quality, label) = map_media_quality(media);
            let is_hls = murl.contains(".m3u8");
            streams.push(PanResolvedStream {
                quality, label, url: murl.into(), headers: headers.clone(),
                format: if is_hls { Some("hls".into()) } else { None },
                adaptive: is_hls, needs_proxy: true, ttl_seconds: STREAM_TTL_SECS,
            });
        }
    }
    if streams.is_empty() { return Err(share_err("未获取到迅雷云盘可播放流")); }
    Ok(streams)
}

fn map_media_quality(media: &Value) -> (String, String) {
    let hint = val_str(media.get("resolution")).or_else(|| val_str(media.get("media_name"))).unwrap_or("").to_ascii_lowercase();
    let height = media.pointer("/video/height").and_then(val_u64).unwrap_or(0);
    if hint.contains("4k") || hint.contains("2160") || height >= 2000 { ("4k".into(), "4K".into()) }
    else if hint.contains("1080") || hint.contains("fhd") || hint.contains("超清") || height >= 1000 { ("1080p".into(), "超清 1080P".into()) }
    else if hint.contains("720") || hint.contains("hd") || hint.contains("高清") || height >= 700 { ("720p".into(), "高清 720P".into()) }
    else if hint.contains("480") || hint.contains("sd") || hint.contains("流畅") { ("480p".into(), "流畅 480P".into()) }
    else { ("360p".into(), "360P".into()) }
}

fn check_xunlei_resp(status: u16, json: &Value, context: &str) -> Result<(), PanError> {
    if status == 401 || status == 403 {
        return Err(PanError::AuthExpired { pan: PAN_ID.into(), message: format!("迅雷云盘登录已失效 (HTTP {status})") });
    }
    let err_code = json.get("error_code")
        .and_then(|v| v.as_str().map(str::to_string).or_else(|| v.as_i64().map(|n| n.to_string())))
        .unwrap_or_default();
    let err_text = val_str(json.get("error")).or_else(|| val_str(json.get("error_description")))
        .or_else(|| val_str(json.get("message"))).unwrap_or("");
    let code_lc = err_code.to_ascii_lowercase();
    let msg_lc = err_text.to_ascii_lowercase();

    if matches!(code_lc.as_str(), "16" | "4122" | "unauthenticated") || msg_lc == "unauthenticated" {
        return Err(PanError::AuthExpired { pan: PAN_ID.into(), message: "迅雷云盘登录已过期，请重新登录".into() });
    }
    if code_lc == "10" || msg_lc.contains("quota") || msg_lc.contains("space") || msg_lc.contains("storage")
        || err_text.contains("空间") || err_text.contains("容量")
    {
        return Err(PanError::QuotaFull { pan: PAN_ID.into(), message: "迅雷云盘存储空间不足".into() });
    }
    if !(200..300).contains(&status) || (!err_code.is_empty() && err_code != "0") || !err_text.is_empty() {
        return Err(share_err(&format!("{context} (HTTP {status})")));
    }
    Ok(())
}

fn hdr(name: &str, value: &str) -> HeaderEntry { HeaderEntry { name: name.into(), value: value.into() } }
fn encode_param(val: &str) -> String { url::form_urlencoded::byte_serialize(val.as_bytes()).collect() }
fn val_str(val: Option<&Value>) -> Option<&str> { val.and_then(Value::as_str).map(str::trim).filter(|s| !s.is_empty()) }
fn val_u64(val: &Value) -> Option<u64> { val.as_u64().or_else(|| val.as_str().and_then(|s| s.trim().parse().ok())) }
fn share_err(message: &str) -> PanError { PanError::ShareInvalid { pan: PAN_ID.into(), message: message.into() } }

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::VecDeque;
    use iris_model::IrisError;
    use iris_net::{BoxFuture, HttpFetcher, HttpRequest, HttpResponse};
    use tokio_util::sync::CancellationToken;

    struct MockHttp(std::sync::Mutex<VecDeque<(String, u16, String)>>);
    impl MockHttp {
        fn new(items: Vec<(&str, u16, &str)>) -> Self {
            Self(std::sync::Mutex::new(items.into_iter().map(|(p, s, b)| (p.into(), s, b.into())).collect()))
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
    async fn verify_refreshes_token_and_maps_auth_expired() {
        let creds = BTreeMap::from([("refresh_token".into(), "rt_old".into())]);
        let http = MockHttp::new(vec![
            ("auth/token", 200, r#"{"access_token":"at_new","refresh_token":"rt_new","nickname":"XUser"}"#),
            ("drive/v1/about", 200, r#"{"quota":{"usage":"100","limit":"5000"}}"#),
        ]);
        let out = XunleiDriver.verify(&ctx(&http, &creds)).await.unwrap();
        assert_eq!(out.result.nickname.as_deref(), Some("XUser"));
        assert_eq!(out.result.used_bytes, Some(100));
        let updated = out.updated_creds.unwrap();
        assert_eq!(updated.get("access_token").map(String::as_str), Some("at_new"));
        assert_eq!(updated.get("refresh_token").map(String::as_str), Some("rt_new"));

        let at_creds = BTreeMap::from([("access_token".into(), "bad".into())]);
        let expired = MockHttp::new(vec![("drive/v1/about", 200, r#"{"error_code":4122,"error":"unauthenticated"}"#)]);
        assert!(matches!(XunleiDriver.verify(&ctx(&expired, &at_creds)).await, Err(PanError::AuthExpired { .. })));
    }

    #[tokio::test]
    async fn list_share_parses_folders_and_files() {
        let creds = BTreeMap::from([("access_token".into(), "at_1".into())]);
        let http = MockHttp::new(vec![("drive/v1/share?share_id=xl1&pass_code=1234", 200, r#"{"files":[{"id":"d1","name":"Season1","kind":"drive#folder","size":"0"},{"id":"f1","name":"E01.mp4","kind":"drive#file","size":"2048","restore_status":"OK"}]}"#)]);
        let share = PanShareRef { pan: "xunlei".into(), share_id: "xl1".into(), pwd: Some("1234".into()), raw_url: String::new() };
        let out = XunleiDriver.list_share(&ctx(&http, &creds), &share, None).await.unwrap();
        assert!(out.files[0].is_dir);
        assert_eq!(out.files[1].fid, "f1");
        assert_eq!(out.files[1].size, 2048);
    }

    #[tokio::test]
    async fn resolve_play_cleans_temp_retries_quota_and_returns_streams() {
        let creds = BTreeMap::from([("access_token".into(), "at_1".into())]);
        let http = MockHttp::new(vec![
            ("parent_id=&limit=100", 200, r#"{"files":[{"id":"dir_temp","name":"IrisopticTemp","kind":"drive#folder"}]}"#),
            ("parent_id=dir_temp", 200, r#"{"files":[{"id":"old_f","name":"old.mp4","kind":"drive#file","size":"10"}]}"#),
            ("files:batchDelete", 200, r#"{}"#),
            ("share/restore", 200, r#"{"error_code":10,"error":"insufficient quota"}"#),
            ("parent_id=dir_temp", 200, r#"{"files":[]}"#),
            ("share/restore", 200, r#"{"restore_task_id":"task_1"}"#),
            ("tasks/task_1", 200, r#"{"phase":"PHASE_TYPE_COMPLETE","result":{"files":[{"id":"saved_1"}]}}"#),
            ("files/saved_1", 200, r#"{"web_content_link":"https://dl.xunlei.com/raw.mp4","medias":[{"media_name":"超清 1080P","resolution":"1080P","link":{"url":"https://dl.xunlei.com/1080.m3u8"}}]}"#),
        ]);
        let token = PanEpisodeToken {
            pan: "xunlei".into(), share_id: "xl1".into(), pwd: Some("1234".into()),
            fid: Some("f1".into()), name: Some("E01.mp4".into()), size: 2048,
            fid_token: None, pdir_fid: None, extra: BTreeMap::new(),
        };
        let resolved = XunleiDriver.resolve_play(&ctx(&http, &creds), &token).await.unwrap();
        assert_eq!(resolved.streams.len(), 2);
        assert_eq!(resolved.streams[0].quality, "original");
        assert_eq!(resolved.streams[1].quality, "1080p");
        assert_eq!(resolved.streams[1].format.as_deref(), Some("hls"));
    }
}
