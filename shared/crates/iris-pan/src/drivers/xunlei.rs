use std::collections::BTreeMap;
use std::time::Duration;

use iris_model::{PanCapability, PanVerifyResult};
use serde_json::{Value, json};

use crate::cache;
use crate::cleanup::{TempDirOps, TempEntry, prepare_temp_and_save};
use crate::detect::is_video_filename;
use crate::driver::{
    PanContext, PanDriver, PanEpisodeToken, PanError, PanPlayResolved, PanResolvedStream,
    PanShareFile, PanShareListOutcome, PanShareRef, PanVerifyOutcome, TEMP_DIR_NAME, cred_str,
};
use crate::drivers::xunlei_auth::{
    DOWNLOAD_UA, DRIVE_BASE, PAN_ID, XunleiAuth, hdr, val_str,
};
use crate::drivers::{capability, field};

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
                field("username", "账号 / 手机号", "text", false, "推荐填写迅雷账号或手机号与密码自动登录"),
                field("password", "密码", "password", false, ""),
                field("refresh_token", "Refresh Token", "password", false, "可选，触发风控验证时改用 refresh_token"),
                field("cookie", "Cookie", "password", false, "可选备用凭证"),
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
        let cred_key = cred_str(ctx.creds, &["refresh_token", "access_token", "token", "username", "cookie"]).unwrap_or("");
        let ops = XunleiTempOps {
            auth: &auth, cred_key, share_id: &resolved.share_id, pwd: resolved.pwd.as_deref().unwrap_or(""),
            file_fid: &file_fid, file_name: &file_name,
        };
        let saved_fid = prepare_temp_and_save(&ops, &file_name, resolved.size).await?;
        let streams = build_streams(&auth, &saved_fid).await?;
        Ok(PanPlayResolved { pan: PAN_ID.into(), streams, updated_creds: auth.updated_creds().await })
    }
}

struct XunleiTempOps<'a> {
    auth: &'a XunleiAuth<'a>,
    cred_key: &'a str,
    share_id: &'a str,
    pwd: &'a str,
    file_fid: &'a str,
    file_name: &'a str,
}

