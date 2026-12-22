use std::collections::HashSet;

use iris_model::CatalogTrailer;
use serde::{Deserialize, Serialize};

use super::{TmdbConfig, image};

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TmdbImage {
    pub url: String,
    pub file_path: String,
    pub iso_639_1: Option<String>,
    pub width: Option<u32>,
    pub height: Option<u32>,
    pub aspect_ratio: Option<f64>,
    pub vote_average: Option<f64>,
    pub vote_count: Option<u32>,
}

#[derive(Debug, Default, Clone, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct TmdbImages {
    pub backdrops: Vec<TmdbImage>,
    pub posters: Vec<TmdbImage>,
    pub logos: Vec<TmdbImage>,
    pub profiles: Vec<TmdbImage>,
}

#[derive(Default, Deserialize)]
#[serde(default)]
pub(crate) struct RawImageSet {
    backdrops: Vec<RawImage>,
    posters: Vec<RawImage>,
    logos: Vec<RawImage>,
    profiles: Vec<RawImage>,
}

#[derive(Deserialize)]
struct RawImage {
    file_path: Option<String>,
    iso_639_1: Option<String>,
    width: Option<u32>,
    height: Option<u32>,
    aspect_ratio: Option<f64>,
    vote_average: Option<f64>,
    vote_count: Option<u32>,
}

impl RawImageSet {
    pub(crate) fn parse(self, config: &TmdbConfig) -> TmdbImages {
        let group = |images: Vec<RawImage>, size: &str| {
            let mut seen = HashSet::new();
            images
                .into_iter()
                .filter_map(|raw| {
                    let file_path = raw.file_path?;
                    let url = image(config, size, &file_path)?;
                    seen.insert(url.clone()).then_some(TmdbImage {
                        url,
                        file_path,
                        iso_639_1: raw.iso_639_1,
                        width: raw.width,
                        height: raw.height,
                        aspect_ratio: raw.aspect_ratio,
                        vote_average: raw.vote_average,
                        vote_count: raw.vote_count,
                    })
                })
                .collect()
        };
        TmdbImages {
            backdrops: group(self.backdrops, "w1280"),
            posters: group(self.posters, "w780"),
            logos: group(self.logos, "original"),
            profiles: group(self.profiles, "h632"),
        }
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
