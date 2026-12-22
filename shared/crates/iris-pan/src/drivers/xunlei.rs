use std::collections::BTreeMap;
use std::time::Duration;

use serde_json::{Value, json};

use crate::cache;
use crate::cleanup::{TempDirOps, prepare_temp_and_save};
use crate::detect::is_video_filename;
use crate::driver::{
    HeaderEntry, PanContext, PanDriver, PanEpisodeToken, PanError, PanPlayResolved,
    PanResolvedStream, PanShareFile, PanShareListOutcome, PanShareRef, PanVerifyOutcome,
    TEMP_DIR_NAME, cred_str,
};
use crate::drivers::xunlei_auth::{DOWNLOAD_UA, DRIVE_BASE, PAN_ID, XunleiAuth, hdr, val_str};

const STREAM_TTL_SECS: u64 = 1800;

/// Native driver for Xunlei Cloud Drive (`pan.xunlei.com`).
pub struct XunleiDriver;

#[async_trait::async_trait]
impl PanDriver for XunleiDriver {
    fn id(&self) -> &'static str {
        PAN_ID
    }

    async fn delete_owned_file(
        &self,
        ctx: &PanContext<'_>,
        remote_file_id: &str,
    ) -> Result<(), PanError> {
        let auth = XunleiAuth::init(ctx).await?;
        let body =
            serde_json::to_vec(&json!({ "ids": [remote_file_id] })).expect("file ID serializes");
        auth.request(
            "POST",
            &format!("{DRIVE_BASE}/files:batchDelete"),
            Some(body),
            "清理临时文件失败",
        )
        .await?;
        Ok(())
    }

    async fn verify_creds(&self, ctx: &PanContext<'_>) -> Result<PanVerifyOutcome, PanError> {
        let auth = XunleiAuth::init(ctx).await?;
        let about = auth
            .request("GET", &format!("{DRIVE_BASE}/about"), None, "校验账号失败")
            .await?;
        let nickname = auth.nickname().await.or_else(|| {
            val_str(about.pointer("/user/name"))
                .or_else(|| val_str(about.get("nickname")))
                .or_else(|| val_str(about.get("name")))
                .map(str::to_string)
        });
        Ok(PanVerifyOutcome {
            nickname,
            updated_creds: auth.updated_creds().await,
        })
    }

    async fn expand_share(
        &self,
        ctx: &PanContext<'_>,
        share: &PanShareRef,
        dir_fid: Option<&str>,
    ) -> Result<PanShareListOutcome, PanError> {
        let auth = XunleiAuth::init(ctx).await?;
        let (files, next_cursor) = fetch_share_files(&auth, share, dir_fid).await?;
        Ok(PanShareListOutcome {
            next_cursor,
            files,
            updated_creds: auth.updated_creds().await,
        })
    }

    async fn resolve_file(
        &self,
        ctx: &PanContext<'_>,
        token: &PanEpisodeToken,
    ) -> Result<PanPlayResolved, PanError> {
        let auth = XunleiAuth::init(ctx).await?;
        let resolved = resolve_token_target(&auth, token).await?;
        let file_fid = resolved
            .fid
            .clone()
            .ok_or_else(|| share_err("缺少迅雷文件 id"))?;
        let cred_key = cred_str(
            ctx.creds,
            &[
                "thunderCfg",
                "refreshToken",
                "accessToken",
                "refresh_token",
                "access_token",
                "token",
                "username",
                "cookie",
            ],
        )
        .unwrap_or("");
        let ops = XunleiTempOps {
            auth: &auth,
            cred_key,
            share_id: &resolved.share_id,
            pwd: resolved.pwd.as_deref().unwrap_or(""),
            file_fid: &file_fid,
        };
        let saved_fid = prepare_temp_and_save(ctx, &ops).await?;
        let streams = build_streams(&auth, &saved_fid, resolved.name.as_deref()).await?;
        Ok(PanPlayResolved {
            pan: PAN_ID.into(),
            streams,
            updated_creds: auth.updated_creds().await,
        })
    }
}

struct XunleiTempOps<'a> {
    auth: &'a XunleiAuth<'a>,
    cred_key: &'a str,
    share_id: &'a str,
    pwd: &'a str,
    file_fid: &'a str,
}

