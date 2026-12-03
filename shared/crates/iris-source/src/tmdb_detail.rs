//! TMDB full detail (`append_to_response`), TV season detail, and movie collection fetcher.

use std::collections::HashSet;

use iris_model::{
    IrisError, MediaCard, TmdbBrandBadge, TmdbCollectionDetail, TmdbConfig, TmdbDetail,
    TmdbEpisodeItem, TmdbImageAsset, TmdbPersonCredit, TmdbSeasonDetail, TmdbSeasonSummary,
    TmdbVideoAsset, TmdbWatchProvider,
};
use iris_net::HttpFetcher;
use tokio_util::sync::CancellationToken;

use crate::tmdb::{
    TMDB_DEFAULT_REGION, effective_tmdb_language, extract_year, non_empty_trimmed,
    normalize_tmdb_region, tmdb_get_json, tmdb_image_url, tmdb_list_item_to_card,
};
use crate::tmdb_detail_schema::{
    RawBrand, RawCastMember, RawCollectionDetail, RawCollectionRef, RawCredits, RawDetail,
    RawEpisodeRef, RawImage, RawImages, RawSeasonDetail, RawSeasonSummary, RawVideos,
    RawWatchProviders,
};

fn map_tmdb_status(raw: &str) -> String {
    match raw.trim() {
        "Released" => "已上映",
        "Returning Series" => "连载中",
        "Ended" => "已完结",
        "In Production" => "制作中",
        "Planned" => "计划中",
        "Post Production" => "后期制作",
        "Canceled" => "已取消",
        "Rumored" => "传闻中",
        "Pilot" => "试播集",
        other => other,
    }
    .to_string()
}

fn pick_best_logo(config: &TmdbConfig, logos: &[RawImage]) -> Option<String> {
    let best = logos
        .iter()
        .filter(|img| !img.file_path.trim().is_empty())
        .min_by(|a, b| {
            let rank = |iso: Option<&str>| match iso.map(str::trim) {
                Some("zh") => 0u8,
                Some("en") => 1u8,
                None | Some("") => 2u8,
                _ => 3u8,
            };
            rank(a.iso_639_1.as_deref())
                .cmp(&rank(b.iso_639_1.as_deref()))
                .then_with(|| b.vote_average.total_cmp(&a.vote_average))
                .then_with(|| b.width.cmp(&a.width))
        })?;
    tmdb_image_url(config, "w500", Some(&best.file_path))
}

fn pick_certification(raw: &RawDetail, is_tv: bool, preferred_region: &str) -> Option<String> {
    if is_tv {
        let list = &raw.content_ratings.as_ref()?.results;
        let find_region = |code: &str| {
            list.iter()
                .find(|r| r.iso_3166_1.eq_ignore_ascii_case(code) && !r.rating.trim().is_empty())
                .map(|r| r.rating.trim().to_string())
        };
        find_region(preferred_region)
            .or_else(|| find_region("US"))
            .or_else(|| {
                list.iter()
                    .find_map(|r| non_empty_trimmed(Some(&r.rating)))
            })
    } else {
        let list = &raw.release_dates.as_ref()?.results;
        let find_region = |code: &str| {
            list.iter()
                .find(|r| r.iso_3166_1.eq_ignore_ascii_case(code))
                .and_then(|r| {
                    r.release_dates
                        .iter()
                        .find_map(|e| non_empty_trimmed(Some(&e.certification)))
                })
        };
        find_region(preferred_region)
            .or_else(|| find_region("US"))
            .or_else(|| {
                list.iter().find_map(|r| {
                    r.release_dates
                        .iter()
                        .find_map(|e| non_empty_trimmed(Some(&e.certification)))
                })
            })
    }
}

