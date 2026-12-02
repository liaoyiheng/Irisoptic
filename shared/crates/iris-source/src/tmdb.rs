//! TMDB API v3/v4 client helpers, connectivity test, and multi-section home feed.

use std::collections::HashSet;
use std::time::Instant;

use iris_model::{
    HeaderEntry, IrisError, MediaCard, MediaKey, TmdbConfig, TmdbHomeFeed, TmdbTestResult,
};
use iris_net::{HttpFetcher, HttpRequest};
use serde::Deserialize;
use serde::de::DeserializeOwned;
use serde_json::Value;
use tokio_util::sync::CancellationToken;
use url::Url;

pub const TMDB_CONFIG_ID: &str = "builtin-tmdb";
pub const TMDB_SITE_KEY: &str = "tmdb";
pub const TMDB_DEFAULT_API_BASE: &str = "https://api.themoviedb.org/3";
pub const TMDB_DEFAULT_IMAGE_BASE: &str = "https://image.tmdb.org/t/p";
pub const TMDB_DEFAULT_REGION: &str = "CN";
pub const TMDB_DEFAULT_LANGUAGE: &str = "zh-CN";
pub const TMDB_KEY_MISSING_PREFIX: &str = "TMDB_KEY_MISSING:";

const SYNOPSIS_MAX_CHARS: usize = 180;

#[derive(Debug, Deserialize)]
pub(crate) struct TmdbPagedResponse {
    #[serde(default)]
    pub page: u32,
    #[serde(default)]
    pub total_pages: u32,
    #[serde(default)]
    pub results: Vec<TmdbListItem>,
}

#[derive(Debug, Deserialize)]
pub(crate) struct TmdbListItem {
    #[serde(default)]
    pub id: u64,
    #[serde(default)]
    pub media_type: Option<String>,
    #[serde(default)]
    pub title: Option<String>,
    #[serde(default)]
    pub name: Option<String>,
    #[serde(default)]
    pub original_title: Option<String>,
    #[serde(default)]
    pub original_name: Option<String>,
    #[serde(default)]
    pub overview: Option<String>,
    #[serde(default)]
    pub poster_path: Option<String>,
    #[serde(default)]
    pub backdrop_path: Option<String>,
    #[serde(default)]
    pub release_date: Option<String>,
    #[serde(default)]
    pub first_air_date: Option<String>,
    #[serde(default)]
    pub vote_average: f64,
    #[serde(default)]
    pub genre_ids: Vec<u32>,
}

/// Parses `"movie:550"` or `"tv:1399"` into `(media_type, tmdb_id)`.
pub fn parse_tmdb_item_id(raw: &str) -> Option<(&str, u64)> {
    let (kind, id_raw) = raw.trim().split_once(':')?;
    let kind = kind.trim();
    if kind != "movie" && kind != "tv" {
        return None;
    }
    let id = id_raw.trim().parse::<u64>().ok().filter(|&v| v > 0)?;
    Some((kind, id))
}

/// Normalizes a TMDB region code; empty or `"ALL"` returns `None` (global).
pub fn normalize_tmdb_region(raw: &str) -> Option<String> {
    let upper = raw.trim().to_ascii_uppercase();
    if upper.is_empty() || upper == "ALL" {
        return None;
    }
    if upper.len() == 2 && upper.chars().all(|c| c.is_ascii_uppercase()) {
        Some(upper)
    } else {
        None
    }
}

pub(crate) fn effective_tmdb_language(config: &TmdbConfig) -> String {
    let trimmed = config.language.trim();
    if trimmed.is_empty() {
        TMDB_DEFAULT_LANGUAGE.to_string()
    } else {
        trimmed.to_string()
    }
}