#[async_trait::async_trait]
impl TempDirOps for XunleiTempOps<'_> {
    async fn ensure_temp_dir(&self) -> Result<String, PanError> {
        if let Some(cached) = cache::get_temp_dir(PAN_ID, self.cred_key) {
            return Ok(cached);
        }
        let url = format!(
            "{DRIVE_BASE}/files?parent_id=&limit=100&filters=%7B%22trashed%22%3A%7B%22eq%22%3Afalse%7D%7D"
        );
        let json = self
            .auth
            .request("GET", &url, None, "列出根目录失败")
            .await?;
        let fid = if let Some(found) =
            json.get("files")
                .and_then(Value::as_array)
                .and_then(|files| {
                    files.iter().find_map(|f| {
                        (val_str(f.get("kind")) == Some("drive#folder")
                            && val_str(f.get("name")) == Some(TEMP_DIR_NAME))
                        .then(|| val_str(f.get("id")).map(str::to_string))
                        .flatten()
                    })
                }) {
            found
        } else {
            let body = serde_json::to_vec(
                &json!({ "kind": "drive#folder", "name": TEMP_DIR_NAME, "parent_id": "" }),
            )
            .unwrap_or_default();
            let created = self
                .auth
                .request(
                    "POST",
                    &format!("{DRIVE_BASE}/files"),
                    Some(body),
                    "创建临时目录失败",
                )
                .await?;
            val_str(created.pointer("/file/id"))
                .or_else(|| val_str(created.get("id")))
                .map(str::to_string)
                .ok_or_else(|| share_err("创建迅雷临时目录未返回 id"))?
        };
        cache::put_temp_dir(PAN_ID, self.cred_key, fid.clone());
        Ok(fid)
    }

    async fn save_to_dir(&self, dir_fid: &str) -> Result<String, PanError> {
        let body = serde_json::to_vec(&json!({
            "share_id": self.share_id, "pass_code": self.pwd, "ancestor_ids": [],
            "file_ids": [self.file_fid], "specify_parent_id": true, "parent_id": dir_fid,
        }))
        .unwrap_or_default();
        let resp = self
            .auth
            .request(
                "POST",
                &format!("{DRIVE_BASE}/share/restore"),
                Some(body),
                "转存文件失败",
            )
            .await?;
        if let Some(task_id) = val_str(resp.get("restore_task_id"))
            && let Some(fid) = poll_restore_task(self.auth, task_id).await?
        {
            return Ok(fid);
        }
        Err(share_err("转存结果未返回目标文件 ID"))
    }
}

async fn poll_restore_task(
    auth: &XunleiAuth<'_>,
    task_id: &str,
) -> Result<Option<String>, PanError> {
    let url = format!("{DRIVE_BASE}/tasks/{}", encode_param(task_id));
    for idx in 0..15 {
        if auth.ctx.cancel.is_cancelled() {
            return Err(PanError::Cancelled);
        }
        let task = auth.request("GET", &url, None, "查询转存任务失败").await?;
        let fid = val_str(task.pointer("/result/files/0/id"));
        if let Some(id) = fid {
            return Ok(Some(id.to_string()));
        }
        let phase = val_str(task.get("phase")).unwrap_or("");
        if phase == "PHASE_TYPE_ERROR" {
            return Err(share_err("迅雷转存任务失败"));
        }
        if phase == "PHASE_TYPE_COMPLETE" {
            return Ok(None);
        }
        if idx < 14 {
            tokio::time::sleep(Duration::from_millis(120)).await;
        }
    }
    Ok(None)
}

async fn fetch_share_files(
    auth: &XunleiAuth<'_>,
    share: &PanShareRef,
    dir_fid: Option<&str>,
) -> Result<(Vec<PanShareFile>, Option<String>), PanError> {
    let (parent, marker) = super::cursor::decode(dir_fid, "", PAN_ID)?;
    let mut url = format!(
        "{DRIVE_BASE}/share?share_id={}&pass_code={}&parent_id={}&limit=100",
        encode_param(&share.share_id),
        encode_param(share.pwd.as_deref().unwrap_or("")),
        encode_param(&parent)
    );
    if !marker.is_empty() {
        url.push_str(&format!("&page_token={}", encode_param(&marker)));
    }
    let json = auth.request("GET", &url, None, "获取分享列表失败").await?;
    let root_status = val_str(json.get("restore_status")).map(str::to_string);
    let items = json
        .get("files")
        .and_then(Value::as_array)
        .cloned()
        .unwrap_or_default();
    let next = super::cursor::encode(&parent, val_str(json.get("next_page_token")));
    let files = items
        .iter()
        .filter_map(|item| {
            let fid = val_str(item.get("id"))?.to_string();
            let name = val_str(item.get("name"))?.to_string();
            let is_dir = val_str(item.get("kind")) == Some("drive#folder");
            let mut extra = BTreeMap::new();
            if let Some(st) = val_str(item.get("restore_status"))
                .map(str::to_string)
                .or_else(|| root_status.clone())
            {
                extra.insert("restore_status".into(), st);
            }
            Some(PanShareFile {
                fid,
                name,
                is_dir,
                size: item.get("size").and_then(val_u64).unwrap_or(0),
                fid_token: None,
                pdir_fid: Some(parent.clone()),
                extra,
            })
        })
        .collect();
    Ok((files, next))
}

