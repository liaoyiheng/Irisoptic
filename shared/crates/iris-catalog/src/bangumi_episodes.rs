use std::collections::HashSet;

use iris_model::{CatalogEpisode, ErrorCode, HttpRequest, IrisError};
use serde::Deserialize;
use tokio::task::JoinSet;

use super::{BangumiClient, RequestVersion};
use crate::http;

const PAGE_LIMIT: usize = 100;
const MAX_PAGES: usize = 20;
const CONCURRENT_PAGES: usize = 4;

#[derive(Deserialize)]
struct EpisodePage {
    total: Option<usize>,
    offset: Option<usize>,
    data: Vec<RawEpisode>,
}

#[derive(Deserialize)]
struct RawEpisode {
    id: Option<u64>,
    sort: Option<f64>,
    ep: Option<f64>,
    #[serde(rename = "type")]
    ep_type: Option<u8>,
    name: Option<String>,
    name_cn: Option<String>,
    #[serde(alias = "air_date")]
    airdate: Option<String>,
    duration: Option<String>,
}

impl RawEpisode {
    fn into_episode(self) -> Option<CatalogEpisode> {
        let id = self.id.filter(|&id| id != 0)?;
        let ep_type = self.ep_type.filter(|&kind| kind <= 3)?;
        Some(CatalogEpisode {
            id: id.to_string(),
            sort: self.sort?,
            ep: self.ep,
            ep_type,
            name: self.name.unwrap_or_default(),
            name_cn: self.name_cn,
            air_date: self.airdate,
            duration: self.duration,
        })
    }
}

impl BangumiClient {
    pub(super) async fn episodes(
        &self,
        version: &RequestVersion,
        id: &str,
    ) -> Result<Vec<CatalogEpisode>, IrisError> {
        let first = episode_page(version, id, 0).await?;
        let page_size = first.data.len();
        let total = first.total.unwrap_or(page_size);
        let mut pages = vec![(0, first.data)];
        if page_size > 0 && total > page_size {
            let offsets: Vec<_> = (page_size..total)
                .step_by(page_size)
                .take(MAX_PAGES - 1)
                .collect();
            for batch in offsets.chunks(CONCURRENT_PAGES) {
                let mut requests = JoinSet::new();
                for &offset in batch {
                    let version = version.clone();
                    let id = id.to_owned();
                    requests.spawn(async move {
                        let page = episode_page(&version, &id, offset).await?;
                        Ok::<_, IrisError>((offset, page.data))
                    });
                }
                while let Some(result) = requests.join_next().await {
                    pages.push(result.map_err(|_| {
                        IrisError::new(ErrorCode::Internal, "Bangumi episode request task failed")
                    })??);
                }
            }
        }
        pages.sort_unstable_by_key(|(offset, _)| *offset);
        let mut seen = HashSet::new();
        let mut episodes: Vec<_> = pages
            .into_iter()
            .flat_map(|(_, data)| data)
            .filter_map(RawEpisode::into_episode)
            .filter(|episode| seen.insert(episode.id.clone()))
            .collect();
        episodes.sort_by(|a, b| a.ep_type.cmp(&b.ep_type).then(a.sort.total_cmp(&b.sort)));
        Ok(episodes)
    }
}

async fn episode_page(
    version: &RequestVersion,
    id: &str,
    offset: usize,
) -> Result<EpisodePage, IrisError> {
    let mut request = HttpRequest::get(format!("{}/v0/episodes", version.config.api_base));
    request.query = vec![
        ("subject_id".into(), id.into()),
        ("limit".into(), PAGE_LIMIT.to_string()),
    ];
    // The first page uses Bangumi's default offset of zero.
    if offset != 0 {
        request.query.push(("offset".into(), offset.to_string()));
    }
    let page: EpisodePage = version.request(request).await?;
    if page.offset.unwrap_or(0) != offset {
        return Err(http::protocol(
            "Bangumi returned an unexpected episode offset",
        ));
    }
    if page.data.is_empty() && page.total.is_some_and(|total| offset < total) {
        return Err(http::protocol(
            "Bangumi returned a non-advancing episode cursor",
        ));
    }
    Ok(page)
}
