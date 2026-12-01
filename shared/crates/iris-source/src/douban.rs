//! Native Douban recommendation fetcher and parser.

use std::collections::{BTreeMap, HashSet};

use iris_model::{HeaderEntry, IrisError, MediaCard, MediaKey, MediaPage};
use iris_net::HttpFetcher;
use serde::Deserialize;
use serde_json::Value;
use tokio_util::sync::CancellationToken;
use url::Url;

pub const DOUBAN_CONFIG_ID: &str = "builtin-douban";
pub const DOUBAN_SITE_KEY: &str = "douban";
pub const DOUBAN_PAGE_LIMIT: u32 = 20;

const DOUBAN_SEARCH_SUBJECTS_URL: &str = "https://movie.douban.com/j/search_subjects";
const DOUBAN_USER_AGENT: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
const DOUBAN_REFERER: &str = "https://movie.douban.com/";

#[derive(Debug, Deserialize)]
struct DoubanSearchResponse {
    #[serde(default)]
    subjects: Vec<DoubanSubject>,
}

#[derive(Debug, Deserialize)]
struct DoubanSubject {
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
    #[serde(default)]
    is_new: bool,
}

/// Upgrades a Douban thumbnail poster URL (`/view/photo/s_ratio_poster/`) to HD (`/view/photo/l/`).
pub fn upgrade_douban_poster_hd(url: &str) -> String {
    url.replace("/view/photo/s_ratio_poster/", "/view/photo/l/")
}

/// Normalizes and validates a Douban recommendation category key.
pub fn normalize_douban_category(category: &str) -> Result<&'static str, IrisError> {
    match category.trim().to_ascii_lowercase().as_str() {
        "" | "all" | "全部" => Ok("all"),
        "movie" | "电影" => Ok("movie"),
        "tv" | "剧集" | "电视剧" => Ok("tv"),
        "variety" | "综艺" => Ok("variety"),
        "anime" | "动漫" => Ok("anime"),
        "documentary" | "纪录片" => Ok("documentary"),
        "short_drama" | "短剧" => Ok("short_drama"),
        other => Err(IrisError::InvalidInput(format!(
            "unsupported douban category '{other}', expected one of: all, movie, tv, variety, anime, documentary, short_drama"
        ))),
    }
}

/// Builds the Douban `search_subjects` URL for a concrete single category (`movie`, `tv`, `variety`, `anime`).
pub fn build_douban_search_url(category: &str, page: u32) -> Result<String, IrisError> {
    let (subject_type, tag) = match category.trim().to_ascii_lowercase().as_str() {
        "movie" => ("movie", "热门"),
        "tv" => ("tv", "热门"),
        "variety" => ("tv", "综艺"),
        "anime" => ("tv", "日本动画"),
        other => {
            return Err(IrisError::InvalidInput(format!(
                "unsupported single douban category '{other}'"
            )));
        }
    };

    let page_num = page.max(1);
    let page_start = (page_num - 1).saturating_mul(DOUBAN_PAGE_LIMIT);

    let mut url = Url::parse(DOUBAN_SEARCH_SUBJECTS_URL)
        .map_err(|e| IrisError::Internal(format!("invalid douban base url: {e}")))?;
    url.query_pairs_mut()
        .append_pair("type", subject_type)
        .append_pair("tag", tag)
        .append_pair("sort", "recommend")
        .append_pair("page_limit", &DOUBAN_PAGE_LIMIT.to_string())
        .append_pair("page_start", &page_start.to_string());

    Ok(url.into())
}

/// Standard desktop browser headers required by Douban's public JSON endpoint.
pub fn douban_request_headers() -> Vec<HeaderEntry> {
    vec![
        HeaderEntry {
            name: "User-Agent".to_string(),
            value: DOUBAN_USER_AGENT.to_string(),
        },
        HeaderEntry {
            name: "Referer".to_string(),
            value: DOUBAN_REFERER.to_string(),
        },
        HeaderEntry {
            name: "Accept".to_string(),
            value: "application/json, text/plain, */*".to_string(),
        },
    ]
}

