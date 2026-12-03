use std::collections::BTreeMap;
use std::sync::atomic::{AtomicU64, Ordering};

use base64::Engine;
use iris_model::{HeaderEntry, PanCapability, PanVerifyResult};
use iris_net::HttpRequest;
use serde_json::{Value, json};
use url::Url;

use crate::detect::is_video_filename;
use crate::driver::{
    PanContext, PanDriver, PanEpisodeToken, PanError, PanPlayResolved, PanResolvedStream,
    PanShareFile, PanShareListOutcome, PanShareRef, PanVerifyOutcome, cred_str, http_text_request,
    now_millis,
};
use crate::drivers::{capability, crypto_util, field};

const P123_LOGIN_URL: &str = "https://login.123pan.com/api/user/sign_in";
const P123_API_BASE: &str = "https://yun.123pan.com/b/api";
const P123_ORIGIN: &str = "https://yun.123pan.com";
const P123_REFERER: &str = "https://yun.123pan.com/";
const P123_LOGIN_UA: &str = "Dart/2.19(dart:io)-irisoptic";
const CHROME_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

static SIGN_RAND_SEQ: AtomicU64 = AtomicU64::new(1);

/// Native driver for 123 Cloud Drive (`123pan.com` / `123865.com` / `123684.com` / etc.).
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
                    "passport",
                    "手机号 / 邮箱",
                    "text",
                    false,
                    "填写 123 云盘手机号或邮箱，保存时自动登录换取 Token；公开分享也可免登播放",
                ),
                field("password", "密码", "password", false, ""),
                field(
                    "token",
                    "Access Token（风控兜底）",
                    "password",
                    false,
                    "若账号触发风控要求短信/微信验证，可从网页端登录后复制 Bearer Token 填入",
                ),
            ],
        )
    }

    fn requires_auth_for_list(&self) -> bool {
        false
    }

    async fn verify(&self, ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError> {
        let (mut token, mut updated_creds) = resolve_token(ctx).await?;
        let url = sign_api_url(&format!("{P123_API_BASE}/user/info"))?;
        let json = match p123_request(ctx, "GET", &url, Some(&token), None).await {
            Ok(v) if ensure_api_ok(&v, true).is_ok() => v,
            Ok(_) | Err(PanError::AuthExpired { .. }) => {
                // Stored token expired — retry sign_in if passport+password are present.
                let (Some(passport), Some(password)) =
                    (cred_str(ctx.creds, &["passport"]), cred_str(ctx.creds, &["password"]))
                else {
                    return Err(auth_error(true));
                };
                let (fresh_tok, fresh_creds) = sign_in(ctx, passport, password).await?;
                token = fresh_tok;
                updated_creds = fresh_creds;
                let retry_url = sign_api_url(&format!("{P123_API_BASE}/user/info"))?;
                let retry_json = p123_request(ctx, "GET", &retry_url, Some(&token), None).await?;
                ensure_api_ok(&retry_json, true)?;
                retry_json
            }
            Err(err) => return Err(err),
        };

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
        let (token, updated_creds) = optional_token(ctx).await;
        let parent_id = dir_fid.unwrap_or("0");
        let pwd = share.pwd.as_deref().unwrap_or("");
        let raw_url = build_url(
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
        let url = sign_api_url(&raw_url)?;
        let json = p123_request(ctx, "GET", &url, token.as_deref(), None).await?;
        ensure_api_ok(&json, token.is_some())?;
        Ok(PanShareListOutcome {
            files: parse_info_list(&json, parent_id),
            updated_creds,
        })
    }

    async fn resolve_play(
        &self,
        ctx: &PanContext<'_>,
        token: &PanEpisodeToken,
    ) -> Result<PanPlayResolved, PanError> {
        let target = self.ensure_play_target(ctx, token).await?;
        let (auth_token, mut updated_creds) = optional_token(ctx).await;
        let pwd = token.pwd.as_deref().unwrap_or("");
        let size_str = target.size.to_string();

        let raw_share_dl = build_url(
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
        let share_dl_url = sign_api_url(&raw_share_dl)?;

        let (dl_url, stream_referer) = match fetch_download_url(ctx, &share_dl_url, auth_token.as_deref()).await {
            Ok(pair) => pair,
            Err(first_err) => {
                let (fb_tok, exchanged) = if auth_token.is_some() {
                    (auth_token, None)
                } else {
                    try_optional_sign_in(ctx).await
                };
                if exchanged.is_some() {
                    updated_creds = exchanged;
                }
                let raw_fb = build_url(
                    &format!("{P123_API_BASE}/file/download_info"),
                    &[
                        ("driveId", "0"),
                        ("etag", &target.etag),
                        ("fileId", &target.fid),
                        ("fileName", &target.name),
                        ("type", "0"),
                    ],
                )?;
                let fb_url = sign_api_url(&raw_fb)?;
                fetch_download_url(ctx, &fb_url, fb_tok.as_deref()).await.map_err(|_| first_err)?
            }
        };

        Ok(PanPlayResolved {
            pan: "p123".into(),
            streams: vec![PanResolvedStream {
                quality: "original".into(),
                label: "原画".into(),
                url: dl_url,
                headers: vec![hdr("Referer", &stream_referer), hdr("User-Agent", CHROME_UA)],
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
        return Err(PanError::AuthRequired { pan: "p123".into(), message: "未配置 123 云盘手机号/邮箱或 Token".into() });
    };
    let Some(password) = cred_str(ctx.creds, &["password"]) else {
        return Err(PanError::AuthRequired { pan: "p123".into(), message: "未配置 123 云盘密码".into() });
    };
    sign_in(ctx, passport, password).await
}

async fn optional_token(ctx: &PanContext<'_>) -> (Option<String>, Option<BTreeMap<String, String>>) {
    if let Some(tok) = cred_str(ctx.creds, &["token", "access_token"]) {
        return (Some(tok.into()), None);
    }
    try_optional_sign_in(ctx).await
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
    let payload = if passport.contains('@') {
        json!({ "mail": passport, "password": password, "type": 2 })
    } else {
        json!({ "passport": passport, "password": password, "remember": true })
    };
    let body = serde_json::to_vec(&payload).unwrap_or_default();
    let headers = vec![
        hdr("Origin", P123_ORIGIN),
        hdr("Referer", P123_REFERER),
        hdr("User-Agent", P123_LOGIN_UA),
        hdr("Accept", "application/json"),
        hdr("Content-Type", "application/json"),
        hdr("platform", "web"),
        hdr("app-version", "3"),
    ];
    let (status, _, text) = http_text_request(ctx, "POST", P123_LOGIN_URL, headers, Some(body), "p123").await?;
    let json: Value = serde_json::from_str(&text)
        .map_err(|err| PanError::Network { pan: "p123".into(), message: format!("123 登录响应解析失败 (HTTP {status}): {err}") })?;
    let code = json.get("code").and_then(Value::as_i64).unwrap_or(-1);
    if code != 200 && code != 0 {
        let msg = json_str(&json, &["message", "msg"]).unwrap_or_else(|| format!("123 云盘登录失败 (code={code})"));
        return Err(PanError::AuthExpired { pan: "p123".into(), message: msg });
    }

    let token = json_str(json.get("data").unwrap_or(&Value::Null), &["token"])
        .ok_or_else(|| auth_error(true))?;
    let updated = BTreeMap::from([
        ("token".into(), token.clone()),
        ("passport".into(), passport.into()),
        ("password".into(), password.into()),
    ]);
    Ok((token, Some(updated)))
}

async fn fetch_download_url(
    ctx: &PanContext<'_>,
    url: &str,
    token: Option<&str>,
) -> Result<(String, String), PanError> {
    let json = p123_request(ctx, "GET", url, token, None).await?;
    ensure_api_ok(&json, token.is_some())?;
    let data = json.get("data").unwrap_or(&Value::Null);
    let raw_dl = json_str(data, &["DownloadURL", "DownloadUrl"])
        .ok_or_else(|| PanError::ShareInvalid { pan: "p123".into(), message: "未获取到 123 云盘下载直链".into() })?;
    resolve_redirect_download_url(ctx, &raw_dl).await
}

/// Decodes `params` base64 query parameter (if present) and resolves the final 302/JSON CDN URL.
async fn resolve_redirect_download_url(
    ctx: &PanContext<'_>,
    raw_download_url: &str,
) -> Result<(String, String), PanError> {
    let Ok(parsed) = Url::parse(raw_download_url) else {
        return Ok((raw_download_url.to_string(), P123_REFERER.to_string()));
    };
    let origin_referer = parsed
        .host_str()
        .map(|h| format!("{}://{h}/", parsed.scheme()))
        .unwrap_or_else(|| P123_REFERER.to_string());

    let encoded_params = parsed
        .query_pairs()
        .find(|(k, _)| k == "params")
        .map(|(_, v)| v.into_owned());
    let Some(params_b64) = encoded_params.filter(|s| !s.is_empty()) else {
        return Ok((raw_download_url.to_string(), origin_referer));
    };

    let Ok(decoded_bytes) = base64::engine::general_purpose::STANDARD.decode(params_b64.trim()) else {
        return Ok((raw_download_url.to_string(), origin_referer));
    };
    let Ok(decoded_url) = String::from_utf8(decoded_bytes) else {
        return Ok((raw_download_url.to_string(), origin_referer));
    };
    let candidate = decoded_url.trim().to_string();
    if !candidate.starts_with("http://") && !candidate.starts_with("https://") {
        return Ok((raw_download_url.to_string(), origin_referer));
    }

    let req = HttpRequest {
        method: "GET".into(),
        url: candidate.clone(),
        headers: vec![hdr("Referer", P123_REFERER), hdr("User-Agent", CHROME_UA)],
        body: None,
        follow_redirects: false,
        timeout_ms: Some(15_000),
    };
    let Ok(resp) = ctx.fetcher.send_request(req, ctx.cancel.clone()).await else {
        return Ok((candidate, origin_referer));
    };
    if (300..400).contains(&resp.status) {
        if let Some(loc) = resp
            .headers
            .iter()
            .find(|h| h.name.eq_ignore_ascii_case("location"))
            .map(|h| h.value.trim())
            .filter(|s| !s.is_empty())
        {
            return Ok((loc.to_string(), origin_referer));
        }
    } else if (200..300).contains(&resp.status)
        && let Ok(body_json) = serde_json::from_slice::<Value>(&resp.body)
        && let Some(redir) = json_str(body_json.get("data").unwrap_or(&Value::Null), &["redirect_url", "redirectUrl"])
    {
        return Ok((redir, origin_referer));
    }
    Ok((candidate, origin_referer))
}

/// Appends 123Pan's CRC32 request signature query pair (`{timeSign}={ts}-{rand}-{dataSign}`).
fn sign_api_url(raw_url: &str) -> Result<String, PanError> {
    let mut parsed = Url::parse(raw_url)
        .map_err(|err| PanError::Network { pan: "p123".into(), message: format!("签名 URL 无效: {err}") })?;
    let (k, v) = compute_sign_pair(parsed.path(), "web", "3");
    parsed.query_pairs_mut().append_pair(&k, &v);
    Ok(parsed.to_string())
}

fn compute_sign_pair(path: &str, os: &str, version: &str) -> (String, String) {
    const TABLE: [u8; 10] = [b'a', b'd', b'e', b'f', b'g', b'h', b'l', b'm', b'y', b'i'];
    let (unix_secs, year, month, day, hour, minute) = crypto_util::now_cst_parts();
    let seq = SIGN_RAND_SEQ.fetch_add(1, Ordering::Relaxed);
    let rand_num = ((now_millis().wrapping_mul(1_103_515_245).wrapping_add(seq)) % 10_000_000) as u32;

    let digits = format!("{year:04}{month:02}{day:02}{hour:02}{minute:02}");
    let mapped: Vec<u8> = digits
        .bytes()
        .map(|b| TABLE[usize::from(b.saturating_sub(b'0').min(9))])
        .collect();
    let time_sign = crypto_util::crc32_ieee(&mapped).to_string();
    let data = format!("{unix_secs}|{rand_num}|{path}|{os}|{version}|{time_sign}");
    let data_sign = crypto_util::crc32_ieee(data.as_bytes()).to_string();
    (time_sign, format!("{unix_secs}-{rand_num}-{data_sign}"))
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
    if code == 0 || code == 200 {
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
        hdr("Origin", P123_ORIGIN),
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
    async fn public_share_list_and_resolve_play_decodes_params_redirect() {
        let mid_url = "https://download-v2.123pan.cn/mid?token=1";
        let params_b64 = base64::engine::general_purpose::STANDARD.encode(mid_url);
        let dl_json = format!(
            r#"{{"code":0,"data":{{"DownloadURL":"https://cdn.123pan.com/dl?params={params_b64}"}}}}"#
        );
        let fetcher = MockFetcher(Box::new(move |req| {
            if req.url.contains("yun.123pan.com/b/api/share/get") {
                return json_resp(200, r#"{"code":0,"data":{"InfoList":[{"FileId":101,"FileName":"合集","Type":1,"Size":0},{"FileId":202,"FileName":"01.mkv","Type":0,"Size":4096,"Etag":"md5abc","S3KeyFlag":"s3-1"}]}}"#);
            }
            if req.url.contains("yun.123pan.com/b/api/share/download/info") {
                return json_resp(200, &dl_json);
            }
            if req.url == mid_url {
                return HttpResponse {
                    status: 302,
                    headers: vec![hdr("Location", "https://final-cdn.123pan.cn/video.mkv")],
                    body: Vec::new(),
                };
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

        let token = PanEpisodeToken {
            pan: "p123".into(), share_id: "key123".into(), pwd: Some("abcd".into()),
            fid: None, name: None, size: 0, fid_token: None, pdir_fid: None, extra: BTreeMap::new(),
        };
        let resolved = P123Driver.resolve_play(&ctx, &token).await.unwrap();
        assert_eq!(resolved.streams[0].url, "https://final-cdn.123pan.cn/video.mkv");
        assert_eq!(resolved.streams[0].format.as_deref(), Some("mkv"));
    }

    #[tokio::test]
    async fn verify_uses_login_domain_code_200_and_email_payload() {
        let fetcher = MockFetcher(Box::new(|req| {
            if req.url == P123_LOGIN_URL {
                let body = String::from_utf8_lossy(req.body.as_deref().unwrap_or_default());
                assert!(body.contains("\"mail\":\"u@example.com\"") && body.contains("\"type\":2"));
                return json_resp(200, r#"{"code":200,"data":{"token":"jwt-new-token"}}"#);
            }
            if req.url.starts_with("https://yun.123pan.com/b/api/user/info") {
                let ok = req.headers.iter().any(|h| h.name.eq_ignore_ascii_case("authorization") && h.value == "Bearer jwt-new-token");
                if !ok { return json_resp(401, "{}"); }
                return json_resp(200, r#"{"code":0,"data":{"Nickname":"123用户","SpaceUsed":2048,"SpacePermanent":2147483648,"Vip":true}}"#);
            }
            json_resp(404, "{}")
        }));

        let creds = BTreeMap::from([("passport".into(), "u@example.com".into()), ("password".into(), "secret".into())]);
        let ctx = PanContext { fetcher: &fetcher, creds: &creds, cancel: CancellationToken::new() };
        let outcome = P123Driver.verify(&ctx).await.unwrap();
        assert!(outcome.result.valid);
        assert_eq!(outcome.result.nickname.as_deref(), Some("123用户"));
        assert_eq!(outcome.updated_creds.unwrap().get("token").map(String::as_str), Some("jwt-new-token"));
    }
}
