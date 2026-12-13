use std::collections::{BTreeMap, HashSet};

use crate::driver::HeaderEntry;
use serde_json::{Value, json};

use crate::cache::{self, CachedAliyunAuth};
use crate::cleanup::{TempDirOps, TempEntry, prepare_temp_and_save};
use crate::detect::is_video_filename;
use crate::driver::{
    PanContext, PanDriver, PanEpisodeToken, PanError, PanPlayResolved, PanResolvedStream,
    PanShareFile, PanShareListOutcome, PanShareRef, PanVerifyOutcome, TEMP_DIR_NAME, cred_str,
    http_json_request,
};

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
    fn id(&self) -> &'static str {
        "aliyun"
    }

    async fn delete_owned_file(
        &self,
        ctx: &PanContext<'_>,
        remote_file_id: &str,
    ) -> Result<(), PanError> {
        let (auth, _) = get_or_refresh_access_token(ctx).await?;
        let drive_id = auth
            .drive_id
            .ok_or_else(|| net_err("未获取到阿里云盘 drive_id"))?;
        let body = json!({ "drive_id": drive_id, "file_id": remote_file_id });
        post_authed_api(
            ctx,
            auth.access_token.as_deref(),
            "/v3/file/delete",
            body,
            None,
        )
        .await?;
        Ok(())
    }

    async fn verify_creds(&self, ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError> {
        let auth = refresh_access_token(ctx).await?;
        Ok(PanVerifyOutcome {
            nickname: auth.nickname,
            updated_creds: auth.updated_creds,
        })
    }

    async fn expand_share(
        &self,
        ctx: &PanContext<'_>,
        share: &PanShareRef,
        dir_fid: Option<&str>,
    ) -> Result<PanShareListOutcome, PanError> {
        let (access_token, updated_creds) = optional_auth(ctx).await?;
        let share_token = fetch_share_token(
            ctx,
            access_token.as_deref(),
            &share.share_id,
            share.pwd.as_deref(),
        )
        .await?;
        let (parent, marker) = super::cursor::decode(dir_fid, "root", "aliyun")?;
        let (files, next_cursor) = fetch_share_files(
            ctx,
            access_token.as_deref(),
            &share.share_id,
            &share_token,
            &parent,
            &marker,
        )
        .await?;
        Ok(PanShareListOutcome {
            next_cursor,
            files,
            updated_creds,
        })
    }

    async fn resolve_file(
        &self,
        ctx: &PanContext<'_>,
        token: &PanEpisodeToken,
    ) -> Result<PanPlayResolved, PanError> {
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
    let access_token = auth
        .access_token
        .as_deref()
        .ok_or_else(|| auth_err("access_token 缺失"))?;
    let drive_id = auth
        .drive_id
        .filter(|d| !d.is_empty())
        .ok_or_else(|| net_err("未获取到阿里云盘 drive_id"))?;
    let target = resolve_aliyun_target(ctx, access_token, token).await?;
    let ops = AliyunTempOps {
        ctx,
        cred_key,
        access_token,
        drive_id: &drive_id,
        target: &target,
    };
    let streams = match prepare_temp_and_save(ctx, &ops).await {
        Ok(saved_fid) => {
            collect_streams(ctx, access_token, &drive_id, &saved_fid, &target.name).await?
        }
        Err(err @ (PanError::AuthExpired { .. } | PanError::Cancelled)) => return Err(err),
        Err(save_err) => fetch_share_direct_stream(ctx, access_token, &target)
            .await
            .map_err(|_| save_err)?,
    };
    Ok(PanPlayResolved {
        pan: "aliyun".into(),
        streams,
        updated_creds: auth.updated_creds,
    })
}

struct AuthState {
    access_token: Option<String>,
    drive_id: Option<String>,
    nickname: Option<String>,
    updated_creds: Option<BTreeMap<String, String>>,
}

struct SaveTarget {
    share_id: String,
    share_token: String,
    fid: String,
    name: String,
}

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
        let fid = if let Some(dir) = entries
            .into_iter()
            .find(|e| e.is_dir && e.name == TEMP_DIR_NAME)
        {
            dir.fid
        } else {
            let body = json!({
                "drive_id": self.drive_id, "parent_file_id": "root",
                "name": TEMP_DIR_NAME, "type": "folder", "check_name_mode": "refuse"
            });
            let resp = post_authed_api(
                self.ctx,
                Some(self.access_token),
                "/adrive/v2/file/createWithFolders",
                body,
                None,
            )
            .await?;
            resp.get("file_id")
                .and_then(Value::as_str)
                .filter(|s| !s.is_empty())
                .map(str::to_string)
                .ok_or_else(|| net_err("创建临时目录失败"))?
        };
        cache::put_temp_dir("aliyun", self.cred_key, fid.clone());
        Ok(fid)
    }

    async fn save_to_dir(&self, dir_fid: &str) -> Result<String, PanError> {
        let body = json!({
            "file_id": &self.target.fid, "share_id": &self.target.share_id,
            "auto_rename": true, "to_parent_file_id": dir_fid, "to_drive_id": self.drive_id
        });
        let resp = post_authed_api(
            self.ctx,
            Some(self.access_token),
            "/v2/file/copy",
            body,
            Some(("x-share-token", &self.target.share_token)),
        )
        .await?;
        resp.get("file_id")
            .or_else(|| resp.pointer("/responses/0/body/file_id"))
            .and_then(Value::as_str)
            .filter(|s| !s.is_empty())
            .map(str::to_string)
            .ok_or_else(|| net_err("转存未返回 file_id"))
    }
}

