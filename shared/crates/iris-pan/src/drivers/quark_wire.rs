async fn collect_streams(
    session: &CloudSession<'_>,
    saved_fid: &str,
    file_name: &str,
) -> Result<Vec<PanResolvedStream>, PanError> {
    let headers = session.play_headers();
    let dl_url = session.url("/file/download", "");
    let play_url = session.url("/file/v2/play", "");
    let play_body = json!({ "fid": saved_fid, "resolutions": "normal,low,high,super,2k,4k", "supports": "fmp4,m3u8" });
    let (dl_res, play_res) = tokio::join!(
        session.request_json("POST", &dl_url, Some(json!({ "fids": [saved_fid] }))),
        session.request_json("POST", &play_url, Some(play_body)),
    );
    let mut streams = Vec::new();
    if let Ok(resp) = &dl_res
        && let Some(url) = extract_download_url(resp)
    {
        streams.push(PanResolvedStream {
            quality: "original".into(),
            label: "原画".into(),
            url,
            headers: headers.clone(),
            format: infer_format(file_name),
            adaptive: false,
            needs_proxy: true,
            ttl_seconds: STREAM_TTL_SECS,
        });
    }
    if let Ok(resp) = &play_res {
        append_transcoded_streams(resp, &headers, &mut streams);
    }
    if !streams.is_empty() {
        return Ok(streams);
    }
    Err(dl_res
        .err()
        .or_else(|| play_res.err())
        .unwrap_or_else(|| net_err(session.profile.pan, "未获取到有效播放地址")))
}

fn append_transcoded_streams(
    resp: &Value,
    headers: &[HeaderEntry],
    out: &mut Vec<PanResolvedStream>,
) {
    let mut seen: HashSet<String> = out.iter().map(|s| s.url.clone()).collect();
    let mut ranked: Vec<(u8, PanResolvedStream)> = Vec::new();
    let list = resp
        .pointer("/data/video_list")
        .or_else(|| resp.get("video_list"))
        .and_then(Value::as_array);
    for item in list.into_iter().flatten() {
        let Some(url) = item
            .pointer("/video_info/url")
            .or_else(|| item.get("url"))
            .and_then(Value::as_str)
            .filter(|u| !u.is_empty())
        else {
            continue;
        };
        if !seen.insert(url.to_string()) {
            continue;
        }
        let (rank, quality, label) =
            map_quark_quality(item.get("resolution").and_then(Value::as_str).unwrap_or(""));
        ranked.push((
            rank,
            PanResolvedStream {
                quality: quality.into(),
                label: label.into(),
                url: url.into(),
                headers: headers.to_vec(),
                format: Some("hls".into()),
                adaptive: true,
                needs_proxy: true,
                ttl_seconds: STREAM_TTL_SECS,
            },
        ));
    }
    ranked.sort_by(|a, b| b.0.cmp(&a.0));
    out.extend(ranked.into_iter().map(|(_, s)| s));
}

fn map_quark_quality(raw: &str) -> (u8, &'static str, &'static str) {
    let lower = raw.to_ascii_lowercase();
    if lower.contains("4k") || lower.contains("2160") {
        (5, "4k", "4K")
    } else if lower.contains("2k") || lower.contains("1440") {
        (4, "2k", "2K")
    } else if lower.contains("super") || lower.contains("1080") {
        (3, "1080p", "超清 1080P")
    } else if lower.contains("high") || lower.contains("720") {
        (2, "720p", "高清 720P")
    } else {
        (1, "480p", "流畅 480P")
    }
}

fn check_api_error(pan: &str, http_status: u16, json: &Value) -> Result<(), PanError> {
    let json_status = json.get("status").and_then(Value::as_i64);
    let code = json.get("code").and_then(Value::as_i64);
    let msg = json
        .get("message")
        .or_else(|| json.get("msg"))
        .and_then(Value::as_str)
        .unwrap_or("");
    if (200..300).contains(&http_status)
        && !json_status.is_some_and(|s| s >= 400)
        && !code.is_some_and(|c| c != 0)
    {
        return Ok(());
    }
    let lower = msg.to_ascii_lowercase();
    if http_status == 401
        || json_status == Some(401)
        || msg.contains("未登录")
        || msg.contains("登录已过期")
        || lower.contains("login expired")
    {
        return Err(PanError::AuthExpired {
            pan: pan.into(),
            message: if msg.is_empty() {
                "登录凭证已过期".into()
            } else {
                msg.into()
            },
        });
    }
    if http_status == 403 || json_status == Some(403) {
        return Err(PanError::PermissionDenied {
            pan: pan.into(),
            message: "分享权限不足".into(),
        });
    }
    if matches!(code, Some(31008 | 41008))
        || msg.contains("容量")
        || msg.contains("空间不足")
        || msg.contains("空间已满")
        || msg.contains("已满")
        || lower.contains("space")
        || lower.contains("quota")
        || lower.contains("capacity")
    {
        return Err(PanError::QuotaFull {
            pan: pan.into(),
            message: if msg.is_empty() {
                "网盘空间已满".into()
            } else {
                msg.into()
            },
        });
    }
    Err(net_err(
        pan,
        if msg.is_empty() {
            format!("HTTP {http_status} 接口调用失败")
        } else {
            msg.into()
        },
    ))
}

