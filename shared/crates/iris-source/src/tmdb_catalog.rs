//! TMDB catalog categories, multi-dimensional filter groups, and `/discover/{movie,tv}` fetcher.

use std::collections::BTreeMap;

use iris_model::{
    CategoryItem, FilterGroup, FilterOption, HeaderEntry, IrisError, MediaPage, SiteHomeData,
    TmdbConfig,
};
use iris_net::HttpFetcher;
use tokio_util::sync::CancellationToken;

use crate::tmdb::{
    TmdbPagedResponse, build_tmdb_request, effective_tmdb_language, tmdb_list_item_to_card,
    tmdb_send_get_json,
};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum CatalogCategory {
    Movie,
    Tv,
    Anime,
    Documentary,
    Variety,
}

impl CatalogCategory {
    fn parse(raw: &str) -> Result<Self, IrisError> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "movie" | "电影" => Ok(Self::Movie),
            "tv" | "剧集" | "电视剧" => Ok(Self::Tv),
            "anime" | "动漫" => Ok(Self::Anime),
            "documentary" | "纪录片" => Ok(Self::Documentary),
            "variety" | "综艺" => Ok(Self::Variety),
            other => Err(IrisError::InvalidInput(format!(
                "unsupported TMDB catalog category '{other}'"
            ))),
        }
    }

    fn media_type(self) -> &'static str {
        match self {
            Self::Movie | Self::Documentary => "movie",
            Self::Tv | Self::Anime | Self::Variety => "tv",
        }
    }

    fn discover_path(self) -> &'static str {
        match self {
            Self::Movie | Self::Documentary => "/discover/movie",
            Self::Tv | Self::Anime | Self::Variety => "/discover/tv",
        }
    }
}

/// Returns built-in TMDB catalog categories and 4 filter groups per category.
pub fn tmdb_catalog_home() -> SiteHomeData {
    let category_defs: [(&str, &str); 5] = [
        ("movie", "电影"),
        ("tv", "剧集"),
        ("anime", "动漫"),
        ("documentary", "纪录片"),
        ("variety", "综艺"),
    ];

    let categories = category_defs
        .iter()
        .map(|(id, name)| CategoryItem {
            id: (*id).to_string(),
            name: (*name).to_string(),
        })
        .collect();

    let mut filters = BTreeMap::new();
    for (id, _) in category_defs {
        filters.insert(
            id.to_string(),
            vec![
                build_genres_group(id),
                build_countries_group(),
                build_year_range_group(),
                build_sort_group(),
            ],
        );
    }

    SiteHomeData {
        categories,
        filters,
        recommendations: Vec::new(),
    }
}