async fn optional_auth(
    ctx: &PanContext<'_>,
) -> Result<(Option<String>, Option<BTreeMap<String, String>>), PanError> {
    if cred_str(ctx.creds, &["refresh_token", "token"]).is_none() {
        return Ok((None, None));
    }
    let (auth, _) = get_or_refresh_access_token(ctx).await?;
    Ok((auth.access_token, auth.updated_creds))
}

async fn get_or_refresh_access_token(ctx: &PanContext<'_>) -> Result<(AuthState, bool), PanError> {
    let rt =
        cred_str(ctx.creds, &["refresh_token", "token"]).ok_or_else(|| PanError::AuthRequired {
            pan: "aliyun".into(),
            message: "缺少 refresh_token 凭证".into(),
        })?;
    if let Some(cached) = cache::get_aliyun_auth(rt) {
        return Ok((cached.into(), true));
    }
    let lock = cache::aliyun_refresh_lock(rt);
    let _guard = tokio::select! {
        biased;
        _ = ctx.cancel.cancelled() => return Err(PanError::Cancelled),
        guard = lock.lock() => guard,
    };
    if let Some(cached) = cache::get_aliyun_auth(rt) {
        return Ok((cached.into(), true));
    }
    let fresh = refresh_access_token(ctx).await?;
    Ok((fresh, false))
}

impl From<CachedAliyunAuth> for AuthState {
    fn from(cached: CachedAliyunAuth) -> Self {
        Self {
            access_token: Some(cached.access_token),
            drive_id: cached.drive_id,
            nickname: cached.nickname,
            updated_creds: cached
                .rotated_refresh_token
                .map(|token| BTreeMap::from([("refresh_token".into(), token)])),
        }
    }
}

async fn refresh_access_token(ctx: &PanContext<'_>) -> Result<AuthState, PanError> {
    let rt =
        cred_str(ctx.creds, &["refresh_token", "token"]).ok_or_else(|| PanError::AuthRequired {
            pan: "aliyun".into(),
            message: "缺少 refresh_token 凭证".into(),
        })?;
    let body = serde_json::to_vec(&json!({ "grant_type": "refresh_token", "refresh_token": rt }))
        .unwrap_or_default();
    let headers = vec![
        hdr("Content-Type", "application/json"),
        hdr("Referer", ALIYUN_REFERER),
        hdr("User-Agent", CHROME_UA),
    ];
    let (status, _, json) =
        http_json_request(ctx, "POST", ALIYUN_TOKEN_URL, headers, Some(body), "aliyun").await?;
    let code = json.get("code").and_then(Value::as_str).unwrap_or("");
    let msg = json.get("message").and_then(Value::as_str).unwrap_or("");
    if matches!(status, 400 | 401)
        || code.contains("InvalidParameter.RefreshToken")
        || code.contains("RefreshTokenExpired")
        || code.contains("InvalidRefreshToken")
    {
        cache::invalidate_aliyun_auth(rt);
        return Err(auth_err(if msg.is_empty() {
            "refresh_token 已失效，请重新扫码登录"
        } else {
            msg
        }));
    }
    if !(200..300).contains(&status) {
        return Err(net_err(if msg.is_empty() {
            format!("刷新 Token 失败 HTTP {status}")
        } else {
            msg.into()
        }));
    }
    let access_token = json
        .get("access_token")
        .and_then(Value::as_str)
        .filter(|s| !s.is_empty())
        .ok_or_else(|| auth_err("刷新 Token 未返回 access_token"))?;
    let rotated_refresh_token = json
        .get("refresh_token")
        .and_then(Value::as_str)
        .filter(|s| !s.is_empty() && *s != rt)
        .map(str::to_string);
    let drive_id = json
        .get("resource_drive_id")
        .and_then(Value::as_str)
        .filter(|s| !s.is_empty())
        .or_else(|| {
            json.get("default_drive_id")
                .and_then(Value::as_str)
                .filter(|s| !s.is_empty())
        })
        .map(str::to_string);
    let nickname = json
        .get("nick_name")
        .or_else(|| json.get("user_name"))
        .and_then(Value::as_str)
        .filter(|s| !s.is_empty())
        .map(str::to_string);
    let cached_val = CachedAliyunAuth {
        access_token: access_token.into(),
        drive_id,
        nickname,
        rotated_refresh_token,
    };
    cache::put_aliyun_auth(rt, cached_val.clone());
    Ok(cached_val.into())
}