#[async_trait::async_trait]
impl TempDirOps for XunleiTempOps<'_> {
    async fn ensure_temp_dir(&self) -> Result<String, PanError> {
        if let Some(cached) = cache::get_temp_dir(PAN_ID, self.cred_key) {
            return Ok(cached);
        }
        let url = format!("{DRIVE_BASE}/files?parent_id=&limit=100&filters=%7B%22trashed%22%3A%7B%22eq%22%3Afalse%7D%7D");
        let json = self.auth.request("GET", &url, None, "列出根目录失败").await?;
        let fid = if let Some(found) = json
            .get("files")
            .and_then(Value::as_array)
            .and_then(|files| {
                files.iter().find_map(|f| {
                    (val_str(f.get("kind")) == Some("drive#folder")
                        && val_str(f.get("name")) == Some(TEMP_DIR_NAME))
                    .then(|| val_str(f.get("id")).map(str::to_string))
                    .flatten()
                })
            })
        {
            found
        } else {
            let body = serde_json::to_vec(&json!({ "kind": "drive#folder", "name": TEMP_DIR_NAME, "parent_id": "" })).unwrap_or_default();
            let created = self.auth.request("POST", &format!("{DRIVE_BASE}/files"), Some(body), "创建临时目录失败").await?;
            val_str(created.pointer("/file/id")).or_else(|| val_str(created.get("id"))).map(str::to_string)
                .ok_or_else(|| share_err("创建迅雷临时目录未返回 id"))?
        };
        cache::put_temp_dir(PAN_ID, self.cred_key, fid.clone());
        Ok(fid)
    }

    fn invalidate_temp_dir(&self) {
        cache::invalidate_temp_dir(PAN_ID, self.cred_key);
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
    for idx in 0..15 {
        if auth.ctx.cancel.is_cancelled() { return Err(PanError::Cancelled); }
        let task = auth.request("GET", &url, None, "查询转存任务失败").await?;
        let fid = val_str(task.pointer("/result/files/0/id"))
            .or_else(|| val_str(task.pointer("/params/target_file_id")))
            .or_else(|| val_str(task.get("file_id")));
        if let Some(id) = fid { return Ok(Some(id.to_string())); }
        let phase = val_str(task.get("phase")).unwrap_or("");
        if phase == "PHASE_TYPE_ERROR" { return Err(share_err("迅雷转存任务失败")); }
        if phase == "PHASE_TYPE_COMPLETE" { return Ok(None); }
        if idx < 14 { tokio::time::sleep(Duration::from_millis(120)).await; }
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
    let url = format!("{DRIVE_BASE}/files/{}?_magic=2021&thumbnail_size=SIZE_LARGE&with=url", encode_param(saved_fid));
    let file = auth.request("GET", &url, None, "获取播放直链失败").await?;
    let mut dl_headers = auth.headers(false).await;
    dl_headers.retain(|h| !h.name.eq_ignore_ascii_case("user-agent"));
    dl_headers.push(hdr("User-Agent", DOWNLOAD_UA));
    let media_headers = auth.headers(false).await;
    let mut streams = Vec::new();
    if let Some(raw_url) = val_str(file.get("web_content_link")) {
        streams.push(PanResolvedStream {
            quality: "original".into(), label: "原画".into(), url: raw_url.into(),
            headers: dl_headers, format: None, adaptive: false, needs_proxy: true, ttl_seconds: STREAM_TTL_SECS,
        });
    }
    if let Some(medias) = file.get("medias").and_then(Value::as_array) {
        for media in medias {
            let Some(murl) = val_str(media.pointer("/link/url")) else { continue };
            if streams.iter().any(|s| s.url == murl) { continue; }
            let (quality, label) = map_media_quality(media);
            let is_hls = murl.contains(".m3u8");
            streams.push(PanResolvedStream {
                quality, label, url: murl.into(), headers: media_headers.clone(),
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

fn encode_param(val: &str) -> String { url::form_urlencoded::byte_serialize(val.as_bytes()).collect() }
fn val_u64(val: &Value) -> Option<u64> { val.as_u64().or_else(|| val.as_str().and_then(|s| s.trim().parse().ok())) }
fn share_err(message: &str) -> PanError { PanError::ShareInvalid { pan: PAN_ID.into(), message: message.into() } }

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::VecDeque;
    use iris_model::{HeaderEntry, IrisError};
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
    async fn verify_password_login_and_captcha_retry() {
        let creds = BTreeMap::from([
            ("username".into(), "13800138000".into()),
            ("password".into(), "secret".into()),
        ]);
        let http = MockHttp::new(vec![
            ("xluser.core.login/v3/login", 200, r#"{"sessionID":"sid_1","nickName":"雷友","userID":"u99"}"#),
            ("shield/captcha/init", 200, r#"{"captcha_token":"cap_1"}"#),
            ("auth/signin/token", 200, r#"{"access_token":"at_pw","refresh_token":"rt_pw","sub":"u99"}"#),
            ("drive/v1/about", 200, r#"{"error_code":9,"error":"captcha_invalid"}"#),
            ("shield/captcha/init", 200, r#"{"captcha_token":"cap_2"}"#),
            ("drive/v1/about", 200, r#"{"quota":{"usage":"50","limit":"1000"}}"#),
        ]);
        let out = XunleiDriver.verify(&ctx(&http, &creds)).await.unwrap();
        assert_eq!(out.result.nickname.as_deref(), Some("雷友"));
        assert_eq!(out.result.used_bytes, Some(50));
        let updated = out.updated_creds.unwrap();
        assert_eq!(updated.get("access_token").map(String::as_str), Some("at_pw"));
        assert_eq!(updated.get("refresh_token").map(String::as_str), Some("rt_pw"));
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
