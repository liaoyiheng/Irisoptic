use std::collections::BTreeMap;

use base64::{Engine as _, engine::general_purpose::STANDARD as BASE64};
use iris_model::{HeaderEntry, PanCapability, PanVerifyResult};
use serde_json::{Value, json};

use crate::detect::is_video_filename;
use crate::driver::{
    PanContext, PanDriver, PanEpisodeToken, PanError, PanPlayResolved, PanResolvedStream,
    PanShareFile, PanShareListOutcome, PanShareRef, PanVerifyOutcome, cred_str, http_text_request,
};
use crate::drivers::crypto_util::{md5_hex, now_cst_parts};
use crate::drivers::{capability, field};

const P139_OUTLINK_BASE: &str = "https://share-kd-njs.yun.139.com/yun-share/richlifeApp/devapp/IOutLink";
const P139_QUOTA_URL: &str = "https://user-njs.yun.139.com/user/disk/quota/detail";
const P139_FILE_LIST_URL: &str = "https://personal-kd-njs.yun.139.com/hcy/file/list";
const P139_REFERER: &str = "https://yun.139.com/w/";
const P139_ORIGIN: &str = "https://yun.139.com";
const CHROME_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

/// Native driver for China Mobile Cloud Drive (`yun.139.com` / `caiyun.139.com`).
pub struct P139Driver;

#[async_trait::async_trait]
impl PanDriver for P139Driver {
    fn id(&self) -> &'static str {
        "p139"
    }

    fn display_name(&self) -> &'static str {
        "移动云盘"
    }

    fn capability(&self) -> PanCapability {
        capability(
            self.id(),
            self.display_name(),
            vec![
                field(
                    "authorization",
                    "Authorization",
                    "password",
                    false,
                    "公开外链免登直取；私密分享粘贴 yun.139.com 请求头 Authorization（可省略 Basic 前缀）",
                ),
                field(
                    "cookie",
                    "Cookie",
                    "password",
                    false,
                    "可选备用凭证",
                ),
            ],
        )
    }

    fn requires_auth_for_list(&self) -> bool {
        false
    }

    async fn verify(&self, ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError> {
        let (raw_auth, cookie) = read_creds(ctx);
        if raw_auth.is_none() && cookie.is_none() {
            return Err(PanError::AuthRequired {
                pan: "p139".into(),
                message: "未配置移动云盘 Authorization 或 Cookie".into(),
            });
        }
        let normalized_auth = raw_auth.map(normalize_basic_auth);
        let parsed_meta = raw_auth.and_then(decode_auth_meta);
        if let Some(meta) = &parsed_meta
            && meta.expired
        {
            return Err(PanError::AuthExpired {
                pan: "p139".into(),
                message: "移动云盘 Authorization 已过期，请重新从网页端获取".into(),
            });
        }

        let auth_ref = normalized_auth.as_deref();
        let json = match p139_signed_post_json(ctx, P139_QUOTA_URL, json!({}), auth_ref, cookie, true).await {
            Ok(v) => v,
            Err(PanError::Network { .. }) => {
                let fallback_body = json!({
                    "parentFileId": "/",
                    "pageInfo": { "pageSize": 1, "pageCursor": "" }
                });
                p139_signed_post_json(ctx, P139_FILE_LIST_URL, fallback_body, auth_ref, cookie, true).await?
            }
            Err(err) => return Err(err),
        };

        ensure_verify_ok(&json)?;
        let data = json.get("data").unwrap_or(&Value::Null);
        let user_info = data.get("userInfo").unwrap_or(&Value::Null);
        let nickname = json_str(data, &["userName", "nickName", "nickname", "account"])
            .or_else(|| json_str(user_info, &["userName", "nickName", "nickname"]))
            .or_else(|| parsed_meta.and_then(|m| m.masked_account));
        let used_bytes = json_u64(data, "usedSize")
            .or_else(|| data.pointer("/quotaInfo/usedSize").and_then(val_u64));
        let total_bytes = json_u64(data, "totalSize")
            .or_else(|| data.pointer("/quotaInfo/totalSize").and_then(val_u64));

        Ok(PanVerifyOutcome {
            result: PanVerifyResult {
                valid: true,
                nickname,
                is_vip: None,
                vip_expire_at: None,
                used_bytes,
                total_bytes,
                error_code: None,
                message: None,
            },
            updated_creds: None,
        })
    }

    async fn list_share(
        &self,
        ctx: &PanContext<'_>,
        share: &PanShareRef,
        dir_fid: Option<&str>,
    ) -> Result<PanShareListOutcome, PanError> {
        let (raw_auth, cookie) = read_creds(ctx);
        let normalized_auth = raw_auth.map(normalize_basic_auth);
        let has_creds = normalized_auth.is_some() || cookie.is_some();
        let p_ca_id = dir_fid.unwrap_or("root");
        let url = format!("{P139_OUTLINK_BASE}/getOutLinkInfoV6");
        let body = json!({
            "getOutLinkInfoReq": {
                "account": "",
                "linkID": share.share_id,
                "passwd": share.pwd.as_deref().unwrap_or(""),
                "caSrt": 1,
                "coSrt": 1,
                "srtDr": 0,
                "bNum": 1,
                "pCaID": p_ca_id,
                "eNum": 200,
            }
        });

        let json = p139_outlink_post_json(ctx, &url, body, normalized_auth.as_deref(), cookie, has_creds).await?;
        ensure_outlink_ok(&json, has_creds)?;
        Ok(PanShareListOutcome {
            files: parse_outlink_items(&json, p_ca_id),
            updated_creds: None,
        })
    }

    async fn resolve_play(
        &self,
        ctx: &PanContext<'_>,
        token: &PanEpisodeToken,
    ) -> Result<PanPlayResolved, PanError> {
        let (raw_auth, cookie) = read_creds(ctx);
        let normalized_auth = raw_auth.map(normalize_basic_auth);
        let has_creds = normalized_auth.is_some() || cookie.is_some();
        let (fid, name) = self.ensure_play_target(ctx, token).await?;

        let url = format!("{P139_OUTLINK_BASE}/dlGetDownloadUrl");
        let body = json!({
            "dlGetDownloadUrlReq": {
                "linkID": token.share_id,
                "passwd": token.pwd.as_deref().unwrap_or(""),
                "coIDLst": [fid],
                "caIDLst": [],
            }
        });

        let json = p139_outlink_post_json(ctx, &url, body, normalized_auth.as_deref(), cookie, has_creds).await?;
        ensure_outlink_ok(&json, has_creds)?;

        let data = json.get("data").unwrap_or(&Value::Null);
        let dl_url = json_str(data, &["redrUrl", "downloadUrl", "url"])
            .ok_or_else(|| PanError::ShareInvalid { pan: "p139".into(), message: "未获取到移动云盘下载直链".into() })?;

        Ok(PanPlayResolved {
            pan: "p139".into(),
            streams: vec![PanResolvedStream {
                quality: "original".into(),
                label: "原画".into(),
                url: dl_url,
                headers: vec![hdr("Referer", P139_REFERER), hdr("User-Agent", CHROME_UA)],
                format: name.as_deref().and_then(video_ext),
                adaptive: false,
                needs_proxy: true,
                ttl_seconds: 1800,
            }],
            updated_creds: None,
        })
    }
}

