//! Standard AList HTTP client built on top of `iris_net::HttpFetcher`.

use std::collections::HashMap;
use std::sync::Arc;

use iris_model::{HeaderEntry, IrisError, SubtitleTrack};
use iris_net::HttpFetcher;
use serde::{Deserialize, Serialize};
use tokio_util::sync::CancellationToken;
use url::Url;

use crate::drive::{
    classify_entry, file_extension_lower, infer_subtitle_language, match_sibling_subtitles,
    DriveEntry, DriveEntryKind, DriveErrorKind,
};
use crate::redact::redact_sensitive_text;

/// Detailed file response from AList `/api/fs/get`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct AlistFileDetail {
    pub entry: DriveEntry,
    pub raw_url: String,
    pub headers: Vec<HeaderEntry>,
}

/// Resolved playable media file together with any matched sibling subtitles.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ResolvedDriveMedia {
    pub file: AlistFileDetail,
    pub subtitles: Vec<SubtitleTrack>,
}

/// Standard AList HTTP client built on top of `HttpFetcher`.
pub struct AlistClient {
    base_url: String,
    auth_token: Option<String>,
    fetcher: Arc<dyn HttpFetcher>,
}

impl AlistClient {
    pub fn new(
        base_url: impl Into<String>,
        auth_token: Option<String>,
        fetcher: Arc<dyn HttpFetcher>,
    ) -> Result<Self, DriveErrorKind> {
        let raw = base_url.into();
        let trimmed = raw.trim().trim_end_matches('/').to_string();
        Url::parse(&trimmed).map_err(|e| {
            DriveErrorKind::Network(format!(
                "invalid AList base url: {}",
                redact_sensitive_text(&e.to_string())
            ))
        })?;
        Ok(Self {
            base_url: trimmed,
            auth_token: auth_token.filter(|t| !t.trim().is_empty()),
            fetcher,
        })
    }

    /// Lists entries under `path` via `/api/fs/list`.
    pub async fn list_dir(
        &self,
        path: &str,
        cancel: CancellationToken,
    ) -> Result<Vec<DriveEntry>, DriveErrorKind> {
        let normalized_dir = normalize_drive_path(path);
        let url = self.build_endpoint_url("/api/fs/list", &normalized_dir)?;
        let body = self.fetch_endpoint(&url, cancel).await?;
        let resp: AlistEnvelope<AlistListData> = parse_envelope(&body)?;
        let data = unwrap_alist_data(resp)?;

        let items = data.content.unwrap_or_default();
        if items.is_empty() {
            return Err(DriveErrorKind::EmptyDirectory);
        }

        Ok(items
            .into_iter()
            .map(|item| {
                let entry_path = join_drive_path(&normalized_dir, &item.name);
                let kind = classify_entry(&item.name, item.is_dir);
                DriveEntry {
                    path: entry_path,
                    name: item.name,
                    kind,
                    size_bytes: item.size,
                    modified_at_ms: item.modified.as_deref().and_then(parse_timestamp_ms),
                }
            })
            .collect())
    }

    /// Fetches file metadata and temporary download URL via `/api/fs/get`.
    pub async fn get_file(
        &self,
        path: &str,
        cancel: CancellationToken,
    ) -> Result<AlistFileDetail, DriveErrorKind> {
        let normalized_path = normalize_drive_path(path);
        let url = self.build_endpoint_url("/api/fs/get", &normalized_path)?;
        let body = self.fetch_endpoint(&url, cancel).await?;
        let resp: AlistEnvelope<AlistGetData> = parse_envelope(&body)?;
        let data = unwrap_alist_data(resp)?;

        if data.is_dir {
            return Err(DriveErrorKind::UnsupportedFile);
        }

        let raw_url = data.raw_url.trim().to_string();
        if raw_url.is_empty() {
            return Err(DriveErrorKind::UnsupportedFile);
        }

        let headers = data
            .header
            .unwrap_or_default()
            .into_iter()
            .map(|(name, value)| HeaderEntry { name, value })
            .collect();

        let kind = classify_entry(&data.name, false);
        Ok(AlistFileDetail {
            entry: DriveEntry {
                path: normalized_path,
                name: data.name,
                kind,
                size_bytes: data.size,
                modified_at_ms: data.modified.as_deref().and_then(parse_timestamp_ms),
            },
            raw_url,
            headers,
        })
    }