/// Builds a TMDB `/discover/movie` or `/discover/tv` URL and auth headers from catalog filters.
pub fn build_tmdb_discover_url(
    config: &TmdbConfig,
    category_id: &str,
    filters: &BTreeMap<String, String>,
    page: u32,
) -> Result<(String, Vec<HeaderEntry>), IrisError> {
    let category = CatalogCategory::parse(category_id)?;
    let lang = effective_tmdb_language(config);
    let page_str = page.clamp(1, 500).to_string();

    let mut params: Vec<(String, String)> = vec![
        ("language".into(), lang),
        ("page".into(), page_str),
        ("include_adult".into(), "false".into()),
    ];

    let genre_filter = filters
        .get("genres")
        .map(|s| s.trim())
        .filter(|s| !s.is_empty());

    match category {
        CatalogCategory::Documentary => {
            let val = match genre_filter {
                Some(g) if g == "99" => "99".to_string(),
                Some(g) => format!("99,{g}"),
                None => "99".to_string(),
            };
            params.push(("with_genres".into(), val));
        }
        CatalogCategory::Anime => {
            let val = match genre_filter {
                Some(g) if g == "16" => "16".to_string(),
                Some(g) => format!("16,{g}"),
                None => "16".to_string(),
            };
            params.push(("with_genres".into(), val));
        }
        CatalogCategory::Variety => {
            let val = match genre_filter {
                Some("10764") => "10764".to_string(),
                Some("10767") => "10767".to_string(),
                Some(g) => format!("10764|10767,{g}"),
                None => "10764|10767".to_string(),
            };
            params.push(("with_genres".into(), val));
        }
        CatalogCategory::Tv => {
            if let Some(g) = genre_filter {
                params.push(("with_genres".into(), g.to_string()));
                if !matches!(g, "16" | "99" | "10764" | "10767") {
                    params.push(("without_genres".into(), "16,99,10764,10767".into()));
                }
            } else {
                params.push(("without_genres".into(), "16,99,10764,10767".into()));
            }
        }
        CatalogCategory::Movie => {
            if let Some(g) = genre_filter {
                params.push(("with_genres".into(), g.to_string()));
            }
        }
    }

    if let Some(country) = filters
        .get("countries")
        .map(|s| s.trim())
        .filter(|s| !s.is_empty())
    {
        params.push(("with_origin_country".into(), country.to_ascii_uppercase()));
    }

    if let Some((start_year, end_year)) = filters
        .get("year_range")
        .and_then(|s| parse_year_range(s))
    {
        let (gte_key, lte_key) = if category.media_type() == "movie" {
            ("primary_release_date.gte", "primary_release_date.lte")
        } else {
            ("first_air_date.gte", "first_air_date.lte")
        };
        params.push((gte_key.into(), format!("{start_year}-01-01")));
        params.push((lte_key.into(), format!("{end_year}-12-31")));
    }

    let raw_sort = filters
        .get("sort")
        .map(|s| s.trim())
        .filter(|s| !s.is_empty())
        .unwrap_or("popularity.desc");

    match raw_sort {
        "vote_average.desc" => {
            params.push(("sort_by".into(), "vote_average.desc".into()));
            params.push(("vote_count.gte".into(), "100".into()));
        }
        "release_date.desc" => {
            let sort_by = if category.media_type() == "movie" {
                "primary_release_date.desc"
            } else {
                "first_air_date.desc"
            };
            params.push(("sort_by".into(), sort_by.into()));
            params.push(("vote_count.gte".into(), "5".into()));
        }
        other => {
            params.push(("sort_by".into(), other.into()));
        }
    }

    let param_refs: Vec<(&str, &str)> = params
        .iter()
        .map(|(k, v)| (k.as_str(), v.as_str()))
        .collect();
    build_tmdb_request(config, category.discover_path(), &param_refs)
}

/// Fetches a paginated, multi-filtered TMDB catalog page via `/discover/{movie,tv}`.
pub async fn fetch_tmdb_catalog(
    fetcher: &dyn HttpFetcher,
    config: &TmdbConfig,
    category_id: &str,
    filters: &BTreeMap<String, String>,
    page: u32,
    cancel: CancellationToken,
) -> Result<MediaPage, IrisError> {
    if cancel.is_cancelled() {
        return Err(IrisError::Cancelled);
    }
    let category = CatalogCategory::parse(category_id)?;
    let page_num = page.clamp(1, 500);
    let (url, headers) = build_tmdb_discover_url(config, category_id, filters, page_num)?;

    let parsed: TmdbPagedResponse = tmdb_send_get_json(
        fetcher,
        url,
        headers,
        category.discover_path(),
        cancel,
    )
    .await?;

    let media_type = category.media_type();
    let items = parsed
        .results
        .iter()
        .filter_map(|item| tmdb_list_item_to_card(config, item, Some(media_type)))
        .collect();

    Ok(MediaPage {
        page: if parsed.page > 0 { parsed.page } else { page_num },
        page_count: (parsed.total_pages > 0).then(|| parsed.total_pages.min(500)),
        items,
    })
}

fn parse_year_range(raw: &str) -> Option<(u32, u32)> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return None;
    }
    let (a, b) = trimmed.split_once(',')?;
    let start = a.trim().parse::<u32>().ok()?;
    let end = b.trim().parse::<u32>().ok()?;
    if (1880..=2100).contains(&start) && (1880..=2100).contains(&end) && start <= end {
        Some((start, end))
    } else {
        None
    }
}

fn filter_options(pairs: &[(&str, &str)]) -> Vec<FilterOption> {
    pairs
        .iter()
        .map(|(label, value)| FilterOption {
            label: (*label).to_string(),
            value: (*value).to_string(),
        })
        .collect()
}

