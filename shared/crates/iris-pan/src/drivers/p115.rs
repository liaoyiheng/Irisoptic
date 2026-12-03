use std::collections::BTreeMap;
use std::sync::Mutex;

use iris_model::{HeaderEntry, PanCapability, PanVerifyResult};
use serde_json::Value;
use url::form_urlencoded::Serializer;

use crate::cache;
use crate::cleanup::{TempDirOps, TempEntry, prepare_temp_and_save};
use crate::detect::is_video_filename;
use crate::driver::{
    PanContext, PanDriver, PanEpisodeToken, PanError, PanPlayResolved, PanResolvedStream,
    PanShareFile, PanShareListOutcome, PanShareRef, PanVerifyOutcome, TEMP_DIR_NAME, cred_str,
    http_json_request, now_millis,
};
use crate::drivers::{capability, field, p115_crypto};

const PAN_ID: &str = "p115";
const WEBAPI: &str = "https://webapi.115.com";
const PROAPI: &str = "https://proapi.115.com";
const MYAPI: &str = "https://my.115.com";
const REFERER: &str = "https://115.com/";
const CHROME_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36 115Browser/27.0.5.7";
const STREAM_TTL_SECS: u64 = 1800;

/// Native driver for 115 Cloud Drive (`115.com` / `anxia.com` / `115cdn.com`).
pub struct P115Driver;

#[async_trait::async_trait]
impl PanDriver for P115Driver {
    fn id(&self) -> &'static str { PAN_ID }
    fn display_name(&self) -> &'static str { "115 网盘" }

    fn capability(&self) -> PanCapability {
        capability(
            self.id(),
            self.display_name(),
            vec![field("cookie", "Cookie", "password", true, "支持扫码自动获取，或粘贴包含 UID/CID/SEID 的 115 Cookie")],
        )
    }

    async fn verify(&self, ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError> {
        let cookie = require_cookie(ctx)?;
        let url = format!("{MYAPI}/?ct=ajax&ac=nav");
        let (status, _, json) = call_json(ctx, "GET", &url, &cookie, None).await?;
        let data = match check_p115_resp(status, &json, "校验账号失败") {
            Ok(()) if json.get("data").is_some() => json["data"].clone(),
            Ok(()) => fetch_index_get(ctx, &cookie).await?,
            Err(err @ (PanError::AuthExpired { .. } | PanError::Cancelled)) => return Err(err),
            Err(_) => fetch_index_get(ctx, &cookie).await?,
        };
        let space = data.get("space_info");
        Ok(PanVerifyOutcome {
            result: PanVerifyResult {
                valid: true,
                nickname: val_str(data.get("user_name")).map(str::to_string),
                is_vip: data.get("vip").and_then(val_i64).map(|v| v > 0),
                vip_expire_at: None,
                used_bytes: space.and_then(|s| s.get("all_use")).and_then(val_u64),
                total_bytes: space.and_then(|s| s.get("all_total")).and_then(val_u64),
                error_code: None,
                message: None,
            },
            updated_creds: None,
        })
    }

    async fn list_share(&self, ctx: &PanContext<'_>, share: &PanShareRef, dir_fid: Option<&str>) -> Result<PanShareListOutcome, PanError> {
        let cookie = require_cookie(ctx)?;
        let cid = dir_fid.filter(|s| !s.is_empty()).unwrap_or("0");
        let pwd = share.pwd.as_deref().unwrap_or("");
        let url = format!(
            "{WEBAPI}/share/snap?share_code={}&receive_code={}&cid={}&offset=0&limit=200",
            encode_param(&share.share_id), encode_param(pwd), encode_param(cid)
        );
        let (status, _, json) = call_json(ctx, "GET", &url, &cookie, None).await?;
        check_p115_resp(status, &json, "获取分享列表失败")?;
        let items = json.pointer("/data/list").and_then(Value::as_array).cloned().unwrap_or_default();
        Ok(PanShareListOutcome {
            files: items.iter().filter_map(|item| map_share_item(item, dir_fid)).collect(),
            updated_creds: None,
        })
    }

    async fn resolve_play(&self, ctx: &PanContext<'_>, token: &PanEpisodeToken) -> Result<PanPlayResolved, PanError> {
        let cookie = require_cookie(ctx)?;
        let resolved = self.resolve_token_target(ctx, token).await?;
        let file_id = resolved.extra.get("file_id").cloned().or_else(|| resolved.fid.clone())
            .filter(|s| !s.is_empty()).ok_or_else(|| share_err("缺少 115 文件 file_id"))?;
        let file_name = resolved.name.clone().unwrap_or_else(|| "video.mp4".to_string());

        let ops = P115TempOps {
            ctx, cookie: &cookie, share_id: &resolved.share_id, pwd: resolved.pwd.as_deref().unwrap_or(""),
            file_id: &file_id, file_name: &file_name,
            dir_cid: Mutex::new("0".to_string()), delete_ids: Mutex::new(BTreeMap::new()),
        };
        let saved_pc = prepare_temp_and_save(&ops, &file_name, resolved.size).await?;
        let streams = build_streams(ctx, &cookie, &saved_pc).await?;
        Ok(PanPlayResolved { pan: PAN_ID.to_string(), streams, updated_creds: None })
    }
}

impl P115Driver {
    async fn resolve_token_target(&self, ctx: &PanContext<'_>, token: &PanEpisodeToken) -> Result<PanEpisodeToken, PanError> {
        if token.fid.as_deref().is_some_and(|s| !s.is_empty()) {
            return Ok(token.clone());
        }
        let share = PanShareRef { pan: PAN_ID.into(), share_id: token.share_id.clone(), pwd: token.pwd.clone(), raw_url: String::new() };
        let list = self.list_share(ctx, &share, None).await?;
        let file = list.files.iter().find(|f| !f.is_dir && is_video_filename(&f.name)).cloned()
            .or_else(|| list.files.into_iter().find(|f| !f.is_dir))
            .ok_or_else(|| share_err("分享中未找到可播放视频文件"))?;
        let mut next = token.clone();
        next.fid = Some(file.fid);
        next.name = Some(file.name);
        next.size = file.size;
        next.extra = file.extra;
        Ok(next)
    }
}

struct P115TempOps<'a> {
    ctx: &'a PanContext<'a>,
    cookie: &'a str,
    share_id: &'a str,
    pwd: &'a str,
    file_id: &'a str,
    file_name: &'a str,
    dir_cid: Mutex<String>,
    delete_ids: Mutex<BTreeMap<String, String>>,
}

