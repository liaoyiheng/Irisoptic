use std::time::Duration;

use iris_model::{DanmakuItem, DanmakuMode, HeaderEntry, IrisError};
use iris_parse::normalize_episode_name;
use iris_source::percent_encode_url_component;
use serde_json::Value;
use tokio_util::sync::CancellationToken;

use crate::IrisCore;

pub const DEFAULT_DANDANPLAY_BASE_URL: &str = "https://api.dandanplay.net/api/v2";
pub const DANMAKU_BASE_URL_SETTING_KEY: &str = "danmaku.dandanplay_base_url";

const DANMAKU_FETCH_TIMEOUT: Duration = Duration::from_secs(4);
const MAX_DANMAKU_ITEMS: usize = 3000;
const DEFAULT_COLOR_RGB: u32 = 0x00FF_FFFF;
const CHROME_USER_AGENT: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
const TITLE_NOISE_SUFFIXES: &[&str] = &[
    "hd中字", "bd中字", "hd国语", "bd国语", "tc中字", "ts中字",
    "导演剪辑版", "未删减版", "未删减", "加长版", "修复版", "抢先版",
    "blu-ray", "bluray", "2160p", "1080p", "720p", "480p", "uhd", "hdr", "4k", "dv",
    "bd", "hd", "tc", "ts", "cam", "dvd",
    "蓝光", "超清", "高清", "国语", "粤语", "中字", "双语", "全集", "完结", "正片",
];

/// Returns `true` if `url` is a usable direct `http(s)://` danmaku endpoint,
/// filtering out empty strings and dead TVBox `127.0.0.1:-1` proxy links.
pub fn is_valid_danmaku_url(url: &str) -> bool {
    let lower = url.trim().to_ascii_lowercase();
    (lower.starts_with("http://") || lower.starts_with("https://"))
        && !lower.contains("127.0.0.1:-1")
        && !lower.contains("localhost:-1")
}

impl IrisCore {
    /// Fetches and parses danmaku from a direct HTTP(S) URL (4s timeout, graceful empty fallback).
    pub async fn fetch_danmaku_url(&self, url: &str) -> Result<Vec<DanmakuItem>, IrisError> {
        let trimmed = url.trim();
        if !is_valid_danmaku_url(trimmed) { return Ok(Vec::new()); }
        let Some(raw) = self.fetch_danmaku_text(trimmed).await else { return Ok(Vec::new()); };
        let mut items = IrisCore::parse_danmaku_auto(&raw).ok().or_else(|| parse_dandanplay_comments_json(&raw)).unwrap_or_default();
        items.sort_by_key(|item| item.time_ms);
        items.truncate(MAX_DANMAKU_ITEMS);
        Ok(items)
    }

    /// Queries the configured Dandanplay-compatible API by title, episode name, and optional year.
    pub async fn fetch_danmaku_by_title(&self, title: &str, episode_name: &str, year: Option<&str>) -> Result<Vec<DanmakuItem>, IrisError> {
        let configured = self.store.get_setting(DANMAKU_BASE_URL_SETTING_KEY).ok().flatten()
            .map(|s| s.trim().to_string()).filter(|s| is_valid_danmaku_url(s));
        let base = configured.as_deref().unwrap_or(DEFAULT_DANDANPLAY_BASE_URL);
        self.fetch_danmaku_by_title_with_base(base, title, episode_name, year).await
    }