fn extract_watch_providers(
    config: &TmdbConfig,
    raw: Option<&RawWatchProviders>,
    preferred_region: &str,
) -> Vec<TmdbWatchProvider> {
    let Some(map) = raw.map(|w| &w.results) else {
        return Vec::new();
    };
    let Some(country) = map.get(preferred_region).or_else(|| map.get("US")) else {
        return Vec::new();
    };
    let mut out = Vec::new();
    let mut seen = HashSet::new();
    for (kind, items) in [
        ("flatrate", &country.flatrate),
        ("free", &country.free),
        ("rent", &country.rent),
        ("buy", &country.buy),
    ] {
        for p in items {
            let name = p.provider_name.trim();
            if name.is_empty() || !seen.insert(name.to_string()) {
                continue;
            }
            out.push(TmdbWatchProvider {
                name: name.to_string(),
                logo_url: tmdb_image_url(config, "w154", p.logo_path.as_deref()),
                kind: kind.to_string(),
            });
            if out.len() == 12 {
                return out;
            }
        }
    }
    out
}

fn extract_cast_and_crew(
    config: &TmdbConfig,
    credits: Option<&RawCredits>,
) -> (Vec<TmdbPersonCredit>, Vec<TmdbPersonCredit>, Vec<String>, Vec<String>) {
    let Some(credits) = credits else {
        return (Vec::new(), Vec::new(), Vec::new(), Vec::new());
    };

    let mut sorted_cast: Vec<&RawCastMember> = credits.cast.iter().collect();
    sorted_cast.sort_by_key(|m| m.order);
    let cast = sorted_cast
        .into_iter()
        .filter(|m| !m.name.trim().is_empty())
        .take(20)
        .map(|m| {
            let role = non_empty_trimmed(m.character.as_deref())
                .or_else(|| m.roles.first().and_then(|r| non_empty_trimmed(Some(&r.character))))
                .unwrap_or_default();
            TmdbPersonCredit {
                id: m.id,
                name: m.name.trim().to_string(),
                role,
                department: "Acting".to_string(),
                profile_url: tmdb_image_url(config, "w185", m.profile_path.as_deref()),
                episode_count: m.total_episode_count,
            }
        })
        .collect();

    const CORE_JOBS: &[&str] = &[
        "Director",
        "Screenplay",
        "Writer",
        "Executive Producer",
        "Director of Photography",
        "Original Music Composer",
    ];
    let mut directors = Vec::new();
    let mut writers = Vec::new();
    let mut crew = Vec::new();
    let mut seen_crew = HashSet::new();

    for m in &credits.crew {
        let name = m.name.trim();
        if name.is_empty() {
            continue;
        }
        let job = non_empty_trimmed(m.job.as_deref())
            .or_else(|| m.jobs.first().and_then(|j| non_empty_trimmed(Some(&j.job))))
            .unwrap_or_default();
        if job == "Director" && !directors.iter().any(|d| d == name) {
            directors.push(name.to_string());
        }
        if matches!(job.as_str(), "Screenplay" | "Writer" | "Story")
            && !writers.iter().any(|w| w == name)
        {
            writers.push(name.to_string());
        }
        if CORE_JOBS.contains(&job.as_str())
            && crew.len() < 12
            && seen_crew.insert((m.id, job.clone()))
        {
            crew.push(TmdbPersonCredit {
                id: m.id,
                name: name.to_string(),
                role: job,
                department: non_empty_trimmed(m.department.as_deref()).unwrap_or_default(),
                profile_url: tmdb_image_url(config, "w185", m.profile_path.as_deref()),
                episode_count: m.total_episode_count,
            });
        }
    }

    (cast, crew, directors, writers)
}

