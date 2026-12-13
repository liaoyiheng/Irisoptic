use std::collections::HashSet;

use iris_model::CatalogTrailer;
use serde::Deserialize;

use super::{TmdbConfig, image};

#[derive(Deserialize)]
pub(super) struct RawImageSet {
    #[serde(default)]
    backdrops: Vec<RawImage>,
    #[serde(default)]
    profiles: Vec<RawImage>,
}

#[derive(Deserialize)]
struct RawImage {
    file_path: Option<String>,
}

impl RawImageSet {
    pub(super) fn urls(self, config: &TmdbConfig) -> Vec<String> {
        let mut seen = HashSet::new();
        self.backdrops
            .into_iter()
            .map(|raw| ("w1280", raw))
            .chain(self.profiles.into_iter().map(|raw| ("h632", raw)))
            .filter_map(|(size, raw)| image(config, size, raw.file_path.as_deref()?))
            .filter(|url| seen.insert(url.clone()))
            .take(24)
            .collect()
    }
}

#[derive(Deserialize)]
pub(super) struct RawVideos {
    #[serde(default)]
    results: Vec<RawVideo>,
}

#[derive(Deserialize)]
struct RawVideo {
    id: Option<String>,
    name: Option<String>,
    site: Option<String>,
    key: Option<String>,
    #[serde(rename = "type")]
    kind: Option<String>,
}

impl RawVideos {
    pub(super) fn trailers(mut self) -> Vec<CatalogTrailer> {
        self.results
            .sort_by_key(|video| match video.kind.as_deref() {
                Some("Trailer") => 0,
                Some("Teaser") => 1,
                _ => 2,
            });
        let mut seen = HashSet::new();
        self.results
            .into_iter()
            .filter_map(RawVideo::trailer)
            .filter(|video| seen.insert(video.url.clone()))
            .take(12)
            .collect()
    }
}

impl RawVideo {
    fn trailer(self) -> Option<CatalogTrailer> {
        let key = self.key?;
        if key.is_empty()
            || !key
                .bytes()
                .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'_' | b'-'))
        {
            return None;
        }
        let site = self.site?;
        let base = match site.as_str() {
            "YouTube" => "https://www.youtube.com/watch?v=",
            "Vimeo" => "https://vimeo.com/",
            _ => return None,
        };
        Some(CatalogTrailer {
            url: format!("{base}{key}"),
            id: self.id?,
            name: self.name?,
            site,
            key,
            kind: self.kind,
        })
    }
}