    /// Testable core implementation accepting an explicit Dandanplay API base URL.
    pub async fn fetch_danmaku_by_title_with_base(
        &self, base_url: &str, title: &str, episode_name: &str, year: Option<&str>,
    ) -> Result<Vec<DanmakuItem>, IrisError> {
        let cleaned = clean_media_title(title);
        let base = base_url.trim().trim_end_matches('/');
        if cleaned.is_empty() || !is_valid_danmaku_url(base) { return Ok(Vec::new()); }
        let search_url = format!("{base}/search/episodes?anime={}", percent_encode_url_component(&cleaned));
        let Some(search_body) = self.fetch_danmaku_text(&search_url).await else { return Ok(Vec::new()); };
        let target_ep = extract_episode_number(episode_name);
        let Some(ep_id) = select_best_episode_id(&search_body, &cleaned, title.trim(), episode_name, target_ep, year) else { return Ok(Vec::new()); };
        let comment_url = format!("{base}/comment/{ep_id}?withRelated=true");
        let Some(comment_body) = self.fetch_danmaku_text(&comment_url).await else { return Ok(Vec::new()); };
        let mut items = parse_dandanplay_comments_json(&comment_body)
            .or_else(|| IrisCore::parse_danmaku_auto(&comment_body).ok())
            .unwrap_or_default();
        items.sort_by_key(|item| item.time_ms);
        items.truncate(MAX_DANMAKU_ITEMS);
        Ok(items)
    }

    /// Tries a valid `direct_url` first, falling back to `fetch_danmaku_by_title`.
    pub async fn fetch_danmaku(
        &self, title: &str, episode_name: &str, year: Option<&str>, direct_url: Option<&str>,
    ) -> Result<Vec<DanmakuItem>, IrisError> {
        if let Some(url) = direct_url.map(str::trim).filter(|u| is_valid_danmaku_url(u)) {
            let direct = self.fetch_danmaku_url(url).await?;
            if !direct.is_empty() { return Ok(direct); }
        }
        self.fetch_danmaku_by_title(title, episode_name, year).await
    }

    async fn fetch_danmaku_text(&self, url: &str) -> Option<String> {
        let cancel = CancellationToken::new();
        let headers = [
            HeaderEntry { name: "User-Agent".into(), value: CHROME_USER_AGENT.into() },
            HeaderEntry { name: "Accept".into(), value: "application/json, application/xml, text/xml, */*".into() },
        ];
        match tokio::time::timeout(DANMAKU_FETCH_TIMEOUT, self.fetcher.get_text(url, &headers, cancel.clone())).await {
            Ok(Ok(text)) => Some(text),
            Ok(Err(err)) => {
                tracing::debug!(url, error = %err, "danmaku fetch failed; degrading to empty");
                None
            }
            Err(_) => {
                cancel.cancel();
                tracing::debug!(url, "danmaku fetch timed out; degrading to empty");
                None
            }
        }
    }
}

/// Strips bracketed tags, season markers, and quality/subtitle suffixes from a media title.
pub fn clean_media_title(raw: &str) -> String {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return String::new();
    }
    let mut cur = strip_bracketed_segments(trimmed);
    loop {
        let before = cur.clone();
        cur = trim_edges(&cur);
        for marker in ["更新至", "更至"] {
            if let Some(pos) = cur.rfind(marker) && pos > 0 {
                cur.truncate(pos);
            }
        }
        cur = strip_trailing_season(&cur);
        cur = strip_trailing_noise_token(&cur);
        cur = trim_edges(&cur);
        if cur == before || cur.is_empty() {
            break;
        }
    }
    if cur.is_empty() { trimmed.to_string() } else { cur }
}

/// Extracts a 1-based episode number from an episode title, defaulting to `1`.
pub fn extract_episode_number(episode_name: &str) -> u32 {
    let norm = normalize_episode_name(episode_name);
    for marker in ["ep", "e", "第"] {
        if let Some(pos) = norm.find(marker) {
            let digits: String = norm[pos + marker.len()..].chars().take_while(|c| c.is_ascii_digit()).collect();
            if let Ok(n) = digits.parse::<u32>() && n > 0 {
                return n;
            }
        }
    }
    let digits: String = norm
        .chars()
        .skip_while(|c| !c.is_ascii_digit())
        .take_while(|c| c.is_ascii_digit())
        .collect();
    digits.parse::<u32>().ok().filter(|&n| n > 0).unwrap_or(1)
}