/// Parses a raw Douban `search_subjects` JSON response into `MediaCard` items.
pub fn parse_douban_subjects_json(raw_json: &str) -> Result<Vec<MediaCard>, IrisError> {
    let payload: DoubanSearchResponse = serde_json::from_str(raw_json)
        .map_err(|e| IrisError::Parse(format!("failed to parse douban subjects json: {e}")))?;

    let mut cards = Vec::with_capacity(payload.subjects.len());
    for subject in payload.subjects {
        let item_id = match value_to_nonempty_string(&subject.id) {
            Some(id) => id,
            None => continue,
        };
        let title = subject.title.trim().to_string();
        if title.is_empty() {
            continue;
        }

        let poster_url = non_empty_trimmed(&subject.cover).map(|u| upgrade_douban_poster_hd(&u));
        let remarks = format_douban_remarks(&subject.rate, subject.is_new);
        let year = subject.year.as_ref().and_then(value_to_nonempty_string);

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

/// Fetches a page of Douban recommendations via the provided `HttpFetcher`.
pub async fn fetch_douban_subjects(
    fetcher: &dyn HttpFetcher,
    category: &str,
    page: u32,
    cancel: CancellationToken,
) -> Result<MediaPage, IrisError> {
    if cancel.is_cancelled() {
        return Err(IrisError::Cancelled);
    }

    let normalized = normalize_douban_category(category)?;
    let page_num = page.max(1);

    let items = match normalized {
        "all" => {
            let (movie_res, tv_res) = tokio::join!(
                fetch_single_category(fetcher, "movie", page_num, cancel.clone()),
                fetch_single_category(fetcher, "tv", page_num, cancel.clone()),
            );
            merge_all_results(movie_res, tv_res, &cancel)?
        }
        "documentary" | "short_drama" => {
            return crate::douban_catalog::fetch_douban_catalog(
                fetcher,
                normalized,
                &BTreeMap::new(),
                page_num,
                cancel,
            )
            .await;
        }
        other => fetch_single_category(fetcher, other, page_num, cancel).await?,
    };

    Ok(MediaPage {
        page: page_num,
        page_count: None,
        items,
    })
}

async fn fetch_single_category(
    fetcher: &dyn HttpFetcher,
    category: &str,
    page: u32,
    cancel: CancellationToken,
) -> Result<Vec<MediaCard>, IrisError> {
    let url = build_douban_search_url(category, page)?;
    let headers = douban_request_headers();
    let raw = fetcher.get_text(&url, &headers, cancel).await?;
    parse_douban_subjects_json(&raw)
}

fn merge_all_results(
    movie_res: Result<Vec<MediaCard>, IrisError>,
    tv_res: Result<Vec<MediaCard>, IrisError>,
    cancel: &CancellationToken,
) -> Result<Vec<MediaCard>, IrisError> {
    if cancel.is_cancelled() {
        return Err(IrisError::Cancelled);
    }
    match (movie_res, tv_res) {
        (Ok(movies), Ok(tvs)) => Ok(interleave_dedup(movies, tvs)),
        (Ok(movies), Err(err)) => {
            tracing::warn!(error = %err, "douban 'tv' fetch failed while aggregating 'all'");
            Ok(movies)
        }
        (Err(err), Ok(tvs)) => {
            tracing::warn!(error = %err, "douban 'movie' fetch failed while aggregating 'all'");
            Ok(tvs)
        }
        (Err(movie_err), Err(_)) => Err(movie_err),
    }
}

fn interleave_dedup(left: Vec<MediaCard>, right: Vec<MediaCard>) -> Vec<MediaCard> {
    let mut seen = HashSet::with_capacity(left.len() + right.len());
    let mut merged = Vec::with_capacity(left.len() + right.len());
    let mut left_iter = left.into_iter();
    let mut right_iter = right.into_iter();

    loop {
        let mut pushed_any = false;
        if let Some(item) = left_iter.next() {
            pushed_any = true;
            if seen.insert(item.media_key.item_id.clone()) {
                merged.push(item);
            }
        }
        if let Some(item) = right_iter.next() {
            pushed_any = true;
            if seen.insert(item.media_key.item_id.clone()) {
                merged.push(item);
            }
        }
        if !pushed_any {
            break;
        }
    }

    merged
}

pub(crate) fn format_douban_remarks(rate: &str, is_new: bool) -> Option<String> {
    let trimmed = rate.trim();
    if !trimmed.is_empty() && trimmed != "0" && trimmed != "0.0" {
        return Some(format!("豆瓣 {trimmed}"));
    }
    if is_new {
        return Some("新片".to_string());
    }
    None
}

pub(crate) fn non_empty_trimmed(raw: &str) -> Option<String> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        None
    } else {
        Some(trimmed.to_string())
    }
}

