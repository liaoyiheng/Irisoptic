async fn fetch_wxlist(
    ctx: &PanContext<'_>,
    cookie: &str,
    surl: &str,
    pwd: &str,
    dir: &str,
    root: u8,
) -> Result<(String, String, Vec<Value>), PanError> {
    let url = format!(
        "https://pan.baidu.com/share/wxlist?channel=weixin&version=2.2.2&clienttype=25&web=1&shorturl={}&pwd={}&dir={}&root={root}&page=1&num=100",
        encode_param(surl),
        encode_param(pwd),
        encode_param(dir)
    );
    let (status, _, json) = call_json(ctx, "GET", &url, cookie, NETDISK_UA, None).await?;
    check_baidu_resp(status, &json, "获取分享列表失败")?;
    let data = json
        .get("data")
        .ok_or_else(|| share_err("wxlist 缺少 data"))?;
    let list = data
        .get("list")
        .and_then(Value::as_array)
        .cloned()
        .ok_or_else(|| share_err("wxlist 缺少 list"))?;
    Ok((
        json_id_str(data, "shareid").unwrap_or_default(),
        json_id_str(data, "uk").unwrap_or_default(),
        list,
    ))
}

async fn fetch_share_list(
    ctx: &PanContext<'_>,
    cookie: &str,
    surl: &str,
    dir: &str,
    root: u8,
) -> Result<(String, String, Vec<Value>), PanError> {
    let url = format!(
        "https://pan.baidu.com/share/list?shorturl={}&root={root}&dir={}&page=1&num=100&channel=chunlei&web=1&app_id=250528&clienttype=0",
        encode_param(surl),
        encode_param(dir)
    );
    let (status, _, json) = call_json(ctx, "GET", &url, cookie, CHROME_UA, None).await?;
    check_baidu_resp(status, &json, "获取分享列表失败")?;
    let list = json
        .get("list")
        .and_then(Value::as_array)
        .cloned()
        .ok_or_else(|| share_err("分享列表为空"))?;
    let shareid = json_id_str(&json, "share_id")
        .or_else(|| json_id_str(&json, "shareid"))
        .unwrap_or_default();
    Ok((shareid, json_id_str(&json, "uk").unwrap_or_default(), list))
}

fn map_share_items(
    items: &[Value],
    dir_fid: Option<&str>,
    shareid: &str,
    uk: &str,
    randsk: Option<&str>,
) -> Vec<PanShareFile> {
    items
        .iter()
        .filter_map(|item| {
            let fs_id = json_id_str(item, "fs_id")?;
            let name = json_str(item, "server_filename")?.to_string();
            let is_dir = item.get("isdir").and_then(json_i64).unwrap_or(0) == 1;
            let path = json_str(item, "path").unwrap_or("").to_string();
            let fid = if is_dir && !path.is_empty() {
                path.clone()
            } else {
                fs_id
            };
            let mut extra = BTreeMap::new();
            if !shareid.is_empty() {
                extra.insert("shareid".into(), shareid.into());
            }
            if !uk.is_empty() {
                extra.insert("uk".into(), uk.into());
            }
            if !path.is_empty() {
                extra.insert("path".into(), path);
            }
            if let Some(sk) = randsk.filter(|s| !s.is_empty()) {
                extra.insert("randsk".into(), sk.into());
            }
            Some(PanShareFile {
                fid,
                name,
                is_dir,
                size: item.get("size").and_then(json_u64).unwrap_or(0),
                fid_token: None,
                pdir_fid: dir_fid.map(str::to_string),
                extra,
            })
        })
        .collect()
}

async fn fetch_bdstoken(ctx: &PanContext<'_>, cookie: &str) -> Result<String, PanError> {
    if let Some(cached) = cache::get_baidu_bdstoken(cookie) {
        return Ok(cached);
    }
    let url = "https://pan.baidu.com/api/gettemplatevariable?fields=%5B%22bdstoken%22%5D";
    let (status, _, json) = call_json(ctx, "GET", url, cookie, CHROME_UA, None).await?;
    if status == 401 || status == 403 || json.get("errno").and_then(json_i64) == Some(-6) {
        cache::invalidate_baidu_bdstoken(cookie);
        return Err(PanError::AuthExpired {
            pan: PAN_ID.into(),
            message: "百度网盘登录已过期".into(),
        });
    }
    let mut token = json
        .pointer("/result/bdstoken")
        .and_then(Value::as_str)
        .or_else(|| json_str(&json, "bdstoken"))
        .unwrap_or("")
        .to_string();
    if token.is_empty() {
        let status_url = "https://pan.baidu.com/api/loginStatus?clienttype=0&app_id=250528&web=1";
        if let Ok((200, _, status_json)) =
            call_json(ctx, "GET", status_url, cookie, CHROME_UA, None).await
        {
            if let Some(t) = status_json
                .pointer("/login_info/bdstoken")
                .and_then(Value::as_str)
                .filter(|s| !s.is_empty())
            {
                token = t.to_string();
            }
        }
    }
    cache::put_baidu_bdstoken(cookie, token.clone());
    Ok(token)
}