#[async_trait::async_trait]
impl TempDirOps for P115TempOps<'_> {
    async fn ensure_temp_dir(&self) -> Result<String, PanError> {
        if let Some(cached) = cache::get_temp_dir(PAN_ID, self.cookie) {
            *self.dir_cid.lock().unwrap() = cached.clone();
            return Ok(cached);
        }
        let url = format!("{WEBAPI}/files?aid=1&cid=0&offset=0&limit=200&show_dir=1");
        let (status, _, json) = call_json(self.ctx, "GET", &url, self.cookie, None).await?;
        check_p115_resp(status, &json, "列出根目录失败")?;
        let cid = if let Some(cid) = find_temp_dir_cid(&json) {
            cid
        } else {
            let body = encode_form(&[("pid", "0"), ("cname", TEMP_DIR_NAME)]);
            let (cs, _, cj) = call_json(self.ctx, "POST", &format!("{WEBAPI}/files/add"), self.cookie, Some(body)).await?;
            check_p115_resp(cs, &cj, "创建临时目录失败")?;
            val_id(cj.get("cid")).or_else(|| val_id(cj.pointer("/data/cid")))
                .ok_or_else(|| share_err("创建临时目录未返回 cid"))?
        };
        *self.dir_cid.lock().unwrap() = cid.clone();
        cache::put_temp_dir(PAN_ID, self.cookie, cid.clone());
        Ok(cid)
    }

    fn invalidate_temp_dir(&self) {
        cache::invalidate_temp_dir(PAN_ID, self.cookie);
    }

    async fn list_temp_dir(&self, dir_fid: &str) -> Result<Vec<TempEntry>, PanError> {
        *self.dir_cid.lock().unwrap() = dir_fid.to_string();
        let url = format!("{WEBAPI}/files?aid=1&cid={}&offset=0&limit=200&show_dir=1", encode_param(dir_fid));
        let (status, _, json) = call_json(self.ctx, "GET", &url, self.cookie, None).await?;
        check_p115_resp(status, &json, "列出临时目录失败")?;
        let items = json.get("data").and_then(Value::as_array).cloned().unwrap_or_default();
        let mut entries = Vec::with_capacity(items.len());
        let mut del_map = self.delete_ids.lock().unwrap();
        for item in &items {
            let raw_fid = val_id(item.get("fid")).unwrap_or_default();
            let raw_cid = val_id(item.get("cid")).unwrap_or_default();
            let pc = val_id(item.get("pc")).unwrap_or_default();
            let is_dir = raw_fid.is_empty() && !raw_cid.is_empty();
            let entry_fid = if is_dir { raw_cid.clone() } else if !pc.is_empty() { pc } else { raw_fid.clone() };
            if entry_fid.is_empty() { continue; }
            let del_id = if is_dir { raw_cid } else { raw_fid };
            if !del_id.is_empty() { del_map.insert(entry_fid.clone(), del_id); }
            entries.push(TempEntry {
                fid: entry_fid,
                name: val_str(item.get("n")).unwrap_or("").to_string(),
                size: item.get("s").and_then(val_u64).unwrap_or(0),
                is_dir,
            });
        }
        Ok(entries)
    }

    async fn delete_entries(&self, fids: &[String], _permanent: bool) -> Result<(), PanError> {
        if fids.is_empty() { return Ok(()); }
        let body = {
            let dir_cid = self.dir_cid.lock().unwrap().clone();
            let del_map = self.delete_ids.lock().unwrap();
            let mut ser = Serializer::new(String::new());
            ser.append_pair("pid", &dir_cid);
            for (idx, fid) in fids.iter().enumerate() {
                let real_id = del_map.get(fid).map(String::as_str).unwrap_or(fid.as_str());
                ser.append_pair(&format!("fid[{idx}]"), real_id);
            }
            ser.finish().into_bytes()
        };
        let (status, _, json) = call_json(self.ctx, "POST", &format!("{WEBAPI}/rb/delete"), self.cookie, Some(body)).await?;
        check_p115_resp(status, &json, "清理临时文件失败")
    }

    async fn purge_recycle_bin(&self) -> Result<(), PanError> {
        let body = encode_form(&[("password", "")]);
        let (status, _, json) = call_json(self.ctx, "POST", &format!("{WEBAPI}/rb/clean"), self.cookie, Some(body)).await?;
        check_p115_resp(status, &json, "清空回收站失败")
    }

    async fn save_to_dir(&self, dir_fid: &str) -> Result<String, PanError> {
        let body = encode_form(&[
            ("share_code", self.share_id), ("receive_code", self.pwd),
            ("file_id", self.file_id), ("cid", dir_fid),
        ]);
        let (status, _, json) = call_json(self.ctx, "POST", &format!("{WEBAPI}/share/receive"), self.cookie, Some(body)).await?;
        check_p115_resp(status, &json, "转存文件失败")?;
        let entries = self.list_temp_dir(dir_fid).await?;
        entries.iter().find(|e| !e.is_dir && e.name == self.file_name)
            .or_else(|| entries.iter().find(|e| !e.is_dir))
            .map(|e| e.fid.clone())
            .ok_or_else(|| share_err("转存成功但未找到目标文件"))
    }
}

