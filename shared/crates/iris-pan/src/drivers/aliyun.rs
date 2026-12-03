use std::collections::{BTreeMap, HashSet};

use iris_model::{HeaderEntry, PanCapability, PanVerifyResult};
use serde_json::{Value, json};

use crate::cache::{self, CachedAliyunAuth};
use crate::cleanup::{TempDirOps, TempEntry, prepare_temp_and_save};
use crate::detect::is_video_filename;
use crate::driver::{
    PanContext, PanDriver, PanEpisodeToken, PanError, PanPlayResolved, PanResolvedStream,
    PanShareFile, PanShareListOutcome, PanShareRef, PanVerifyOutcome, TEMP_DIR_NAME, cred_str,
    http_json_request,
};
use crate::drivers::{capability, field};

const ALIYUN_TOKEN_URL: &str = "https://auth.alipan.com/v2/account/token";
const ALIYUN_API: &str = "https://api.alipan.com";
const ALIYUN_REFERER: &str = "https://www.alipan.com/";
const ALIYUN_SHARE_CANARY: &str = "client=web,app=share,version=v2.3.1";
const CHROME_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
const STREAM_TTL_SECS: u64 = 14400;

/// Native driver for Aliyun Drive (`alipan.com` / `aliyundrive.com`).
pub struct AliyunDriver;

#[async_trait::async_trait]
impl PanDriver for AliyunDriver {
    fn id(&self) -> &'static str { "aliyun" }
    fn display_name(&self) -> &'static str { "阿里云盘" }

    fn capability(&self) -> PanCapability {
        capability(
            self.id(),
            self.display_name(),
            vec![field("refresh_token", "Refresh Token", "password", true, "支持扫码自动获取，或粘贴阿里云盘 Web refresh_token")],
        )
    }

    async fn verify(&self, ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError> {
        let auth = refresh_access_token(ctx).await?;
        let space = post_authed_api(ctx, auth.access_token.as_deref(), "/adrive/v1/user/getSpaceInfo", json!({}), None).await;
        let (used_bytes, total_bytes) = match space {
            Ok(ref v) => (
                parse_u64(v.pointer("/personal_space_info/used_size").or_else(|| v.get("used_size"))),
                parse_u64(v.pointer("/personal_space_info/total_size").or_else(|| v.get("total_size"))),
            ),
            Err(_) => (None, None),
        };
        Ok(PanVerifyOutcome {
            result: PanVerifyResult {
                valid: true, nickname: auth.nickname, is_vip: None, vip_expire_at: None,
                used_bytes, total_bytes, error_code: None, message: None,
            },
            updated_creds: auth.updated_creds,
        })
    }

    async fn list_share(&self, ctx: &PanContext<'_>, share: &PanShareRef, dir_fid: Option<&str>) -> Result<PanShareListOutcome, PanError> {
        let (access_token, updated_creds) = optional_auth(ctx).await?;
        let share_token = fetch_share_token(ctx, access_token.as_deref(), &share.share_id, share.pwd.as_deref()).await?;
        let files = fetch_share_files(ctx, access_token.as_deref(), &share.share_id, &share_token, dir_fid.unwrap_or("root")).await?;
        Ok(PanShareListOutcome { files, updated_creds })
    }

    async fn resolve_play(&self, ctx: &PanContext<'_>, token: &PanEpisodeToken) -> Result<PanPlayResolved, PanError> {
        let rt_key = cred_str(ctx.creds, &["refresh_token", "token"]).unwrap_or("");
        let (auth, from_cache) = get_or_refresh_access_token(ctx).await?;
        match resolve_play_with_auth(ctx, token, rt_key, auth).await {
            Ok(res) => Ok(res),
            Err(PanError::AuthExpired { .. }) if from_cache => {
                cache::invalidate_aliyun_auth(rt_key);
                let fresh = refresh_access_token(ctx).await?;
                resolve_play_with_auth(ctx, token, rt_key, fresh).await
            }
            Err(err) => Err(err),
        }
    }
}

async fn resolve_play_with_auth(
    ctx: &PanContext<'_>,
    token: &PanEpisodeToken,
    cred_key: &str,
    auth: AuthState,
) -> Result<PanPlayResolved, PanError> {
    let access_token = auth.access_token.as_deref().ok_or_else(|| auth_err("access_token 缺失"))?;
    let drive_id = auth.drive_id.filter(|d| !d.is_empty()).ok_or_else(|| net_err("未获取到阿里云盘 drive_id"))?;
    let target = resolve_aliyun_target(ctx, access_token, token).await?;
    let ops = AliyunTempOps { ctx, cred_key, access_token, drive_id: &drive_id, target: &target };
    let streams = match prepare_temp_and_save(&ops, &target.name, target.size).await {
        Ok(saved_fid) => collect_streams(ctx, access_token, &drive_id, &saved_fid, &target.name).await?,
        Err(err @ (PanError::AuthExpired { .. } | PanError::Cancelled)) => return Err(err),
        Err(save_err) => fetch_share_direct_stream(ctx, access_token, &target).await.map_err(|_| save_err)?,
    };
    Ok(PanPlayResolved { pan: "aliyun".into(), streams, updated_creds: auth.updated_creds })
}

struct AuthState {
    access_token: Option<String>,
    drive_id: Option<String>,
    nickname: Option<String>,
    updated_creds: Option<BTreeMap<String, String>>,
}

struct SaveTarget { share_id: String, share_token: String, fid: String, name: String, size: u64 }

struct AliyunTempOps<'a> {
    ctx: &'a PanContext<'a>,
    cred_key: &'a str,
    access_token: &'a str,
    drive_id: &'a str,
    target: &'a SaveTarget,
}