async fn post_authed_api(
    ctx: &PanContext<'_>,
    access_token: Option<&str>,
    path: &str,
    body: Value,
    extra_header: Option<(&str, &str)>,
) -> Result<Value, PanError> {
    let mut headers = vec![
        hdr("Referer", ALIYUN_REFERER),
        hdr("User-Agent", CHROME_UA),
        hdr("Content-Type", "application/json"),
        hdr("Accept", "application/json"),
    ];
    if let Some(tok) = access_token {
        headers.push(hdr("Authorization", &format!("Bearer {tok}")));
    }
    if path.contains("share")
        || extra_header.is_some_and(|(k, _)| k.eq_ignore_ascii_case("x-share-token"))
    {
        headers.push(hdr("X-Canary", ALIYUN_SHARE_CANARY));
    }
    if let Some((k, v)) = extra_header {
        headers.push(hdr(k, v));
    }
    let bytes = serde_json::to_vec(&body).unwrap_or_default();
    let (status, _, json) = http_json_request(
        ctx,
        "POST",
        &format!("{ALIYUN_API}{path}"),
        headers,
        Some(bytes),
        "aliyun",
    )
    .await?;
    check_aliyun_error(status, &json)?;
    Ok(json)
}

fn check_aliyun_error(status: u16, json: &Value) -> Result<(), PanError> {
    let code = json.get("code").and_then(Value::as_str).unwrap_or("");
    let msg = json.get("message").and_then(Value::as_str).unwrap_or("");
    if (200..300).contains(&status) && code.is_empty() {
        return Ok(());
    }
    if code.contains("AccessTokenInvalid") || code.contains("TokenExpired") {
        return Err(auth_err(if msg.is_empty() {
            "登录凭证已过期"
        } else {
            msg
        }));
    }
    if code.contains("QuotaExhausted")
        || code.contains("SpaceFull")
        || code.contains("TotalSizeExceed")
        || msg.contains("空间不足")
        || msg.contains("容量")
    {
        return Err(PanError::QuotaFull {
            pan: "aliyun".into(),
            message: if msg.is_empty() {
                "网盘空间已满".into()
            } else {
                msg.into()
            },
        });
    }
    if status == 403 {
        return Err(PanError::PermissionDenied {
            pan: "aliyun".into(),
            message: "分享权限不足".into(),
        });
    }
    if status == 401 {
        return Err(auth_err("登录凭证已失效"));
    }
    if status == 404
        || code.contains("ShareLink")
        || code.contains("NotFound.Share")
        || code.contains("WrongPassword")
    {
        return Err(share_err(if msg.is_empty() {
            "分享链接无效或密码错误"
        } else {
            msg
        }));
    }
    Err(net_err(if msg.is_empty() {
        format!("HTTP {status} {code}")
    } else {
        msg.into()
    }))
}

include!("aliyun_wire.rs");

#[cfg(test)]
mod tests {
    use super::*;
    use iris_model::{HttpFetcher, HttpRequest, HttpResponse, IrisError};
    use std::sync::atomic::{AtomicUsize, Ordering};
    use std::time::Duration;

    #[derive(Default)]
    struct RefreshFixture(AtomicUsize);

    #[async_trait::async_trait]
    impl HttpFetcher for RefreshFixture {
        async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
            assert_eq!(request.url, ALIYUN_TOKEN_URL);
            self.0.fetch_add(1, Ordering::SeqCst);
            tokio::time::sleep(Duration::from_millis(5)).await;
            Ok(HttpResponse::new(
                200,
                r#"{"access_token":"access","refresh_token":"rotated"}"#,
            ))
        }
    }

    #[tokio::test]
    async fn concurrent_aliyun_refresh_coalesces_into_single_http_call() {
        let fetcher = RefreshFixture::default();
        let ctx = PanContext {
            fetcher: &fetcher,
            creds: &BTreeMap::from([("refresh_token".into(), "original".into())]),
            cancel: Default::default(),
            transfer: None,
        };
        cache::TEST_ALIYUN_CACHE
            .scope(cache::PanRuntimeCache::new(), async {
                let (first, second) = tokio::join!(
                    get_or_refresh_access_token(&ctx),
                    get_or_refresh_access_token(&ctx),
                );
                for result in [first, second] {
                    let (auth, _) = result.unwrap();
                    assert_eq!(auth.access_token.as_deref(), Some("access"));
                    assert_eq!(auth.updated_creds.unwrap()["refresh_token"], "rotated");
                }
                assert_eq!(fetcher.0.load(Ordering::SeqCst), 1);
            })
            .await;
    }
}