async fn fetch_index_get(ctx: &PanContext<'_>, cookie: &str) -> Result<Value, PanError> {
    let (status, _, json) = call_json(ctx, "GET", &format!("{WEBAPI}/index/get"), cookie, None).await?;
    check_p115_resp(status, &json, "校验账号失败")?;
    Ok(json.get("data").cloned().unwrap_or(json))
}

async fn build_streams(ctx: &PanContext<'_>, cookie: &str, pickcode: &str) -> Result<Vec<PanResolvedStream>, PanError> {
    let headers = p115_headers(cookie, false);
    let session_key = p115_crypto::generate_key();
    let plain_payload = serde_json::json!({ "pickcode": pickcode }).to_string();
    let encoded_data = p115_crypto::encode(plain_payload.as_bytes(), &session_key);
    let down_url = format!("{PROAPI}/app/chrome/downurl?t={}", now_millis() / 1000);
    let down_body = encode_form(&[("data", &encoded_data)]);
    let video_api = format!("{WEBAPI}/files/video?pickcode={}", encode_param(pickcode));
    let (down_res, video_res) = tokio::join!(
        call_json(ctx, "POST", &down_url, cookie, Some(down_body)),
        call_json(ctx, "GET", &video_api, cookie, None),
    );

    let mut streams = Vec::new();
    let mut down_err = None;
    match down_res {
        Ok((status, _, json)) => match check_p115_resp(status, &json, "获取原画直链失败") {
            Ok(()) => {
                if let Some(orig_url) = extract_downurl(&json, &session_key) {
                    streams.push(PanResolvedStream {
                        quality: "original".into(), label: "原画".into(), url: orig_url, headers: headers.clone(),
                        format: None, adaptive: false, needs_proxy: true, ttl_seconds: STREAM_TTL_SECS,
                    });
                }
            }
            Err(err @ (PanError::AuthExpired { .. } | PanError::Cancelled)) => return Err(err),
            Err(err) => down_err = Some(err),
        },
        Err(err @ PanError::Cancelled) => return Err(err),
        Err(err) => down_err = Some(err),
    }

    if let Ok((vstatus, _, vjson)) = video_res {
        parse_hls_streams(vstatus, &vjson, &headers, &mut streams);
    }
    if streams.is_empty() {
        if let Some(err) = down_err {
            return Err(err);
        }
        return Err(share_err("115 无下载直链（可能需要有效 pickcode）"));
    }
    Ok(streams)
}