#[async_trait::async_trait]
impl TempDirOps for AliyunTempOps<'_> {
    async fn ensure_temp_dir(&self) -> Result<String, PanError> {
        if let Some(cached) = cache::get_temp_dir("aliyun", self.cred_key) {
            return Ok(cached);
        }
        let entries = list_drive_dir(self.ctx, self.access_token, self.drive_id, "root").await?;
        let fid = if let Some(dir) = entries.into_iter().find(|e| e.is_dir && e.name == TEMP_DIR_NAME) {
            dir.fid
        } else {
            let body = json!({
                "drive_id": self.drive_id, "parent_file_id": "root",
                "name": TEMP_DIR_NAME, "type": "folder", "check_name_mode": "refuse"
            });
            let resp = post_authed_api(self.ctx, Some(self.access_token), "/adrive/v2/file/createWithFolders", body, None).await?;
            resp.get("file_id").and_then(Value::as_str).filter(|s| !s.is_empty()).map(str::to_string)
                .ok_or_else(|| net_err("创建临时目录失败"))?
        };
        cache::put_temp_dir("aliyun", self.cred_key, fid.clone());
        Ok(fid)
    }

    fn invalidate_temp_dir(&self) {
        cache::invalidate_temp_dir("aliyun", self.cred_key);
    }

    async fn list_temp_dir(&self, dir_fid: &str) -> Result<Vec<TempEntry>, PanError> {
        list_drive_dir(self.ctx, self.access_token, self.drive_id, dir_fid).await
    }

    async fn delete_entries(&self, fids: &[String], _permanent: bool) -> Result<(), PanError> {
        for fid in fids {
            let body = json!({ "drive_id": self.drive_id, "file_id": fid });
            let _ = post_authed_api(self.ctx, Some(self.access_token), "/v3/file/delete", body, None).await?;
        }
        Ok(())
    }

    async fn save_to_dir(&self, dir_fid: &str) -> Result<String, PanError> {
        let body = json!({
            "file_id": &self.target.fid, "share_id": &self.target.share_id,
            "auto_rename": true, "to_parent_file_id": dir_fid, "to_drive_id": self.drive_id
        });
        let resp = post_authed_api(self.ctx, Some(self.access_token), "/v2/file/copy", body, Some(("x-share-token", &self.target.share_token))).await?;
        resp.get("file_id").or_else(|| resp.pointer("/responses/0/body/file_id"))
            .and_then(Value::as_str).filter(|s| !s.is_empty()).map(str::to_string)
            .ok_or_else(|| net_err("转存未返回 file_id"))
    }
}

