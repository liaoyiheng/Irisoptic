use std::collections::HashMap;

use iris_model::{
    ErrorCode, MediaFormatHint, ProxyRegistryPort, ProxyStreamKind, ProxyTaskHandle,
    SourcePlayResult,
};

use super::{ProxyOptions, RpcContext};

type BridgeError = (ErrorCode, &'static str);

pub(super) async fn proxy_play(
    play: &mut SourcePlayResult,
    proxy: Option<&dyn ProxyRegistryPort>,
    rpc: &RpcContext,
) -> Result<(), BridgeError> {
    if play.parse == 1 || (!play.needs_proxy && play.header.is_empty()) {
        return Ok(());
    }
    let proxy = proxy.ok_or((
        ErrorCode::PanPermissionDenied,
        "网盘媒体需要宿主转接，代理不可用",
    ))?;
    let mut tasks = HashMap::<String, ProxyTaskHandle>::new();
    let tracks = std::iter::once((&mut play.url, play.format.as_deref()))
        .chain(play.streams.iter_mut().map(|s| (&mut s.url, s.format.as_deref())));
    for (url, format) in tracks {
        if let Some(task) = tasks.get(url) {
            *url = task.engine_uri.clone();
            continue;
        }
        let options = ProxyOptions {
            url: url.clone(),
            headers: Some(play.header.clone()),
            ttl_seconds: None,
            preserve_headers_on_redirect: Some(true),
        };
        match register(proxy, rpc, options, format).await {
            Ok(task) => {
                let upstream = std::mem::replace(url, task.engine_uri.clone());
                tasks.insert(upstream, task);
            }
            Err(error) => {
                for task in tasks.into_values() {
                    if let Err(e) = proxy.release_stream(&task.task_id).await {
                        tracing::warn!(code = e.as_wire_code(), "网盘转接任务释放失败");
                    }
                }
                return Err(error);
            }
        }
    }
    play.header.clear();
    play.needs_proxy = false;
    for stream in &mut play.streams { stream.needs_header = false; }
    Ok(())
}

async fn register(
    proxy: &dyn ProxyRegistryPort,
    rpc: &RpcContext,
    options: ProxyOptions,
    format: Option<&str>,
) -> Result<ProxyTaskHandle, BridgeError> {
    let mut spec = options
        .spec()
        .ok_or((ErrorCode::InvalidInput, "网盘媒体地址无效"))?;
    spec.kind = ProxyStreamKind::Pan;
    spec.format_hint = match format.unwrap_or_default().trim().to_ascii_lowercase().as_str() {
        "application/dash+xml" | "dash" | "mpd" => MediaFormatHint::Dash,
        "m3u8" | "hls" | "application/vnd.apple.mpegurl" | "application/x-mpegurl" => MediaFormatHint::Hls,
        "mp4" | "video/mp4" => MediaFormatHint::Mp4,
        "flv" | "video/x-flv" => MediaFormatHint::Flv,
        "ts" | "mpegts" | "video/mp2t" => MediaFormatHint::MpegTs,
        "mkv" | "video/x-matroska" => MediaFormatHint::Mkv,
        "y4m" => MediaFormatHint::Y4m,
        s if s == "audio" || s.starts_with("audio/") => MediaFormatHint::Audio,
        _ => spec.format_hint,
    };
    tokio::select! {
        biased;
        _ = rpc.cancel.cancelled() => Err((ErrorCode::Cancelled, "网盘转接已取消")),
        _ = tokio::time::sleep_until(rpc.deadline.into()) => Err((ErrorCode::Timeout, "网盘转接超时")),
        result = proxy.register_stream(spec) => result.map_err(|e| (e.code, "网盘媒体转接失败")),
    }
}

/// Keep the readable part of provider errors, dropping URL and credential tails.
pub(crate) fn safe_message(message: &str) -> &str {
    let message = message.trim();
    if message.is_empty() {
        return "网盘解析失败";
    }
    let lower = message.to_ascii_lowercase();
    let markers = [
        "://",
        "=",
        "bearer ",
        "cookie:",
        "authorization:",
        "token:",
        "password:",
        "\"cookie\"",
        "\"authorization\"",
        "\"token\"",
        "\"password\"",
        "\n",
        "\r",
    ];
    let Some(index) = markers.iter().filter_map(|marker| lower.find(marker)).min() else {
        return message;
    };
    let prefix = message[..index]
        .rsplit_once(|c: char| c.is_whitespace() || "，。；：,;({".contains(c))
        .map_or("", |(text, _)| text.trim());
    if prefix.is_empty() {
        "[已隐藏敏感内容]"
    } else {
        prefix
    }
}