fn parse_hls_streams(status: u16, vjson: &Value, headers: &[HeaderEntry], streams: &mut Vec<PanResolvedStream>) {
    if !(200..300).contains(&status) || vjson.get("state").and_then(Value::as_bool) == Some(false) {
        return;
    }
    if let Some(vurl) = val_str(vjson.get("video_url")).or_else(|| val_str(vjson.pointer("/data/video_url"))) {
        streams.push(PanResolvedStream {
            quality: "1080p".into(), label: "超清 1080P".into(), url: vurl.into(),
            headers: headers.to_vec(), format: Some("hls".into()), adaptive: true,
            needs_proxy: true, ttl_seconds: STREAM_TTL_SECS,
        });
    }
    let Some(list) = vjson.get("definition_list").or_else(|| vjson.pointer("/data/definition_list")).and_then(Value::as_array) else { return };
    for item in list {
        let Some(url) = val_str(item.get("url")) else { continue };
        if streams.iter().any(|s| s.url == url) { continue; }
        let title = val_str(item.get("title")).unwrap_or("");
        let (q, l) = if title.contains("720") || item.get("definition").and_then(val_i64) == Some(3) {
            ("720p", "高清 720P")
        } else {
            ("1080p", "超清 1080P")
        };
        streams.push(PanResolvedStream {
            quality: q.into(), label: l.into(), url: url.into(), headers: headers.to_vec(),
            format: Some("hls".into()), adaptive: true, needs_proxy: true, ttl_seconds: STREAM_TTL_SECS,
        });
    }
}

async fn call_json(ctx: &PanContext<'_>, method: &str, url: &str, cookie: &str, body: Option<Vec<u8>>) -> Result<(u16, Vec<HeaderEntry>, Value), PanError> {
    http_json_request(ctx, method, url, p115_headers(cookie, body.is_some()), body, PAN_ID).await
}

fn require_cookie(ctx: &PanContext<'_>) -> Result<String, PanError> {
    cred_str(ctx.creds, &["cookie"]).map(str::to_string).ok_or_else(|| PanError::AuthRequired {
        pan: PAN_ID.into(), message: "请先配置 115 网盘 Cookie".into(),
    })
}

fn hdr(name: &str, value: &str) -> HeaderEntry { HeaderEntry { name: name.into(), value: value.into() } }

fn p115_headers(cookie: &str, form: bool) -> Vec<HeaderEntry> {
    let mut h = vec![hdr("Cookie", cookie), hdr("User-Agent", CHROME_UA), hdr("Referer", REFERER), hdr("Accept", "application/json")];
    if form { h.push(hdr("Content-Type", "application/x-www-form-urlencoded")); }
    h
}

