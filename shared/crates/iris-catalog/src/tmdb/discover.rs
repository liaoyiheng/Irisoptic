use super::{
    BTreeMap, CatalogKind, IrisError, TmdbConfig, TmdbDiscoverFilter, add_region, page_query,
};

// `page` is always supplied by the pagination argument, never by stale form state.
const COMMON: &[&str] = &[
    "language",
    "sort_by",
    "include_adult",
    "with_genres",
    "without_genres",
    "with_keywords",
    "without_keywords",
    "with_original_language",
    "with_origin_country",
    "vote_average.gte",
    "vote_average.lte",
    "vote_count.gte",
    "vote_count.lte",
    "with_runtime.gte",
    "with_runtime.lte",
    "with_companies",
    "without_companies",
    "watch_region",
    "with_watch_providers",
    "without_watch_providers",
    "with_watch_monetization_types",
];
const MOVIE: &[&str] = &[
    "include_video",
    "region",
    "year",
    "primary_release_year",
    "primary_release_date.gte",
    "primary_release_date.lte",
    "release_date.gte",
    "release_date.lte",
    "with_release_type",
    "certification",
    "certification.gte",
    "certification.lte",
    "certification_country",
    "with_cast",
    "with_crew",
    "with_people",
];
const TV: &[&str] = &[
    "include_null_first_air_dates",
    "with_type",
    "timezone",
    "first_air_date_year",
    "first_air_date.gte",
    "first_air_date.lte",
    "air_date.gte",
    "air_date.lte",
    "with_networks",
    "with_status",
    "screened_theatrically",
];
const STATUS: &[&str] = &[
    "returning",
    "planned",
    "inproduction",
    "ended",
    "canceled",
    "pilot",
];
const TYPE: &[&str] = &[
    "documentary",
    "news",
    "miniseries",
    "reality",
    "scripted",
    "talkshow",
    "video",
];

fn codes(value: &str, names: &[&str]) -> Result<String, IrisError> {
    let mut out = String::new();
    for part in value.split_inclusive([',', '|']) {
        let token = part.trim_end_matches([',', '|']);
        let name = token
            .trim()
            .to_ascii_lowercase()
            .replace([' ', '-', '_'], "");
        let alias = match name.as_str() {
            "returningseries" => "returning",
            "cancelled" => "canceled",
            other => other,
        };
        let code = token
            .trim()
            .parse::<usize>()
            .ok()
            .filter(|i| *i < names.len())
            .or_else(|| names.iter().position(|name| *name == alias))
            .ok_or_else(|| IrisError::invalid_input("Invalid TMDB TV status or type"))?;
        out.push_str(&code.to_string());
        out.push_str(&part[token.len()..]);
    }
    if out.is_empty() || out.ends_with([',', '|']) {
        return Err(IrisError::invalid_input("Missing TMDB TV status or type"));
    }
    Ok(out)
}

pub(super) fn query(
    config: &TmdbConfig,
    kind: CatalogKind,
    filter: &TmdbDiscoverFilter,
    page: u32,
) -> Result<BTreeMap<String, String>, IrisError> {
    let mut query = page_query(page)?;
    let movie = kind == CatalogKind::Movie;
    let fields = if movie { MOVIE } else { TV };
    for &field in COMMON.iter().chain(fields) {
        let Some(raw) = filter
            .extra
            .get(field)
            .map(|v| v.trim())
            .filter(|v| !v.is_empty())
        else {
            continue;
        };
        let value = match field {
            "with_status" => codes(raw, STATUS)?,
            "with_type" => codes(raw, TYPE)?,
            _ => raw.to_string(),
        };
        query.insert(field.into(), value);
    }
    if let Some(year) = filter.year {
        let key = if movie {
            "primary_release_year"
        } else {
            "first_air_date_year"
        };
        query.insert(key.into(), year.to_string());
    }
    for (key, value) in [
        ("with_genres", &filter.with_genres),
        ("without_genres", &filter.without_genres),
        ("sort_by", &filter.sort_by),
        ("language", &filter.language),
    ] {
        if let Some(value) = value {
            query.insert(key.into(), value.clone());
        }
    }
    let region = filter.region.as_deref()
        .or_else(|| filter.extra.get("region").map(|s| s.trim()).filter(|s| !s.is_empty()))
        .unwrap_or(&config.region);
    if movie {
        query.remove("region");
        add_region(&mut query, "region", region);
        if query.contains_key("region") && !config.certification.trim().is_empty() {
            if !query.contains_key("certification") {
                query.entry("certification.lte".into())
                    .or_insert_with(|| config.certification.trim().into());
            }
            query.entry("certification_country".into()).or_insert_with(|| region.into());
        }
    }
    let watch = query.remove("watch_region");
    let default_watch = if config.watch_region.is_empty() || filter.region.is_some() {
        region
    } else {
        &config.watch_region
    };
    add_region(&mut query, "watch_region", watch.as_deref().unwrap_or(default_watch));
    Ok(query)
}