fn extract_videos(raw: Option<&RawVideos>) -> Vec<TmdbVideoAsset> {
    let Some(list) = raw.map(|v| &v.results) else {
        return Vec::new();
    };
    let mut valid: Vec<&crate::tmdb_detail_schema::RawVideo> =
        list.iter().filter(|v| !v.key.trim().is_empty()).collect();
    valid.sort_by_key(|v| {
        let site_rank = u8::from(!v.site.eq_ignore_ascii_case("YouTube"));
        let official_rank = u8::from(!v.official);
        let type_rank = match v.video_type.as_str() {
            "Trailer" => 0u8,
            "Teaser" => 1u8,
            _ => 2u8,
        };
        (site_rank, official_rank, type_rank)
    });
    valid
        .into_iter()
        .take(8)
        .map(|v| {
            let key = v.key.trim().to_string();
            let (url, thumb_url) = if v.site.eq_ignore_ascii_case("YouTube") {
                (
                    format!("https://www.youtube.com/watch?v={key}"),
                    Some(format!("https://img.youtube.com/vi/{key}/hqdefault.jpg")),
                )
            } else if v.site.eq_ignore_ascii_case("Vimeo") {
                (format!("https://vimeo.com/{key}"), None)
            } else {
                (key.clone(), None)
            };
            TmdbVideoAsset {
                name: v.name.trim().to_string(),
                site: v.site.trim().to_string(),
                key,
                video_type: v.video_type.trim().to_string(),
                official: v.official,
                url,
                thumb_url,
            }
        })
        .collect()
}

fn extract_detail_seasons(config: &TmdbConfig, raw_seasons: &[RawSeasonSummary]) -> Vec<TmdbSeasonSummary> {
    let mut seasons: Vec<TmdbSeasonSummary> = raw_seasons
        .iter()
        .map(|s| TmdbSeasonSummary {
            season_number: s.season_number,
            name: s.name.trim().to_string(),
            overview: s.overview.trim().to_string(),
            air_date: non_empty_trimmed(s.air_date.as_deref()),
            episode_count: s.episode_count,
            poster_url: tmdb_image_url(config, "w780", s.poster_path.as_deref()),
            vote_average: s.vote_average,
        })
        .collect();
    seasons.sort_by_key(|s| (s.season_number == 0, s.season_number));
    seasons
}

fn extract_detail_backdrops(config: &TmdbConfig, images: Option<&RawImages>) -> Vec<TmdbImageAsset> {
    images
        .map(|imgs| {
            imgs.backdrops
                .iter()
                .filter(|b| !b.file_path.trim().is_empty())
                .take(12)
                .filter_map(|b| {
                    Some(TmdbImageAsset {
                        thumb_url: tmdb_image_url(config, "w780", Some(&b.file_path))?,
                        full_url: tmdb_image_url(config, "original", Some(&b.file_path))?,
                        width: b.width,
                        height: b.height,
                    })
                })
                .collect()
        })
        .unwrap_or_default()
}

fn extract_detail_recommendations(
    config: &TmdbConfig,
    raw: &RawDetail,
    norm_type: &str,
) -> Vec<MediaCard> {
    let mut recommendations: Vec<MediaCard> = Vec::new();
    let mut seen_rec = HashSet::new();
    for item in raw
        .recommendations
        .iter()
        .flat_map(|r| r.results.iter())
        .chain(raw.similar.iter().flat_map(|s| s.results.iter()))
    {
        if let Some(card) = tmdb_list_item_to_card(config, item, Some(norm_type))
            && seen_rec.insert(card.media_key.item_id.clone())
        {
            recommendations.push(card);
            if recommendations.len() == 12 {
                break;
            }
        }
    }
    recommendations
}

fn extract_next_episode_info(ep: Option<&RawEpisodeRef>) -> (Option<String>, Option<String>) {
    let Some(ep) = ep else {
        return (None, None);
    };
    let ep_name = ep.name.trim();
    let prefix = format!("S{:02}E{:02}", ep.season_number, ep.episode_number);
    let label = if ep_name.is_empty() {
        prefix
    } else {
        format!("{prefix} · {ep_name}")
    };
    (non_empty_trimmed(ep.air_date.as_deref()), Some(label))
}

fn extract_collection_info(
    config: &TmdbConfig,
    col: Option<&RawCollectionRef>,
) -> (Option<u64>, Option<String>, Option<String>) {
    match col {
        Some(c) if c.id > 0 => (
            Some(c.id),
            non_empty_trimmed(Some(&c.name)),
            tmdb_image_url(config, "original", c.backdrop_path.as_deref()),
        ),
        _ => (None, None, None),
    }
}