impl P139Driver {
    async fn ensure_play_target(
        &self,
        ctx: &PanContext<'_>,
        token: &PanEpisodeToken,
    ) -> Result<(String, Option<String>), PanError> {
        if let Some(fid) = token.fid.as_deref().filter(|s| !s.is_empty()) {
            return Ok((fid.into(), token.name.clone()));
        }

        let share = PanShareRef {
            pan: "p139".into(),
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
            .ok_or_else(|| PanError::ShareInvalid { pan: "p139".into(), message: "分享中未找到可播放文件".into() })?;

        Ok((picked.fid.clone(), Some(picked.name.clone())))
    }
}

struct DecodedAuthMeta {
    masked_account: Option<String>,
    expired: bool,
}

fn read_creds<'a>(ctx: &'a PanContext<'_>) -> (Option<&'a str>, Option<&'a str>) {
    (cred_str(ctx.creds, &["authorization"]), cred_str(ctx.creds, &["cookie"]))
}

pub(crate) fn normalize_basic_auth(raw: &str) -> String {
    let trimmed = raw.trim();
    if trimmed.to_ascii_lowercase().starts_with("basic ") || trimmed.to_ascii_lowercase().starts_with("bearer ") {
        trimmed.to_string()
    } else {
        format!("Basic {trimmed}")
    }
}