async fn build_streams(
    ctx: &PanContext<'_>,
    cookie: &str,
    saved_fid: &str,
    saved_path: Option<&str>,
    file_name: Option<&str>,
) -> Result<Vec<PanResolvedStream>, PanError> {
    let meta_url = format!(
        "https://pan.baidu.com/rest/2.0/xpan/multimedia?method=filemetas&fsids=[{}]&dlink=1",
        encode_param(saved_fid)
    );
    let (status, _, meta_json) = call_json(ctx, "GET", &meta_url, cookie, CHROME_UA, None).await?;
    check_baidu_resp(status, &meta_json, "获取原画直链失败")?;

    let mut streams = Vec::new();
    if let Some(stream) = original_stream(&meta_json["list"][0], cookie, file_name, saved_path) {
        streams.push(stream);
    }
    if let Some(path) = saved_path.filter(|s| !s.is_empty()) {
        let hls_headers = baidu_headers(cookie, CHROME_UA, false);
        for (t, q, l) in [
            ("M3U8_AUTO_1080", "1080p", "超清 1080P"),
            ("M3U8_AUTO_720", "720p", "高清 720P"),
            ("M3U8_AUTO_480", "480p", "流畅 480P"),
        ] {
            streams.push(PanResolvedStream {
                quality: q.into(),
                label: l.into(),
                url: format!(
                    "https://pan.baidu.com/rest/2.0/xpan/file?method=streaming&path={}&type={t}",
                    encode_param(path)
                ),
                headers: hls_headers.clone(),
                format: Some("hls".into()),
                adaptive: true,
                needs_proxy: true,
                ttl_seconds: STREAM_TTL_SECS,
            });
        }
    }
    if streams.is_empty() {
        return Err(share_err("未获取到百度网盘可播放流"));
    }
    Ok(streams)
}

fn original_stream(
    file: &Value,
    cookie: &str,
    file_name: Option<&str>,
    saved_path: Option<&str>,
) -> Option<PanResolvedStream> {
    let dlink = json_str(file, "dlink").filter(|url| !url.is_empty())?;
    let format = super::original_format(
        &[
            json_str(file, "server_filename"),
            file_name,
            json_str(file, "path"),
            saved_path,
        ],
        json_str(file, "mime_type"),
    );
    Some(PanResolvedStream {
        quality: "original".into(),
        label: "原画".into(),
        url: dlink.into(),
        headers: baidu_headers(cookie, DLINK_UA, false),
        adaptive: format.as_deref() == Some("hls"),
        format,
        needs_proxy: true,
        ttl_seconds: STREAM_TTL_SECS,
    })
}

#[cfg(test)]
#[test]
fn original_format_uses_baidu_name_or_saved_path() {
    let file = serde_json::json!({"dlink": "https://example.test/download", "server_filename": "video.FLV"});
    assert_eq!(
        original_stream(&file, "", None, None)
            .unwrap()
            .format
            .as_deref(),
        Some("flv")
    );
    let file = serde_json::json!({"dlink": "https://example.test/download"});
    assert_eq!(
        original_stream(&file, "", None, Some("/folder/video.ts"))
            .unwrap()
            .format
            .as_deref(),
        Some("mpegts")
    );
}

fn normalize_surl(share_id: &str) -> &str {
    share_id.strip_prefix('1').unwrap_or(share_id)
}

fn upsert_cookie(cookie: &str, name: &str, value: &str) -> String {
    let mut parts: Vec<String> = cookie
        .split(';')
        .map(str::trim)
        .filter(|p| !p.is_empty())
        .filter(|p| {
            p.split_once('=')
                .map(|(k, _)| k.trim() != name)
                .unwrap_or(true)
        })
        .map(str::to_string)
        .collect();
    parts.push(format!("{name}={value}"));
    parts.join("; ")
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

fn json_str<'a>(val: &'a Value, key: &str) -> Option<&'a str> {
    val.get(key)
        .and_then(Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())
}
fn json_i64(val: &Value) -> Option<i64> {
    val.as_i64()
        .or_else(|| val.as_str().and_then(|s| s.trim().parse().ok()))
}
fn json_u64(val: &Value) -> Option<u64> {
    val.as_u64()
        .or_else(|| val.as_str().and_then(|s| s.trim().parse().ok()))
}
fn json_id_str(val: &Value, key: &str) -> Option<String> {
    val.get(key).and_then(val_to_id)
}
fn val_to_id(val: &Value) -> Option<String> {
    val.as_str()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(str::to_string)
        .or_else(|| val.as_u64().map(|n| n.to_string()))
        .or_else(|| val.as_i64().map(|n| n.to_string()))
}
fn share_err(message: &str) -> PanError {
    PanError::ShareInvalid {
        pan: PAN_ID.into(),
        message: message.into(),
    }
}