fn strip_bracketed_segments(input: &str) -> String {
    let (mut out, mut stack) = (String::with_capacity(input.len()), Vec::new());
    for ch in input.chars() {
        match ch {
            '(' => stack.push(')'),
            '（' => stack.push('）'),
            '[' => stack.push(']'),
            '【' => stack.push('】'),
            c if stack.last().copied() == Some(c) => { stack.pop(); }
            _ if stack.is_empty() => out.push(ch),
            _ => {}
        }
    }
    out
}

fn trim_edges(s: &str) -> String {
    s.trim()
        .trim_end_matches(|c: char| c.is_whitespace() || matches!(c, '-' | '_' | '/' | '|' | '·' | ':' | '：' | '.'))
        .trim()
        .to_string()
}

fn strip_trailing_season(s: &str) -> String {
    if let Some(prefix) = s.strip_suffix('季') && let Some(pos) = prefix.rfind('第') {
        let mid = &prefix[pos + '第'.len_utf8()..];
        if !mid.is_empty() && mid.chars().all(|c| c.is_ascii_digit() || "一二三四五六七八九十两".contains(c)) {
            return s[..pos].to_string();
        }
    }
    let lower = s.to_ascii_lowercase();
    if let Some(pos) = lower.rfind("season") {
        let rest = lower[pos + 6..].trim();
        if !rest.is_empty() && rest.chars().all(|c| c.is_ascii_digit()) {
            return s[..pos].to_string();
        }
    }
    let trimmed = s.trim_end();
    if let Some(ws) = trimmed.rfind(char::is_whitespace)
        && let Some(d) = trimmed[ws + 1..].to_ascii_lowercase().strip_prefix('s')
        && (1..=2).contains(&d.len()) && d.chars().all(|c| c.is_ascii_digit())
    {
        return trimmed[..ws].to_string();
    }
    s.to_string()
}

fn strip_trailing_noise_token(s: &str) -> String {
    let lower = s.to_ascii_lowercase();
    for suffix in TITLE_NOISE_SUFFIXES {
        if lower.ends_with(suffix) && s.is_char_boundary(s.len() - suffix.len()) {
            let prefix = &s[..s.len() - suffix.len()];
            if !suffix.is_ascii() || prefix.is_empty() || !prefix.chars().next_back().is_some_and(|c| c.is_ascii_alphanumeric()) {
                return prefix.to_string();
            }
        }
    }
    s.to_string()
}

fn select_best_episode_id(
    raw_json: &str,
    cleaned: &str,
    original: &str,
    episode_name: &str,
    target_ep: u32,
    year: Option<&str>,
) -> Option<u64> {
    let root: Value = serde_json::from_str(raw_json.trim_start_matches('\u{feff}')).ok()?;
    let animes = root.get("animes")?.as_array()?;
    let (nc, no, nep) = (normalize_episode_name(cleaned), normalize_episode_name(original), normalize_episode_name(episode_name));
    let year_clean = year.map(str::trim).filter(|y| y.len() == 4);
    let mut best: Option<(i32, u64)> = None;

    for anime in animes {
        let title = anime.get("animeTitle").and_then(Value::as_str).unwrap_or_default();
        let na = normalize_episode_name(title);
        let mut score = if na == nc || na == no { 100 } else if !nc.is_empty() && (na.contains(&nc) || nc.contains(&na)) { 40 } else { 0 };
        if let Some(y) = year_clean {
            let has_year = title.contains(y)
                || anime.get("startDate").and_then(Value::as_str).is_some_and(|d| d.contains(y))
                || anime.get("year").and_then(|v| v.as_str().map(str::to_string).or_else(|| v.as_i64().map(|n| n.to_string()))).is_some_and(|v| v.contains(y));
            if has_year { score += 30; }
        }
        let Some(eps) = anime.get("episodes").and_then(Value::as_array) else { continue };
        for (idx, ep) in eps.iter().enumerate() {
            let Some(ep_id) = ep.get("episodeId").and_then(|v| v.as_u64().or_else(|| v.as_str().and_then(|s| s.trim().parse().ok()))).filter(|&id| id > 0) else { continue };
            let ep_title = ep.get("episodeTitle").and_then(Value::as_str).unwrap_or_default();
            let norm_cand = normalize_episode_name(ep_title);
            let ep_score = if !nep.is_empty() && norm_cand == nep { 60 }
                else if norm_cand.chars().any(|c| c.is_ascii_digit()) && extract_episode_number(ep_title) == target_ep { 50 }
                else if eps.len() == 1 && target_ep == 1 { 45 }
                else if idx + 1 == target_ep as usize { 15 }
                else { continue };
            let total = score + ep_score;
            if best.is_none_or(|(s, _)| total > s) { best = Some((total, ep_id)); }
        }
    }
    best.map(|(_, id)| id)
}