fn build_genres_group(category_id: &str) -> FilterGroup {
    let pairs: &[(&str, &str)] = match category_id {
        "tv" => &[
            ("全部", ""),
            ("剧情", "18"),
            ("喜剧", "35"),
            ("动作冒险", "10759"),
            ("科幻奇幻", "10765"),
            ("悬疑", "9648"),
            ("犯罪", "80"),
            ("家庭", "10751"),
            ("战争政治", "10768"),
            ("西部", "37"),
        ],
        "anime" => &[
            ("全部", ""),
            ("动作冒险", "10759"),
            ("科幻奇幻", "10765"),
            ("喜剧", "35"),
            ("剧情", "18"),
            ("悬疑", "9648"),
            ("家庭", "10751"),
            ("儿童", "10762"),
        ],
        "documentary" => &[
            ("全部", ""),
            ("历史", "36"),
            ("犯罪", "80"),
            ("战争", "10752"),
            ("音乐", "10402"),
            ("家庭", "10751"),
            ("冒险", "12"),
            ("剧情", "18"),
        ],
        "variety" => &[
            ("全部", ""),
            ("真人秀", "10764"),
            ("脱口秀", "10767"),
            ("喜剧", "35"),
            ("家庭", "10751"),
            ("音乐", "10402"),
        ],
        _ => &[
            ("全部", ""),
            ("剧情", "18"),
            ("喜剧", "35"),
            ("动作", "28"),
            ("爱情", "10749"),
            ("科幻", "878"),
            ("动画", "16"),
            ("悬疑", "9648"),
            ("惊悚", "53"),
            ("恐怖", "27"),
            ("犯罪", "80"),
            ("战争", "10752"),
            ("奇幻", "14"),
            ("冒险", "12"),
            ("历史", "36"),
            ("家庭", "10751"),
            ("音乐", "10402"),
            ("西部", "37"),
        ],
    };

    FilterGroup {
        key: "genres".to_string(),
        name: "类型".to_string(),
        options: filter_options(pairs),
    }
}

fn build_countries_group() -> FilterGroup {
    FilterGroup {
        key: "countries".to_string(),
        name: "地区".to_string(),
        options: filter_options(&[
            ("全部", ""),
            ("中国大陆", "CN"),
            ("中国香港", "HK"),
            ("中国台湾", "TW"),
            ("美国", "US"),
            ("日本", "JP"),
            ("韩国", "KR"),
            ("英国", "GB"),
            ("法国", "FR"),
            ("德国", "DE"),
            ("泰国", "TH"),
            ("印度", "IN"),
        ]),
    }
}

fn build_year_range_group() -> FilterGroup {
    FilterGroup {
        key: "year_range".to_string(),
        name: "年代".to_string(),
        options: filter_options(&[
            ("全部", ""),
            ("2026", "2026,2026"),
            ("2025", "2025,2025"),
            ("2024", "2024,2024"),
            ("2023", "2023,2023"),
            ("2022", "2022,2022"),
            ("2021", "2021,2021"),
            ("2020", "2020,2020"),
            ("2010年代", "2010,2019"),
            ("2000年代", "2000,2009"),
            ("90年代", "1990,1999"),
            ("80年代", "1980,1989"),
            ("更早", "1900,1979"),
        ]),
    }
}

