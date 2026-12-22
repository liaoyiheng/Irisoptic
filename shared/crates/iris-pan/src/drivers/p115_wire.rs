const MAX_ENCODED_DOWNURL_BYTES: usize = 256 * 1024;

async fn build_streams(
    ctx: &PanContext<'_>,
    cookie: &str,
    pickcode: &str,
    file_name: Option<&str>,
) -> Result<Vec<PanResolvedStream>, PanError> {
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

    let original = async {
        let (status, _, json) = down_res?;
        check_p115_resp(status, &json, "获取原画直链失败")?;
        extract_downurl(&json, session_key, &ctx.cancel).await
    }
    .await;
    let mut streams = Vec::new();
    let down_err = match original {
        Ok(Some(link)) => {
            streams.push(original_stream(link, file_name, headers.clone()));
            None
        }
        Ok(None) => None,
        Err(err @ (PanError::AuthExpired { .. } | PanError::Cancelled)) => return Err(err),
        Err(err) => Some(err),
    };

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

fn original_stream(
    link: DownloadLink,
    file_name: Option<&str>,
    headers: Vec<HeaderEntry>,
) -> PanResolvedStream {
    let format = super::original_format(&[link.file_name.as_deref(), file_name], None);
    PanResolvedStream {
        quality: "original".into(),
        label: "原画".into(),
        url: link.url,
        headers,
        adaptive: format.as_deref() == Some("hls"),
        format,
        needs_proxy: true,
        ttl_seconds: STREAM_TTL_SECS,
    }
}

fn parse_hls_streams(
    status: u16,
    vjson: &Value,
    headers: &[HeaderEntry],
    streams: &mut Vec<PanResolvedStream>,
) {
    if !(200..300).contains(&status) || vjson.get("state").and_then(Value::as_bool) == Some(false) {
        return;
    }
    if let Some(vurl) =
        val_str(vjson.get("video_url")).or_else(|| val_str(vjson.pointer("/data/video_url")))
    {
        streams.push(PanResolvedStream {
            quality: "1080p".into(),
            label: "超清 1080P".into(),
            url: vurl.into(),
            headers: headers.to_vec(),
            format: Some("hls".into()),
            adaptive: true,
            needs_proxy: true,
            ttl_seconds: STREAM_TTL_SECS,
        });
    }
    let Some(list) = vjson
        .get("definition_list")
        .or_else(|| vjson.pointer("/data/definition_list"))
        .and_then(Value::as_array)
    else {
        return;
    };
    for item in list {
        let Some(url) = val_str(item.get("url")) else {
            continue;
        };
        if streams.iter().any(|s| s.url == url) {
            continue;
        }
        let title = val_str(item.get("title")).unwrap_or("");
        let (q, l) = if title.contains("720") || item.get("definition").and_then(val_i64) == Some(3)
        {
            ("720p", "高清 720P")
        } else {
            ("1080p", "超清 1080P")
        };
        streams.push(PanResolvedStream {
            quality: q.into(),
            label: l.into(),
            url: url.into(),
            headers: headers.to_vec(),
            format: Some("hls".into()),
            adaptive: true,
            needs_proxy: true,
            ttl_seconds: STREAM_TTL_SECS,
        });
    }
}

async fn call_json(
    ctx: &PanContext<'_>,
    method: &str,
    url: &str,
    cookie: &str,
    body: Option<Vec<u8>>,
) -> Result<(u16, Vec<HeaderEntry>, Value), PanError> {
    http_json_request(
        ctx,
        method,
        url,
        p115_headers(cookie, body.is_some()),
        body,
        PAN_ID,
    )
    .await
}

fn require_cookie(ctx: &PanContext<'_>) -> Result<String, PanError> {
    cred_str(ctx.creds, &["cookie"])
        .filter(|cookie| {
            ["UID", "CID", "SEID", "KID"]
                .iter()
                .all(|name| crate::driver::extract_cookie_value(cookie, name).is_some())
        })
        .map(str::to_string)
        .ok_or_else(|| PanError::AuthRequired {
            pan: PAN_ID.into(),
            message: "请配置含 UID、CID、SEID 和 KID 的 115 网盘 Cookie".into(),
        })
}

fn hdr(name: &str, value: &str) -> HeaderEntry {
    HeaderEntry {
        name: name.into(),
        value: value.into(),
    }
}

fn p115_headers(cookie: &str, form: bool) -> Vec<HeaderEntry> {
    let mut h = vec![
        hdr("Cookie", cookie),
        hdr("User-Agent", CHROME_UA),
        hdr("Referer", REFERER),
        hdr("Accept", "application/json"),
    ];
    if form {
        h.push(hdr("Content-Type", "application/x-www-form-urlencoded"));
    }
    h
}

fn check_p115_resp(status: u16, json: &Value, context: &str) -> Result<(), PanError> {
    super::check_share_password("115", json)?;
    if ["error", "error_msg", "message", "msg"]
        .iter()
        .filter_map(|key| json.get(key)?.as_str())
        .any(|msg| {
            msg.contains("本月存储额度不足")
                || (msg.to_ascii_lowercase().contains("vip")
                    && (msg.contains("额度") || msg.contains("继续接收")))
        })
    {
        return Err(PanError::QuotaFull {
            pan: "115".into(),
            message: super::VIP_QUOTA.into(),
        });
    }
    if status == 403 {
        return Err(PanError::PermissionDenied {
            pan: "p115".into(),
            message: "网盘拒绝当前操作".into(),
        });
    }
    if status == 401 {
        return Err(PanError::AuthExpired {
            pan: PAN_ID.into(),
            message: format!("115 网盘登录已失效 (HTTP {status})"),
        });
    }
    if !(200..300).contains(&status) {
        return Err(PanError::Network {
            pan: PAN_ID.into(),
            message: format!("{context} (HTTP {status})"),
        });
    }
    let errno = json
        .get("errno")
        .or_else(|| json.get("errNo"))
        .and_then(val_i64);
    let state = json.get("state").and_then(Value::as_bool);
    let msg = val_str(json.get("error"))
        .or_else(|| val_str(json.get("error_msg")))
        .or_else(|| val_str(json.get("message")))
        .unwrap_or("");
    if errno == Some(99) || (state == Some(false) && msg.contains("登录")) {
        return Err(PanError::AuthExpired {
            pan: PAN_ID.into(),
            message: "115 网盘登录已过期，请重新登录".into(),
        });
    }
    if msg.contains("空间") || msg.contains("容量") {
        return Err(PanError::QuotaFull {
            pan: PAN_ID.into(),
            message: "115 网盘存储空间不足".into(),
        });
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
    let fid = if is_dir {
        raw_cid.clone()
    } else if !pc.is_empty() {
        pc.clone()
    } else {
        raw_fid.clone()
    };
    if fid.is_empty() {
        return None;
    }
    let name = val_str(item.get("n"))
        .or_else(|| val_str(item.get("name")))?
        .to_string();
    let mut extra = BTreeMap::new();
    if !raw_fid.is_empty() {
        extra.insert("file_id".into(), raw_fid);
    }
    if !raw_cid.is_empty() {
        extra.insert("cid".into(), raw_cid);
    }
    if !pc.is_empty() {
        extra.insert("pc".into(), pc);
    }
    Some(PanShareFile {
        fid,
        name,
        is_dir,
        size: item
            .get("s")
            .or_else(|| item.get("size"))
            .and_then(val_u64)
            .unwrap_or(0),
        fid_token: None,
        pdir_fid: dir_fid.map(str::to_string),
        extra,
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

async fn extract_downurl(
    json: &Value,
    key: [u8; 16],
    cancel: &iris_model::CancellationToken,
) -> Result<Option<DownloadLink>, PanError> {
    let Some(data) = json.get("data") else {
        return Ok(None);
    };
    let Some(encoded) = data.as_str() else {
        return Ok(parse_downurl(data));
    };
    if encoded.len() > MAX_ENCODED_DOWNURL_BYTES {
        return Err(share_err("115 加密下载数据超出长度限制"));
    }
    let encoded = encoded.trim();
    if encoded.is_empty() {
        return Err(share_err("115 加密下载数据为空"));
    }
    if cancel.is_cancelled() {
        return Err(PanError::Cancelled);
    }
    let encoded = encoded.to_owned();
    let mut decode = tokio::task::spawn_blocking(move || p115_crypto::decode(&encoded, &key));
    let decrypted = tokio::select! {
        biased;
        _ = cancel.cancelled() => {
            decode.abort();
            return Err(PanError::Cancelled);
        }
        result = &mut decode => result,
    }
    .map_err(|_| share_err("115 下载数据解密任务失败"))?
    .map_err(|_| share_err("115 下载数据解密失败"))?;
    let decoded_json =
        serde_json::from_slice(&decrypted).map_err(|_| share_err("115 下载数据格式无效"))?;
    Ok(parse_downurl(&decoded_json))
}

#[derive(Debug)]
struct DownloadLink {
    url: String,
    file_name: Option<String>,
}

fn parse_downurl(data: &Value) -> Option<DownloadLink> {
    data.as_object()?.values().find_map(|entry| {
        Some(DownloadLink {
            url: val_str(entry.pointer("/url/url"))?.into(),
            file_name: val_str(entry.get("file_name")).map(str::to_owned),
        })
    })
}

#[cfg(test)]
#[tokio::test]
async fn oversized_encoded_downurl_is_rejected_before_rsa_decode() {
    let json = serde_json::json!({ "data": "!".repeat(MAX_ENCODED_DOWNURL_BYTES + 1) });
    let error = extract_downurl(&json, [0; 16], &Default::default())
        .await
        .unwrap_err();
    assert!(matches!(
        error,
        PanError::ShareInvalid { message, .. } if message.contains("长度限制")
    ));
}

#[cfg(test)]
#[test]
fn original_format_uses_115_download_metadata_and_share_name() {
    for (metadata, fallback, expected) in [
        ("movie.MP4", None, "mp4"),
        ("download", Some("movie.mkv"), "mkv"),
    ] {
        let data = serde_json::json!({"123": {
            "file_name": metadata,
            "url": {"url": "https://example.test/download"}
        }});
        let stream = original_stream(parse_downurl(&data).unwrap(), fallback, vec![]);
        assert_eq!(stream.format.as_deref(), Some(expected));
    }
}

fn encode_param(val: &str) -> String {
    url::form_urlencoded::byte_serialize(val.as_bytes()).collect()
}
fn encode_form(pairs: &[(&str, &str)]) -> Vec<u8> {
    let mut ser = Serializer::new(String::new());
    for (k, v) in pairs {
        ser.append_pair(k, v);
    }
    ser.finish().into_bytes()
}
fn val_str(val: Option<&Value>) -> Option<&str> {
    val.and_then(Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())
}
fn val_i64(val: &Value) -> Option<i64> {
    val.as_i64()
        .or_else(|| val.as_str().and_then(|s| s.trim().parse().ok()))
}
fn val_u64(val: &Value) -> Option<u64> {
    val.as_u64()
        .or_else(|| val.as_str().and_then(|s| s.trim().parse().ok()))
}
fn val_id(val: Option<&Value>) -> Option<String> {
    let v = val?;
    v.as_str()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(str::to_string)
        .or_else(|| v.as_u64().map(|n| n.to_string()))
        .or_else(|| v.as_i64().map(|n| n.to_string()))
}
fn share_err(message: &str) -> PanError {
    PanError::ShareInvalid {
        pan: PAN_ID.into(),
        message: message.into(),
    }
}

#[test]
fn quota_and_password_survive_translation() {
    use iris_model::ErrorCode;
    let error = check_p115_resp(
        403,
        &serde_json::json!({"state":false,"error":"本月存储额度不足，升级VIP可继续接收"}),
        "save",
    )
    .unwrap_err();
    assert!(matches!(&error,PanError::QuotaFull{pan,..} if pan=="115"));
    let public = crate::engine::pan_error(error);
    assert_eq!(public.code, ErrorCode::PanQuotaFull);
    assert_eq!(public.message, "本月存储额度不足，升级VIP可继续接收");
    let error = check_p115_resp(
        200,
        &serde_json::json!({"state":false,"message":"提取码错误"}),
        "list",
    )
    .unwrap_err();
    assert!(matches!(error, PanError::SharePasswordRequired { .. }));
    assert_eq!(
        crate::engine::pan_error(error).code,
        ErrorCode::SharePasswordRequired
    );
}