async fn optional_auth(ctx: &PanContext<'_>) -> Result<(Option<String>, Option<BTreeMap<String, String>>), PanError> {
    if cred_str(ctx.creds, &["refresh_token", "token"]).is_none() {
        return Ok((None, None));
    }
    let (auth, _) = get_or_refresh_access_token(ctx).await?;
    Ok((auth.access_token, auth.updated_creds))
}

async fn get_or_refresh_access_token(ctx: &PanContext<'_>) -> Result<(AuthState, bool), PanError> {
    let rt = cred_str(ctx.creds, &["refresh_token", "token"])
        .ok_or_else(|| PanError::AuthRequired { pan: "aliyun".into(), message: "缺少 refresh_token 凭证".into() })?;
    if let Some(cached) = cache::get_aliyun_auth(rt) {
        return Ok((
            AuthState {
                access_token: Some(cached.access_token),
                drive_id: cached.drive_id,
                nickname: cached.nickname,
                updated_creds: None,
            },
            true,
        ));
    }
    let fresh = refresh_access_token(ctx).await?;
    Ok((fresh, false))
}

async fn refresh_access_token(ctx: &PanContext<'_>) -> Result<AuthState, PanError> {
    let rt = cred_str(ctx.creds, &["refresh_token", "token"])
        .ok_or_else(|| PanError::AuthRequired { pan: "aliyun".into(), message: "缺少 refresh_token 凭证".into() })?;
    let body = serde_json::to_vec(&json!({ "grant_type": "refresh_token", "refresh_token": rt })).unwrap_or_default();
    let headers = vec![hdr("Content-Type", "application/json"), hdr("Referer", ALIYUN_REFERER), hdr("User-Agent", CHROME_UA)];
    let (status, _, json) = http_json_request(ctx, "POST", ALIYUN_TOKEN_URL, headers, Some(body), "aliyun").await?;
    let code = json.get("code").and_then(Value::as_str).unwrap_or("");
    let msg = json.get("message").and_then(Value::as_str).unwrap_or("");
    if matches!(status, 400 | 401) || code.contains("InvalidParameter.RefreshToken")
        || code.contains("RefreshTokenExpired") || code.contains("InvalidRefreshToken")
    {
        cache::invalidate_aliyun_auth(rt);
        return Err(auth_err(if msg.is_empty() { "refresh_token 已失效，请重新扫码登录" } else { msg }));
    }
    if !(200..300).contains(&status) {
        return Err(net_err(if msg.is_empty() { format!("刷新 Token 失败 HTTP {status}") } else { msg.into() }));
    }
    let access_token = json.get("access_token").and_then(Value::as_str).filter(|s| !s.is_empty())
        .ok_or_else(|| auth_err("刷新 Token 未返回 access_token"))?;
    let new_rt = json.get("refresh_token").and_then(Value::as_str).filter(|s| !s.is_empty());
    let updated_creds = new_rt.filter(|n| *n != rt).map(|n| BTreeMap::from([("refresh_token".into(), n.into())]));
    let drive_id = json.get("resource_drive_id").and_then(Value::as_str).filter(|s| !s.is_empty())
        .or_else(|| json.get("default_drive_id").and_then(Value::as_str).filter(|s| !s.is_empty())).map(str::to_string);
    let nickname = json.get("nick_name").or_else(|| json.get("user_name")).and_then(Value::as_str).filter(|s| !s.is_empty()).map(str::to_string);
    let cached_val = CachedAliyunAuth {
        access_token: access_token.into(),
        drive_id: drive_id.clone(),
        nickname: nickname.clone(),
    };
    cache::put_aliyun_auth(new_rt.unwrap_or(rt), cached_val.clone());
    if new_rt.is_some_and(|n| n != rt) {
        cache::put_aliyun_auth(rt, cached_val);
    }
    Ok(AuthState { access_token: Some(access_token.into()), drive_id, nickname, updated_creds })
}

