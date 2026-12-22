use crate::{IrisCore, unknown_method, vod::cancelled};
use iris_model::{
    CancellationToken, ErrorCode, HttpMethod, HttpRequest, IrisError, SourcePlayResult,
    TorrentStreamSource,
};
use iris_store::IrisStore;
use iris_torrent::{
    DEFAULT_CACHE_LIMIT_BYTES, TorrentEngine, is_torrent_source, sweep_stale_cache,
};
use serde_json::{Value, json};
use std::{path::PathBuf, sync::Arc, time::Duration};
use tokio::sync::watch;

pub(crate) const LIMIT_KEY: &str = "torrentCacheLimitBytes";
const INVALID_LIMIT: &str = "Invalid torrent cache limit";
const GIB: u64 = 1 << 30;

pub(crate) fn wire_code(error: &IrisError) -> &'static str {
    if error.code == ErrorCode::InvalidInput && error.message == INVALID_LIMIT {
        "INVALID_ARGUMENT"
    } else {
        error.as_wire_code()
    }
}

pub(crate) fn user_message(raw: &str) -> Option<&'static str> {
    Some(match raw {
        INVALID_LIMIT => "磁力缓存上限仅支持 1、2 或 4 GiB",
        "Torrent exceeds 8 MiB" => "种子文件超过 8 MiB，无法播放",
        "Invalid torrent file" => "所选视频文件不存在，请重新选择",
        "No playable video" => "种子中未找到可播视频文件",
        "Invalid magnet" | "BTv1 info hash required" => "磁力链接无效或不支持，请更换链接",
        "Cannot resolve torrent metadata" => "无法解析种子信息，请更换片源",
        "Torrent metadata timeout" => "获取种子信息超时，请重试",
        _ => return None,
    })
}

fn valid_limit(bytes: &u64) -> bool {
    [GIB, 2 * GIB, 4 * GIB].contains(bytes)
}

pub(crate) struct TorrentServices {
    pub(crate) engine: Arc<TorrentEngine>,
    swept: watch::Receiver<bool>,
    settings: tokio::sync::Mutex<()>,
}

impl TorrentServices {
    pub(crate) fn new(store: &IrisStore, cache_dir: PathBuf) -> Result<Self, IrisError> {
        // Both engine and sweep append "torrent" to the application's cache directory.
        let limit = store
            .get_setting(LIMIT_KEY)?
            .and_then(|v| v.parse().ok())
            .filter(valid_limit)
            .unwrap_or(DEFAULT_CACHE_LIMIT_BYTES);
        let engine = TorrentEngine::configured(
            cache_dir.clone(),
            limit,
            iris_media_proxy::StreamProxyServer::is_torrent_probe,
            cfg!(test),
        );
        let (done, swept) = watch::channel(false);
        let sweep = async move {
            sweep_stale_cache(&cache_dir).await;
            done.send_replace(true);
        };
        if let Ok(handle) = tokio::runtime::Handle::try_current() {
            handle.spawn(sweep);
        } else {
            std::thread::Builder::new()
                .spawn(move || {
                    if let Ok(runtime) = tokio::runtime::Builder::new_current_thread().build() {
                        runtime.block_on(sweep);
                    }
                })
                .map_err(|_| sweep_error())?;
        }
        Ok(Self {
            engine,
            swept,
            settings: Default::default(),
        })
    }

    async fn ready(&self) -> Result<(), IrisError> {
        let mut swept = self.swept.clone();
        swept
            .wait_for(|done| *done)
            .await
            .map_err(|_| sweep_error())?;
        Ok(())
    }

    async fn set_limit(&self, store: &IrisStore, params: &Value) -> Result<(), IrisError> {
        let limit = params["limitBytes"]
            .as_u64()
            .filter(valid_limit)
            .ok_or_else(|| IrisError::invalid_input(INVALID_LIMIT))?;
        let _guard = self.settings.lock().await;
        let previous = self.engine.cache_limit_bytes();
        self.engine.set_cache_limit_bytes(limit).await?;
        if let Err(error) = store.set_setting(LIMIT_KEY, &limit.to_string()) {
            self.engine.set_cache_limit_bytes(previous).await?;
            return Err(error);
        }
        Ok(())
    }
}

fn sweep_error() -> IrisError {
    IrisError::new(ErrorCode::Storage, "Torrent cache unavailable")
}

pub(crate) struct Telemetry(tokio::task::JoinHandle<()>);

impl Drop for Telemetry {
    fn drop(&mut self) {
        self.0.abort();
    }
}

pub(crate) fn loopback_play(url: String, mime: &str) -> SourcePlayResult {
    SourcePlayResult {
        url,
        parse: 0,
        format: Some(mime.to_owned()),
        needs_proxy: true,
        streams: Vec::new(),
        header: Default::default(),
    }
}

pub(crate) enum Selection {
    Choices(Value),
    Stream { stream: TorrentStreamSource, file_id: String, file_name: String },
}