fn decode_auth_meta(raw: &str) -> Option<DecodedAuthMeta> {
    let token = raw
        .trim()
        .strip_prefix("Basic ")
        .or_else(|| raw.trim().strip_prefix("basic "))
        .unwrap_or(raw.trim());
    let decoded = String::from_utf8(BASE64.decode(token.as_bytes()).ok()?).ok()?;
    let splits: Vec<&str> = decoded.split(':').collect();
    if splits.len() < 3 {
        return None;
    }
    let account = splits[1].trim();
    let masked_account = if account.len() >= 7 {
        Some(format!("{}****{}", &account[..3], &account[account.len() - 4..]))
    } else if !account.is_empty() {
        Some(account.to_string())
    } else {
        None
    };
    let parts: Vec<&str> = splits[2].split('|').collect();
    let expired = parts
        .get(3)
        .and_then(|s| s.trim().parse::<i64>().ok())
        .is_some_and(|exp_ms| {
            let (now_secs, _, _, _, _, _) = now_cst_parts();
            exp_ms > 1_000_000_000_000 && exp_ms < now_secs * 1000
        });
    Some(DecodedAuthMeta { masked_account, expired })
}

async fn p139_signed_post_json(
    ctx: &PanContext<'_>,
    url: &str,
    body: Value,
    auth: Option<&str>,
    cookie: Option<&str>,
    has_creds: bool,
) -> Result<Value, PanError> {
    let body_str = serde_json::to_string(&body).unwrap_or_else(|_| "{}".into());
    let (unix_secs, year, month, day, hour, minute) = now_cst_parts();
    let second = (unix_secs + 8 * 3600).rem_euclid(60);
    let ts = format!("{year:04}-{month:02}-{day:02} {hour:02}:{minute:02}:{second:02}");
    let rand_str = format!("iris{:012x}", unix_secs as u64);
    let sign = cal_mcloud_sign(&body_str, &ts, &rand_str);
    let mut headers = p139_headers(auth, cookie);
    headers.extend([
        hdr("CMS-DEVICE", "default"),
        hdr("mcloud-channel", "1000101"),
        hdr("mcloud-client", "10701"),
        hdr("mcloud-sign", &format!("{ts},{rand_str},{sign}")),
        hdr("mcloud-version", "7.14.0"),
        hdr("Origin", P139_ORIGIN),
        hdr("x-DeviceInfo", "||9|7.14.0|chrome|124.0.0.0|||windows 10||zh-CN|||"),
        hdr("x-huawei-channelSrc", "10000034"),
        hdr("x-inner-ntwk", "2"),
        hdr("x-m4c-caller", "PC"),
        hdr("x-m4c-src", "10002"),
        hdr("x-SvcType", "1"),
        hdr("Inner-Hcy-Router-Https", "1"),
    ]);
    send_p139_json(ctx, url, headers, body_str.into_bytes(), has_creds).await
}

async fn p139_outlink_post_json(
    ctx: &PanContext<'_>,
    url: &str,
    body: Value,
    auth: Option<&str>,
    cookie: Option<&str>,
    has_creds: bool,
) -> Result<Value, PanError> {
    let payload = serde_json::to_vec(&body).unwrap_or_default();
    send_p139_json(ctx, url, p139_headers(auth, cookie), payload, has_creds).await
}

async fn send_p139_json(
    ctx: &PanContext<'_>,
    url: &str,
    headers: Vec<HeaderEntry>,
    payload: Vec<u8>,
    has_creds: bool,
) -> Result<Value, PanError> {
    let (status, _, text) =
        http_text_request(ctx, "POST", url, headers, Some(payload), "p139").await?;
    if status == 401 || status == 403 {
        return Err(auth_error(has_creds));
    }
    let json = if text.trim().is_empty() {
        Value::Null
    } else {
        serde_json::from_str(&text)
            .map_err(|err| PanError::Network { pan: "p139".into(), message: format!("HTTP {status} JSON 解析失败: {err}") })?
    };
    if status >= 400 {
        return Err(PanError::Network { pan: "p139".into(), message: format!("移动云盘接口 HTTP {status}") });
    }
    Ok(json)
}

/// Computes OpenList-compatible `mcloud-sign` digest for China Mobile 139 personal APIs.
pub(crate) fn cal_mcloud_sign(body: &str, ts: &str, rand_str: &str) -> String {
    let encoded = encode_uri_component(body);
    let mut chars: Vec<char> = encoded.chars().collect();
    chars.sort_unstable();
    let sorted: String = chars.into_iter().collect();
    let b64 = BASE64.encode(sorted.as_bytes());
    let combined = format!("{}{}", md5_hex(b64.as_bytes()), md5_hex(format!("{ts}:{rand_str}").as_bytes()));
    md5_hex(combined.as_bytes()).to_ascii_uppercase()
}

