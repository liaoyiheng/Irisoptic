use std::{collections::HashSet, sync::atomic::Ordering};

use iris_model::{
    CatalogEpisode, CatalogKey, CatalogKind, ErrorCode, HttpMethod, HttpRequest, IrisError,
};
use serde::{Deserialize, de::DeserializeOwned};
use serde_json::json;
use tokio::task::JoinSet;
use url::Url;

use super::parse::{RawEntity, RawPage, RawSubject, SubjectRelations, page_request};
use super::{BangumiClient, BangumiDetail, BangumiPage, BrowseFilter, RequestVersion};
use crate::http;

const SUPPORTED: u8 = 1;
const UNSUPPORTED: u8 = 2;
const EPISODE_PAGE_LIMIT: usize = 100;

impl RequestVersion {
    async fn bundle<T: DeserializeOwned>(
        &self,
        mut request: HttpRequest,
    ) -> Result<Option<T>, IrisError> {
        http::check_cancel(&self.cancel)?;
        if self.bundle_support.load(Ordering::Relaxed) == UNSUPPORTED
            || Url::parse(&self.config.api_base).ok().and_then(|url| {
                url.host_str()
                    .map(|host| host.eq_ignore_ascii_case("api.bgm.tv"))
            }) == Some(true)
        {
            return Ok(None);
        }
        self.prepare_request(&mut request)?;
        request.cancel = self.cancel.clone();
        let result = tokio::select! {
            biased;
            _ = self.cancel.cancelled() => return Err(http::cancelled()),
            result = self.http.send(request) => result,
        };
        http::check_cancel(&self.cancel)?;
        let payload = match result {
            Err(error) if error.code == ErrorCode::Protocol => None,
            Err(error) => {
                return Err(IrisError::new(error.code, "Bangumi bundle request failed")
                    .retryable(error.retryable));
            }
            Ok(response) => {
                let has_bundle = response
                    .headers
                    .get("x-iris-bundle")
                    .is_some_and(|header| header == "1");
                match (response.status, has_bundle) {
                    (200, true) => serde_json::from_slice(&response.body).ok(),
                    (200 | 404 | 405 | 501, false) => None,
                    (status, _) => {
                        if status == 404 && has_bundle {
                            let _ = self.bundle_support.compare_exchange(
                                0,
                                SUPPORTED,
                                Ordering::Relaxed,
                                Ordering::Relaxed,
                            );
                        }
                        let code = if status == 429 {
                            ErrorCode::RateLimited
                        } else {
                            ErrorCode::UpstreamRejected
                        };
                        let mut error =
                            IrisError::new(code, format!("Bangumi bundle HTTP {status}"))
                                .retryable(matches!(status, 429 | 500..=599));
                        error.details = Some(json!({"status": status}));
                        return Err(error);
                    }
                }
            }
        };
        if payload.is_some() {
            let _ = self.bundle_support.compare_exchange(
                0,
                SUPPORTED,
                Ordering::Relaxed,
                Ordering::Relaxed,
            );
        } else {
            self.bundle_support.store(UNSUPPORTED, Ordering::Relaxed);
        }
        Ok(payload)
    }

    pub(super) async fn fetch_browse(
        &self,
        filter: &BrowseFilter,
        offset: u32,
        limit: u32,
    ) -> Result<BangumiPage, IrisError> {
        let mut request = page_request(
            &self.config,
            HttpMethod::Get,
            "/iris/subjects",
            offset,
            limit,
        );
        request.query.push(("type".into(), "2".into()));
        for (key, value) in [
            ("tag", filter.tag.clone()),
            ("year", filter.year.map(|year| year.to_string())),
            ("sort", filter.sort.clone()),
            ("month", filter.browse_month()),
        ] {
            if let Some(value) = value {
                request.query.push((key.into(), value));
            }
        }
        let payload: RawPage = match self.bundle(request.clone()).await? {
            Some(payload) => payload,
            None => {
                request.url = format!("{}/v0/subjects", self.config.api_base);
                self.request(request).await?
            }
        };
        let tag = filter
            .tag
            .as_deref()
            .map(str::trim)
            .filter(|tag| !tag.is_empty());
        let mut page = payload.into_page(&self.config, tag)?;
        if filter.browse_month().is_none() {
            page.items.retain(|item| filter.matches_season(item));
        }
        Ok(page)
    }
}