impl IrisCore {
    pub(crate) async fn torrent_call(
        &self,
        method: &str,
        params: &Value,
    ) -> Result<Value, IrisError> {
        self.torrent.ready().await?;
        let engine = &self.torrent.engine;
        match method {
            "torrent.get_cache_status" => {}
            "torrent.set_cache_limit" => self.torrent.set_limit(&self.store, params).await?,
            "torrent.clear_cache" => {
                let bytes = self.clear_torrent().await?;
                return Ok(json!({"clearedBytes":bytes,"usageBytes":0}));
            }
            _ => return Err(unknown_method()),
        }
        Ok(json!({"usageBytes":engine.cache_usage_bytes().await,
            "limitBytes":engine.cache_limit_bytes(),"active":engine.is_active()}))
    }

    pub(crate) fn telemetry(&self, id: u64) -> Telemetry {
        let mut updates = self.torrent.engine.subscribe();
        let events = self.events.clone();
        // Engine publishes transitions and 500 ms samples, including metadata fetches.
        Telemetry(tokio::spawn(async move {
            while updates.changed().await.is_ok() {
                let Some(stats) = updates.borrow_and_update().clone() else {
                    continue;
                };
                if stats.request_id != Some(id) || stats.task_id.starts_with("torrent:pending-") {
                    continue;
                }
                let mut event = json!(stats);
                event["kind"] = json!("torrent_stats");
                let _ = events.send(event.to_string());
            }
        }))
    }

    pub(crate) async fn torrent_selection(
        &self,
        input: &str,
        file_id: Option<&str>,
        from_history: bool,
        id: u64,
        cancel: CancellationToken,
    ) -> Result<Selection, IrisError> {
        tokio::select! {
            _ = cancel.cancelled() => return Err(cancelled()),
            result = self.torrent.ready() => result?,
        }
        let engine = &self.torrent.engine;
        let files = engine
            .resolve_files(input, Some(id), cancel.clone())
            .await?;
        if (file_id.is_none() && files.len() > 1)
            || (from_history && file_id.is_some_and(|id| !files.iter().any(|f| f.file_id == id)))
        {
            let files: Vec<_> = files.iter().map(|file| json!({
                "fileId":file.file_id, "name":file.relative_path, "sizeBytes":file.size_bytes
            })).collect();
            return Ok(Selection::Choices(
                json!({"outcome":"fileChoices","files":files,"nextCursor":null}),
            ));
        }
        let file = files
            .iter()
            .find(|f| file_id.is_none_or(|id| f.file_id == id))
            .ok_or_else(|| IrisError::invalid_input("Invalid torrent file"))?;
        let stream = engine
            .open_stream(input, file.file_index, Some(id), cancel)
            .await?;
        Ok(Selection::Stream {
            stream,
            file_id: file.file_id.clone(),
            file_name: file.relative_path.clone(),
        })
    }

    pub(crate) async fn torrent_input(
        &self,
        play: &SourcePlayResult,
        cancel: &CancellationToken,
    ) -> Option<String> {
        if let Some(input) = explicit_input(&play.url, play.format.as_deref()) {
            return Some(input);
        }
        let mut req = HttpRequest::new(HttpMethod::Head, &play.url);
        let url = req.resolved_url().ok()?;
        if play.parse != 0
            || self.preview.is_some()
            || url.path().starts_with("/proxy/stream/")
            || known_media(url.path(), play.format.as_deref())
        {
            return None;
        }
        req.timeout = Some(Duration::from_secs(2));
        req.max_body_bytes = Some(1);
        req.cancel = cancel.clone();
        req.headers = play.header.clone();
        let mut res = self.http.send(req.clone()).await.ok()?;
        if matches!(res.status, 405 | 501) || !res.headers.contains_key("content-type") {
            req.method = HttpMethod::Get;
            req.headers.insert("Range".into(), "bytes=0-0".into());
            res = self.http.send(req).await.ok()?;
        }
        if !(200..300).contains(&res.status) {
            return None;
        }
        let mime = res.headers.get("content-type")?.to_str().ok()?;
        explicit_input(&play.url, Some(mime))
    }
}

pub(crate) fn explicit_input(input: &str, mime: Option<&str>) -> Option<String> {
    let input = input.trim();
    if input
        .get(..8)
        .is_some_and(|s| s.eq_ignore_ascii_case("magnet:?"))
    {
        return Some(format!("magnet:?{}", &input[8..]));
    }
    is_torrent_source(input, mime).then(|| input.to_owned())
}

fn known_media(path: &str, format: Option<&str>) -> bool {
    let extensions = [
        "mp4", "mkv", "m3u8", "flv", "ts", "mpd", "webm", "mov", "avi", "m4v", "hls", "dash",
    ];
    [path.rsplit_once('.').map(|(_, ext)| ext), format]
        .into_iter()
        .flatten()
        .any(|s| extensions.iter().any(|ext| ext.eq_ignore_ascii_case(s)))
}

#[cfg(test)]
#[path = "torrent_tests.rs"]
mod tests;