fn encode_uri_component(input: &str) -> String {
    const HEX: &[u8; 16] = b"0123456789ABCDEF";
    let mut out = String::with_capacity(input.len() * 2);
    for &b in input.as_bytes() {
        let keep = b.is_ascii_alphanumeric()
            || matches!(b, b'-' | b'_' | b'.' | b'!' | b'~' | b'*' | b'\'' | b'(' | b')');
        if keep {
            out.push(b as char);
        } else {
            out.push('%');
            out.push(HEX[(b >> 4) as usize] as char);
            out.push(HEX[(b & 0x0f) as usize] as char);
        }
    }
    out
}

fn parse_outlink_items(json: &Value, p_ca_id: &str) -> Vec<PanShareFile> {
    let data = json.get("data").unwrap_or(&Value::Null);
    let mut out = Vec::new();
    collect_outlink(data.get("caLst"), true, p_ca_id, &mut out);
    collect_outlink(data.get("coLst"), false, p_ca_id, &mut out);
    out
}

fn collect_outlink(arr: Option<&Value>, is_dir: bool, p_ca_id: &str, out: &mut Vec<PanShareFile>) {
    let Some(items) = arr.and_then(Value::as_array) else { return };
    let (id_keys, name_keys): (&[&str], &[&str]) = if is_dir {
        (&["caID", "path"], &["caName", "name"])
    } else {
        (&["coID", "id"], &["coName", "name"])
    };
    for item in items {
        let (Some(fid), Some(name)) = (json_str(item, id_keys), json_str(item, name_keys)) else {
            continue;
        };
        let mut extra = BTreeMap::from([("pCaID".into(), p_ca_id.into())]);
        if let Some(path) = json_str(item, &["path"]) {
            extra.insert("path".into(), path);
        }
        out.push(PanShareFile {
            fid,
            name,
            is_dir,
            size: if is_dir { 0 } else { json_u64(item, "coSize").unwrap_or(0) },
            fid_token: None,
            pdir_fid: Some(p_ca_id.into()),
            extra,
        });
    }
}

fn ensure_verify_ok(json: &Value) -> Result<(), PanError> {
    let code = json_str(json, &["code", "resultCode"]);
    let ok_code = code.as_deref().is_none_or(|c| c == "0" || c == "0000" || c.is_empty());
    if json.get("success").and_then(Value::as_bool) != Some(false) && ok_code {
        return Ok(());
    }
    let msg = extract_err_msg(json, "移动云盘凭证校验失败");
    if is_auth_msg(&msg) || is_auth_code(json) {
        return Err(auth_error(true));
    }
    Err(PanError::AuthExpired { pan: "p139".into(), message: msg })
}

fn ensure_outlink_ok(json: &Value, has_creds: bool) -> Result<(), PanError> {
    let success_false = json.get("success").and_then(Value::as_bool) == Some(false);
    let result_code = json
        .get("result")
        .and_then(|r| json_str(r, &["resultCode"]))
        .or_else(|| json_str(json, &["code", "resultCode"]));
    let bad_code = result_code.as_deref().is_some_and(|c| c != "0" && c != "0000" && !c.is_empty());

    if !success_false && !bad_code {
        return Ok(());
    }
    let msg = extract_err_msg(json, "移动云盘外链请求失败");
    if is_auth_msg(&msg) || is_auth_code(json) {
        return Err(auth_error(has_creds));
    }
    Err(PanError::ShareInvalid { pan: "p139".into(), message: msg })
}

fn extract_err_msg(json: &Value, fallback: &str) -> String {
    json_str(json, &["message", "msg"])
        .or_else(|| json.get("result").and_then(|r| json_str(r, &["resultDesc", "message"])))
        .unwrap_or_else(|| fallback.into())
}

fn is_auth_code(json: &Value) -> bool {
    let code = json
        .get("result")
        .and_then(|r| json_str(r, &["resultCode"]))
        .or_else(|| json_str(json, &["code", "resultCode"]));
    matches!(code.as_deref(), Some("401" | "403" | "9100" | "0110020102"))
}

fn is_auth_msg(msg: &str) -> bool {
    let lower = msg.to_ascii_lowercase();
    lower.contains("auth")
        || lower.contains("token")
        || lower.contains("expired")
        || msg.contains("登录")
        || msg.contains("认证")
        || msg.contains("失效")
        || msg.contains("过期")
}

fn auth_error(has_creds: bool) -> PanError {
    if has_creds {
        PanError::AuthExpired { pan: "p139".into(), message: "移动云盘凭证已失效，请重新获取 Authorization".into() }
    } else {
        PanError::AuthRequired { pan: "p139".into(), message: "该移动云盘操作需要登录凭证".into() }
    }
}

