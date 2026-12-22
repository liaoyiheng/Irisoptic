use super::*;
use crate::bangumi::BangumiDetail;
use std::collections::HashSet;

#[path = "art_match.rs"]
mod matching;
use matching::{Criteria, SearchPage, Work};

#[derive(Debug, Copy, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum ArtMediaType {
    Tv,
    Movie,
}

impl ArtMediaType {
    fn path(self) -> &'static str {
        match self {
            Self::Tv => "tv",
            Self::Movie => "movie",
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BangumiArtSubject {
    pub subject_id: u64,
    pub original_name: String,
    pub media_type: ArtMediaType,
    pub air_date: String,
    pub episode_count: Option<u32>,
    pub season_number: Option<u32>,
}

impl BangumiArtSubject {
    pub fn from_detail(detail: &BangumiDetail) -> Option<Self> {
        let item = &detail.detail.item;
        if detail.subject_type != Some(2)
            || item.key.provider != CatalogProvider::Bangumi
            || item.key.kind != CatalogKind::Subject
        {
            return None;
        }
        let media_type = match detail.platform.as_deref()?.trim() {
            "TV" | "TV动画" => ArtMediaType::Tv,
            "剧场版" | "劇場版" | "Movie" => ArtMediaType::Movie,
            _ => return None,
        };
        Some(Self {
            subject_id: item.key.id.parse().ok()?,
            original_name: item.original_title.clone()?,
            air_date: item.air_date.clone()?,
            media_type,
            episode_count: detail.main_episode_count,
            season_number: None,
        })
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum ArtStatus {
    Matched,
    Rejected,
    NoImages,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BangumiTmdbArtMatch {
    pub subject_id: u64,
    pub evidence: BangumiArtSubject,
    pub status: ArtStatus,
    pub reason: String,
    pub tmdb_media_type: Option<ArtMediaType>,
    pub tmdb_id: Option<u64>,
    pub season_number: Option<u32>,
    pub backdrop_url: Option<String>,
    pub poster_url: Option<String>,
    pub logo_url: Option<String>,
    /// TMDB episode number within the verified season, never a Bangumi episode ID.
    pub episode_stills: BTreeMap<u32, String>,
}

impl BangumiTmdbArtMatch {
    fn rejected(subject: &BangumiArtSubject, reason: &str) -> Self {
        Self {
            subject_id: subject.subject_id,
            evidence: subject.clone(),
            status: ArtStatus::Rejected,
            reason: reason.into(),
            tmdb_media_type: None,
            tmdb_id: None,
            season_number: None,
            backdrop_url: None,
            poster_url: None,
            logo_url: None,
            episode_stills: BTreeMap::new(),
        }
    }
}

pub(super) type ArtCache = HashMap<u64, Arc<tokio::sync::Mutex<Option<Cached>>>>;

pub(super) struct Cached {
    at: Instant,
    result: BangumiTmdbArtMatch,
    with_stills: bool,
    credential_hash: [u8; 32],
}

struct Lookup<'a> {
    client: &'a TmdbClient,
    version: ConfigVersion,
    credential: (&'static str, String),
    cancel: CancellationToken,
}

impl TmdbClient {
    /// Resolves each subject once, keeping the first input for repeated IDs.
    /// Cancellation leaves completed results intact and marks unfinished IDs cancelled.
    pub async fn bangumi_art_batch(
        &self,
        subjects: &[BangumiArtSubject],
        include_episode_stills: bool,
        concurrency: usize,
        cancel: CancellationToken,
    ) -> BTreeMap<u64, Result<BangumiTmdbArtMatch, IrisError>> {
        let mut seen = HashSet::new();
        let queue = Mutex::new(subjects.iter().filter(|s| seen.insert(s.subject_id)));
        let results = Mutex::new(BTreeMap::new());
        let permits = tokio::sync::Semaphore::new(concurrency.clamp(1, 8));
        let version = self.version();
        // Borrow the client and inputs directly. Dropping the batch drops all lookups.
        let worker = || async {
            let Ok(_permit) = permits.try_acquire() else {
                return;
            };
            loop {
                let Some(subject) = queue.lock().next() else {
                    return;
                };
                let result = tokio::select! {
                    biased;
                    _ = version.cancel.cancelled() => Err(http::cancelled()),
                    _ = cancel.cancelled() => Err(http::cancelled()),
                    result = self.bangumi_art(subject, include_episode_stills, cancel.clone()) => result,
                };
                results.lock().insert(subject.subject_id, result);
            }
        };
        let [a, b, c, d, e, f, g, h] = std::array::from_fn(|_| Box::pin(worker()));
        tokio::join!(a, b, c, d, e, f, g, h);
        results.into_inner()
    }

    /// Call independently of the Bangumi detail request. Transient errors are never cached.
    pub async fn bangumi_art(
        &self,
        subject: &BangumiArtSubject,
        with_stills: bool,
        cancel: CancellationToken,
    ) -> Result<BangumiTmdbArtMatch, IrisError> {
        http::check_cancel(&cancel)?;
        let criteria = match Criteria::new(subject) {
            Ok(criteria) => criteria,
            Err(reason) => return Ok(BangumiTmdbArtMatch::rejected(subject, reason)),
        };
        let credential = self.credential()?;
        let credential_hash: [u8; 32] = Sha256::digest(credential.1.as_bytes()).into();
        let (version, slot) = {
            let mut state = self.state.lock();
            if state.art.len() >= 256 && !state.art.contains_key(&subject.subject_id) {
                state.art.retain(|_, slot| Arc::strong_count(slot) > 1);
            }
            (
                state.config.clone(),
                state.art.entry(subject.subject_id).or_default().clone(),
            )
        };
        let mut cached = tokio::select! {
            _ = cancel.cancelled() => return Err(http::cancelled()),
            _ = version.cancel.cancelled() => return Err(http::cancelled()),
            entry = slot.lock() => entry,
        };
        if let Some(entry) = cached.as_ref()
            && entry.at.elapsed() < CACHE_TTL
            && entry.result.evidence == *subject
            && entry.credential_hash == credential_hash
            && (!with_stills || entry.with_stills)
        {
            return Ok(entry.result.clone());
        }
        let lookup = Lookup {
            client: self,
            version,
            credential,
            cancel,
        };
        let result = lookup.resolve(subject, criteria, with_stills).await?;
        http::check_cancel(&lookup.version.cancel)?;
        http::check_cancel(&lookup.cancel)?;
        *cached = Some(Cached {
            at: Instant::now(),
            result: result.clone(),
            with_stills,
            credential_hash,
        });
        Ok(result)
    }
}

impl Lookup<'_> {
    async fn get<T: DeserializeOwned>(
        &self,
        path: &str,
        query: BTreeMap<String, String>,
    ) -> Result<T, IrisError> {
        self.client
            .get(
                &self.version,
                path,
                query,
                self.credential.clone(),
                self.cancel.clone(),
            )
            .await
    }

    async fn search_art(&self, media: &str, term: &str) -> Result<SearchPage, IrisError> {
        let mut query = page_query(1)?;
        query.insert("query".into(), term.into());
        self.get(&format!("/search/{media}"), query).await
    }

    async fn work(&self, media: &str, id: u64) -> Result<Work, IrisError> {
        self.get(&format!("/{media}/{id}"), BTreeMap::new()).await
    }

    async fn resolve(
        &self,
        subject: &BangumiArtSubject,
        criteria: Criteria,
        with_stills: bool,
    ) -> Result<BangumiTmdbArtMatch, IrisError> {
        let media = subject.media_type.path();
        let mut found = None;
        let mut seen = HashSet::new();
        let mut reason = "noCandidate";
        let (original, alternative) =
            tokio::join!(self.search_art(media, &subject.original_name), async {
                Some(self.search_art(media, criteria.base.as_deref()?).await)
            });
        let mut incomplete = false;
        let mut candidates = Vec::new();
        for page in std::iter::once(original).chain(alternative) {
            let page = page?;
            incomplete |= page.total_pages > 1;
            candidates.extend(
                page.results
                    .into_iter()
                    .filter(|c| criteria.plausible(c) && seen.insert(c.id)),
            );
        }
        // Bound speculative lookups while preserving candidate priority and ambiguity checks.
        for pair in candidates.chunks(2) {
            let (first, second) = tokio::join!(self.work(media, pair[0].id), async {
                Some(self.work(media, pair.get(1)?.id).await)
            });
            for (candidate, work) in pair.iter().zip(std::iter::once(first).chain(second)) {
                match criteria.verify(candidate, &work?) {
                    Ok(_) if found.is_some() => {
                        return Ok(BangumiTmdbArtMatch::rejected(subject, "ambiguous"));
                    }
                    Ok(number) => found = Some((candidate.id, number)),
                    Err(error) => reason = error,
                }
            }
        }
        let Some((id, season)) = found else {
            let reason = if incomplete {
                "incompleteSearch"
            } else {
                reason
            };
            return Ok(BangumiTmdbArtMatch::rejected(subject, reason));
        };
        self.images(subject, id, season, with_stills).await
    }

    async fn images(
        &self,
        subject: &BangumiArtSubject,
        id: u64,
        season: Option<u32>,
        with_stills: bool,
    ) -> Result<BangumiTmdbArtMatch, IrisError> {
        let media = subject.media_type.path();
        let root = format!("/{media}/{id}");
        let mut route = root.clone();
        if let Some(n) = season.filter(|&n| n > 1) {
            route = format!("{root}/season/{n}");
        }
        let query = BTreeMap::from([("include_image_language".into(), "null,zh,ja,en".into())]);
        let image_path = format!("{route}/images");
        let root_images = format!("{root}/images");
        let (raw, series, stills) = tokio::try_join!(
            self.get::<tmdb_parse::RawImageSet>(&image_path, query.clone()),
            async {
                if route == root {
                    return Ok(None);
                }
                self.get::<tmdb_parse::RawImageSet>(&root_images, query)
                    .await
                    .map(Some)
            },
            async {
                let Some(n) = season.filter(|_| with_stills) else {
                    return Ok(None);
                };
                self.get::<SeasonStills>(&format!("{root}/season/{n}"), BTreeMap::new())
                    .await
                    .map(Some)
            }
        )?;
        let mut gallery = raw.parse(&self.version.config);
        if let Some(series) = series {
            let series = series.parse(&self.version.config);
            gallery.backdrops.extend(series.backdrops);
            gallery.logos.extend(series.logos);
        }
        let mut result = BangumiTmdbArtMatch::rejected(subject, "noImages");
        result.tmdb_media_type = Some(subject.media_type);
        result.tmdb_id = Some(id);
        result.season_number = season;
        result.status = ArtStatus::NoImages;
        result.backdrop_url = best(gallery.backdrops, ArtKind::Backdrop);
        result.poster_url = best(gallery.posters, ArtKind::Poster);
        result.logo_url = best(gallery.logos, ArtKind::Logo);
        if let (Some(n), Some(data)) = (season, stills) {
            if data.season_number != n {
                return Ok(BangumiTmdbArtMatch::rejected(subject, "seasonConflict"));
            }
            result.episode_stills = data
                .episodes
                .into_iter()
                .filter(|ep| {
                    ep.season_number == n
                        && ep.episode_number > 0
                        && Some(ep.episode_number) <= subject.episode_count
                })
                .filter_map(|ep| {
                    Some((
                        ep.episode_number,
                        tmdb_parse::image(&self.version.config, "w780", &ep.still_path?)?,
                    ))
                })
                .collect();
        }
        if result.backdrop_url.is_some()
            || result.poster_url.is_some()
            || result.logo_url.is_some()
            || !result.episode_stills.is_empty()
        {
            result.status = ArtStatus::Matched;
            result.reason = "uniqueVerified".into();
        }
        Ok(result)
    }
}

#[derive(Deserialize)]
struct SeasonStills {
    season_number: u32,
    episodes: Vec<Still>,
}

#[derive(Deserialize)]
struct Still {
    season_number: u32,
    episode_number: u32,
    still_path: Option<String>,
}

#[derive(Clone, Copy)]
enum ArtKind {
    Poster,
    Backdrop,
    Logo,
}

fn best(images: Vec<TmdbImage>, kind: ArtKind) -> Option<String> {
    images
        .into_iter()
        .filter_map(|image| {
            let votes = f64::from(image.vote_count.unwrap_or_default());
            let score = image.vote_average.unwrap_or_default() * votes / (votes + 5.0);
            let ratio = image.aspect_ratio.or_else(|| {
                let height = image.height.filter(|h| *h > 0)?;
                Some(f64::from(image.width?) / f64::from(height))
            });
            let large = image.width.unwrap_or_default() >= 600;
            let language = match image.iso_639_1.as_deref() {
                None if !matches!(kind, ArtKind::Logo) => 5,
                Some("zh") => 4,
                Some("ja") => 3,
                Some("en") => 2,
                None => 1,
                _ => 0,
            };
            let (quality, format, score) = match kind {
                ArtKind::Poster => {
                    let ideal = 393.0 / 622.0;
                    let ratio = ratio.unwrap_or(ideal);
                    if ratio >= 1.0 || ratio <= 0.0 {
                        return None;
                    }
                    let quality = 2 * u8::from(large) + u8::from((0.55..=0.80).contains(&ratio));
                    (quality, 0, score - 4.0 * (ratio - ideal).abs())
                }
                ArtKind::Backdrop => {
                    if ratio.is_some_and(|r| r < 1.2) {
                        return None;
                    }
                    (u8::from(large), 0, score)
                }
                ArtKind::Logo => {
                    let format = match image.file_path.rsplit('.').next() {
                        Some("png") => 3,
                        Some("webp") => 2,
                        Some("svg") => 1,
                        _ => 0,
                    };
                    (u8::from(format > 0), format, score)
                }
            };
            Some(((quality, language, format, score, image.width), image.url))
        })
        .max_by(|a, b| a.0.partial_cmp(&b.0).unwrap_or(std::cmp::Ordering::Equal))
        .map(|(_, url)| url)
}