fn map_brand_badges(config: &TmdbConfig, items: &[RawBrand]) -> Vec<TmdbBrandBadge> {
    items
        .iter()
        .filter(|b| !b.name.trim().is_empty())
        .map(|b| TmdbBrandBadge {
            name: b.name.trim().to_string(),
            logo_url: tmdb_image_url(config, "w154", b.logo_path.as_deref()),
        })
        .collect()
}

/// Fetches full movie or TV detail in a single `append_to_response` request.
pub async fn fetch_tmdb_detail(
    fetcher: &dyn HttpFetcher,
    config: &TmdbConfig,
    media_type: &str,
    tmdb_id: u64,
    cancel: CancellationToken,
) -> Result<TmdbDetail, IrisError> {
    let norm_type = match media_type.trim().to_ascii_lowercase().as_str() {
        "movie" => "movie",
        "tv" => "tv",
        other => {
            return Err(IrisError::InvalidInput(format!(
                "unsupported TMDB media_type '{other}', expected 'movie' or 'tv'"
            )));
        }
    };
    if tmdb_id == 0 {
        return Err(IrisError::InvalidInput("tmdb_id must be > 0".to_string()));
    }

    let is_tv = norm_type == "tv";
    let lang = effective_tmdb_language(config);
    let path = format!("/{norm_type}/{tmdb_id}");
    let append = if is_tv {
        "aggregate_credits,images,videos,recommendations,similar,content_ratings,external_ids,watch/providers"
    } else {
        "credits,images,videos,recommendations,similar,release_dates,external_ids,watch/providers"
    };
    let raw: RawDetail = tmdb_get_json(
        fetcher,
        config,
        &path,
        &[
            ("language", &lang),
            ("include_image_language", "zh,en,null"),
            ("append_to_response", append),
        ],
        cancel,
    )
    .await?;

    Ok(assemble_tmdb_detail(config, norm_type, tmdb_id, raw))
}