fn check_p115_resp(status: u16, json: &Value, context: &str) -> Result<(), PanError> {
    if status == 401 || status == 403 {
        return Err(PanError::AuthExpired { pan: PAN_ID.into(), message: format!("115 网盘登录已失效 (HTTP {status})") });
    }
    if !(200..300).contains(&status) {
        return Err(PanError::Network { pan: PAN_ID.into(), message: format!("{context} (HTTP {status})") });
    }
    let errno = json.get("errno").or_else(|| json.get("errNo")).and_then(val_i64);
    let state = json.get("state").and_then(Value::as_bool);
    let msg = val_str(json.get("error")).or_else(|| val_str(json.get("error_msg"))).or_else(|| val_str(json.get("message"))).unwrap_or("");
    if errno == Some(99) || (state == Some(false) && msg.contains("登录")) {
        return Err(PanError::AuthExpired { pan: PAN_ID.into(), message: "115 网盘登录已过期，请重新登录".into() });
    }
    if msg.contains("空间") || msg.contains("容量") {
        return Err(PanError::QuotaFull { pan: PAN_ID.into(), message: "115 网盘存储空间不足".into() });
    }
    if state == Some(false) {
        return Err(share_err(if msg.is_empty() { context } else { msg }));
    }
    Ok(())
}

fn map_share_item(item: &Value, dir_fid: Option<&str>) -> Option<PanShareFile> {
    let raw_fid = val_id(item.get("fid")).unwrap_or_default();
    let raw_cid = val_id(item.get("cid")).unwrap_or_default();
    let pc = val_id(item.get("pc")).unwrap_or_default();
    let is_dir = raw_fid.is_empty() && !raw_cid.is_empty();
    let fid = if is_dir { raw_cid.clone() } else if !pc.is_empty() { pc.clone() } else { raw_fid.clone() };
    if fid.is_empty() { return None; }
    let name = val_str(item.get("n")).or_else(|| val_str(item.get("name")))?.to_string();
    let mut extra = BTreeMap::new();
    if !raw_fid.is_empty() { extra.insert("file_id".into(), raw_fid); }
    if !raw_cid.is_empty() { extra.insert("cid".into(), raw_cid); }
    if !pc.is_empty() { extra.insert("pc".into(), pc); }
    Some(PanShareFile {
        fid, name, is_dir, size: item.get("s").or_else(|| item.get("size")).and_then(val_u64).unwrap_or(0),
        fid_token: None, pdir_fid: dir_fid.map(str::to_string), extra,
    })
}

fn find_temp_dir_cid(json: &Value) -> Option<String> {
    for item in json.get("data").and_then(Value::as_array)? {
        let is_dir = val_id(item.get("fid")).is_none() && val_id(item.get("cid")).is_some();
        if is_dir && val_str(item.get("n")) == Some(TEMP_DIR_NAME) {
            return val_id(item.get("cid"));
        }
    }
    None
}

fn extract_downurl(json: &Value, session_key: &[u8; 16]) -> Option<String> {
    let data = json.get("data")?;
    if let Some(obj) = data.as_object() {
        return obj.values().find_map(|v| val_str(v.pointer("/url/url")).map(str::to_string));
    }
    let encoded = data.as_str().map(str::trim).filter(|s| !s.is_empty())?;
    let decrypted = p115_crypto::decode(encoded, session_key).ok()?;
    let decoded_json: Value = serde_json::from_slice(&decrypted).ok()?;
    decoded_json
        .as_object()?
        .values()
        .find_map(|v| val_str(v.pointer("/url/url")).map(str::to_string))
}

