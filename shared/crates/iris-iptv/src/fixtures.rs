use iris_model::{ErrorCode, IptvSourceConfig, IptvSourceSnapshot, IrisError};

use crate::parse_playlist;

pub struct PreviewSource {
    pub config: IptvSourceConfig,
    pub snapshot: IptvSourceSnapshot,
    pub refresh_error: Option<IrisError>,
    pub epg_available: bool,
}

pub fn preview_sources() -> Vec<PreviewSource> {
    let inputs = [
        (
            "metro",
            "Metro TV",
            "demo",
            include_str!("../../../../docs/rebuild/fixtures/sample_iptv.m3u"),
            false,
        ),
        (
            "regional",
            "Regional TV",
            "regional",
            include_str!("../../../../docs/rebuild/fixtures/sample_tvbox_lives.txt"),
            true,
        ),
    ];
    inputs
        .into_iter()
        .map(|(id, name, path, playlist, failed)| {
            let parsed = parse_playlist(playlist, id).expect("valid IPTV preview fixture");
            PreviewSource {
                config: IptvSourceConfig {
                    source_id: id.into(),
                    name: name.into(),
                    playlist_url: format!("https://example.invalid/{path}"),
                    epg_url: None,
                    epg_offset_hours: 0,
                    enabled: true,
                    updated_at_ms: 1,
                },
                snapshot: IptvSourceSnapshot {
                    source_id: id.into(),
                    revision: 1,
                    fetched_at_ms: 1,
                    etag: None,
                    channels: parsed.channels,
                    epg_urls: parsed.epg_urls,
                },
                refresh_error: failed.then(|| {
                    IrisError::new(ErrorCode::SiteUnavailable, "IPTV HTTP 503").retryable(true)
                }),
                epg_available: false,
            }
        })
        .collect()
}