fn assemble_tmdb_detail(
    config: &TmdbConfig,
    norm_type: &str,
    tmdb_id: u64,
    raw: RawDetail,
) -> TmdbDetail {
    let is_tv = norm_type == "tv";
    let preferred_region =
        normalize_tmdb_region(&config.region).unwrap_or_else(|| TMDB_DEFAULT_REGION.to_string());
    let title = if is_tv {
        non_empty_trimmed(raw.name.as_deref())
            .or_else(|| non_empty_trimmed(raw.original_name.as_deref()))
    } else {
        non_empty_trimmed(raw.title.as_deref())
            .or_else(|| non_empty_trimmed(raw.original_title.as_deref()))
    }
    .unwrap_or_default();
    let original_title = if is_tv {
        raw.original_name.as_deref()
    } else {
        raw.original_title.as_deref()
    }
    .map(str::trim)
    .unwrap_or("")
    .to_string();
    let release_date = if is_tv {
        non_empty_trimmed(raw.first_air_date.as_deref())
    } else {
        non_empty_trimmed(raw.release_date.as_deref())
    };
    let runtime_minutes = if is_tv {
        raw.episode_run_time
            .iter()
            .copied()
            .find(|&v| v > 0)
            .or_else(|| raw.last_episode_to_air.as_ref().and_then(|e| e.runtime))
            .filter(|&v| v > 0)
    } else {
        raw.runtime.filter(|&v| v > 0)
    };

    let (cast, crew, directors, writers) = extract_cast_and_crew(
        config,
        if is_tv {
            raw.aggregate_credits.as_ref()
        } else {
            raw.credits.as_ref()
        },
    );
    let seasons = extract_detail_seasons(config, &raw.seasons);
    let backdrops = extract_detail_backdrops(config, raw.images.as_ref());
    let recommendations = extract_detail_recommendations(config, &raw, norm_type);
    let (next_episode_air_date, next_episode_label) =
        extract_next_episode_info(raw.next_episode_to_air.as_ref());
    let (collection_id, collection_name, collection_backdrop_url) =
        extract_collection_info(config, raw.belongs_to_collection.as_ref());

    let id_val = if raw.id > 0 { raw.id } else { tmdb_id };
    TmdbDetail {
        media_type: norm_type.to_string(),
        tmdb_id: id_val,
        item_id: format!("{norm_type}:{id_val}"),
        title,
        original_title,
        tagline: non_empty_trimmed(raw.tagline.as_deref()),
        overview: raw.overview.as_deref().map(str::trim).unwrap_or("").to_string(),
        poster_url: tmdb_image_url(config, "w780", raw.poster_path.as_deref()),
        backdrop_url: tmdb_image_url(config, "original", raw.backdrop_path.as_deref()),
        logo_url: raw
            .images
            .as_ref()
            .and_then(|imgs| pick_best_logo(config, &imgs.logos)),
        vote_average: raw.vote_average,
        vote_count: raw.vote_count,
        certification: pick_certification(&raw, is_tv, &preferred_region),
        year: extract_year(release_date.as_deref()),
        release_date,
        last_air_date: non_empty_trimmed(raw.last_air_date.as_deref()),
        runtime_minutes,
        status: map_tmdb_status(&raw.status),
        genres: raw
            .genres
            .iter()
            .filter_map(|g| non_empty_trimmed(Some(&g.name)))
            .collect(),
        origin_countries: raw
            .origin_country
            .iter()
            .filter_map(|c| non_empty_trimmed(Some(c)))
            .collect(),
        production_countries: raw
            .production_countries
            .iter()
            .filter_map(|c| {
                non_empty_trimmed(Some(&c.name))
                    .or_else(|| non_empty_trimmed(Some(&c.iso_3166_1)))
            })
            .collect(),
        original_language: raw.original_language.trim().to_string(),
        spoken_languages: raw
            .spoken_languages
            .iter()
            .filter_map(|l| {
                non_empty_trimmed(Some(&l.name))
                    .or_else(|| non_empty_trimmed(Some(&l.english_name)))
                    .or_else(|| non_empty_trimmed(Some(&l.iso_639_1)))
            })
            .collect(),
        budget: raw.budget,
        revenue: raw.revenue,
        imdb_id: raw
            .external_ids
            .as_ref()
            .and_then(|e| non_empty_trimmed(e.imdb_id.as_deref()))
            .or_else(|| non_empty_trimmed(raw.imdb_id.as_deref())),
        number_of_seasons: raw.number_of_seasons,
        number_of_episodes: raw.number_of_episodes,
        series_type: non_empty_trimmed(raw.series_type.as_deref()),
        next_episode_air_date,
        next_episode_label,
        created_by: raw
            .created_by
            .iter()
            .filter_map(|c| non_empty_trimmed(Some(&c.name)))
            .collect(),
        directors,
        writers,
        networks: map_brand_badges(config, &raw.networks),
        production_companies: map_brand_badges(config, &raw.production_companies),
        watch_providers: extract_watch_providers(
            config,
            raw.watch_providers.as_ref(),
            &preferred_region,
        ),
        cast,
        crew,
        seasons,
        collection_id,
        collection_name,
        collection_backdrop_url,
        backdrops,
        videos: extract_videos(raw.videos.as_ref()),
        recommendations,
    }
}

