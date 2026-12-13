async fn fetch_share_token(
    ctx: &PanContext<'_>,
    access_token: Option<&str>,
    share_id: &str,
    pwd: Option<&str>,
) -> Result<String, PanError> {
    let body = json!({ "share_id": share_id, "share_pwd": pwd.unwrap_or("") });
    let resp = post_authed_api(
        ctx,
        access_token,
        "/v2/share_link/get_share_token",
        body,
        None,
    )
    .await?;
    resp.get("share_token")
        .and_then(Value::as_str)
        .filter(|s| !s.is_empty())
        .map(str::to_string)
        .ok_or_else(|| share_err("获取 share_token 失败"))
}

async fn fetch_share_files(
    ctx: &PanContext<'_>,
    access_token: Option<&str>,
    share_id: &str,
    share_token: &str,
    parent_file_id: &str,
    marker: &str,
) -> Result<(Vec<PanShareFile>, Option<String>), PanError> {
    let mut body = json!({ "share_id": share_id, "parent_file_id": parent_file_id, "limit": 100, "order_by": "name", "order_direction": "ASC" });
    if !marker.is_empty() {
        body["marker"] = json!(marker);
    }
    let resp = post_authed_api(
        ctx,
        access_token,
        "/adrive/v2/file/list_by_share",
        body,
        Some(("x-share-token", share_token)),
    )
    .await?;
    let next = super::cursor::encode(
        parent_file_id,
        resp.get("next_marker").and_then(Value::as_str),
    );
    let files = resp
        .get("items")
        .and_then(Value::as_array)
        .into_iter()
        .flatten()
        .filter_map(|item| {
            Some(PanShareFile {
                fid: item.get("file_id").and_then(Value::as_str)?.into(),
                name: item.get("name").and_then(Value::as_str)?.into(),
                is_dir: item.get("type").and_then(Value::as_str) == Some("folder"),
                size: parse_u64(item.get("size")).unwrap_or(0),
                fid_token: None,
                pdir_fid: item
                    .get("parent_file_id")
                    .and_then(Value::as_str)
                    .map(str::to_string),
                extra: BTreeMap::from([("share_token".into(), share_token.into())]),
            })
        })
        .collect();
    Ok((files, next))
}

async fn list_drive_dir(
    ctx: &PanContext<'_>,
    access_token: &str,
    drive_id: &str,
    parent_file_id: &str,
) -> Result<Vec<TempEntry>, PanError> {
    let body = json!({ "drive_id": drive_id, "parent_file_id": parent_file_id, "limit": 100 });
    let resp = post_authed_api(ctx, Some(access_token), "/adrive/v3/file/list", body, None).await?;
    Ok(resp
        .get("items")
        .and_then(Value::as_array)
        .into_iter()
        .flatten()
        .filter_map(|item| {
            Some(TempEntry {
                fid: item.get("file_id").and_then(Value::as_str)?.into(),
                name: item.get("name").and_then(Value::as_str)?.into(),
                is_dir: item.get("type").and_then(Value::as_str) == Some("folder"),
            })
        })
        .collect())
}

async fn resolve_aliyun_target(
    ctx: &PanContext<'_>,
    access_token: &str,
    token: &PanEpisodeToken,
) -> Result<SaveTarget, PanError> {
    let share_token = match token.extra.get("share_token").filter(|s| !s.is_empty()) {
        Some(t) => t.clone(),
        None => {
            fetch_share_token(
                ctx,
                Some(access_token),
                &token.share_id,
                token.pwd.as_deref(),
            )
            .await?
        }
    };
    if let Some(fid) = token.fid.as_ref().filter(|s| !s.is_empty()) {
        return Ok(SaveTarget {
            share_id: token.share_id.clone(),
            share_token,
            fid: fid.clone(),
            name: token
                .name
                .clone()
                .filter(|s| !s.is_empty())
                .unwrap_or_else(|| "video.mp4".into()),
        });
    }
    let (files, _) = fetch_share_files(
        ctx,
        Some(access_token),
        &token.share_id,
        &share_token,
        "root",
        "",
    )
    .await?;
    let picked = files
        .iter()
        .find(|f| !f.is_dir && is_video_filename(&f.name))
        .or_else(|| files.iter().find(|f| !f.is_dir))
        .ok_or_else(|| share_err("分享内未找到可播放文件"))?;
    Ok(SaveTarget {
        share_id: token.share_id.clone(),
        share_token,
        fid: picked.fid.clone(),
        name: picked.name.clone(),
    })
}

