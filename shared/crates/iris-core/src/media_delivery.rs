use crate::IrisCore;
use iris_model::{
    DeliveryMode, HttpRequest, IrisError, MediaFormatHint, PlayRequest, PlaybackScene,
    ProxyStreamKind, ProxyStreamSpec, SourcePlayResult,
};

impl IrisCore {
    pub(crate) async fn media_request(
        &self,
        id: u64,
        scene: PlaybackScene,
        key: String,
        play: SourcePlayResult,
    ) -> Result<PlayRequest, IrisError> {
        let url = HttpRequest::get(&play.url).resolved_url()?;
        let format_hint = infer_format_hint(&url, play.format);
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
            request.delivery = DeliveryMode::LoopbackProxy;
            request.engine_headers.clear();
            request.proxy_task_id = self.proxy.lookup_loopback_task_id(url.as_str());
            return Ok(request);
        }
        if !request.engine_headers.is_empty() || format_hint == MediaFormatHint::Hls {
            let task = self
                .proxy
                .register_stream(ProxyStreamSpec {
                    upstream_url: request.engine_uri,
                    headers: std::mem::take(&mut request.engine_headers),
                    allowed_domains: iris_net::headers::redirect_allowed_domains(&url, true),
                    kind: if format_hint == MediaFormatHint::Hls {
                        ProxyStreamKind::Hls
                    } else {
                        ProxyStreamKind::Direct
                    },
                    format_hint,
                    ttl_ms: 0,
                    request_id: id,
                })
                .await?;
            request.engine_uri = task.engine_uri;
            request.proxy_task_id = Some(task.task_id);
            request.delivery = DeliveryMode::LoopbackProxy;
        }
        Ok(request)
    }
}

fn infer_format_hint(url: &url::Url, hint: MediaFormatHint) -> MediaFormatHint {
    if hint != MediaFormatHint::Auto {
        return hint;
    }
    let path = url.path().to_ascii_lowercase();
    let query = url.query().unwrap_or_default().to_ascii_lowercase();
    if path.contains(".m3u8")
        || [".m3u8", "format=m3u8", "type=m3u8"]
            .iter()
            .any(|part| query.contains(part))
    {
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
        let core = IrisCore::open_preview(std::env::temp_dir()).unwrap();
        let play = SourcePlayResult {
            parse: 0,
            url: "https://media.example.invalid/stream.M3U8?key=fixture".into(),
            format: MediaFormatHint::Auto,
            header: [("Referer".into(), "https://media.example.invalid/".into())].into(),
            streams: Vec::new(),
        };
        let request = core
            .media_request(1, PlaybackScene::Vod, "sample".into(), play)
            .await
            .unwrap();
        assert_eq!(request.delivery, DeliveryMode::LoopbackProxy);
        assert_eq!(request.format_hint, MediaFormatHint::Hls);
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
            format: MediaFormatHint::Mp4,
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
}
