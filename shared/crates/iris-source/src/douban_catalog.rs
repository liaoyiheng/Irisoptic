//! Built-in Douban catalog home metadata and `new_search_subjects` multi-filter fetcher.

use std::collections::BTreeMap;

use iris_model::{
    CategoryItem, FilterGroup, FilterOption, IrisError, MediaCard, MediaKey, MediaPage,
    SiteHomeData,
};
use iris_net::HttpFetcher;
use serde::Deserialize;
use serde_json::Value;
use tokio_util::sync::CancellationToken;
use url::Url;

use crate::douban::{
    DOUBAN_CONFIG_ID, DOUBAN_PAGE_LIMIT, DOUBAN_SITE_KEY, douban_request_headers,
    format_douban_remarks, non_empty_trimmed, upgrade_douban_poster_hd, value_to_nonempty_string,
};

const DOUBAN_NEW_SEARCH_SUBJECTS_URL: &str = "https://movie.douban.com/j/new_search_subjects";

#[derive(Debug, Deserialize)]
struct DoubanCatalogResponse {
    #[serde(default)]
    data: Vec<DoubanCatalogItem>,
}

#[derive(Debug, Deserialize)]
struct DoubanCatalogItem {
    #[serde(default)]
    id: Value,
    #[serde(default)]
    title: String,
    #[serde(default)]
    rate: String,
    #[serde(default)]
    cover: String,
    #[serde(default)]
    year: Option<Value>,
}