fn parse_dandanplay_comments_json(raw: &str) -> Option<Vec<DanmakuItem>> {
    let root: Value = serde_json::from_str(raw.trim_start_matches('\u{feff}').trim()).ok()?;
    let comments = root.get("comments")?.as_array()?;
    let mut items = Vec::with_capacity(comments.len().min(MAX_DANMAKU_ITEMS));
    for entry in comments {
        let Some(p_str) = entry.get("p").and_then(Value::as_str) else { continue };
        let Some(text) = entry.get("m").and_then(Value::as_str).map(str::trim).filter(|s| !s.is_empty()) else { continue };
        let Some((time_ms, mode, color_rgb)) = parse_dandanplay_p(p_str) else { continue };
        items.push(DanmakuItem { time_ms, mode, color_rgb, text: text.to_string() });
    }
    Some(items)
}

fn parse_dandanplay_p(raw_p: &str) -> Option<(u64, DanmakuMode, u32)> {
    let mut parts = raw_p.split(',');
    let sec = parts.next()?.trim().parse::<f64>().ok()?;
    if !sec.is_finite() || sec < 0.0 { return None; }
    let ms = (sec * 1000.0).round();
    if !ms.is_finite() || ms > u64::MAX as f64 { return None; }
    let mode = match parts.next().map(str::trim).unwrap_or("1") {
        "4" => DanmakuMode::Bottom,
        "5" => DanmakuMode::Top,
        _ => DanmakuMode::Scroll,
    };
    let color = parts.next().map(str::trim).and_then(|s| {
        s.strip_prefix('#').or_else(|| s.strip_prefix("0x")).or_else(|| s.strip_prefix("0X"))
            .map_or_else(|| s.parse::<u32>().ok(), |hex| u32::from_str_radix(hex, 16).ok())
    }).map(|c| c & 0x00FF_FFFF).unwrap_or(DEFAULT_COLOR_RGB);
    Some((ms as u64, mode, color))
}

#[cfg(test)]
mod tests {
    use std::collections::HashMap;
    use std::sync::{Arc, Mutex};
    use iris_net::{BoxFuture, HttpFetcher};
    use iris_store::IrisStore;
    use super::*;
    use crate::{PlatformInfo, SecureStore};

