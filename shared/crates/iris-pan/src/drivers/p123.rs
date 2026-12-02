use std::collections::BTreeMap;

use iris_model::{HeaderEntry, PanCapability, PanVerifyResult};
use serde_json::{Value, json};
use url::Url;

use crate::detect::is_video_filename;
use crate::driver::{
    PanContext, PanDriver, PanEpisodeToken, PanError, PanPlayResolved, PanResolvedStream,
    PanShareFile, PanShareListOutcome, PanShareRef, PanVerifyOutcome, cred_str, http_text_request,
    now_millis,
};
use crate::drivers::{capability, field};

const P123_API_BASE: &str = "https://www.123pan.com/b/api";
const P123_REFERER: &str = "https://www.123pan.com/";
const CHROME_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

/// Native driver for 123 Cloud Drive (`123pan.com` / `123865.com` / etc.).
pub struct P123Driver;

struct ResolvedTarget {
    fid: String,
    name: String,
    size: u64,
    etag: String,
    s3_key_flag: String,
}

#[async_trait::async_trait]
impl PanDriver for P123Driver {
    fn id(&self) -> &'static str {
        "p123"
    }

    fn display_name(&self) -> &'static str {
        "123 云盘"
    }

    fn capability(&self) -> PanCapability {
        capability(
            self.id(),
            self.display_name(),
            vec![
                field(
                    "token",
                    "Access Token / Cookie",
                    "password",
                    false,
                    "公开分享免登直播；可选填 Bearer Token 或在下方填账号密码",
                ),
                field("passport", "手机号/账号", "text", false, ""),
                field("password", "密码", "password", false, ""),
            ],
        )
    }

    fn requires_auth_for_list(&self) -> bool {
        false
    }

    async fn verify(&self, ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError> {
        let (token, updated_creds) = resolve_token(ctx).await?;
        let url = format!("{P123_API_BASE}/user/info?{}", now_millis());
        let json = p123_request(ctx, "GET", &url, Some(&token), None).await?;
        ensure_api_ok(&json, true)?;

        let data = json.get("data").unwrap_or(&Value::Null);
        let nickname = json_str(data, &["Nickname", "nickname"]);
        let used_bytes = json_u64(data, "SpaceUsed");
        let total_bytes = json_u64(data, "SpacePermanent").or_else(|| json_u64(data, "SpaceTotal"));
        let is_vip = data.get("Vip").and_then(Value::as_bool);

        Ok(PanVerifyOutcome {
            result: PanVerifyResult {
                valid: true,
                nickname,
                is_vip,
                vip_expire_at: None,
                used_bytes,
                total_bytes,
                error_code: None,
                message: None,
            },
            updated_creds,
        })
    }

    async fn list_share(
        &self,
        ctx: &PanContext<'_>,
        share: &PanShareRef,
        dir_fid: Option<&str>,
    ) -> Result<PanShareListOutcome, PanError> {
        let token = cred_str(ctx.creds, &["token", "access_token"]);
        let parent_id = dir_fid.unwrap_or("0");
        let pwd = share.pwd.as_deref().unwrap_or("");
        let url = build_url(
            &format!("{P123_API_BASE}/share/get"),
            &[
                ("limit", "100"),
                ("next", "0"),
                ("orderBy", "file_name"),
                ("orderDirection", "asc"),
                ("shareKey", &share.share_id),
                ("SharePwd", pwd),
                ("ParentFileId", parent_id),
                ("Page", "1"),
            ],
        )?;

        let json = p123_request(ctx, "GET", &url, token, None).await?;
        ensure_api_ok(&json, token.is_some())?;
        Ok(PanShareListOutcome {
            files: parse_info_list(&json, parent_id),
            updated_creds: None,
        })
    }

    async fn resolve_play(
        &self,
        ctx: &PanContext<'_>,
        token: &PanEpisodeToken,
    ) -> Result<PanPlayResolved, PanError> {
        let target = self.ensure_play_target(ctx, token).await?;
        let auth_token = cred_str(ctx.creds, &["token", "access_token"]);
        let pwd = token.pwd.as_deref().unwrap_or("");
        let size_str = target.size.to_string();

        let share_dl_url = build_url(
            &format!("{P123_API_BASE}/share/download/info"),
            &[
                ("shareKey", &token.share_id),
                ("SharePwd", pwd),
                ("fileId", &target.fid),
                ("etag", &target.etag),
                ("s3KeyFlag", &target.s3_key_flag),
                ("size", &size_str),
            ],
        )?;

        let mut updated_creds = None;
        let dl_url = match fetch_download_url(ctx, &share_dl_url, auth_token).await {
            Ok(url) => url,
            Err(first_err) => {
                let (fb_tok, exchanged) = match auth_token {
                    Some(t) => (Some(t.to_string()), None),
                    None => try_optional_sign_in(ctx).await,
                };
                updated_creds = exchanged;
                let fb_url = build_url(
                    &format!("{P123_API_BASE}/file/download_info"),
                    &[
                        ("driveId", "0"),
                        ("etag", &target.etag),
                        ("fileId", &target.fid),
                        ("fileName", &target.name),
                        ("type", "0"),
                    ],
                )?;
                fetch_download_url(ctx, &fb_url, fb_tok.as_deref()).await.map_err(|_| first_err)?
            }
        };

        Ok(PanPlayResolved {
            pan: "p123".into(),
            streams: vec![PanResolvedStream {
                quality: "original".into(),
                label: "原画".into(),
                url: dl_url,
                headers: vec![hdr("Referer", P123_REFERER), hdr("User-Agent", CHROME_UA)],
                format: video_ext(&target.name),
                adaptive: false,
                needs_proxy: true,
                ttl_seconds: 1800,
            }],
            updated_creds,
        })
    }
}