pub(crate) fn value_to_nonempty_string(val: &Value) -> Option<String> {
    match val {
        Value::String(s) => non_empty_trimmed(s),
        Value::Number(n) => Some(n.to_string()),
        _ => None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use iris_net::{BoxFuture, IrisHttpClient, NetConfig};
    use std::sync::Mutex;

    struct MockDoubanFetcher {
        handler: Box<dyn Fn(&str, &[HeaderEntry]) -> Result<String, IrisError> + Send + Sync>,
        recorded_urls: Mutex<Vec<String>>,
    }

    impl MockDoubanFetcher {
        fn new<F>(handler: F) -> Self
        where
            F: Fn(&str, &[HeaderEntry]) -> Result<String, IrisError> + Send + Sync + 'static,
        {
            Self {
                handler: Box::new(handler),
                recorded_urls: Mutex::new(Vec::new()),
            }
        }
    }

    impl HttpFetcher for MockDoubanFetcher {
        fn get_text<'a>(
            &'a self,
            url: &'a str,
            headers: &'a [HeaderEntry],
            cancel: CancellationToken,
        ) -> BoxFuture<'a, Result<String, IrisError>> {
            let url_owned = url.to_string();
            let headers_owned = headers.to_vec();
            Box::pin(async move {
                if cancel.is_cancelled() {
                    return Err(IrisError::Cancelled);
                }
                self.recorded_urls
                    .lock()
                    .expect("lock")
                    .push(url_owned.clone());
                (self.handler)(&url_owned, &headers_owned)
            })
        }
    }

    #[test]
    fn normalize_douban_category_accepts_english_and_chinese_aliases() {
        assert_eq!(normalize_douban_category("").unwrap(), "all");
        assert_eq!(normalize_douban_category("ALL").unwrap(), "all");
        assert_eq!(normalize_douban_category(" 全部 ").unwrap(), "all");
        assert_eq!(normalize_douban_category("电影").unwrap(), "movie");
        assert_eq!(normalize_douban_category("剧集").unwrap(), "tv");
        assert_eq!(normalize_douban_category("电视剧").unwrap(), "tv");
        assert_eq!(normalize_douban_category("综艺").unwrap(), "variety");
        assert_eq!(normalize_douban_category("动漫").unwrap(), "anime");
        assert_eq!(normalize_douban_category("documentary").unwrap(), "documentary");
        assert_eq!(normalize_douban_category("纪录片").unwrap(), "documentary");
        assert_eq!(normalize_douban_category("short_drama").unwrap(), "short_drama");
        assert_eq!(normalize_douban_category("短剧").unwrap(), "short_drama");
        assert!(matches!(
            normalize_douban_category("未知"),
            Err(IrisError::InvalidInput(_))
        ));
    }

    #[test]
    fn upgrade_douban_poster_hd_rewrites_ratio_poster_path() {
        let low = "https://img9.doubanio.com/view/photo/s_ratio_poster/public/p2914698334.jpg";
        let hd = upgrade_douban_poster_hd(low);
        assert_eq!(
            hd,
            "https://img9.doubanio.com/view/photo/l/public/p2914698334.jpg"
        );
        let unchanged = "https://img9.doubanio.com/p2914698334.jpg";
        assert_eq!(upgrade_douban_poster_hd(unchanged), unchanged);
    }

    #[test]
    fn build_douban_urls_for_all_categories() {
        let movie = build_douban_search_url("movie", 1).expect("movie url");
        assert!(movie.contains("type=movie"));
        assert!(movie.contains("sort=recommend"));
        assert!(movie.contains("page_limit=20"));
        assert!(movie.contains("page_start=0"));

        let tv_p2 = build_douban_search_url("tv", 2).expect("tv url");
        assert!(tv_p2.contains("type=tv"));
        assert!(tv_p2.contains("page_start=20"));

        let variety = build_douban_search_url("variety", 1).expect("variety url");
        assert!(variety.contains("type=tv"));
        assert!(variety.contains("tag=%E7%BB%BC%E8%89%BA"));

        let anime = build_douban_search_url("anime", 1).expect("anime url");
        assert!(anime.contains("type=tv"));
        assert!(anime.contains("tag=%E6%97%A5%E6%9C%AC%E5%8A%A8%E7%94%BB"));

        let err = build_douban_search_url("unknown", 1).expect_err("unknown should fail");
        assert!(matches!(err, IrisError::InvalidInput(_)));
    }

    #[test]
    fn parse_douban_subjects_maps_fields_and_skips_invalid() {
        let raw = r#"{
            "subjects": [
                {
                    "id": "36151692",
                    "title": "好东西",
                    "rate": "9.1",
                    "cover": "https://img9.doubanio.com/view/photo/s_ratio_poster/public/p2914698334.jpg",
                    "year": "2024",
                    "is_new": false
                },
                {
                    "id": 1292052,
                    "title": "新片未评分",
                    "rate": "",
                    "cover": "",
                    "is_new": true
                },
                {
                    "id": "",
                    "title": "缺少ID应跳过",
                    "rate": "8.0"
                }
            ]
        }"#;

        let cards = parse_douban_subjects_json(raw).expect("parse subjects");
        assert_eq!(cards.len(), 2);
        assert_eq!(cards[0].media_key.config_id, DOUBAN_CONFIG_ID);
        assert_eq!(cards[0].media_key.site_key, DOUBAN_SITE_KEY);
        assert_eq!(cards[0].media_key.item_id, "36151692");
        assert_eq!(cards[0].title, "好东西");
        assert_eq!(
            cards[0].poster_url.as_deref(),
            Some("https://img9.doubanio.com/view/photo/l/public/p2914698334.jpg")
        );
        assert_eq!(cards[0].remarks.as_deref(), Some("豆瓣 9.1"));
        assert_eq!(cards[0].year.as_deref(), Some("2024"));
        assert!(!cards[0].is_folder);

        assert_eq!(cards[1].media_key.item_id, "1292052");
        assert_eq!(cards[1].poster_url, None);
        assert_eq!(cards[1].remarks.as_deref(), Some("新片"));
    }

    #[tokio::test]
    async fn fetch_douban_all_interleaves_and_tolerates_single_failure() {
        let fetcher = MockDoubanFetcher::new(|url, headers| {
            assert!(headers.iter().any(|h| h.name == "Referer" && h.value == DOUBAN_REFERER));
            assert!(headers.iter().any(|h| h.name == "User-Agent" && h.value.contains("Mozilla/5.0")));
            if url.contains("type=movie") {
                Ok(r#"{"subjects":[{"id":"m1","title":"电影1","rate":"8.5","cover":"https://img/m1.jpg"},{"id":"m2","title":"电影2","rate":"7.8","cover":"https://img/m2.jpg"}]}"#.to_string())
            } else {
                Ok(r#"{"subjects":[{"id":"t1","title":"剧集1","rate":"9.0","cover":"https://img/t1.jpg"},{"id":"m1","title":"重复条目","rate":"8.5","cover":"https://img/m1.jpg"}]}"#.to_string())
            }
        });

        let page = fetch_douban_subjects(&fetcher, "all", 1, CancellationToken::new())
            .await
            .expect("fetch all");
        assert_eq!(page.page, 1);
        let ids: Vec<&str> = page.items.iter().map(|c| c.media_key.item_id.as_str()).collect();
        assert_eq!(ids, vec!["m1", "t1", "m2"]);

        let partial_fetcher = MockDoubanFetcher::new(|url, _| {
            if url.contains("type=movie") {
                Err(IrisError::Network("movie endpoint down".to_string()))
            } else {
                Ok(r#"{"subjects":[{"id":"t1","title":"剧集1","rate":"9.0","cover":"https://img/t1.jpg"}]}"#.to_string())
            }
        });
        let partial = fetch_douban_subjects(&partial_fetcher, "", 1, CancellationToken::new())
            .await
            .expect("partial success should still return tv");
        assert_eq!(partial.items.len(), 1);
        assert_eq!(partial.items[0].media_key.item_id, "t1");
    }

    #[tokio::test]
    #[ignore = "live network probe against movie.douban.com"]
    async fn live_probe_douban_movie_and_tv() {
        let proxy_url = std::env::var("IRIS_TEST_PROXY")
            .ok()
            .filter(|s| !s.trim().is_empty());
        let client = IrisHttpClient::new(NetConfig {
            timeout_ms: 15_000,
            proxy_url,
            user_agent: DOUBAN_USER_AGENT.to_string(),
        })
        .expect("build http client");

        let movies = fetch_douban_subjects(&client, "movie", 1, CancellationToken::new())
            .await
            .expect("fetch live douban movies");
        println!("live douban movies count = {}", movies.items.len());
        for card in movies.items.iter().take(5) {
            println!(
                "  movie: [{}] {} ({:?}) poster={:?}",
                card.media_key.item_id, card.title, card.remarks, card.poster_url
            );
        }
        assert!(!movies.items.is_empty(), "expected non-empty douban movies");

        let tvs = fetch_douban_subjects(&client, "tv", 1, CancellationToken::new())
            .await
            .expect("fetch live douban tv");
        println!("live douban tv count = {}", tvs.items.len());
        for card in tvs.items.iter().take(5) {
            println!(
                "  tv: [{}] {} ({:?}) poster={:?}",
                card.media_key.item_id, card.title, card.remarks, card.poster_url
            );
        }
        assert!(!tvs.items.is_empty(), "expected non-empty douban tv");
    }
}
