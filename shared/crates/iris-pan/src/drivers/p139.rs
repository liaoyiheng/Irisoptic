use std::collections::BTreeMap;

use iris_model::{HeaderEntry, PanCapability, PanVerifyResult};
use serde_json::{Value, json};

use crate::detect::is_video_filename;
use crate::driver::{
    PanContext, PanDriver, PanEpisodeToken, PanError, PanPlayResolved, PanResolvedStream,
    PanShareFile, PanShareListOutcome, PanShareRef, PanVerifyOutcome, cred_str, http_text_request,
};
use crate::drivers::{capability, field};

const P139_OUTLINK_BASE: &str = "https://share-kd-njs.yun.139.com/yun-share/richlifeApp/devapp/IOutLink";
const P139_YUN_BASE: &str = "https://yun.139.com";
const P139_REFERER: &str = "https://yun.139.com/";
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
            vec![field(
                "authorization",
                "Authorization / Cookie",
                "password",
                false,
                "公开外链支持直取；需登录时填写 yun.139.com Authorization 或 Cookie",
            )],
        )
    }

    fn requires_auth_for_list(&self) -> bool {
        false
    }

    async fn verify(&self, ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError> {
        let (auth, cookie) = read_creds(ctx);
        if auth.is_none() && cookie.is_none() {
            return Err(PanError::AuthRequired { pan: "p139".into(), message: "未配置移动云盘 Authorization 或 Cookie".into() });
        }

        let primary_url = format!("{P139_YUN_BASE}/hcy/group/getPersonalCloudInfo");
        let json = match p139_post_json(ctx, &primary_url, json!({}), auth, cookie, true).await {
            Ok(v) => v,
            Err(PanError::Network { .. }) => {
                let fallback_url = format!("{P139_YUN_BASE}/orchestration/personalCloud/user/v1.0/getUserInfo");
                p139_post_json(ctx, &fallback_url, json!({}), auth, cookie, true).await?
            }
            Err(err) => return Err(err),
        };

        ensure_verify_ok(&json)?;
        let data = json.get("data").unwrap_or(&Value::Null);
        let user_info = data.get("userInfo").unwrap_or(&Value::Null);
        let nickname = json_str(data, &["userName", "nickName", "nickname"])
            .or_else(|| json_str(user_info, &["userName", "nickName", "nickname"]));

        Ok(PanVerifyOutcome {
            result: PanVerifyResult {
                valid: true,
                nickname,
                is_vip: None,
                vip_expire_at: None,
                used_bytes: json_u64(data, "usedSize"),
                total_bytes: json_u64(data, "totalSize"),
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
        let (auth, cookie) = read_creds(ctx);
        let has_creds = auth.is_some() || cookie.is_some();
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

        let json = p139_post_json(ctx, &url, body, auth, cookie, has_creds).await?;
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
        let (auth, cookie) = read_creds(ctx);
        let has_creds = auth.is_some() || cookie.is_some();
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

        let json = p139_post_json(ctx, &url, body, auth, cookie, has_creds).await?;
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

fn read_creds<'a>(ctx: &'a PanContext<'_>) -> (Option<&'a str>, Option<&'a str>) {
    (cred_str(ctx.creds, &["authorization"]), cred_str(ctx.creds, &["cookie"]))
}

async fn p139_post_json(
    ctx: &PanContext<'_>,
    url: &str,
    body: Value,
    auth: Option<&str>,
    cookie: Option<&str>,
    has_creds: bool,
) -> Result<Value, PanError> {
    let payload = serde_json::to_vec(&body).unwrap_or_default();
    let (status, _, text) =
        http_text_request(ctx, "POST", url, p139_headers(auth, cookie), Some(payload), "p139").await?;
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
    if json.get("success").and_then(Value::as_bool) != Some(false) {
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
    let bad_code = result_code.as_deref().is_some_and(|c| c != "0" && !c.is_empty());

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
    matches!(code.as_deref(), Some("401" | "403" | "9100"))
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
        PanError::AuthExpired { pan: "p139".into(), message: "移动云盘凭证已失效，请重新登录".into() }
    } else {
        PanError::AuthRequired { pan: "p139".into(), message: "该移动云盘操作需要登录凭证".into() }
    }
}

fn hdr(name: &str, value: &str) -> HeaderEntry {
    HeaderEntry { name: name.into(), value: value.into() }
}

fn p139_headers(auth: Option<&str>, cookie: Option<&str>) -> Vec<HeaderEntry> {
    let mut headers = vec![
        hdr("Accept", "application/json"),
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
        assert_eq!(listed.files[0].fid, "ca_1");
        assert_eq!(listed.files[1].fid, "co_1");
        assert_eq!(listed.files[1].extra.get("pCaID").map(String::as_str), Some("root"));
        assert_eq!(listed.files[1].extra.get("path").map(String::as_str), Some("root/co_1"));

        let token = PanEpisodeToken {
            pan: "p139".into(), share_id: "linkABC".into(), pwd: Some("1234".into()),
            fid: None, name: None, size: 0, fid_token: None, pdir_fid: None, extra: BTreeMap::new(),
        };
        let resolved = P139Driver.resolve_play(&ctx, &token).await.unwrap();
        assert_eq!(resolved.streams[0].url, "https://cdn.139.com/video/ep01.mp4");
        assert_eq!(resolved.streams[0].quality, "original");
        assert!(resolved.streams[0].needs_proxy);
        assert_eq!(resolved.streams[0].format.as_deref(), Some("mp4"));
    }

    #[tokio::test]
    async fn verify_with_creds_and_401_returns_auth_expired() {
        let ok_fetcher = MockFetcher(Box::new(|req| {
            assert!(req.url.contains("getPersonalCloudInfo"));
            json_resp(200, r#"{"success":true,"data":{"nickName":"移动用户","usedSize":4096,"totalSize":10737418240}}"#)
        }));
        let creds = BTreeMap::from([("authorization".into(), "Basic abc".into())]);
        let ok_ctx = PanContext { fetcher: &ok_fetcher, creds: &creds, cancel: CancellationToken::new() };
        let outcome = P139Driver.verify(&ok_ctx).await.unwrap();
        assert!(outcome.result.valid);
        assert_eq!(outcome.result.nickname.as_deref(), Some("移动用户"));
        assert_eq!(outcome.result.used_bytes, Some(4096));
        assert_eq!(outcome.result.total_bytes, Some(10737418240));

        let exp_fetcher = MockFetcher(Box::new(|_| json_resp(401, "{}")));
        let exp_ctx = PanContext { fetcher: &exp_fetcher, creds: &creds, cancel: CancellationToken::new() };
        assert!(matches!(P139Driver.verify(&exp_ctx).await.unwrap_err(), PanError::AuthExpired { .. }));
    }
}