#[derive(Deserialize)]
struct SubjectBundle {
    subject: RawSubject,
    characters: Option<Vec<RawEntity>>,
    persons: Option<Vec<RawEntity>>,
    related: Option<Vec<RawSubject>>,
    episodes: Option<EpisodePage>,
    errors: BundleErrors,
}

#[derive(Deserialize)]
struct BundleErrors {
    characters: bool,
    persons: bool,
    related: bool,
    episodes: bool,
}

impl BangumiClient {
    pub(super) async fn bundle_subject(
        &self,
        version: &RequestVersion,
        key: &CatalogKey,
    ) -> Result<Option<BangumiDetail>, IrisError> {
        let request = HttpRequest::get(format!(
            "{}/iris/subject/{}",
            version.config.api_base, key.id
        ));
        let Some(bundle): Option<SubjectBundle> = version.bundle(request).await? else {
            return Ok(None);
        };
        let config = &version.config;
        let entities = |raw: Vec<RawEntity>, kind| {
            raw.into_iter()
                .map(|item| item.into_entity(config, kind, true))
                .collect()
        };
        let episodes = match relation(bundle.episodes, bundle.errors.episodes) {
            Ok(first) => bundled_episodes(version, &key.id, first).await,
            Err(error) => Err(error),
        };
        http::check_cancel(&version.cancel)?;
        SubjectRelations {
            characters: relation(bundle.characters, bundle.errors.characters)
                .and_then(|raw| entities(raw, CatalogKind::Character)),
            persons: relation(bundle.persons, bundle.errors.persons)
                .and_then(|raw| entities(raw, CatalogKind::Person)),
            related: relation(bundle.related, bundle.errors.related).and_then(|raw| {
                raw.into_iter()
                    .map(|item| item.into_relation(config))
                    .collect()
            }),
            episodes,
        }
        .into_detail(bundle.subject, key, config)
        .map(Some)
    }
}

fn relation<T>(value: Option<T>, failed: bool) -> Result<T, IrisError> {
    value.filter(|_| !failed).ok_or_else(|| {
        IrisError::new(
            ErrorCode::UpstreamRejected,
            "Bangumi bundle relation unavailable",
        )
    })
}

#[derive(Deserialize)]
struct EpisodePage {
    total: Option<usize>,
    offset: Option<usize>,
    limit: Option<usize>,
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
        Some(CatalogEpisode {
            id: self.id.filter(|id| *id != 0)?.to_string(),
            sort: self.sort?,
            ep: self.ep,
            ep_type: self.ep_type.filter(|kind| *kind <= 3)?,
            name: self.name.unwrap_or_default(),
            name_cn: self.name_cn,
            air_date: self.airdate,
            duration: self.duration,
        })
    }
}

async fn bundled_episodes(
    version: &RequestVersion,
    id: &str,
    first: EpisodePage,
) -> Result<Vec<CatalogEpisode>, IrisError> {
    let first_len = first.data.len();
    let total = first.total.unwrap_or(first_len);
    let mut pages = vec![(0, first.data)];
    if first.limit.unwrap_or(0) > 0 && total > first_len {
        let offsets: Vec<_> = (first_len..total)
            .step_by(EPISODE_PAGE_LIMIT)
            .take(19)
            .collect();
        for batch in offsets.chunks(4) {
            let mut requests = JoinSet::new();
            for &offset in batch {
                let version = version.clone();
                let id = id.to_owned();
                requests.spawn(async move { remaining_episode_page(&version, &id, offset).await });
            }
            while let Some(result) = requests.join_next().await {
                pages.push(result.map_err(|_| {
                    IrisError::new(ErrorCode::Internal, "Bangumi episode request task failed")
                })??);
            }
        }
    }
    pages.sort_by_key(|(offset, _)| *offset);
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

async fn remaining_episode_page(
    version: &RequestVersion,
    id: &str,
    offset: usize,
) -> Result<(usize, Vec<RawEpisode>), IrisError> {
    let mut request = HttpRequest::get(format!("{}/v0/episodes", version.config.api_base));
    request.query = vec![
        ("subject_id".into(), id.into()),
        ("limit".into(), EPISODE_PAGE_LIMIT.to_string()),
    ];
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
    Ok((offset, page.data))
}
