use crate::IrisCore;
use iris_model::{
    DeliveryMode, HttpRequest, IrisError, MediaFormatHint, PlayRequest, PlaybackScene, ProxyStreamKind,
    ProxyStreamSpec, SourcePlayResult,
};

#[derive(Clone, Copy, PartialEq)]
pub(crate) enum MediaPolicy {
    Standard,
    Sniffed,
}

impl IrisCore {
    pub(crate) async fn register_media(&self, spec: ProxyStreamSpec) -> Result<iris_model::ProxyTaskHandle, IrisError> {
        let options = iris_media_proxy::ProxyStreamOptions {
            request_id: Some(spec.request_id.to_string()),
            refresh_callback: None,
        };
        self.proxy.register_stream_with_options(spec, options).await
    }

    pub(crate) async fn media_request(
        &self,
        id: u64,
        scene: PlaybackScene,
        key: String,
        play: SourcePlayResult,
    ) -> Result<PlayRequest, IrisError> {
        self.media_request_with(id, scene, key, play, MediaPolicy::Standard, |spec| {
            self.register_media(spec)
        })
        .await
    }

    pub(crate) async fn media_request_with<
        F: std::future::Future<Output = Result<iris_model::ProxyTaskHandle, IrisError>>,
    >(
        &self,
        id: u64,
        scene: PlaybackScene,
        key: String,
        play: SourcePlayResult,
        policy: MediaPolicy,
        register: impl FnOnce(ProxyStreamSpec) -> F,
    ) -> Result<PlayRequest, IrisError> {
        let url = HttpRequest::get(&play.url).resolved_url()?;
        let format = play.format.as_deref().or_else(|| {
            play.streams
                .iter()
                .find(|s| s.url == play.url)
                .and_then(|s| s.format.as_deref())
        });
        let format_hint = infer_format_hint(&url, source_format(format));
        let mut request = PlayRequest {
            request_id: id,
            scene,
            target_key: key,
            media_key: None,
            line_key: None,
            episode_key: None,
            delivery: DeliveryMode::Direct,
            engine_uri: url.to_string(),
            engine_headers: play.header,
            format_hint,
            start_position_ms: 0,
            subtitles: Vec::new(),
            proxy_task_id: None,
        };
        if url.scheme() == "http"
            && matches!(url.host_str(), Some("127.0.0.1" | "localhost"))
            && url.path().starts_with("/proxy/stream/")
        {
            if policy == MediaPolicy::Sniffed {
                return Err(IrisError::invalid_input("Proxy handle is not a media source"));
            }
            request.delivery = DeliveryMode::LoopbackProxy;
            request.engine_headers.clear();
            request.proxy_task_id = self.proxy.lookup_loopback_task_id(url.as_str());
            return Ok(request);
        }
        if play.needs_proxy || !request.engine_headers.is_empty() || format_hint == MediaFormatHint::Hls {
            let task = register(ProxyStreamSpec {
                upstream_url: request.engine_uri.clone(),
                headers: request.engine_headers.clone(),
                allowed_domains: match policy {
                    MediaPolicy::Standard => iris_net::headers::redirect_allowed_domains(&url, true),
                    MediaPolicy::Sniffed => Vec::new(),
                },
                kind: if format_hint == MediaFormatHint::Hls {
                    ProxyStreamKind::Hls
                } else {
                    ProxyStreamKind::Direct
                },
                format_hint,
                ttl_ms: 0,
                request_id: id,
            })
            .await;
            return registered(request, task, policy);
        }
        Ok(request)
    }
}

fn registered(
    mut request: PlayRequest,
    task: Result<iris_model::ProxyTaskHandle, IrisError>,
    policy: MediaPolicy,
) -> Result<PlayRequest, IrisError> {
    match task {
        Ok(task) => {
            request.engine_headers.clear();
            request.engine_uri = task.engine_uri;
            request.proxy_task_id = Some(task.task_id);
            request.delivery = DeliveryMode::LoopbackProxy;
        }
        Err(error) if policy == MediaPolicy::Sniffed => return Err(error),
        Err(error) if request.engine_uri.starts_with("http://") || request.engine_uri.starts_with("https://") => {
            eprintln!(
                "WARN media proxy registration failed req={} code={:?}, using direct playback",
                request.request_id,
                error.code
            );
        }
        Err(error) => return Err(error),
    }
    Ok(request)
}

pub(crate) fn source_format(format: Option<&str>) -> MediaFormatHint {
    match format.unwrap_or_default().trim().to_ascii_lowercase().as_str() {
        "hls" | "m3u8" | "application/vnd.apple.mpegurl" | "application/x-mpegurl" => MediaFormatHint::Hls,
        "dash" | "mpd" | "application/dash+xml" => MediaFormatHint::Dash,
        "mp4" | "video/mp4" => MediaFormatHint::Mp4,
        "flv" | "video/x-flv" => MediaFormatHint::Flv,
        "ts" | "mpegts" | "video/mp2t" => MediaFormatHint::MpegTs,
        "mkv" | "video/x-matroska" => MediaFormatHint::Mkv,
        "y4m" => MediaFormatHint::Y4m,
        s if s == "audio" || s.starts_with("audio/") => MediaFormatHint::Audio,
        _ => MediaFormatHint::Auto,
    }
}