impl P123Driver {
    async fn ensure_play_target(
        &self,
        ctx: &PanContext<'_>,
        token: &PanEpisodeToken,
    ) -> Result<ResolvedTarget, PanError> {
        if let Some(fid) = token.fid.as_deref().filter(|s| !s.is_empty()) {
            return Ok(ResolvedTarget {
                fid: fid.into(),
                name: token.name.clone().unwrap_or_default(),
                size: token.size,
                etag: token.extra.get("etag").cloned().unwrap_or_default(),
                s3_key_flag: token.extra.get("s3_key_flag").cloned().unwrap_or_default(),
            });
        }

        let share = PanShareRef {
            pan: "p123".into(),
            share_id: token.share_id.clone(),
            pwd: token.pwd.clone(),
            raw_url: String::new(),
        };
        let listed = self.list_share(ctx, &share, None).await?;
        let picked = listed
            .files
            .iter()
            .find(|f| !f.is_dir && is_video_filename(&f.name))
            .or_else(|| listed.files.iter().find(|f| !f.is_dir))
            .ok_or_else(|| PanError::ShareInvalid { pan: "p123".into(), message: "分享中未找到可播放文件".into() })?;

        Ok(ResolvedTarget {
            fid: picked.fid.clone(),
            name: picked.name.clone(),
            size: picked.size,
            etag: picked.extra.get("etag").cloned().unwrap_or_default(),
            s3_key_flag: picked.extra.get("s3_key_flag").cloned().unwrap_or_default(),
        })
    }
}

async fn resolve_token(ctx: &PanContext<'_>) -> Result<(String, Option<BTreeMap<String, String>>), PanError> {
    if let Some(tok) = cred_str(ctx.creds, &["token", "access_token"]) {
        return Ok((tok.into(), None));
    }
    let Some(passport) = cred_str(ctx.creds, &["passport"]) else {
        return Err(PanError::AuthRequired { pan: "p123".into(), message: "未配置 123 云盘 Token 或账号密码".into() });
    };
    let Some(password) = cred_str(ctx.creds, &["password"]) else {
        return Err(PanError::AuthRequired { pan: "p123".into(), message: "未配置 123 云盘密码".into() });
    };
    sign_in(ctx, passport, password).await
}

async fn try_optional_sign_in(ctx: &PanContext<'_>) -> (Option<String>, Option<BTreeMap<String, String>>) {
    let (Some(p), Some(pw)) = (cred_str(ctx.creds, &["passport"]), cred_str(ctx.creds, &["password"])) else {
        return (None, None);
    };
    match sign_in(ctx, p, pw).await {
        Ok((tok, creds)) => (Some(tok), creds),
        Err(_) => (None, None),
    }
}

async fn sign_in(
    ctx: &PanContext<'_>,
    passport: &str,
    password: &str,
) -> Result<(String, Option<BTreeMap<String, String>>), PanError> {
    let url = format!("{P123_API_BASE}/user/sign_in");
    let body = serde_json::to_vec(&json!({ "passport": passport, "password": password, "remember": true }))
        .unwrap_or_default();
    let json = p123_request(ctx, "POST", &url, None, Some(body)).await?;
    ensure_api_ok(&json, true)?;

    let token = json_str(json.get("data").unwrap_or(&Value::Null), &["token"])
        .ok_or_else(|| auth_error(true))?;
    let updated = BTreeMap::from([
        ("token".into(), token.clone()),
        ("passport".into(), passport.into()),
        ("password".into(), password.into()),
    ]);
    Ok((token, Some(updated)))
}