fn hdr(name: &str, value: &str) -> HeaderEntry {
    HeaderEntry {
        name: name.into(),
        value: value.into(),
    }
}
fn net_err(pan: &str, msg: impl Into<String>) -> PanError {
    PanError::Network {
        pan: pan.into(),
        message: msg.into(),
    }
}
fn share_err(pan: &str, msg: impl Into<String>) -> PanError {
    PanError::ShareInvalid {
        pan: pan.into(),
        message: msg.into(),
    }
}
fn payload_obj(json: &Value) -> &Value {
    json.get("data").filter(|v| v.is_object()).unwrap_or(json)
}
fn payload_list(json: &Value) -> &[Value] {
    json.pointer("/data/list")
        .or_else(|| json.get("list"))
        .and_then(Value::as_array)
        .map(Vec::as_slice)
        .unwrap_or(&[])
}
fn extract_task_id(resp: &Value) -> Option<String> {
    resp.pointer("/data/task_id")
        .or_else(|| resp.get("task_id"))
        .and_then(Value::as_str)
        .filter(|s| !s.is_empty())
        .map(str::to_string)
}
fn extract_saved_fid(resp: &Value) -> Option<String> {
    [
        "/data/task_resp/save_as/save_as_top_fids/0",
        "/data/save_as/save_as_top_fids/0",
        "/task_resp/save_as/save_as_top_fids/0",
        "/save_as/save_as_top_fids/0",
    ]
    .iter()
    .find_map(|p| resp.pointer(p).and_then(Value::as_str))
    .filter(|s| !s.is_empty())
    .map(str::to_string)
}
fn extract_download_url(resp: &Value) -> Option<String> {
    let data = resp.get("data").unwrap_or(resp);
    data.as_array()
        .and_then(|a| a.first())
        .unwrap_or(data)
        .get("download_url")
        .and_then(Value::as_str)
        .filter(|s| !s.is_empty())
        .map(str::to_string)
}
fn parse_u64(val: Option<&Value>) -> Option<u64> {
    val.and_then(|v| {
        v.as_u64()
            .or_else(|| v.as_str().and_then(|s| s.parse().ok()))
    })
}
fn infer_format(name: &str) -> Option<String> {
    let e = name.rsplit_once('.')?.1.trim().to_ascii_lowercase();
    (!e.is_empty()).then_some(e)
}
fn enc(raw: &str) -> String {
    byte_serialize(raw.as_bytes()).collect()
}

pub(crate) async fn delete_with_profile(
    profile: &CloudProfile,
    ctx: &PanContext<'_>,
    remote_file_id: &str,
) -> Result<(), PanError> {
    let session = CloudSession::new(profile, ctx)?;
    let body = json!({ "action_type": 2, "filelist": [remote_file_id], "exclude_fids": [] });
    let response = session
        .request_json("POST", &session.url("/file/delete", ""), Some(body))
        .await?;
    if let Some(task_id) = extract_task_id(&response) {
        poll_task(&session, &task_id, TASK_POLL_LIMIT).await?;
    }
    Ok(())
}

fn parse_page_cursor<'a>(
    cursor: Option<&'a str>,
    root: &'a str,
) -> Result<(&'a str, u32), PanError> {
    let cursor = cursor.unwrap_or(root);
    if let Some(value) = cursor.strip_prefix("page:") {
        let (page, dir) = value
            .split_once(':')
            .ok_or_else(|| share_err("quark", "分享分页游标无效"))?;
        let page = page
            .parse::<u32>()
            .ok()
            .filter(|page| (1..10_000).contains(page))
            .ok_or_else(|| share_err("quark", "分享页码无效"))?;
        return Ok((dir, page));
    }
    Ok((cursor, 1))
}