    struct Dummy;
    impl PlatformInfo for Dummy {
        fn platform_name(&self) -> String { "test".into() }
        fn supports_jar_spider(&self) -> bool { false }
    }
    impl SecureStore for Dummy {
        fn get(&self, _: &str) -> Result<Option<String>, IrisError> { Ok(None) }
        fn set(&self, _: &str, _: &str) -> Result<(), IrisError> { Ok(()) }
        fn delete(&self, _: &str) -> Result<(), IrisError> { Ok(()) }
    }
    struct MockFetcher(HashMap<String, Result<String, IrisError>>, Mutex<Vec<String>>);
    impl HttpFetcher for MockFetcher {
        fn get_text<'a>(&'a self, url: &'a str, _: &'a [HeaderEntry], _: CancellationToken) -> BoxFuture<'a, Result<String, IrisError>> {
            let url = url.to_string();
            let resp = self.0.get(&url).cloned().unwrap_or_else(|| Err(IrisError::Network(format!("HTTP 404 for {url}"))));
            Box::pin(async move { self.1.lock().unwrap().push(url); resp })
        }
    }
    fn make_core(responses: HashMap<String, Result<String, IrisError>>) -> (IrisCore, Arc<MockFetcher>) {
        let fetcher = Arc::new(MockFetcher(responses, Mutex::new(Vec::new())));
        let core = IrisCore::with_dependencies(Arc::new(IrisStore::open_in_memory().unwrap()), fetcher.clone(), Arc::new(Dummy), Arc::new(Dummy));
        (core, fetcher)
    }

    #[test]
    fn cleans_titles_and_extracts_episode_numbers() {
        assert_eq!(clean_media_title("三体 第1季 HD中字"), "三体");
        assert_eq!(clean_media_title("庆余年 第二季【4K蓝光】"), "庆余年");
        assert_eq!(clean_media_title("沙丘2 (2024) [1080P国语]"), "沙丘2");
        assert_eq!(clean_media_title("进击的巨人 Season 4"), "进击的巨人");
        assert_eq!((extract_episode_number("第０２集"), extract_episode_number("S02E05"), extract_episode_number("正片")), (2, 5, 1));
    }

    #[tokio::test]
    async fn direct_url_filters_dead_proxy_and_fetches_valid_xml() {
        let (core, fetcher) = make_core(HashMap::from([(
            "https://dm.example.invalid/ep1.xml".into(),
            Ok(r#"<i><d p="3.2,5,25,16711680">顶部红字</d><d p="1.0,1,25,16777215">前排</d></i>"#.into()),
        )]));
        assert!(core.fetch_danmaku_url("http://127.0.0.1:-1/proxy?do=appdanmu&url=abc").await.unwrap().is_empty());
        assert!(fetcher.1.lock().unwrap().is_empty());

        let items = core.fetch_danmaku_url("https://dm.example.invalid/ep1.xml").await.unwrap();
        assert_eq!(items.len(), 2);
        assert_eq!((items[0].time_ms, items[0].text.as_str()), (1000, "前排"));
        assert_eq!((items[1].time_ms, items[1].mode, items[1].color_rgb), (3200, DanmakuMode::Top, 0xFF0000));
    }

    #[tokio::test]
    async fn title_matching_resolves_episode_parses_comments_and_degrades_gracefully() {
        let base = "https://mock-dandan.example.invalid/api/v2";
        let (core, _) = make_core(HashMap::from([
            (format!("{base}/search/episodes?anime={}", percent_encode_url_component("三体")), Ok(r#"{"animes":[{"animeTitle":"三体 (2022)","episodes":[{"episodeId":20220002,"episodeTitle":"第2集"}]},{"animeTitle":"三体 (2023)","episodes":[{"episodeId":20230001,"episodeTitle":"第1集"},{"episodeId":20230002,"episodeTitle":"第2集"}]}]}"#.into())),
            (format!("{base}/comment/20230002?withRelated=true"), Ok(r#"{"comments":[{"p":"12.50,5,16711680,u2","m":"高能预警"},{"p":"2.00,1,16777215,u1","m":"签到"},{"p":"5.00,4,255,u3","m":"底部蓝字"},{"p":"bad,1,0,u4","m":"跳过"}]}"#.into())),
        ]));
        core.set_setting(DANMAKU_BASE_URL_SETTING_KEY, base).unwrap();

        let items = core.fetch_danmaku("三体 第1季 HD中字", "第０２集", Some("2023"), Some("http://127.0.0.1:-1/proxy?do=appdanmu")).await.unwrap();
        assert_eq!(items.len(), 3);
        assert_eq!((items[0].time_ms, items[0].mode, items[0].text.as_str()), (2000, DanmakuMode::Scroll, "签到"));
        assert_eq!((items[1].time_ms, items[1].mode, items[1].color_rgb), (5000, DanmakuMode::Bottom, 255));
        assert_eq!((items[2].time_ms, items[2].mode, items[2].color_rgb), (12500, DanmakuMode::Top, 0xFF0000));
        assert!(core.fetch_danmaku_by_title("不存在的片名", "第1集", None).await.unwrap().is_empty());
    }
}