async fn post_authed_api(
    ctx: &PanContext<'_>,
    access_token: Option<&str>,
    path: &str,
    body: Value,
    extra_header: Option<(&str, &str)>,
) -> Result<Value, PanError> {
    let mut headers = vec![
        hdr("Referer", ALIYUN_REFERER), hdr("User-Agent", CHROME_UA),
        hdr("Content-Type", "application/json"), hdr("Accept", "application/json"),
    ];
    if let Some(tok) = access_token {
        headers.push(hdr("Authorization", &format!("Bearer {tok}")));
    }
    if path.contains("share") || extra_header.is_some_and(|(k, _)| k.eq_ignore_ascii_case("x-share-token")) {
        headers.push(hdr("X-Canary", ALIYUN_SHARE_CANARY));
    }
    if let Some((k, v)) = extra_header {
        headers.push(hdr(k, v));
    }
    let bytes = serde_json::to_vec(&body).unwrap_or_default();
    let (status, _, json) = http_json_request(ctx, "POST", &format!("{ALIYUN_API}{path}"), headers, Some(bytes), "aliyun").await?;
    check_aliyun_error(status, &json)?;
    Ok(json)
}

fn check_aliyun_error(status: u16, json: &Value) -> Result<(), PanError> {
    let code = json.get("code").and_then(Value::as_str).unwrap_or("");
    let msg = json.get("message").and_then(Value::as_str).unwrap_or("");
    if (200..300).contains(&status) && code.is_empty() {
        return Ok(());
    }
    if matches!(status, 401 | 403) || code.contains("AccessTokenInvalid") || code.contains("TokenExpired") {
        return Err(auth_err(if msg.is_empty() { "登录凭证已过期" } else { msg }));
    }
    if code.contains("QuotaExhausted") || code.contains("SpaceFull") || code.contains("TotalSizeExceed")
        || msg.contains("空间不足") || msg.contains("容量")
    {
        return Err(PanError::QuotaFull { pan: "aliyun".into(), message: if msg.is_empty() { "网盘空间已满".into() } else { msg.into() } });
    }
    if status == 404 || code.contains("ShareLink") || code.contains("NotFound.Share") || code.contains("WrongPassword") {
        return Err(share_err(if msg.is_empty() { "分享链接无效或密码错误" } else { msg }));
    }
    Err(net_err(if msg.is_empty() { format!("HTTP {status} {code}") } else { msg.into() }))
}

async fn fetch_share_token(ctx: &PanContext<'_>, access_token: Option<&str>, share_id: &str, pwd: Option<&str>) -> Result<String, PanError> {
    let body = json!({ "share_id": share_id, "share_pwd": pwd.unwrap_or("") });
    let resp = post_authed_api(ctx, access_token, "/v2/share_link/get_share_token", body, None).await?;
    resp.get("share_token").and_then(Value::as_str).filter(|s| !s.is_empty()).map(str::to_string)
        .ok_or_else(|| share_err("获取 share_token 失败"))
}

async fn fetch_share_files(
    ctx: &PanContext<'_>,
    access_token: Option<&str>,
    share_id: &str,
    share_token: &str,
    parent_file_id: &str,
) -> Result<Vec<PanShareFile>, PanError> {
    let body = json!({ "share_id": share_id, "parent_file_id": parent_file_id, "limit": 100, "order_by": "name", "order_direction": "ASC" });
    let resp = post_authed_api(ctx, access_token, "/adrive/v2/file/list_by_share", body, Some(("x-share-token", share_token))).await?;
    Ok(resp.get("items").and_then(Value::as_array).into_iter().flatten().filter_map(|item| {
        Some(PanShareFile {
            fid: item.get("file_id").and_then(Value::as_str)?.into(),
            name: item.get("name").and_then(Value::as_str)?.into(),
            is_dir: item.get("type").and_then(Value::as_str) == Some("folder"),
            size: parse_u64(item.get("size")).unwrap_or(0),
            fid_token: None,
            pdir_fid: item.get("parent_file_id").and_then(Value::as_str).map(str::to_string),
            extra: BTreeMap::from([("share_token".into(), share_token.into())]),
        })
    }).collect())
}

async fn list_drive_dir(ctx: &PanContext<'_>, access_token: &str, drive_id: &str, parent_file_id: &str) -> Result<Vec<TempEntry>, PanError> {
    let body = json!({ "drive_id": drive_id, "parent_file_id": parent_file_id, "limit": 100 });
    let resp = post_authed_api(ctx, Some(access_token), "/adrive/v3/file/list", body, None).await?;
    Ok(resp.get("items").and_then(Value::as_array).into_iter().flatten().filter_map(|item| {
        Some(TempEntry {
            fid: item.get("file_id").and_then(Value::as_str)?.into(),
            name: item.get("name").and_then(Value::as_str)?.into(),
            size: parse_u64(item.get("size")).unwrap_or(0),
            is_dir: item.get("type").and_then(Value::as_str) == Some("folder"),
        })
    }).collect())
}