async fn fetch_download_url(ctx: &PanContext<'_>, url: &str, token: Option<&str>) -> Result<String, PanError> {
    let json = p123_request(ctx, "GET", url, token, None).await?;
    ensure_api_ok(&json, token.is_some())?;
    let data = json.get("data").unwrap_or(&Value::Null);
    json_str(data, &["DownloadURL", "DownloadUrl"])
        .ok_or_else(|| PanError::ShareInvalid { pan: "p123".into(), message: "未获取到 123 云盘下载直链".into() })
}

fn parse_info_list(json: &Value, parent_id: &str) -> Vec<PanShareFile> {
    let Some(items) = json.get("data").and_then(|d| d.get("InfoList")).and_then(Value::as_array) else {
        return Vec::new();
    };
    let mut out = Vec::with_capacity(items.len());
    for item in items {
        let (Some(fid), Some(name)) = (json_str(item, &["FileId", "fileId"]), json_str(item, &["FileName", "fileName"])) else {
            continue;
        };
        let is_dir = json_u64(item, "Type") == Some(1);
        let mut extra = BTreeMap::new();
        if let Some(etag) = json_str(item, &["Etag", "etag"]) {
            extra.insert("etag".into(), etag);
        }
        if let Some(s3) = json_str(item, &["S3KeyFlag", "s3KeyFlag"]) {
            extra.insert("s3_key_flag".into(), s3);
        }
        out.push(PanShareFile {
            fid,
            name,
            is_dir,
            size: if is_dir { 0 } else { json_u64(item, "Size").unwrap_or(0) },
            fid_token: None,
            pdir_fid: Some(parent_id.into()),
            extra,
        });
    }
    out
}

async fn p123_request(
    ctx: &PanContext<'_>,
    method: &str,
    url: &str,
    token: Option<&str>,
    body: Option<Vec<u8>>,
) -> Result<Value, PanError> {
    let headers = p123_headers(token, body.is_some());
    let (status, _, text) = http_text_request(ctx, method, url, headers, body, "p123").await?;
    if status == 401 || status == 403 {
        return Err(auth_error(token.is_some()));
    }
    let json = if text.trim().is_empty() {
        Value::Null
    } else {
        serde_json::from_str(&text)
            .map_err(|err| PanError::Network { pan: "p123".into(), message: format!("HTTP {status} JSON 解析失败: {err}") })?
    };
    if status >= 400 {
        return Err(PanError::Network { pan: "p123".into(), message: format!("123 云盘接口 HTTP {status}") });
    }
    Ok(json)
}

fn ensure_api_ok(json: &Value, has_auth: bool) -> Result<(), PanError> {
    let Some(code) = json.get("code").and_then(Value::as_i64) else { return Ok(()) };
    if code == 0 {
        return Ok(());
    }
    if code == 401 || code == 403 {
        return Err(auth_error(has_auth));
    }
    let msg = json_str(json, &["message", "msg"]).unwrap_or_else(|| format!("123 云盘错误 ({code})"));
    Err(PanError::ShareInvalid { pan: "p123".into(), message: msg })
}

fn auth_error(has_auth: bool) -> PanError {
    if has_auth {
        PanError::AuthExpired { pan: "p123".into(), message: "123 云盘凭证已失效，请重新登录".into() }
    } else {
        PanError::AuthRequired { pan: "p123".into(), message: "该 123 云盘操作需要登录凭证".into() }
    }
}

fn hdr(name: &str, value: &str) -> HeaderEntry {
    HeaderEntry { name: name.into(), value: value.into() }
}

fn p123_headers(token: Option<&str>, has_json_body: bool) -> Vec<HeaderEntry> {
    let mut headers = vec![
        hdr("User-Agent", CHROME_UA),
        hdr("Accept", "application/json"),
        hdr("Referer", P123_REFERER),
        hdr("platform", "web"),
        hdr("app-version", "3"),
    ];
    if has_json_body {
        headers.push(hdr("Content-Type", "application/json"));
    }
    if let Some(raw) = token {
        let val = if raw.len() >= 7 && raw[..7].eq_ignore_ascii_case("bearer ") {
            raw.into()
        } else {
            format!("Bearer {raw}")
        };
        headers.push(hdr("Authorization", &val));
    }
    headers
}

fn build_url(base: &str, params: &[(&str, &str)]) -> Result<String, PanError> {
    Url::parse_with_params(base, params)
        .map(|u| u.to_string())
        .map_err(|err| PanError::Network { pan: "p123".into(), message: format!("构造请求 URL 失败: {err}") })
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
        .then(|| name.trim().rsplit_once('.').map(|(_, e)| e.to_ascii_lowercase()))
        .flatten()
}

#[cfg(test)]
mod tests {
    use iris_model::IrisError;
    use iris_net::{BoxFuture, HttpFetcher, HttpRequest, HttpResponse};
    use tokio_util::sync::CancellationToken;