async fn resolve_token_target(
    auth: &XunleiAuth<'_>,
    token: &PanEpisodeToken,
) -> Result<PanEpisodeToken, PanError> {
    if token.fid.as_deref().is_some_and(|s| !s.is_empty()) {
        return Ok(token.clone());
    }
    let share = PanShareRef {
        pan: PAN_ID.into(),
        share_id: token.share_id.clone(),
        pwd: token.pwd.clone(),
        raw_url: String::new(),
    };
    let (files, _) = fetch_share_files(auth, &share, None).await?;
    let file = files
        .iter()
        .find(|f| !f.is_dir && is_video_filename(&f.name))
        .cloned()
        .or_else(|| files.into_iter().find(|f| !f.is_dir))
        .ok_or_else(|| share_err("分享中未找到可播放视频文件"))?;
    let mut next = token.clone();
    next.fid = Some(file.fid);
    next.name = Some(file.name);
    next.size = file.size;
    next.extra = file.extra;
    Ok(next)
}

async fn build_streams(
    auth: &XunleiAuth<'_>,
    saved_fid: &str,
    file_name: Option<&str>,
) -> Result<Vec<PanResolvedStream>, PanError> {
    let url = format!(
        "{DRIVE_BASE}/files/{}?_magic=2021&thumbnail_size=SIZE_LARGE&with=url",
        encode_param(saved_fid)
    );
    let file = auth.request("GET", &url, None, "获取播放直链失败").await?;
    let mut dl_headers = auth.headers(false).await;
    dl_headers.retain(|h| !h.name.eq_ignore_ascii_case("user-agent"));
    dl_headers.push(hdr("User-Agent", DOWNLOAD_UA));
    let media_headers = auth.headers(false).await;
    let mut streams = Vec::new();
    if let Some(stream) = original_stream(&file, dl_headers, file_name) {
        streams.push(stream);
    }
    if let Some(medias) = file.get("medias").and_then(Value::as_array) {
        for media in medias {
            let Some(murl) = val_str(media.pointer("/link/url")) else {
                continue;
            };
            if streams.iter().any(|s| s.url == murl) {
                continue;
            }
            let (quality, label) = map_media_quality(media);
            let is_hls = murl.contains(".m3u8");
            streams.push(PanResolvedStream {
                quality,
                label,
                url: murl.into(),
                headers: media_headers.clone(),
                format: if is_hls { Some("hls".into()) } else { None },
                adaptive: is_hls,
                needs_proxy: true,
                ttl_seconds: STREAM_TTL_SECS,
            });
        }
    }
    if streams.is_empty() {
        return Err(share_err("未获取到迅雷云盘可播放流"));
    }
    Ok(streams)
}

fn original_stream(
    file: &Value,
    headers: Vec<HeaderEntry>,
    file_name: Option<&str>,
) -> Option<PanResolvedStream> {
    let url = val_str(file.get("web_content_link"))?;
    let format = super::original_format(
        &[val_str(file.get("name")), file_name],
        val_str(file.get("mime_type")),
    );
    Some(PanResolvedStream {
        quality: "original".into(),
        label: "原画".into(),
        url: url.into(),
        headers,
        adaptive: format.as_deref() == Some("hls"),
        format,
        needs_proxy: true,
        ttl_seconds: STREAM_TTL_SECS,
    })
}

#[cfg(test)]
#[test]
fn original_format_uses_xunlei_name_or_mime() {
    for (name, mime, expected) in [
        ("playlist.m3u8", None, "hls"),
        ("original", Some("video/x-matroska"), "mkv"),
    ] {
        let file = serde_json::json!({
            "web_content_link": "https://example.test/download", "name": name, "mime_type": mime
        });
        let stream = original_stream(&file, vec![], None).unwrap();
        assert_eq!(stream.format.as_deref(), Some(expected));
        assert_eq!(stream.adaptive, expected == "hls");
    }
}

fn map_media_quality(media: &Value) -> (String, String) {
    let hint = val_str(media.get("resolution"))
        .or_else(|| val_str(media.get("media_name")))
        .unwrap_or("")
        .to_ascii_lowercase();
    let height = media
        .pointer("/video/height")
        .and_then(val_u64)
        .unwrap_or(0);
    if hint.contains("4k") || hint.contains("2160") || height >= 2000 {
        ("4k".into(), "4K".into())
    } else if hint.contains("1080")
        || hint.contains("fhd")
        || hint.contains("超清")
        || height >= 1000
    {
        ("1080p".into(), "超清 1080P".into())
    } else if hint.contains("720") || hint.contains("hd") || hint.contains("高清") || height >= 700
    {
        ("720p".into(), "高清 720P".into())
    } else if hint.contains("480") || hint.contains("sd") || hint.contains("流畅") {
        ("480p".into(), "流畅 480P".into())
    } else {
        ("360p".into(), "360P".into())
    }
}

fn encode_param(val: &str) -> String {
    url::form_urlencoded::byte_serialize(val.as_bytes()).collect()
}
fn val_u64(val: &Value) -> Option<u64> {
    val.as_u64()
        .or_else(|| val.as_str().and_then(|s| s.trim().parse().ok()))
}
fn share_err(message: &str) -> PanError {
    PanError::ShareInvalid {
        pan: PAN_ID.into(),
        message: message.into(),
    }
}