    /// Resolves a playable media file (`Video` or `Audio`) and attaches sibling subtitle tracks
    /// from the same directory.
    pub async fn resolve_media_with_subtitles(
        &self,
        media_path: &str,
        dir_entries: &[DriveEntry],
        cancel: CancellationToken,
    ) -> Result<ResolvedDriveMedia, DriveErrorKind> {
        let file = self.get_file(media_path, cancel.clone()).await?;
        if !matches!(file.entry.kind, DriveEntryKind::Video | DriveEntryKind::Audio) {
            return Err(DriveErrorKind::UnsupportedFile);
        }

        let sibling_subs = match_sibling_subtitles(&file.entry, dir_entries);
        let mut subtitles = Vec::with_capacity(sibling_subs.len());
        for sub_entry in sibling_subs {
            if let Ok(sub_detail) = self.get_file(&sub_entry.path, cancel.clone()).await {
                subtitles.push(SubtitleTrack {
                    url: sub_detail.raw_url,
                    title: Some(sub_entry.name.clone()),
                    language: infer_subtitle_language(&sub_entry.name, &file.entry.name),
                    format: file_extension_lower(&sub_entry.name),
                });
            }
        }

        Ok(ResolvedDriveMedia { file, subtitles })
    }

    fn build_endpoint_url(&self, endpoint: &str, path: &str) -> Result<String, DriveErrorKind> {
        let mut url = Url::parse(&format!("{}{}", self.base_url, endpoint))
            .map_err(|e| DriveErrorKind::Network(redact_sensitive_text(&e.to_string())))?;
        url.query_pairs_mut().append_pair("path", path);
        Ok(url.to_string())
    }

    async fn fetch_endpoint(
        &self,
        url: &str,
        cancel: CancellationToken,
    ) -> Result<String, DriveErrorKind> {
        let mut headers = Vec::new();
        if let Some(token) = &self.auth_token {
            headers.push(HeaderEntry {
                name: "Authorization".to_string(),
                value: token.clone(),
            });
        }
        self.fetcher
            .get_text(url, &headers, cancel)
            .await
            .map_err(map_iris_error)
    }
}

#[derive(Debug, Deserialize)]
struct AlistEnvelope<T> {
    code: i32,
    #[serde(default)]
    message: String,
    data: Option<T>,
}

#[derive(Debug, Deserialize)]
struct AlistListData {
    content: Option<Vec<AlistListItem>>,
}

#[derive(Debug, Deserialize)]
struct AlistListItem {
    name: String,
    #[serde(default)]
    size: u64,
    #[serde(default)]
    is_dir: bool,
    #[serde(default)]
    modified: Option<String>,
}

#[derive(Debug, Deserialize)]
struct AlistGetData {
    name: String,
    #[serde(default)]
    size: u64,
    #[serde(default)]
    is_dir: bool,
    #[serde(default)]
    raw_url: String,
    #[serde(default)]
    modified: Option<String>,
    #[serde(default)]
    header: Option<HashMap<String, String>>,
}

fn parse_envelope<T: for<'de> Deserialize<'de>>(
    body: &str,
) -> Result<AlistEnvelope<T>, DriveErrorKind> {
    serde_json::from_str(body)
        .map_err(|e| DriveErrorKind::Network(format!("invalid AList JSON: {e}")))
}

fn unwrap_alist_data<T>(resp: AlistEnvelope<T>) -> Result<T, DriveErrorKind> {
    if resp.code == 200 {
        return resp.data.ok_or(DriveErrorKind::EmptyDirectory);
    }
    Err(classify_alist_error(resp.code, &resp.message))
}