/// Returns built-in Douban catalog categories and multi-dimensional filter groups.
/// `recommendations` is intentionally empty; clients load the first category via `site_list`.
pub fn douban_catalog_home() -> SiteHomeData {
    let category_defs: [(&str, &str); 6] = [
        ("movie", "电影"),
        ("tv", "电视剧"),
        ("variety", "综艺"),
        ("anime", "动漫"),
        ("documentary", "纪录片"),
        ("short_drama", "短剧"),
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

/// Maps a Douban catalog `category_id` to its `new_search_subjects` `tags` query parameter.
fn category_id_to_tag(category_id: &str) -> Result<&'static str, IrisError> {
    match category_id.trim().to_ascii_lowercase().as_str() {
        "movie" | "电影" => Ok("电影"),
        "tv" | "电视剧" | "剧集" => Ok("电视剧"),
        "variety" | "综艺" => Ok("综艺"),
        "anime" | "动漫" => Ok("动漫"),
        "documentary" | "纪录片" => Ok("纪录片"),
        "short_drama" | "短剧" => Ok("短剧"),
        other => Err(IrisError::InvalidInput(format!(
            "unsupported douban catalog category '{other}'"
        ))),
    }
}

/// Builds the Douban `new_search_subjects` URL for a catalog category, filter map, and 1-based page.
pub fn build_douban_catalog_url(
    category_id: &str,
    filters: &BTreeMap<String, String>,
    page: u32,
) -> Result<String, IrisError> {
    let tag = category_id_to_tag(category_id)?;
    let sort = filters
        .get("sort")
        .map(|s| s.trim())
        .filter(|s| !s.is_empty())
        .unwrap_or("U");
    let genres = filters.get("genres").map(|s| s.trim()).unwrap_or("");
    let countries = filters.get("countries").map(|s| s.trim()).unwrap_or("");
    let year_range = filters.get("year_range").map(|s| s.trim()).unwrap_or("");

    let page_num = page.max(1);
    let start = (page_num - 1).saturating_mul(DOUBAN_PAGE_LIMIT);

    let mut url = Url::parse(DOUBAN_NEW_SEARCH_SUBJECTS_URL)
        .map_err(|e| IrisError::Internal(format!("invalid douban catalog base url: {e}")))?;
    {
        let mut pairs = url.query_pairs_mut();
        pairs
            .append_pair("sort", sort)
            .append_pair("range", "0,10")
            .append_pair("tags", tag);
        if !genres.is_empty() {
            pairs.append_pair("genres", genres);
        }
        if !countries.is_empty() {
            pairs.append_pair("countries", countries);
        }
        if !year_range.is_empty() {
            pairs.append_pair("year_range", year_range);
        }
        pairs
            .append_pair("start", &start.to_string())
            .append_pair("limit", &DOUBAN_PAGE_LIMIT.to_string());
    }

    Ok(url.into())
}

/// Parses a raw Douban `new_search_subjects` JSON response (`{"data":[...]}`) into `MediaCard` items.
pub fn parse_douban_catalog_json(raw_json: &str) -> Result<Vec<MediaCard>, IrisError> {
    let payload: DoubanCatalogResponse = serde_json::from_str(raw_json)
        .map_err(|e| IrisError::Parse(format!("failed to parse douban catalog json: {e}")))?;

    let mut cards = Vec::with_capacity(payload.data.len());
    for item in payload.data {
        let Some(item_id) = value_to_nonempty_string(&item.id) else {
            continue;
        };
        let title = item.title.trim().to_string();
        if title.is_empty() {
            continue;
        }

        let poster_url = non_empty_trimmed(&item.cover).map(|u| upgrade_douban_poster_hd(&u));
        let remarks = format_douban_remarks(&item.rate, false);
        let year = item.year.as_ref().and_then(value_to_nonempty_string);

        cards.push(MediaCard {
            media_key: MediaKey {
                config_id: DOUBAN_CONFIG_ID.to_string(),
                site_key: DOUBAN_SITE_KEY.to_string(),
                item_id,
            },
            title,
            poster_url,
            remarks,
            year,
            is_folder: false,
        });
    }

    Ok(cards)
}

/// Fetches a paginated, filtered Douban catalog page via `new_search_subjects`.
pub async fn fetch_douban_catalog(
    fetcher: &dyn HttpFetcher,
    category_id: &str,
    filters: &BTreeMap<String, String>,
    page: u32,
    cancel: CancellationToken,
) -> Result<MediaPage, IrisError> {
    if cancel.is_cancelled() {
        return Err(IrisError::Cancelled);
    }

    let page_num = page.max(1);
    let url = build_douban_catalog_url(category_id, filters, page_num)?;
    let headers = douban_request_headers();
    let raw = fetcher.get_text(&url, &headers, cancel).await?;
    let items = parse_douban_catalog_json(&raw)?;

    Ok(MediaPage {
        page: page_num,
        page_count: None,
        items,
    })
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
        "variety" => &[
            ("全部", ""), ("真人秀", "真人秀"), ("脱口秀", "脱口秀"), ("音乐", "音乐"),
            ("喜剧", "喜剧"), ("爱情", "爱情"), ("家庭", "家庭"), ("运动", "运动"),
        ],
        "anime" => &[
            ("全部", ""), ("动画", "动画"), ("奇幻", "奇幻"), ("冒险", "冒险"), ("动作", "动作"),
            ("喜剧", "喜剧"), ("科幻", "科幻"), ("悬疑", "悬疑"), ("爱情", "爱情"), ("剧情", "剧情"),
        ],
        "documentary" => &[
            ("全部", ""), ("纪录片", "纪录片"), ("历史", "历史"), ("传记", "传记"), ("犯罪", "犯罪"),
            ("战争", "战争"), ("音乐", "音乐"), ("运动", "运动"), ("家庭", "家庭"),
        ],
        "short_drama" => &[
            ("全部", ""), ("剧情", "剧情"), ("爱情", "爱情"), ("喜剧", "喜剧"),
            ("悬疑", "悬疑"), ("古装", "古装"), ("奇幻", "奇幻"), ("动作", "动作"),
        ],
        _ => &[
            ("全部", ""), ("剧情", "剧情"), ("喜剧", "喜剧"), ("动作", "动作"), ("爱情", "爱情"),
            ("科幻", "科幻"), ("动画", "动画"), ("悬疑", "悬疑"), ("惊悚", "惊悚"), ("恐怖", "恐怖"),
            ("犯罪", "犯罪"), ("战争", "战争"), ("奇幻", "奇幻"), ("冒险", "冒险"), ("历史", "历史"),
            ("古装", "古装"), ("家庭", "家庭"), ("传记", "传记"),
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
            ("全部", ""), ("中国大陆", "中国大陆"), ("美国", "美国"), ("中国香港", "中国香港"),
            ("中国台湾", "中国台湾"), ("日本", "日本"), ("韩国", "韩国"), ("英国", "英国"),
            ("法国", "法国"), ("德国", "德国"), ("印度", "印度"), ("泰国", "泰国"),
        ]),
    }
}