/// Fetches full episode list and metadata for a TV series season.
pub async fn fetch_tmdb_season_detail(
    fetcher: &dyn HttpFetcher,
    config: &TmdbConfig,
    series_id: u64,
    season_number: u32,
    cancel: CancellationToken,
) -> Result<TmdbSeasonDetail, IrisError> {
    if series_id == 0 {
        return Err(IrisError::InvalidInput("series_id must be > 0".to_string()));
    }
    let lang = effective_tmdb_language(config);
    let path = format!("/tv/{series_id}/season/{season_number}");
    let raw: RawSeasonDetail =
        tmdb_get_json(fetcher, config, &path, &[("language", &lang)], cancel).await?;

    let episodes = raw
        .episodes
        .into_iter()
        .map(|ep| {
            let mut ep_directors = Vec::new();
            for c in &ep.crew {
                let name = c.name.trim();
                if c.job.as_deref() == Some("Director")
                    && !name.is_empty()
                    && !ep_directors.iter().any(|d| d == name)
                {
                    ep_directors.push(name.to_string());
                }
            }
            let mut guest_refs: Vec<&RawCastMember> = ep.guest_stars.iter().collect();
            guest_refs.sort_by_key(|g| g.order);
            let mut guest_stars = Vec::new();
            for g in guest_refs {
                let name = g.name.trim();
                if !name.is_empty() && !guest_stars.iter().any(|x| x == name) {
                    guest_stars.push(name.to_string());
                    if guest_stars.len() == 5 {
                        break;
                    }
                }
            }
            TmdbEpisodeItem {
                episode_number: ep.episode_number,
                season_number: ep.season_number,
                name: ep.name.trim().to_string(),
                overview: ep.overview.trim().to_string(),
                air_date: non_empty_trimmed(ep.air_date.as_deref()),
                runtime_minutes: ep.runtime.filter(|&v| v > 0),
                still_url: tmdb_image_url(config, "w300", ep.still_path.as_deref()),
                vote_average: ep.vote_average,
                episode_type: ep.episode_type.trim().to_string(),
                directors: ep_directors,
                guest_stars,
            }
        })
        .collect();

    Ok(TmdbSeasonDetail {
        series_id,
        season_number: raw.season_number,
        name: raw.name.trim().to_string(),
        overview: raw.overview.trim().to_string(),
        air_date: non_empty_trimmed(raw.air_date.as_deref()),
        poster_url: tmdb_image_url(config, "w780", raw.poster_path.as_deref()),
        vote_average: raw.vote_average,
        episodes,
    })
}

/// Fetches a TMDB movie collection and sorts parts chronologically by release date.
pub async fn fetch_tmdb_collection_detail(
    fetcher: &dyn HttpFetcher,
    config: &TmdbConfig,
    collection_id: u64,
    cancel: CancellationToken,
) -> Result<TmdbCollectionDetail, IrisError> {
    if collection_id == 0 {
        return Err(IrisError::InvalidInput("collection_id must be > 0".to_string()));
    }
    let lang = effective_tmdb_language(config);
    let path = format!("/collection/{collection_id}");
    let mut raw: RawCollectionDetail =
        tmdb_get_json(fetcher, config, &path, &[("language", &lang)], cancel).await?;

    raw.parts.sort_by(|a, b| {
        let da = a.release_date.as_deref().map(str::trim).unwrap_or("");
        let db = b.release_date.as_deref().map(str::trim).unwrap_or("");
        match (da.is_empty(), db.is_empty()) {
            (true, true) => a.id.cmp(&b.id),
            (true, false) => std::cmp::Ordering::Greater,
            (false, true) => std::cmp::Ordering::Less,
            (false, false) => da.cmp(db).then_with(|| a.id.cmp(&b.id)),
        }
    });

    let parts = raw
        .parts
        .iter()
        .filter_map(|p| tmdb_list_item_to_card(config, p, Some("movie")))
        .collect();

    Ok(TmdbCollectionDetail {
        id: if raw.id > 0 { raw.id } else { collection_id },
        name: raw.name.trim().to_string(),
        overview: raw.overview.trim().to_string(),
        poster_url: tmdb_image_url(config, "w780", raw.poster_path.as_deref()),
        backdrop_url: tmdb_image_url(config, "original", raw.backdrop_path.as_deref()),
        parts,
    })
}

#[cfg(test)]
#[path = "tmdb_detail_tests.rs"]
mod tests;