fn classify_alist_error(code: i32, message: &str) -> DriveErrorKind {
    let lower = message.to_ascii_lowercase();
    if lower.contains("expired")
        || lower.contains("share not found")
        || lower.contains("invalid share")
        || message.contains("过期")
        || message.contains("分享已失效")
    {
        return DriveErrorKind::ShareExpired;
    }
    if code == 401
        || lower.contains("unauthorized")
        || lower.contains("token is invalid")
        || lower.contains("not login")
        || message.contains("未登录")
    {
        return DriveErrorKind::SessionExpired;
    }
    if code == 403
        || lower.contains("forbidden")
        || lower.contains("permission")
        || lower.contains("access denied")
        || lower.contains("password is incorrect")
        || message.contains("无权")
    {
        return DriveErrorKind::PermissionDenied;
    }
    DriveErrorKind::Network(format!(
        "AList error {code}: {}",
        redact_sensitive_text(message)
    ))
}

fn map_iris_error(err: IrisError) -> DriveErrorKind {
    match err {
        IrisError::Network(msg) => {
            if msg.contains("HTTP 401") {
                DriveErrorKind::SessionExpired
            } else if msg.contains("HTTP 403") {
                DriveErrorKind::PermissionDenied
            } else {
                DriveErrorKind::Network(redact_sensitive_text(&msg))
            }
        }
        IrisError::Cancelled => DriveErrorKind::Network("request cancelled".to_string()),
        other => DriveErrorKind::Network(redact_sensitive_text(&other.to_string())),
    }
}

fn normalize_drive_path(path: &str) -> String {
    let trimmed = path.trim();
    if trimmed.is_empty() || trimmed == "/" {
        return "/".to_string();
    }
    let without_trailing = trimmed.trim_end_matches('/');
    if without_trailing.starts_with('/') {
        without_trailing.to_string()
    } else {
        format!("/{without_trailing}")
    }
}

fn join_drive_path(dir: &str, name: &str) -> String {
    let clean_name = name.trim_start_matches('/');
    if dir == "/" {
        format!("/{clean_name}")
    } else {
        format!("{dir}/{clean_name}")
    }
}

fn parse_timestamp_ms(raw: &str) -> Option<i64> {
    raw.trim().parse::<i64>().ok()
}

#[cfg(test)]
mod tests {
    use std::sync::Mutex;

    use iris_net::BoxFuture;

    use super::*;

    struct StubFetcher {
        responses: Mutex<HashMap<String, Result<String, IrisError>>>,
    }

    impl StubFetcher {
        fn new(items: Vec<(&str, Result<String, IrisError>)>) -> Self {
            let map = items.into_iter().map(|(k, v)| (k.to_string(), v)).collect();
            Self {
                responses: Mutex::new(map),
            }
        }
    }