async fn resolve_aliyun_target(ctx: &PanContext<'_>, access_token: &str, token: &PanEpisodeToken) -> Result<SaveTarget, PanError> {
    let share_token = match token.extra.get("share_token").filter(|s| !s.is_empty()) {
        Some(t) => t.clone(),
        None => fetch_share_token(ctx, Some(access_token), &token.share_id, token.pwd.as_deref()).await?,
    };
    if let Some(fid) = token.fid.as_ref().filter(|s| !s.is_empty()) {
        return Ok(SaveTarget {
            share_id: token.share_id.clone(), share_token, fid: fid.clone(),
            name: token.name.clone().filter(|s| !s.is_empty()).unwrap_or_else(|| "video.mp4".into()), size: token.size,
        });
    }
    let files = fetch_share_files(ctx, Some(access_token), &token.share_id, &share_token, "root").await?;
    let picked = files.iter().find(|f| !f.is_dir && is_video_filename(&f.name))
        .or_else(|| files.iter().find(|f| !f.is_dir)).ok_or_else(|| share_err("分享内未找到可播放文件"))?;
    Ok(SaveTarget { share_id: token.share_id.clone(), share_token, fid: picked.fid.clone(), name: picked.name.clone(), size: picked.size })
}

async fn collect_streams(
    ctx: &PanContext<'_>,
    access_token: &str,
    drive_id: &str,
    saved_fid: &str,
    file_name: &str,
) -> Result<Vec<PanResolvedStream>, PanError> {
    let play_headers = vec![hdr("Referer", ALIYUN_REFERER), hdr("User-Agent", CHROME_UA)];
    let dl_body = json!({ "drive_id": drive_id, "file_id": saved_fid, "expire_sec": STREAM_TTL_SECS });
    let pv_body = json!({ "drive_id": drive_id, "file_id": saved_fid, "category": "live_transcoding", "template_id": "" });
    let (dl_res, pv_res) = tokio::join!(
        post_authed_api(ctx, Some(access_token), "/v2/file/get_download_url", dl_body, None),
        post_authed_api(ctx, Some(access_token), "/v2/file/get_video_preview_play_info", pv_body, None),
    );
    let mut streams = Vec::new();
    if let Ok(resp) = &dl_res
        && let Some(url) = resp.get("url").and_then(Value::as_str).filter(|s| !s.is_empty())
    {
        streams.push(PanResolvedStream {
            quality: "original".into(), label: "原画".into(), url: url.into(), headers: play_headers.clone(),
            format: infer_format(file_name), adaptive: false, needs_proxy: true, ttl_seconds: STREAM_TTL_SECS,
        });
    }
    if let Ok(resp) = &pv_res {
        append_transcoded_streams(resp, &play_headers, &mut streams);
    }
    if !streams.is_empty() {
        return Ok(streams);
    }
    Err(dl_res.err().or_else(|| pv_res.err()).unwrap_or_else(|| net_err("未获取到阿里云盘播放地址")))
}

async fn fetch_share_direct_stream(
    ctx: &PanContext<'_>,
    access_token: &str,
    target: &SaveTarget,
) -> Result<Vec<PanResolvedStream>, PanError> {
    let body = json!({
        "share_id": &target.share_id,
        "file_id": &target.fid,
        "expire_sec": 600,
    });
    let resp = post_authed_api(
        ctx,
        Some(access_token),
        "/v2/file/get_share_link_download_url",
        body,
        Some(("x-share-token", &target.share_token)),
    )
    .await?;
    let url = resp.get("download_url").or_else(|| resp.get("url")).and_then(Value::as_str).filter(|s| !s.is_empty())
        .ok_or_else(|| net_err("分享直链未返回 download_url"))?;
    Ok(vec![PanResolvedStream {
        quality: "original".into(),
        label: "原画".into(),
        url: url.into(),
        headers: vec![hdr("Referer", ALIYUN_REFERER), hdr("User-Agent", CHROME_UA)],
        format: infer_format(&target.name),
        adaptive: false,
        needs_proxy: true,
        ttl_seconds: 600,
    }])
}