    use super::*;

    struct MockFetcher(Box<dyn Fn(&HttpRequest) -> HttpResponse + Send + Sync>);

    impl HttpFetcher for MockFetcher {
        fn get_text<'a>(&'a self, _: &'a str, _: &'a [HeaderEntry], _: CancellationToken) -> BoxFuture<'a, Result<String, IrisError>> {
            Box::pin(async { Ok(String::new()) })
        }
        fn send_request<'a>(&'a self, req: HttpRequest, _: CancellationToken) -> BoxFuture<'a, Result<HttpResponse, IrisError>> {
            let resp = (self.0)(&req);
            Box::pin(async move { Ok(resp) })
        }
    }

    fn json_resp(status: u16, body: &str) -> HttpResponse {
        HttpResponse { status, headers: Vec::new(), body: body.as_bytes().to_vec() }
    }

    #[tokio::test]
    async fn public_share_list_and_resolve_play_without_auth() {
        let fetcher = MockFetcher(Box::new(|req| {
            if req.url.contains("/share/get") {
                return json_resp(200, r#"{"code":0,"data":{"InfoList":[{"FileId":101,"FileName":"合集","Type":1,"Size":0},{"FileId":202,"FileName":"01.mkv","Type":0,"Size":4096,"Etag":"md5abc","S3KeyFlag":"s3-1"}]}}"#);
            }
            if req.url.contains("/share/download/info") {
                return json_resp(200, r#"{"code":0,"data":{"DownloadUrl":"https://cdn.123pan.com/direct.mkv"}}"#);
            }
            json_resp(404, "{}")
        }));

        let creds = BTreeMap::new();
        let ctx = PanContext { fetcher: &fetcher, creds: &creds, cancel: CancellationToken::new() };
        let share = PanShareRef { pan: "p123".into(), share_id: "key123".into(), pwd: Some("abcd".into()), raw_url: String::new() };

        let listed = P123Driver.list_share(&ctx, &share, None).await.unwrap();
        assert_eq!(listed.files.len(), 2);
        assert!(listed.files[0].is_dir);
        assert_eq!(listed.files[1].fid, "202");
        assert_eq!(listed.files[1].extra.get("etag").map(String::as_str), Some("md5abc"));
        assert_eq!(listed.files[1].extra.get("s3_key_flag").map(String::as_str), Some("s3-1"));

        let token = PanEpisodeToken {
            pan: "p123".into(), share_id: "key123".into(), pwd: Some("abcd".into()),
            fid: None, name: None, size: 0, fid_token: None, pdir_fid: None, extra: BTreeMap::new(),
        };
        let resolved = P123Driver.resolve_play(&ctx, &token).await.unwrap();
        assert_eq!(resolved.streams[0].url, "https://cdn.123pan.com/direct.mkv");
        assert_eq!(resolved.streams[0].quality, "original");
        assert!(resolved.streams[0].needs_proxy);
        assert_eq!(resolved.streams[0].format.as_deref(), Some("mkv"));
    }

    #[tokio::test]
    async fn verify_exchanges_passport_password_and_returns_updated_creds() {
        let fetcher = MockFetcher(Box::new(|req| {
            if req.url.contains("/user/sign_in") {
                return json_resp(200, r#"{"code":0,"data":{"token":"jwt-new-token"}}"#);
            }
            if req.url.contains("/user/info") {
                let ok = req.headers.iter().any(|h| h.name.eq_ignore_ascii_case("authorization") && h.value == "Bearer jwt-new-token");
                if !ok { return json_resp(401, "{}"); }
                return json_resp(200, r#"{"code":0,"data":{"Nickname":"123用户","SpaceUsed":2048,"SpacePermanent":2147483648,"Vip":true}}"#);
            }
            json_resp(404, "{}")
        }));

        let creds = BTreeMap::from([("passport".into(), "13800138000".into()), ("password".into(), "secret".into())]);
        let ctx = PanContext { fetcher: &fetcher, creds: &creds, cancel: CancellationToken::new() };
        let outcome = P123Driver.verify(&ctx).await.unwrap();
        assert!(outcome.result.valid);
        assert_eq!(outcome.result.nickname.as_deref(), Some("123用户"));
        assert_eq!(outcome.result.is_vip, Some(true));
        assert_eq!(outcome.result.used_bytes, Some(2048));
        assert_eq!(outcome.result.total_bytes, Some(2147483648));
        let updated = outcome.updated_creds.unwrap();
        assert_eq!(updated.get("token").map(String::as_str), Some("jwt-new-token"));
        assert_eq!(updated.get("passport").map(String::as_str), Some("13800138000"));
        assert_eq!(updated.get("password").map(String::as_str), Some("secret"));
    }
}