fn hdr(name: &str, value: &str) -> HeaderEntry {
    HeaderEntry { name: name.into(), value: value.into() }
}

fn p139_headers(auth: Option<&str>, cookie: Option<&str>) -> Vec<HeaderEntry> {
    let mut headers = vec![
        hdr("Accept", "application/json, text/plain, */*"),
        hdr("Content-Type", "application/json"),
        hdr("User-Agent", CHROME_UA),
        hdr("Referer", P139_REFERER),
    ];
    if let Some(a) = auth {
        headers.push(hdr("Authorization", a));
    }
    if let Some(c) = cookie {
        headers.push(hdr("Cookie", c));
    }
    headers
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
    obj.get(key).and_then(val_u64)
}

fn val_u64(val: &Value) -> Option<u64> {
    match val {
        Value::Number(n) => n.as_u64(),
        Value::String(s) => s.trim().parse::<u64>().ok(),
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
    async fn outlink_list_and_dl_url_resolve_play() {
        let fetcher = MockFetcher(Box::new(|req| {
            if req.url.ends_with("/getOutLinkInfoV6") {
                return json_resp(200, r#"{"success":true,"result":{"resultCode":"0"},"data":{"caLst":[{"caID":"ca_1","caName":"剧场版","path":"root/ca_1"}],"coLst":[{"coID":"co_1","coName":"EP01.mp4","coSize":8192,"path":"root/co_1"}]}}"#);
            }
            if req.url.ends_with("/dlGetDownloadUrl") {
                return json_resp(200, r#"{"success":true,"result":{"resultCode":"0"},"data":{"redrUrl":"https://cdn.139.com/video/ep01.mp4"}}"#);
            }
            json_resp(404, "{}")
        }));

        let creds = BTreeMap::new();
        let ctx = PanContext { fetcher: &fetcher, creds: &creds, cancel: CancellationToken::new() };
        let share = PanShareRef { pan: "p139".into(), share_id: "linkABC".into(), pwd: Some("1234".into()), raw_url: String::new() };

        let listed = P139Driver.list_share(&ctx, &share, None).await.unwrap();
        assert_eq!(listed.files.len(), 2);
        assert!(listed.files[0].is_dir);
        assert_eq!(listed.files[1].fid, "co_1");

        let token = PanEpisodeToken {
            pan: "p139".into(), share_id: "linkABC".into(), pwd: Some("1234".into()),
            fid: None, name: None, size: 0, fid_token: None, pdir_fid: None, extra: BTreeMap::new(),
        };
        let resolved = P139Driver.resolve_play(&ctx, &token).await.unwrap();
        assert_eq!(resolved.streams[0].url, "https://cdn.139.com/video/ep01.mp4");
        assert_eq!(resolved.streams[0].format.as_deref(), Some("mp4"));
    }

    #[tokio::test]
    async fn verify_uses_signed_quota_endpoint_and_normalizes_basic_prefix() {
        let raw_b64 = BASE64.encode(b"web:13800138000:tok|a|b|4102444800000");
        let ok_fetcher = MockFetcher(Box::new(|req| {
            assert!(req.url.contains("user-njs.yun.139.com/user/disk/quota/detail"));
            assert!(req.headers.iter().any(|h| h.name == "mcloud-sign"));
            assert!(req.headers.iter().any(|h| h.name == "Authorization" && h.value.starts_with("Basic ")));
            json_resp(200, r#"{"success":true,"code":"0000","data":{"usedSize":4096,"totalSize":10737418240}}"#)
        }));
        let creds = BTreeMap::from([("authorization".into(), raw_b64)]);
        let ok_ctx = PanContext { fetcher: &ok_fetcher, creds: &creds, cancel: CancellationToken::new() };
        let outcome = P139Driver.verify(&ok_ctx).await.unwrap();
        assert!(outcome.result.valid);
        assert_eq!(outcome.result.nickname.as_deref(), Some("138****8000"));
        assert_eq!(outcome.result.used_bytes, Some(4096));
        assert_eq!(outcome.result.total_bytes, Some(10737418240));

        let exp_fetcher = MockFetcher(Box::new(|_| json_resp(401, "{}")));
        let exp_ctx = PanContext { fetcher: &exp_fetcher, creds: &creds, cancel: CancellationToken::new() };
        assert!(matches!(P139Driver.verify(&exp_ctx).await.unwrap_err(), PanError::AuthExpired { .. }));
    }
}