fn build_year_range_group() -> FilterGroup {
    FilterGroup {
        key: "year_range".to_string(),
        name: "年代".to_string(),
        options: filter_options(&[
            ("全部", ""), ("2026", "2026,2026"), ("2025", "2025,2025"), ("2024", "2024,2024"),
            ("2023", "2023,2023"), ("2022", "2022,2022"), ("2021", "2021,2021"), ("2020", "2020,2020"),
            ("2010年代", "2010,2019"), ("2000年代", "2000,2009"), ("90年代", "1990,1999"),
            ("80年代", "1980,1989"), ("更早", "1900,1979"),
        ]),
    }
}

fn build_sort_group() -> FilterGroup {
    FilterGroup {
        key: "sort".to_string(),
        name: "排序".to_string(),
        options: filter_options(&[
            ("近期热门", "U"),
            ("标记最多", "T"),
            ("评分最高", "S"),
            ("最新上映", "R"),
        ]),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::douban::fetch_douban_subjects;
    use iris_model::HeaderEntry;
    use iris_net::BoxFuture;
    use std::sync::Mutex;

    struct MockCatalogFetcher {
        handler: Box<dyn Fn(&str) -> Result<String, IrisError> + Send + Sync>,
        urls: Mutex<Vec<String>>,
    }

    impl MockCatalogFetcher {
        fn new<F>(handler: F) -> Self
        where
            F: Fn(&str) -> Result<String, IrisError> + Send + Sync + 'static,
        {
            Self {
                handler: Box::new(handler),
                urls: Mutex::new(Vec::new()),
            }
        }
    }

    impl HttpFetcher for MockCatalogFetcher {
        fn get_text<'a>(
            &'a self,
            url: &'a str,
            _headers: &'a [HeaderEntry],
            cancel: CancellationToken,
        ) -> BoxFuture<'a, Result<String, IrisError>> {
            let owned = url.to_string();
            Box::pin(async move {
                if cancel.is_cancelled() {
                    return Err(IrisError::Cancelled);
                }
                self.urls.lock().expect("lock").push(owned.clone());
                (self.handler)(&owned)
            })
        }
    }

    #[test]
    fn douban_catalog_home_defines_six_categories_and_four_filter_groups_each() {
        let home = douban_catalog_home();
        let ids: Vec<&str> = home.categories.iter().map(|c| c.id.as_str()).collect();
        let names: Vec<&str> = home.categories.iter().map(|c| c.name.as_str()).collect();
        assert_eq!(
            ids,
            vec!["movie", "tv", "variety", "anime", "documentary", "short_drama"]
        );
        assert_eq!(
            names,
            vec!["电影", "电视剧", "综艺", "动漫", "纪录片", "短剧"]
        );
        assert!(home.recommendations.is_empty());

        for id in ids {
            let groups = home.filters.get(id).expect("category filters");
            let keys: Vec<&str> = groups.iter().map(|g| g.key.as_str()).collect();
            assert_eq!(keys, vec!["genres", "countries", "year_range", "sort"]);
            let sort_vals: Vec<&str> = groups[3].options.iter().map(|o| o.value.as_str()).collect();
            assert_eq!(sort_vals, vec!["U", "T", "S", "R"]);
        }
    }

    #[test]
    fn build_douban_catalog_url_encodes_filters_and_pagination() {
        let mut filters = BTreeMap::new();
        filters.insert("genres".to_string(), "科幻".to_string());
        filters.insert("countries".to_string(), "美国".to_string());
        filters.insert("year_range".to_string(), "2024,2024".to_string());
        filters.insert("sort".to_string(), "S".to_string());

        let url = build_douban_catalog_url("movie", &filters, 2).expect("build url");
        let parsed = Url::parse(&url).expect("valid url");
        let query: BTreeMap<String, String> = parsed.query_pairs().into_owned().collect();

        assert_eq!(parsed.path(), "/j/new_search_subjects");
        assert_eq!(query.get("sort").map(String::as_str), Some("S"));
        assert_eq!(query.get("range").map(String::as_str), Some("0,10"));
        assert_eq!(query.get("tags").map(String::as_str), Some("电影"));
        assert_eq!(query.get("genres").map(String::as_str), Some("科幻"));
        assert_eq!(query.get("countries").map(String::as_str), Some("美国"));
        assert_eq!(
            query.get("year_range").map(String::as_str),
            Some("2024,2024")
        );
        assert_eq!(query.get("start").map(String::as_str), Some("20"));
        assert_eq!(query.get("limit").map(String::as_str), Some("20"));

        let default_url =
            build_douban_catalog_url("short_drama", &BTreeMap::new(), 1).expect("short_drama");
        let default_q: BTreeMap<String, String> = Url::parse(&default_url)
            .expect("valid")
            .query_pairs()
            .into_owned()
            .collect();
        assert_eq!(default_q.get("sort").map(String::as_str), Some("U"));
        assert_eq!(default_q.get("tags").map(String::as_str), Some("短剧"));
        assert_eq!(default_q.get("start").map(String::as_str), Some("0"));
        assert!(!default_q.contains_key("genres"));

        assert!(matches!(
            build_douban_catalog_url("invalid", &BTreeMap::new(), 1),
            Err(IrisError::InvalidInput(_))
        ));
    }

    #[test]
    fn parse_douban_catalog_json_upgrades_poster_and_maps_fields() {
        let raw = r#"{
            "data": [
                {
                    "id": "3541415",
                    "title": "盗梦空间",
                    "rate": "9.4",
                    "cover": "https://img9.doubanio.com/view/photo/s_ratio_poster/public/p513344864.jpg"
                },
                {
                    "id": "",
                    "title": "无ID条目",
                    "rate": "8.0"
                }
            ]
        }"#;

        let cards = parse_douban_catalog_json(raw).expect("parse catalog");
        assert_eq!(cards.len(), 1);
        assert_eq!(cards[0].media_key.config_id, DOUBAN_CONFIG_ID);
        assert_eq!(cards[0].media_key.site_key, DOUBAN_SITE_KEY);
        assert_eq!(cards[0].media_key.item_id, "3541415");
        assert_eq!(cards[0].title, "盗梦空间");
        assert_eq!(
            cards[0].poster_url.as_deref(),
            Some("https://img9.doubanio.com/view/photo/l/public/p513344864.jpg")
        );
        assert_eq!(cards[0].remarks.as_deref(), Some("豆瓣 9.4"));
    }

    #[tokio::test]
    async fn fetch_douban_catalog_and_extended_subjects_route_to_new_search_subjects() {
        let fetcher = MockCatalogFetcher::new(|_url| {
            Ok(r#"{"data":[{"id":"1001","title":"地球脉动","rate":"9.7","cover":"https://img2.doubanio.com/view/photo/s_ratio_poster/public/p1.jpg"}]}"#.to_string())
        });

        let page = fetch_douban_subjects(&fetcher, "documentary", 1, CancellationToken::new())
            .await
            .expect("fetch documentary");
        assert_eq!(page.items.len(), 1);
        assert_eq!(page.items[0].title, "地球脉动");
        assert_eq!(
            page.items[0].poster_url.as_deref(),
            Some("https://img2.doubanio.com/view/photo/l/public/p1.jpg")
        );

        let recorded = fetcher.urls.lock().expect("lock");
        assert!(recorded[0].contains("/j/new_search_subjects"));
        assert!(recorded[0].contains("tags=%E7%BA%AA%E5%BD%95%E7%89%87"));
    }
}