/// Builds an authenticated TMDB v3/v4 HTTP request URL and headers.
pub fn build_tmdb_request(
    config: &TmdbConfig,
    path: &str,
    extra_params: &[(&str, &str)],
) -> Result<(String, Vec<HeaderEntry>), IrisError> {
    let key = config.api_key.trim();
    if key.is_empty() {
        return Err(IrisError::InvalidInput(format!(
            "{TMDB_KEY_MISSING_PREFIX} 请先在设置中配置 TMDB API Key"
        )));
    }

    let base = config.api_base_url.trim().trim_end_matches('/');
    let base = if base.is_empty() {
        TMDB_DEFAULT_API_BASE
    } else {
        base
    };
    let clean_path = if path.starts_with('/') {
        path.to_string()
    } else {
        format!("/{path}")
    };

    let mut url = Url::parse(&format!("{base}{clean_path}"))
        .map_err(|e| IrisError::InvalidInput(format!("invalid TMDB api url: {e}")))?;

    let mut headers = vec![HeaderEntry {
        name: "Accept".to_string(),
        value: "application/json".to_string(),
    }];

    let is_v4_token = key.contains('.') && key.len() > 40;
    {
        let mut pairs = url.query_pairs_mut();
        if is_v4_token {
            headers.push(HeaderEntry {
                name: "Authorization".to_string(),
                value: format!("Bearer {key}"),
            });
        } else {
            pairs.append_pair("api_key", key);
        }
        for (k, v) in extra_params {
            let k_trim = k.trim();
            let v_trim = v.trim();
            if !k_trim.is_empty() && !v_trim.is_empty() {
                pairs.append_pair(k_trim, v_trim);
            }
        }
    }

    Ok((url.into(), headers))
}

/// Constructs a TMDB image URL for a given size (e.g. `w780`, `original`, `w500`, `w185`).
pub fn tmdb_image_url(config: &TmdbConfig, size: &str, path_opt: Option<&str>) -> Option<String> {
    let raw = path_opt?.trim();
    if raw.is_empty() {
        return None;
    }
    if raw.starts_with("http://") || raw.starts_with("https://") {
        return Some(raw.to_string());
    }
    let base = config.image_base_url.trim().trim_end_matches('/');
    let base = if base.is_empty() {
        TMDB_DEFAULT_IMAGE_BASE
    } else {
        base
    };
    let clean_size = size.trim().trim_matches('/');
    let clean_path = if raw.starts_with('/') {
        raw.to_string()
    } else {
        format!("/{raw}")
    };
    Some(format!("{base}/{clean_size}{clean_path}"))
}

pub(crate) fn tmdb_genre_name(id: u32) -> Option<&'static str> {
    match id {
        28 => Some("动作"),
        12 => Some("冒险"),
        16 => Some("动画"),
        35 => Some("喜剧"),
        80 => Some("犯罪"),
        99 => Some("纪录"),
        18 => Some("剧情"),
        10751 => Some("家庭"),
        14 => Some("奇幻"),
        36 => Some("历史"),
        27 => Some("恐怖"),
        10402 => Some("音乐"),
        9648 => Some("悬疑"),
        10749 => Some("爱情"),
        878 => Some("科幻"),
        10770 => Some("电视电影"),
        53 => Some("惊悚"),
        10752 => Some("战争"),
        37 => Some("西部"),
        10759 => Some("动作冒险"),
        10762 => Some("儿童"),
        10763 => Some("新闻"),
        10764 => Some("真人秀"),
        10765 => Some("科幻奇幻"),
        10766 => Some("肥皂剧"),
        10767 => Some("脱口秀"),
        10768 => Some("战争政治"),
        _ => None,
    }
}

pub(crate) fn extract_year(date_opt: Option<&str>) -> Option<String> {
    let date = date_opt?.trim();
    if date.len() >= 4 && date.as_bytes()[..4].iter().all(|b| b.is_ascii_digit()) {
        Some(date[..4].to_string())
    } else {
        None
    }
}

pub(crate) fn non_empty_trimmed(raw: Option<&str>) -> Option<String> {
    raw.map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToOwned::to_owned)
}

fn truncate_synopsis(raw: Option<&str>) -> Option<String> {
    let text = raw.map(str::trim).filter(|s| !s.is_empty())?;
    let mut chars = text.chars();
    let collected: String = chars.by_ref().take(SYNOPSIS_MAX_CHARS).collect();
    if chars.next().is_some() {
        Some(format!("{collected}..."))
    } else {
        Some(collected)
    }
}