async fn collect_streams(
    ctx: &PanContext<'_>,
    access_token: &str,
    drive_id: &str,
    saved_fid: &str,
    file_name: &str,
) -> Result<Vec<PanResolvedStream>, PanError> {
    let play_headers = vec![hdr("Referer", ALIYUN_REFERER), hdr("User-Agent", CHROME_UA)];
    let dl_body =
        json!({ "drive_id": drive_id, "file_id": saved_fid, "expire_sec": STREAM_TTL_SECS });
    let pv_body = json!({ "drive_id": drive_id, "file_id": saved_fid, "category": "live_transcoding", "template_id": "" });
    let (dl_res, pv_res) = tokio::join!(
        post_authed_api(
            ctx,
            Some(access_token),
            "/v2/file/get_download_url",
            dl_body,
            None
        ),
        post_authed_api(
            ctx,
            Some(access_token),
            "/v2/file/get_video_preview_play_info",
            pv_body,
            None
        ),
    );
    let mut streams = Vec::new();
    if let Ok(resp) = &dl_res
        && let Some(url) = resp
            .get("url")
            .and_then(Value::as_str)
            .filter(|s| !s.is_empty())
    {
        streams.push(PanResolvedStream {
            quality: "original".into(),
            label: "原画".into(),
            url: url.into(),
            headers: play_headers.clone(),
            format: infer_format(file_name),
            adaptive: false,
            needs_proxy: true,
            ttl_seconds: STREAM_TTL_SECS,
        });
    }
    if let Ok(resp) = &pv_res {
        append_transcoded_streams(resp, &play_headers, &mut streams);
    }
    if !streams.is_empty() {
        return Ok(streams);
    }
    Err(dl_res
        .err()
        .or_else(|| pv_res.err())
        .unwrap_or_else(|| net_err("未获取到阿里云盘播放地址")))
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
    let url = resp
        .get("download_url")
        .or_else(|| resp.get("url"))
        .and_then(Value::as_str)
        .filter(|s| !s.is_empty())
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

fn append_transcoded_streams(
    resp: &Value,
    headers: &[HeaderEntry],
    out: &mut Vec<PanResolvedStream>,
) {
    let mut seen: HashSet<String> = out.iter().map(|s| s.url.clone()).collect();
    let mut ranked: Vec<(u8, PanResolvedStream)> = Vec::new();
    let tasks = resp
        .pointer("/video_preview_play_info/live_transcoding_task_list")
        .and_then(Value::as_array);
    for task in tasks.into_iter().flatten() {
        if task.get("status").and_then(Value::as_str) != Some("finished") {
            continue;
        }
        let Some(url) = task
            .get("url")
            .and_then(Value::as_str)
            .filter(|u| !u.is_empty())
        else {
            continue;
        };
        if !seen.insert(url.to_string()) {
            continue;
        }
        let (rank, quality, label) = match task
            .get("template_id")
            .and_then(Value::as_str)
            .unwrap_or("")
        {
            "QHD" => (5, "2k", "2K"),
            "FHD" => (4, "1080p", "超清 1080P"),
            "HD" => (3, "720p", "高清 720P"),
            "SD" => (2, "480p", "流畅 480P"),
            _ => (1, "360p", "极速 360P"),
        };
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

fn hdr(name: &str, value: &str) -> HeaderEntry {
    HeaderEntry {
        name: name.into(),
        value: value.into(),
    }
}
fn auth_err(msg: impl Into<String>) -> PanError {
    PanError::AuthExpired {
        pan: "aliyun".into(),
        message: msg.into(),
    }
}
fn net_err(msg: impl Into<String>) -> PanError {
    PanError::Network {
        pan: "aliyun".into(),
        message: msg.into(),
    }
}
fn share_err(msg: impl Into<String>) -> PanError {
    PanError::ShareInvalid {
        pan: "aliyun".into(),
        message: msg.into(),
    }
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