fn build_sort_group() -> FilterGroup {
    FilterGroup {
        key: "sort".to_string(),
        name: "排序".to_string(),
        options: filter_options(&[
            ("近期热门", "popularity.desc"),
            ("口碑最高", "vote_average.desc"),
            ("最新上映", "release_date.desc"),
            ("热议最多", "vote_count.desc"),
        ]),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use iris_net::BoxFuture;
    use std::sync::Mutex;

    struct MockCatalogFetcher {
        response: String,
        last_url: Mutex<Option<String>>,
    }

    impl MockCatalogFetcher {
        fn new(response: &str) -> Self {
            Self {
                response: response.to_string(),
                last_url: Mutex::new(None),
            }
        }
    }

    impl HttpFetcher for MockCatalogFetcher {
        fn get_text<'a>(
            &'a self,
            url: &'a str,
            _headers: &'a [HeaderEntry],
            _cancel: CancellationToken,
        ) -> BoxFuture<'a, Result<String, IrisError>> {
            *self.last_url.lock().unwrap() = Some(url.to_string());
            let body = self.response.clone();
            Box::pin(async move { Ok(body) })
        }
    }

    #[test]
    fn catalog_home_has_five_categories_and_four_filters() {
        let home = tmdb_catalog_home();
        let ids: Vec<&str> = home.categories.iter().map(|c| c.id.as_str()).collect();
        assert_eq!(ids, vec!["movie", "tv", "anime", "documentary", "variety"]);
        for id in ids {
            let groups = &home.filters[id];
            assert_eq!(groups.len(), 4);
            assert_eq!(groups[0].key, "genres");
            assert_eq!(groups[1].key, "countries");
            assert_eq!(groups[2].key, "year_range");
            assert_eq!(groups[3].key, "sort");
        }
    }

    #[test]
    fn discover_url_encodes_category_genres_dates_and_sort_rules() {
        let cfg = TmdbConfig {
            api_key: "key123".to_string(),
            ..Default::default()
        };

        let mut anime_filters = BTreeMap::new();
        anime_filters.insert("genres".into(), "10759".into());
        anime_filters.insert("countries".into(), "JP".into());
        anime_filters.insert("year_range".into(), "2020,2020".into());
        anime_filters.insert("sort".into(), "vote_average.desc".into());
        let (anime_url, _) = build_tmdb_discover_url(&cfg, "anime", &anime_filters, 2).unwrap();
        assert!(anime_url.contains("/discover/tv?"));
        assert!(anime_url.contains("with_genres=16%2C10759"));
        assert!(anime_url.contains("with_origin_country=JP"));
        assert!(anime_url.contains("first_air_date.gte=2020-01-01"));
        assert!(anime_url.contains("first_air_date.lte=2020-12-31"));
        assert!(anime_url.contains("sort_by=vote_average.desc"));
        assert!(anime_url.contains("vote_count.gte=100"));
        assert!(anime_url.contains("page=2"));

        let mut doc_filters = BTreeMap::new();
        doc_filters.insert("sort".into(), "release_date.desc".into());
        let (doc_url, _) =
            build_tmdb_discover_url(&cfg, "documentary", &doc_filters, 999).unwrap();
        assert!(doc_url.contains("/discover/movie?"));
        assert!(doc_url.contains("with_genres=99"));
        assert!(doc_url.contains("sort_by=primary_release_date.desc"));
        assert!(doc_url.contains("vote_count.gte=5"));
        assert!(doc_url.contains("page=500"));

        let (tv_url, _) = build_tmdb_discover_url(&cfg, "tv", &BTreeMap::new(), 1).unwrap();
        assert!(tv_url.contains("without_genres=16%2C99%2C10764%2C10767"));

        let (var_url, _) =
            build_tmdb_discover_url(&cfg, "variety", &BTreeMap::new(), 1).unwrap();
        assert!(var_url.contains("with_genres=10764%7C10767"));
    }

    #[tokio::test]
    async fn fetch_tmdb_catalog_maps_items_and_capped_page_count() {
        let fetcher = MockCatalogFetcher::new(
            r#"{
                "page": 1,
                "total_pages": 820,
                "results": [
                    {"id": 603, "title": "黑客帝国", "poster_path": "/m.jpg", "release_date": "1999-03-31", "vote_average": 8.2, "genre_ids": [28, 878]}
                ]
            }"#,
        );
        let cfg = TmdbConfig {
            api_key: "key123".to_string(),
            ..Default::default()
        };
        let page = fetch_tmdb_catalog(&fetcher, &cfg, "movie", &BTreeMap::new(), 1, CancellationToken::new())
            .await
            .unwrap();
        assert_eq!(page.page, 1);
        assert_eq!(page.page_count, Some(500));
        assert_eq!(page.items.len(), 1);
        assert_eq!(page.items[0].media_key.item_id, "movie:603");
        assert_eq!(page.items[0].year.as_deref(), Some("1999"));
    }
}