fn format_card_remarks(vote_average: f64, genre_ids: &[u32]) -> Option<String> {
    let score = if vote_average > 0.0 {
        Some(format!("TMDB {vote_average:.1}"))
    } else {
        None
    };
    let mut genres = Vec::with_capacity(2);
    for id in genre_ids {
        if let Some(name) = tmdb_genre_name(*id)
            && !genres.contains(&name)
        {
            genres.push(name);
            if genres.len() == 2 {
                break;
            }
        }
    }
    let genres_str = (!genres.is_empty()).then(|| genres.join("/"));
    match (score, genres_str) {
        (Some(s), Some(g)) => Some(format!("{s} · {g}")),
        (Some(s), None) => Some(s),
        (None, Some(g)) => Some(g),
        (None, None) => None,
    }
}

pub(crate) fn tmdb_list_item_to_card(
    config: &TmdbConfig,
    item: &TmdbListItem,
    default_media_type: Option<&str>,
) -> Option<MediaCard> {
    if item.id == 0 {
        return None;
    }
    let media_type = item
        .media_type
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .or(default_media_type)?;
    if media_type != "movie" && media_type != "tv" {
        return None;
    }

    let title = if media_type == "tv" {
        non_empty_trimmed(item.name.as_deref())
            .or_else(|| non_empty_trimmed(item.title.as_deref()))
            .or_else(|| non_empty_trimmed(item.original_name.as_deref()))
            .or_else(|| non_empty_trimmed(item.original_title.as_deref()))
    } else {
        non_empty_trimmed(item.title.as_deref())
            .or_else(|| non_empty_trimmed(item.name.as_deref()))
            .or_else(|| non_empty_trimmed(item.original_title.as_deref()))
            .or_else(|| non_empty_trimmed(item.original_name.as_deref()))
    }?;

    let date = if media_type == "tv" {
        item.first_air_date
            .as_deref()
            .or(item.release_date.as_deref())
    } else {
        item.release_date
            .as_deref()
            .or(item.first_air_date.as_deref())
    };

    Some(MediaCard {
        media_key: MediaKey {
            config_id: TMDB_CONFIG_ID.to_string(),
            site_key: TMDB_SITE_KEY.to_string(),
            item_id: format!("{media_type}:{}", item.id),
        },
        title,
        poster_url: tmdb_image_url(config, "w780", item.poster_path.as_deref()),
        remarks: format_card_remarks(item.vote_average, &item.genre_ids),
        year: extract_year(date),
        is_folder: false,
        backdrop_url: tmdb_image_url(config, "original", item.backdrop_path.as_deref()),
        synopsis: truncate_synopsis(item.overview.as_deref()),
    })
}

pub(crate) async fn tmdb_send_get_json<T: DeserializeOwned>(
    fetcher: &dyn HttpFetcher,
    url: String,
    headers: Vec<HeaderEntry>,
    path_label: &str,
    cancel: CancellationToken,
) -> Result<T, IrisError> {
    if cancel.is_cancelled() {
        return Err(IrisError::Cancelled);
    }
    let resp = fetcher
        .send_request(
            HttpRequest {
                method: "GET".to_string(),
                url,
                headers,
                body: None,
                follow_redirects: true,
                timeout_ms: None,
            },
            cancel,
        )
        .await?;

    if !(200..300).contains(&resp.status) {
        let status_msg = serde_json::from_slice::<Value>(&resp.body)
            .ok()
            .and_then(|v| {
                v.get("status_message")
                    .and_then(Value::as_str)
                    .map(ToOwned::to_owned)
            })
            .unwrap_or_else(|| String::from_utf8_lossy(&resp.body).trim().to_string());
        let detail = if status_msg.is_empty() {
            format!("TMDB HTTP {}", resp.status)
        } else {
            format!("TMDB HTTP {}: {status_msg}", resp.status)
        };
        return Err(IrisError::Network(detail));
    }

    serde_json::from_slice(&resp.body)
        .map_err(|e| IrisError::Parse(format!("failed to parse TMDB JSON for {path_label}: {e}")))
}