fn append_transcoded_streams(resp: &Value, headers: &[HeaderEntry], out: &mut Vec<PanResolvedStream>) {
    let mut seen: HashSet<String> = out.iter().map(|s| s.url.clone()).collect();
    let mut ranked: Vec<(u8, PanResolvedStream)> = Vec::new();
    let tasks = resp.pointer("/video_preview_play_info/live_transcoding_task_list").and_then(Value::as_array);
    for task in tasks.into_iter().flatten() {
        if task.get("status").and_then(Value::as_str) != Some("finished") {
            continue;
        }
        let Some(url) = task.get("url").and_then(Value::as_str).filter(|u| !u.is_empty()) else {
            continue;
        };
        if !seen.insert(url.to_string()) {
            continue;
        }
        let (rank, quality, label) = match task.get("template_id").and_then(Value::as_str).unwrap_or("") {
            "QHD" => (5, "2k", "2K"), "FHD" => (4, "1080p", "超清 1080P"),
            "HD" => (3, "720p", "高清 720P"), "SD" => (2, "480p", "流畅 480P"), _ => (1, "360p", "极速 360P"),
        };
        ranked.push((rank, PanResolvedStream {
            quality: quality.into(), label: label.into(), url: url.into(), headers: headers.to_vec(),
            format: Some("hls".into()), adaptive: true, needs_proxy: true, ttl_seconds: STREAM_TTL_SECS,
        }));
    }
    ranked.sort_by(|a, b| b.0.cmp(&a.0));
    out.extend(ranked.into_iter().map(|(_, s)| s));
}