fn infer_format_hint(url: &url::Url, hint: MediaFormatHint) -> MediaFormatHint {
    if hint != MediaFormatHint::Auto {
        return hint;
    }
    let path = url.path().to_ascii_lowercase();
    let mut streaming = path.trim_end_matches('/').ends_with("/api/streaming");
    if path.contains(".m3u8") {
        return MediaFormatHint::Hls;
    }
    for (key, value) in url.query_pairs() {
        let value = value.to_ascii_lowercase();
        if value.contains(".m3u8") {
            return MediaFormatHint::Hls;
        }
        if key.eq_ignore_ascii_case("type") || key.eq_ignore_ascii_case("format") {
            if value.starts_with("m3u8") || value == "hls" {
                return MediaFormatHint::Hls;
            }
            if !value.is_empty() {
                streaming = false;
            }
        }
    }
    if streaming {
        return MediaFormatHint::Hls;
    }
    [
        (".mpd", MediaFormatHint::Dash),
        (".flv", MediaFormatHint::Flv),
        (".mp4", MediaFormatHint::Mp4),
        (".mkv", MediaFormatHint::Mkv),
        (".ts", MediaFormatHint::MpegTs),
    ]
    .into_iter()
    .find_map(|(extension, format)| path.contains(extension).then_some(format))
    .unwrap_or(hint)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn auto_hls_with_headers_keeps_its_format_behind_the_proxy() {
        let cache = tempfile::tempdir().unwrap();
        let core = IrisCore::open_preview(cache.path().into()).unwrap();
        use MediaFormatHint::{Auto, Hls, Mp4};
        for (path, format, expected) in [
            ("stream.M3U8?key=fixture", Auto, Hls),
            ("stream?type=M3U8_AUTO_4K", Auto, Hls),
            ("stream?format=m3u8", Auto, Hls),
            ("api/streaming?path=movie.mp4", Auto, Hls),
            ("opaque", Hls, Hls),
            ("movie.mp4", Auto, Mp4),
            ("api/streaming?format=mp4", Auto, Auto),
            ("download?subtype=m3u8", Auto, Auto),
        ] {
            let play = SourcePlayResult {
                parse: 0,
                url: format!("https://media.example.invalid/{path}"),
                needs_proxy: false,
                format: Some(format!("{format:?}")),
                header: [("Referer".into(), "https://media.example.invalid/".into())].into(),
                streams: Vec::new(),
            };
            let request = core
                .media_request(1, PlaybackScene::Vod, "sample".into(), play)
                .await
                .unwrap();
            assert_eq!(request.delivery, DeliveryMode::LoopbackProxy);
            assert_eq!(request.format_hint, expected, "{path}");
        }
    }

    #[test]
    fn proxy_task_digest_matches_android_history_proxy_test() {
        assert_eq!(iris_model::proxy_task_alias("abc"), "ba7816bf8f01");
    }

    #[tokio::test]
    async fn registered_loopback_uri_keeps_proxy_task_ownership() {
        let cache = tempfile::tempdir().unwrap();
        let core = IrisCore::open_preview(cache.path().into()).unwrap();
        let task = core
            .proxy
            .register_stream(ProxyStreamSpec {
                upstream_url: "https://media.example.invalid/video.mp4".into(),
                headers: Default::default(),
                allowed_domains: Vec::new(),
                kind: ProxyStreamKind::Direct,
                format_hint: MediaFormatHint::Mp4,
                ttl_ms: 0,
                request_id: 1,
            })
            .await
            .unwrap();
        let play = SourcePlayResult {
            parse: 0,
            url: task.engine_uri,
            format: Some("mp4".into()),
            needs_proxy: false,
            header: Default::default(),
            streams: Vec::new(),
        };
        let request = core
            .media_request(1, PlaybackScene::Vod, "sample".into(), play)
            .await
            .unwrap();
        assert_eq!(request.delivery, DeliveryMode::LoopbackProxy);
        assert_eq!(request.proxy_task_id, Some(task.task_id));
    }

    #[tokio::test]
    async fn forced_proxy_and_failed_registration_preserve_direct_request() {
        let dir = tempfile::tempdir().unwrap();
        let core = IrisCore::open_preview(dir.path().into()).unwrap();
        let mut play: SourcePlayResult = serde_json::from_value(serde_json::json!({
            "url":"https://test.invalid/opaque", "needsProxy":true,
            "streams":[{"url":"https://test.invalid/opaque","label":"hd","quality":"hd","format":"mpd"}]
        }))
        .unwrap();
        let proxied = core
            .media_request(1, PlaybackScene::Vod, "sample".into(), play.clone())
            .await
            .unwrap();
        assert_eq!(proxied.delivery, DeliveryMode::LoopbackProxy);
        assert_eq!(proxied.format_hint, MediaFormatHint::Dash);
        play.header = [
            ("X-MiXeD".to_owned(), "abc".to_owned()),
            ("Referer".into(), "value".into()),
        ]
        .into();
        let original = play.header.clone();
        let result = core
            .media_request_with(2, PlaybackScene::Vod, "sample".into(), play.clone(), MediaPolicy::Standard, |spec| {
                assert_eq!(spec.headers, original);
                std::future::ready(Err(IrisError::invalid_input("test")))
            })
            .await
            .unwrap();
        assert_eq!(result.delivery, DeliveryMode::Direct);
        assert_eq!(result.engine_uri, play.url);
        assert_eq!(result.engine_headers, original);
    }
}