pub(crate) async fn tmdb_get_json<T: DeserializeOwned>(
    fetcher: &dyn HttpFetcher,
    config: &TmdbConfig,
    path: &str,
    extra_params: &[(&str, &str)],
    cancel: CancellationToken,
) -> Result<T, IrisError> {
    if cancel.is_cancelled() {
        return Err(IrisError::Cancelled);
    }
    let (url, headers) = build_tmdb_request(config, path, extra_params)?;
    tmdb_send_get_json(fetcher, url, headers, path, cancel).await
}

/// Tests TMDB API connectivity by calling `/configuration` and measuring latency.
pub async fn test_tmdb_connection(
    fetcher: &dyn HttpFetcher,
    config: &TmdbConfig,
    cancel: CancellationToken,
) -> Result<TmdbTestResult, IrisError> {
    if cancel.is_cancelled() {
        return Err(IrisError::Cancelled);
    }
    if config.api_key.trim().is_empty() {
        return Ok(TmdbTestResult {
            ok: false,
            message: format!("{TMDB_KEY_MISSING_PREFIX} 请先在设置中配置 TMDB API Key"),
            latency_ms: 0,
        });
    }

    let started = Instant::now();
    let res: Result<Value, IrisError> =
        tmdb_get_json(fetcher, config, "/configuration", &[], cancel).await;
    let latency_ms = started.elapsed().as_millis() as u64;

    match res {
        Ok(_) => Ok(TmdbTestResult {
            ok: true,
            message: "TMDB 连接成功".to_string(),
            latency_ms,
        }),
        Err(IrisError::Cancelled) => Err(IrisError::Cancelled),
        Err(err) => {
            let msg = err.to_string();
            let friendly = if msg.contains("401")
                || msg.contains("403")
                || msg.contains("Invalid API key")
            {
                format!("TMDB 鉴权失败，请检查 API Key 或 Read Access Token（{msg}）")
            } else {
                format!("TMDB 连接失败：{msg}")
            };
            Ok(TmdbTestResult {
                ok: false,
                message: friendly,
                latency_ms,
            })
        }
    }
}