fn encode_param(val: &str) -> String { url::form_urlencoded::byte_serialize(val.as_bytes()).collect() }
fn encode_form(pairs: &[(&str, &str)]) -> Vec<u8> {
    let mut ser = Serializer::new(String::new());
    for (k, v) in pairs { ser.append_pair(k, v); }
    ser.finish().into_bytes()
}
fn val_str(val: Option<&Value>) -> Option<&str> { val.and_then(Value::as_str).map(str::trim).filter(|s| !s.is_empty()) }
fn val_i64(val: &Value) -> Option<i64> { val.as_i64().or_else(|| val.as_str().and_then(|s| s.trim().parse().ok())) }
fn val_u64(val: &Value) -> Option<u64> { val.as_u64().or_else(|| val.as_str().and_then(|s| s.trim().parse().ok())) }
fn val_id(val: Option<&Value>) -> Option<String> {
    let v = val?;
    v.as_str().map(str::trim).filter(|s| !s.is_empty()).map(str::to_string)
        .or_else(|| v.as_u64().map(|n| n.to_string())).or_else(|| v.as_i64().map(|n| n.to_string()))
}
fn share_err(message: &str) -> PanError { PanError::ShareInvalid { pan: PAN_ID.into(), message: message.into() } }

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::VecDeque;
    use iris_model::IrisError;
    use iris_net::{BoxFuture, HttpFetcher, HttpRequest, HttpResponse};
    use tokio_util::sync::CancellationToken;

    struct MockHttp(Mutex<VecDeque<(String, u16, String)>>);
    impl MockHttp {
        fn new(items: Vec<(&str, u16, &str)>) -> Self {
            Self(Mutex::new(items.into_iter().map(|(p, s, b)| (p.into(), s, b.into())).collect()))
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
    async fn verify_and_auth_expired_mapping() {
        let creds = BTreeMap::from([("cookie".into(), "UID=1; CID=2; SEID=3".into())]);
        let http = MockHttp::new(vec![("ct=ajax&ac=nav", 200, r#"{"state":true,"data":{"user_name":"Bob","vip":1,"space_info":{"all_use":50,"all_total":500}}}"#)]);
        let out = P115Driver.verify(&ctx(&http, &creds)).await.unwrap();
        assert_eq!(out.result.nickname.as_deref(), Some("Bob"));
        assert_eq!(out.result.is_vip, Some(true));
        assert_eq!(out.result.used_bytes, Some(50));

        let expired = MockHttp::new(vec![("ct=ajax&ac=nav", 200, r#"{"state":false,"errno":99,"error":"请先登录"}"#)]);
        assert!(matches!(P115Driver.verify(&ctx(&expired, &creds)).await, Err(PanError::AuthExpired { .. })));
    }

    #[tokio::test]
    async fn list_share_parses_files_and_dirs() {
        let creds = BTreeMap::from([("cookie".into(), "UID=1".into())]);
        let http = MockHttp::new(vec![("share/snap?share_code=sc1&receive_code=pwd1&cid=0", 200, r#"{"state":true,"data":{"list":[{"cid":"10","n":"Season1","s":0},{"fid":"200","cid":"0","pc":"pc200","n":"E01.mkv","s":1024}]}}"#)]);
        let share = PanShareRef { pan: "p115".into(), share_id: "sc1".into(), pwd: Some("pwd1".into()), raw_url: String::new() };
        let out = P115Driver.list_share(&ctx(&http, &creds), &share, None).await.unwrap();
        assert!(out.files[0].is_dir);
        assert_eq!(out.files[1].fid, "pc200");
        assert_eq!(out.files[1].extra.get("file_id").map(String::as_str), Some("200"));
    }

    #[tokio::test]
    async fn resolve_play_cleans_temp_retries_quota_and_returns_streams() {
        let creds = BTreeMap::from([("cookie".into(), "UID=1".into())]);
        let http = MockHttp::new(vec![
            ("files?aid=1&cid=0", 200, r#"{"state":true,"data":[{"cid":"900","n":"IrisopticTemp"}]}"#),
            ("files?aid=1&cid=900", 200, r#"{"state":true,"data":[{"fid":"88","cid":"900","pc":"pc88","n":"old.mp4","s":10}]}"#),
            ("rb/delete", 200, r#"{"state":true}"#),
            ("share/receive", 200, r#"{"state":false,"error":"存储空间不足"}"#),
            ("files?aid=1&cid=900", 200, r#"{"state":true,"data":[]}"#),
            ("rb/clean", 200, r#"{"state":true}"#),
            ("share/receive", 200, r#"{"state":true}"#),
            ("files?aid=1&cid=900", 200, r#"{"state":true,"data":[{"fid":"99","cid":"900","pc":"pc99","n":"E01.mkv","s":1024}]}"#),
            ("app/chrome/downurl", 200, r#"{"state":true,"data":{"99":{"url":{"url":"https://cdn.115.com/raw"}}}}"#),
            ("files/video?pickcode=pc99", 200, r#"{"state":true,"video_url":"https://cdn.115.com/1080.m3u8"}"#),
        ]);
        let token = PanEpisodeToken {
            pan: "p115".into(), share_id: "sc1".into(), pwd: Some("pwd1".into()),
            fid: Some("pc200".into()), name: Some("E01.mkv".into()), size: 1024,
            fid_token: None, pdir_fid: None, extra: BTreeMap::from([("file_id".into(), "200".into())]),
        };
        let resolved = P115Driver.resolve_play(&ctx(&http, &creds), &token).await.unwrap();
        assert_eq!(resolved.streams.len(), 2);
        assert_eq!(resolved.streams[0].quality, "original");
        assert_eq!(resolved.streams[1].format.as_deref(), Some("hls"));
    }
}