    impl HttpFetcher for StubFetcher {
        fn get_text<'a>(
            &'a self,
            url: &'a str,
            _headers: &'a [HeaderEntry],
            _cancel: CancellationToken,
        ) -> BoxFuture<'a, Result<String, IrisError>> {
            let res = self
                .responses
                .lock()
                .expect("lock responses")
                .get(url)
                .cloned()
                .unwrap_or_else(|| Err(IrisError::Network(format!("unexpected url: {url}"))));
            Box::pin(async move { res })
        }
    }

    #[tokio::test]
    async fn alist_lists_directory_and_resolves_media_with_sibling_subtitles() {
        let list_url = "https://alist.example.invalid/api/fs/list?path=%2Fmovies";
        let get_video_url = "https://alist.example.invalid/api/fs/get?path=%2Fmovies%2FDune.mkv";
        let get_sub_zh_url =
            "https://alist.example.invalid/api/fs/get?path=%2Fmovies%2FDune.zh.ass";
        let get_sub_en_url = "https://alist.example.invalid/api/fs/get?path=%2Fmovies%2FDune.srt";

        let list_json = r#"{
            "code": 200,
            "message": "success",
            "data": {
                "content": [
                    {"name": "Extras", "size": 0, "is_dir": true},
                    {"name": "Dune.mkv", "size": 4096, "is_dir": false, "modified": "1700000000000"},
                    {"name": "Dune.zh.ass", "size": 128, "is_dir": false},
                    {"name": "Dune.srt", "size": 64, "is_dir": false},
                    {"name": "OtherMovie.srt", "size": 64, "is_dir": false},
                    {"name": "readme.txt", "size": 32, "is_dir": false}
                ]
            }
        }"#;
        let video_json = r#"{
            "code": 200,
            "message": "success",
            "data": {
                "name": "Dune.mkv",
                "size": 4096,
                "is_dir": false,
                "raw_url": "https://cdn.example.invalid/dune.mkv",
                "header": {"Referer": "https://alist.example.invalid"}
            }
        }"#;
        let sub_zh_json = r#"{
            "code": 200,
            "message": "success",
            "data": {"name": "Dune.zh.ass", "size": 128, "is_dir": false, "raw_url": "https://cdn.example.invalid/dune.zh.ass"}
        }"#;
        let sub_en_json = r#"{
            "code": 200,
            "message": "success",
            "data": {"name": "Dune.srt", "size": 64, "is_dir": false, "raw_url": "https://cdn.example.invalid/dune.srt"}
        }"#;

        let fetcher = Arc::new(StubFetcher::new(vec![
            (list_url, Ok(list_json.to_string())),
            (get_video_url, Ok(video_json.to_string())),
            (get_sub_zh_url, Ok(sub_zh_json.to_string())),
            (get_sub_en_url, Ok(sub_en_json.to_string())),
        ]));

        let client = AlistClient::new(
            "https://alist.example.invalid/",
            Some("alist-token".to_string()),
            fetcher,
        )
        .expect("create alist client");

        let entries = client
            .list_dir("/movies", CancellationToken::new())
            .await
            .expect("list dir");
        assert_eq!(entries.len(), 6);
        assert_eq!(entries[0].kind, DriveEntryKind::Folder);
        assert_eq!(entries[1].kind, DriveEntryKind::Video);
        assert_eq!(entries[1].modified_at_ms, Some(1_700_000_000_000));
        assert_eq!(entries[5].kind, DriveEntryKind::Other);

        let resolved = client
            .resolve_media_with_subtitles("/movies/Dune.mkv", &entries, CancellationToken::new())
            .await
            .expect("resolve media");
        assert_eq!(resolved.file.raw_url, "https://cdn.example.invalid/dune.mkv");
        assert_eq!(resolved.subtitles.len(), 2);
        assert_eq!(resolved.subtitles[0].language.as_deref(), Some("zh"));
        assert_eq!(resolved.subtitles[0].format.as_deref(), Some("ass"));
        assert_eq!(resolved.subtitles[1].language, None);
        assert_eq!(resolved.subtitles[1].format.as_deref(), Some("srt"));
    }

    #[tokio::test]
    async fn alist_distinguishes_auth_permission_empty_and_expired_share_errors() {
        let base = "https://alist.example.invalid/api/fs/list?path=%2F";
        let fetcher = Arc::new(StubFetcher::new(vec![
            (
                &format!("{base}empty"),
                Ok(r#"{"code":200,"message":"success","data":{"content":[]}}"#.to_string()),
            ),
            (
                &format!("{base}expired"),
                Ok(r#"{"code":500,"message":"share link expired","data":null}"#.to_string()),
            ),
            (
                &format!("{base}unauth"),
                Ok(r#"{"code":401,"message":"unauthorized","data":null}"#.to_string()),
            ),
            (
                &format!("{base}denied"),
                Err(IrisError::Network("HTTP 403 for /denied".to_string())),
            ),
        ]));

        let client = AlistClient::new("https://alist.example.invalid", None, fetcher)
            .expect("create client");

        assert_eq!(
            client.list_dir("/empty", CancellationToken::new()).await,
            Err(DriveErrorKind::EmptyDirectory)
        );
        assert_eq!(
            client.list_dir("/expired", CancellationToken::new()).await,
            Err(DriveErrorKind::ShareExpired)
        );
        assert_eq!(
            client.list_dir("/unauth", CancellationToken::new()).await,
            Err(DriveErrorKind::SessionExpired)
        );
        assert_eq!(
            client.list_dir("/denied", CancellationToken::new()).await,
            Err(DriveErrorKind::PermissionDenied)
        );
    }
}