/// Concurrently fetches the 5 TMDB home feed sections and builds the hero spotlight list.
pub async fn fetch_tmdb_home_feed(
    fetcher: &dyn HttpFetcher,
    config: &TmdbConfig,
    cancel: CancellationToken,
) -> Result<TmdbHomeFeed, IrisError> {
    if cancel.is_cancelled() {
        return Err(IrisError::Cancelled);
    }
    // Fail fast on missing key before spawning concurrent requests.
    let _ = build_tmdb_request(config, "/configuration", &[])?;

    let lang = effective_tmdb_language(config);
    let region = normalize_tmdb_region(&config.region);

    let base_params = [("language", lang.as_str()), ("page", "1")];
    let mut regional_params = vec![("language", lang.as_str()), ("page", "1")];
    if let Some(ref reg) = region {
        regional_params.push(("region", reg.as_str()));
    }

    let (r_trending, r_now, r_air, r_top, r_upcoming) = tokio::join!(
        tmdb_get_json::<TmdbPagedResponse>(
            fetcher,
            config,
            "/trending/all/week",
            &base_params,
            cancel.clone()
        ),
        tmdb_get_json::<TmdbPagedResponse>(
            fetcher,
            config,
            "/movie/now_playing",
            &regional_params,
            cancel.clone()
        ),
        tmdb_get_json::<TmdbPagedResponse>(
            fetcher,
            config,
            "/tv/on_the_air",
            &base_params,
            cancel.clone()
        ),
        tmdb_get_json::<TmdbPagedResponse>(
            fetcher,
            config,
            "/movie/top_rated",
            &regional_params,
            cancel.clone()
        ),
        tmdb_get_json::<TmdbPagedResponse>(
            fetcher,
            config,
            "/movie/upcoming",
            &regional_params,
            cancel
        ),
    );

    let results = [&r_trending, &r_now, &r_air, &r_top, &r_upcoming];
    if results
        .iter()
        .any(|r| matches!(r, Err(IrisError::Cancelled)))
    {
        return Err(IrisError::Cancelled);
    }

    let any_ok = results.iter().any(|r| r.is_ok());
    if !any_ok {
        return Err(r_trending
            .err()
            .unwrap_or_else(|| IrisError::Network("TMDB home feed failed".to_string())));
    }

    let map_section =
        |res: Result<TmdbPagedResponse, IrisError>, name: &str, default_type: Option<&str>| {
            match res {
                Ok(page) => page
                    .results
                    .iter()
                    .filter_map(|item| tmdb_list_item_to_card(config, item, default_type))
                    .collect(),
                Err(err) => {
                    tracing::warn!("tmdb home section '{name}' degraded: {err}");
                    Vec::new()
                }
            }
        };

    let trending = map_section(r_trending, "trending", None);
    let now_playing = map_section(r_now, "now_playing", Some("movie"));
    let on_the_air = map_section(r_air, "on_the_air", Some("tv"));
    let top_rated = map_section(r_top, "top_rated", Some("movie"));
    let upcoming = map_section(r_upcoming, "upcoming", Some("movie"));

    let mut hero = Vec::with_capacity(5);
    let mut seen = HashSet::new();
    for card in trending.iter().chain(now_playing.iter()) {
        if card.backdrop_url.is_some() && seen.insert(card.media_key.item_id.clone()) {
            hero.push(card.clone());
            if hero.len() == 5 {
                break;
            }
        }
    }

    Ok(TmdbHomeFeed {
        hero,
        trending,
        now_playing,
        on_the_air,
        top_rated,
        upcoming,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use iris_net::BoxFuture;
    use std::sync::Mutex;

    struct MockTmdbFetcher {
        handler: Box<dyn Fn(&str, &[HeaderEntry]) -> Result<String, IrisError> + Send + Sync>,
        calls: Mutex<Vec<(String, Vec<HeaderEntry>)>>,
    }

    impl MockTmdbFetcher {
        fn new<F>(handler: F) -> Self
        where
            F: Fn(&str, &[HeaderEntry]) -> Result<String, IrisError> + Send + Sync + 'static,
        {
            Self {
                handler: Box::new(handler),
                calls: Mutex::new(Vec::new()),
            }
        }
    }

    impl HttpFetcher for MockTmdbFetcher {
        fn get_text<'a>(
            &'a self,
            url: &'a str,
            headers: &'a [HeaderEntry],
            cancel: CancellationToken,
        ) -> BoxFuture<'a, Result<String, IrisError>> {
            let owned_url = url.to_string();
            let owned_headers = headers.to_vec();
            Box::pin(async move {
                if cancel.is_cancelled() {
                    return Err(IrisError::Cancelled);
                }
                self.calls
                    .lock()
                    .unwrap()
                    .push((owned_url.clone(), owned_headers.clone()));
                (self.handler)(&owned_url, &owned_headers)
            })
        }
    }

    #[test]
    fn auth_detection_and_url_helpers() {
        let missing = TmdbConfig::default();
        let err = build_tmdb_request(&missing, "/configuration", &[]).unwrap_err();
        assert!(err.to_string().contains(TMDB_KEY_MISSING_PREFIX));

        let v3_cfg = TmdbConfig {
            api_key: "abc12345".to_string(),
            api_base_url: "https://tmdb-proxy.example/3/".to_string(),
            image_base_url: "https://img-proxy.example/t/p/".to_string(),
            ..Default::default()
        };
        let (url, headers) =
            build_tmdb_request(&v3_cfg, "/movie/550", &[("language", "zh-CN")]).unwrap();
        assert!(url.starts_with("https://tmdb-proxy.example/3/movie/550?"));
        assert!(url.contains("api_key=abc12345"));
        assert!(url.contains("language=zh-CN"));
        assert!(!headers.iter().any(|h| h.name == "Authorization"));

        let v4_token = "eyJhbGciOiJIUzI1NiJ9.eyJhdWQiOiIxMjM0NTY3ODkwIn0.signature_payload_here";
        let v4_cfg = TmdbConfig {
            api_key: v4_token.to_string(),
            ..Default::default()
        };
        let (v4_url, v4_headers) = build_tmdb_request(&v4_cfg, "configuration", &[]).unwrap();
        assert!(!v4_url.contains("api_key="));
        assert!(
            v4_headers
                .iter()
                .any(|h| h.name == "Authorization" && h.value == format!("Bearer {v4_token}"))
        );

        assert_eq!(
            tmdb_image_url(&v3_cfg, "w780", Some("/abc.jpg")),
            Some("https://img-proxy.example/t/p/w780/abc.jpg".to_string())
        );
        assert_eq!(tmdb_image_url(&v3_cfg, "w780", Some("  ")), None);
        assert_eq!(parse_tmdb_item_id("movie:550"), Some(("movie", 550)));
        assert_eq!(parse_tmdb_item_id("tv:1399"), Some(("tv", 1399)));
        assert_eq!(parse_tmdb_item_id("person:10"), None);
        assert_eq!(normalize_tmdb_region("ALL"), None);
        assert_eq!(normalize_tmdb_region("cn"), Some("CN".to_string()));
    }

    #[tokio::test]
    async fn test_connection_handles_success_and_401() {
        let ok_fetcher = MockTmdbFetcher::new(|_, _| Ok(r#"{"images":{}}"#.to_string()));
        let cfg = TmdbConfig {
            api_key: "v3key".to_string(),
            ..Default::default()
        };
        let ok_res = test_tmdb_connection(&ok_fetcher, &cfg, CancellationToken::new())
            .await
            .unwrap();
        assert!(ok_res.ok);

        let auth_err_fetcher =
            MockTmdbFetcher::new(|_, _| Err(IrisError::Network("HTTP 401 Unauthorized".into())));
        let bad_res = test_tmdb_connection(&auth_err_fetcher, &cfg, CancellationToken::new())
            .await
            .unwrap();
        assert!(!bad_res.ok);
        assert!(bad_res.message.contains("鉴权失败"));
    }

    #[tokio::test]
    async fn fetch_home_feed_filters_person_builds_hero_and_degrades_gracefully() {
        let fetcher = MockTmdbFetcher::new(|url, _| {
            if url.contains("/trending/all/week") {
                Ok(r#"{
                    "results": [
                        {"id": 99, "media_type": "person", "name": "Actor"},
                        {"id": 550, "media_type": "movie", "title": "搏击俱乐部", "backdrop_path": "/bg1.jpg", "poster_path": "/p1.jpg", "release_date": "1999-10-15", "vote_average": 8.4, "genre_ids": [18, 53], "overview": "失眠症患者故事"},
                        {"id": 1399, "media_type": "tv", "name": "权力的游戏", "backdrop_path": null, "poster_path": "/p2.jpg", "first_air_date": "2011-04-17", "vote_average": 8.4, "genre_ids": [10765]}
                    ]
                }"#.to_string())
            } else if url.contains("/movie/now_playing") {
                assert!(url.contains("region=CN"));
                Ok(r#"{
                    "results": [
                        {"id": 100, "title": "正在热映", "backdrop_path": "/bg_now.jpg", "poster_path": "/p_now.jpg", "release_date": "2026-01-01", "vote_average": 7.8, "genre_ids": [878, 28]}
                    ]
                }"#.to_string())
            } else if url.contains("/tv/on_the_air") {
                Err(IrisError::Network("HTTP 502".into()))
            } else {
                Ok(r#"{"results":[]}"#.to_string())
            }
        });

        let cfg = TmdbConfig {
            api_key: "key123".to_string(),
            ..Default::default()
        };
        let feed = fetch_tmdb_home_feed(&fetcher, &cfg, CancellationToken::new())
            .await
            .unwrap();
        assert_eq!(feed.trending.len(), 2);
        assert_eq!(feed.trending[0].media_key.item_id, "movie:550");
        assert_eq!(
            feed.trending[0].remarks.as_deref(),
            Some("TMDB 8.4 · 剧情/惊悚")
        );
        assert_eq!(feed.hero.len(), 2);
        assert_eq!(feed.hero[0].media_key.item_id, "movie:550");
        assert_eq!(feed.hero[1].media_key.item_id, "movie:100");
        assert!(feed.on_the_air.is_empty());
    }
}