fn hdr(name: &str, value: &str) -> HeaderEntry { HeaderEntry { name: name.into(), value: value.into() } }
fn auth_err(msg: impl Into<String>) -> PanError { PanError::AuthExpired { pan: "aliyun".into(), message: msg.into() } }
fn net_err(msg: impl Into<String>) -> PanError { PanError::Network { pan: "aliyun".into(), message: msg.into() } }
fn share_err(msg: impl Into<String>) -> PanError { PanError::ShareInvalid { pan: "aliyun".into(), message: msg.into() } }
fn parse_u64(val: Option<&Value>) -> Option<u64> { val.and_then(|v| v.as_u64().or_else(|| v.as_str().and_then(|s| s.parse().ok()))) }
fn infer_format(name: &str) -> Option<String> { let e = name.rsplit_once('.')?.1.trim().to_ascii_lowercase(); (!e.is_empty()).then_some(e) }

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
            assert!(!req.url.contains("openapi.alipan.com"));
            let resp = (self.0)(&req);
            Box::pin(async move { Ok(resp) })
        }
    }
    fn json_resp(status: u16, body: Value) -> HttpResponse {
        HttpResponse { status, headers: Vec::new(), body: serde_json::to_vec(&body).unwrap() }
    }

    #[tokio::test]
    async fn refresh_rotates_token_and_verify_returns_space() {
        let http = MockHttp(Box::new(|req| {
            if req.url == ALIYUN_TOKEN_URL {
                json_resp(200, json!({ "access_token": "at_1", "refresh_token": "rt_new", "default_drive_id": "drv_def", "resource_drive_id": "drv_res", "nick_name": "阿里用户" }))
            } else {
                assert!(req.url.ends_with("/adrive/v1/user/getSpaceInfo"));
                json_resp(200, json!({ "personal_space_info": { "used_size": 2048, "total_size": 10240 } }))
            }
        }));
        let creds = BTreeMap::from([("refresh_token".into(), "rt_old".into())]);
        let out = AliyunDriver.verify(&PanContext { fetcher: &http, creds: &creds, cancel: CancellationToken::new() }).await.unwrap();
        assert!(out.result.valid);
        assert_eq!(out.result.nickname.as_deref(), Some("阿里用户"));
        assert_eq!(out.result.used_bytes, Some(2048));
        assert_eq!(out.updated_creds.unwrap()["refresh_token"], "rt_new");
    }

    #[tokio::test]
    async fn invalid_refresh_token_returns_auth_expired() {
        let http = MockHttp(Box::new(|_| json_resp(400, json!({ "code": "InvalidParameter.RefreshToken", "message": "refresh token invalid" }))));
        let creds = BTreeMap::from([("refresh_token".into(), "bad_rt".into())]);
        let err = AliyunDriver.verify(&PanContext { fetcher: &http, creds: &creds, cancel: CancellationToken::new() }).await.unwrap_err();
        assert!(matches!(err, PanError::AuthExpired { ref pan, .. } if pan == "aliyun"));
    }

    #[tokio::test]
    async fn list_share_and_resolve_play_with_cleanup_and_streams() {
        let deleted = Arc::new(Mutex::new(Vec::<String>::new()));
        let del = Arc::clone(&deleted);
        let http = MockHttp(Box::new(move |req| {
            if req.url == ALIYUN_TOKEN_URL {
                json_resp(200, json!({ "access_token": "at_2", "refresh_token": "rt_same", "resource_drive_id": "drv_1" }))
            } else if req.url.ends_with("/v2/share_link/get_share_token") {
                json_resp(200, json!({ "share_token": "st_ali" }))
            } else if req.url.ends_with("/adrive/v2/file/list_by_share") {
                json_resp(200, json!({ "items": [{ "file_id": "af1", "name": "Demo.mkv", "type": "file", "size": 4096, "parent_file_id": "root" }] }))
            } else if req.url.ends_with("/adrive/v3/file/list") {
                let body: Value = serde_json::from_slice(req.body.as_ref().unwrap()).unwrap();
                if body["parent_file_id"] == "root" {
                    json_resp(200, json!({ "items": [{ "file_id": "temp_dir", "name": "IrisopticTemp", "type": "folder" }] }))
                } else {
                    json_resp(200, json!({ "items": [{ "file_id": "old_f", "name": "old.mp4", "type": "file", "size": 100 }] }))
                }
            } else if req.url.ends_with("/v3/file/delete") {
                let body: Value = serde_json::from_slice(req.body.as_ref().unwrap()).unwrap();
                del.lock().unwrap().push(body["file_id"].as_str().unwrap().into());
                json_resp(200, json!({}))
            } else if req.url.ends_with("/v2/file/copy") {
                json_resp(200, json!({ "file_id": "saved_ali" }))
            } else if req.url.ends_with("/v2/file/get_download_url") {
                json_resp(200, json!({ "url": "https://cdn.ali/raw.mkv" }))
            } else {
                json_resp(200, json!({ "video_preview_play_info": { "live_transcoding_task_list": [
                    { "template_id": "HD", "status": "finished", "url": "https://hls.ali/720.m3u8" },
                    { "template_id": "FHD", "status": "finished", "url": "https://hls.ali/1080.m3u8" },
                    { "template_id": "QHD", "status": "running", "url": "https://hls.ali/skip.m3u8" }
                ] } }))
            }
        }));
        let creds = BTreeMap::from([("refresh_token".into(), "rt_same".into())]);
        let ctx = PanContext { fetcher: &http, creds: &creds, cancel: CancellationToken::new() };
        let share = PanShareRef { pan: "aliyun".into(), share_id: "aliS".into(), pwd: None, raw_url: String::new() };
        let list = AliyunDriver.list_share(&ctx, &share, None).await.unwrap();
        assert_eq!(list.files[0].extra["share_token"], "st_ali");

        let token = PanEpisodeToken {
            pan: "aliyun".into(), share_id: "aliS".into(), pwd: None, fid: Some("af1".into()),
            name: Some("Demo.mkv".into()), size: 4096, fid_token: None, pdir_fid: None,
            extra: list.files[0].extra.clone(),
        };
        let play = AliyunDriver.resolve_play(&ctx, &token).await.unwrap();
        assert_eq!(*deleted.lock().unwrap(), vec!["old_f"]);
        assert_eq!(play.streams.iter().map(|s| s.quality.as_str()).collect::<Vec<_>>(), vec!["original", "1080p", "720p"]);
        assert!(play.updated_creds.is_none());
    }
}
