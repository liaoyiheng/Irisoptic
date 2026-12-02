//! Irisoptic native source protocol (`SourceProtocol::IrisNative`) v1 adapter.

use std::collections::BTreeMap;
use std::sync::Arc;

use async_trait::async_trait;
use iris_model::{
    CategoryItem, EpisodeItem, FilterGroup, HeaderEntry, IrisError, MediaCard, MediaDetail,
    MediaKey, MediaPage, PlayLine, PlayRequest, ResolveOutcome, SiteDescriptor, SiteHomeData,
    SkipIntroOutro, SourceProtocol, SubtitleTrack,
};
use iris_net::HttpFetcher;
use serde::{Deserialize, Serialize};
use tokio_util::sync::CancellationToken;
use url::Url;

use crate::SourceAdapter;
use crate::resolve::infer_format_hint;

/// Highest IrisNative protocol major version supported by this client.
pub const IRIS_NATIVE_PROTOCOL_VERSION: u32 = 1;

/// HTTP header attached to all IrisNative requests to advertise protocol version.
pub const IRIS_PROTOCOL_HEADER: &str = "X-Iris-Protocol";

/// Authentication requirement mode declared by an IrisNative source.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum IrisNativeAuthMode {
    #[default]
    None,
    Optional,
    Required,
}

/// Feature capability flags declared by an IrisNative source manifest.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct IrisNativeCapabilities {
    pub home: bool,
    pub list: bool,
    pub search: bool,
    pub filters: bool,
    pub danmaku: bool,
    pub subtitles: bool,
    pub skip_intro_outro: bool,
    pub auth_mode: IrisNativeAuthMode,
}

/// Top-level manifest returned by `GET /v1/manifest`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct IrisNativeManifest {
    pub protocol_version: u32,
    pub source_id: String,
    pub name: String,
    pub base_url: String,
    pub capabilities: IrisNativeCapabilities,
}

/// Detail response with optional intro/outro skip timings from `GET /v1/detail/<item_id>`.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct IrisNativeDetail {
    pub detail: MediaDetail,
    pub skip_intro_outro: Option<SkipIntroOutro>,
}

/// Resolve response with optional danmaku URL from `GET /v1/resolve`.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct IrisNativeResolve {
    pub outcome: ResolveOutcome,
    pub danmaku_url: Option<String>,
}

/// Native HTTP REST adapter for `SourceProtocol::IrisNative` v1 sources.
pub struct IrisNativeAdapter {
    config_id: String,
    site: SiteDescriptor,
    base_url: Url,
    fetcher: Arc<dyn HttpFetcher>,
}

impl IrisNativeAdapter {
    /// Creates an `IrisNativeAdapter` after validating protocol and base URL.
    pub fn new(
        config_id: impl Into<String>,
        site: SiteDescriptor,
        fetcher: Arc<dyn HttpFetcher>,
    ) -> Result<Self, IrisError> {
        if site.protocol != SourceProtocol::IrisNative {
            return Err(IrisError::NotSupported(format!(
                "site '{}' uses protocol {:?}, expected IrisNative",
                site.key, site.protocol
            )));
        }
        let base_url = Url::parse(site.api.trim().trim_end_matches('/')).map_err(|e| {
            IrisError::InvalidInput(format!("invalid iris-native base_url '{}': {e}", site.api))
        })?;
        if !matches!(base_url.scheme(), "http" | "https") {
            return Err(IrisError::InvalidInput(format!(
                "iris-native base_url must use http or https: '{}'",
                site.api
            )));
        }
        Ok(Self { config_id: config_id.into(), site, base_url, fetcher })
    }

    /// Fetches and validates `GET /v1/manifest`, rejecting incompatible protocol versions.
    pub async fn fetch_manifest(
        &self,
        cancel: CancellationToken,
    ) -> Result<IrisNativeManifest, IrisError> {
        let url = self.endpoint(&["v1", "manifest"])?;
        let body = self.get_json_text(url.as_str(), cancel).await?;
        let manifest: IrisNativeManifest = parse_json(&body, "manifest")?;
        if manifest.protocol_version == 0 || manifest.protocol_version > IRIS_NATIVE_PROTOCOL_VERSION
        {
            return Err(IrisError::NotSupported(format!(
                "unsupported iris-native protocol version {} (supported: 1..={})",
                manifest.protocol_version, IRIS_NATIVE_PROTOCOL_VERSION
            )));
        }
        Ok(manifest)
    }

    /// Fetches `GET /v1/detail/<item_id>` including optional `skip_intro_ms` / `skip_outro_ms`.
    pub async fn fetch_detail(&self, item_id: &str, cancel: CancellationToken) -> Result<IrisNativeDetail, IrisError> {
        let url = self.endpoint(&["v1", "detail", item_id])?;
        let raw: NativeDetailResponse = parse_json(&self.get_json_text(url.as_str(), cancel).await?, "detail")?;
        let skip_intro_outro = match (raw.skip_intro_ms, raw.skip_outro_ms) {
            (None, None) => None,
            (intro, outro) => Some(SkipIntroOutro { intro_ms: intro.unwrap_or(0), outro_ms: outro.unwrap_or(0) }),
        };
        let media_key = MediaKey { config_id: self.config_id.clone(), site_key: self.site.key.clone(), item_id: raw.id };
        let detail = MediaDetail {
            media_key, title: raw.title, poster_url: raw.poster_url, remarks: raw.remarks, year: raw.year,
            area: raw.area, actors: raw.actors, director: raw.director, description: raw.description, lines: raw.lines,
            backdrop_url: None,
        };
        Ok(IrisNativeDetail { detail, skip_intro_outro })
    }

    /// Fetches `GET /v1/resolve` including optional `danmaku_url`.
    pub async fn fetch_resolve(
        &self, media_key: MediaKey, line_key: &str, episode: &EpisodeItem, generation: u64, cancel: CancellationToken,
    ) -> Result<IrisNativeResolve, IrisError> {
        let mut url = self.endpoint(&["v1", "resolve"])?;
        url.query_pairs_mut()
            .append_pair("item", &media_key.item_id)
            .append_pair("line", line_key)
            .append_pair("episode", &episode.key)
            .append_pair("token", &episode.token);

        let raw: NativeResolveResponse = parse_json(&self.get_json_text(url.as_str(), cancel).await?, "resolve")?;
        let danmaku_url = raw.danmaku_url.map(|s| s.trim().to_string()).filter(|s| !s.is_empty());

        if raw.requires_auth {
            return Ok(IrisNativeResolve {
                outcome: ResolveOutcome::Unsupported { reason: "auth_required".to_string() },
                danmaku_url,
            });
        }
        let resolved_url = raw.url.trim().to_string();
        if resolved_url.is_empty() {
            return Ok(IrisNativeResolve {
                outcome: ResolveOutcome::Unsupported { reason: "iris-native resolve returned empty url".to_string() },
                danmaku_url,
            });
        }
        let headers = raw.headers.into_iter()
            .filter(|(k, v)| !k.trim().is_empty() && !v.trim().is_empty())
            .map(|(k, v)| HeaderEntry { name: k.trim().to_string(), value: v.trim().to_string() })
            .collect();
        let format_hint = raw.format_hint.map(|s| s.trim().to_string()).filter(|s| !s.is_empty())
            .or_else(|| infer_format_hint(&resolved_url));

        Ok(IrisNativeResolve {
            outcome: ResolveOutcome::Direct(PlayRequest {
                media_key, episode_key: episode.key.clone(), line_key: line_key.to_string(), url: resolved_url,
                headers, subtitles: raw.subtitles, start_position_ms: 0, format_hint, request_generation: generation,
                danmaku_url: None, format_hint_override: None,
            }),
            danmaku_url,
        })
    }

    fn endpoint(&self, segments: &[&str]) -> Result<Url, IrisError> {
        let mut url = self.base_url.clone();
        {
            let mut path = url
                .path_segments_mut()
                .map_err(|()| IrisError::InvalidInput("base_url cannot be a base".to_string()))?;
            path.pop_if_empty();
            for seg in segments {
                path.push(seg);
            }
        }
        Ok(url)
    }

    async fn get_json_text(&self, url: &str, cancel: CancellationToken) -> Result<String, IrisError> {
        if cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }
        let headers = [HeaderEntry {
            name: IRIS_PROTOCOL_HEADER.to_string(),
            value: IRIS_NATIVE_PROTOCOL_VERSION.to_string(),
        }];
        self.fetcher.get_text(url, &headers, cancel).await
    }
}

#[async_trait]
impl SourceAdapter for IrisNativeAdapter {
    fn site(&self) -> &SiteDescriptor {
        &self.site
    }

    async fn home(&self, cancel: CancellationToken) -> Result<SiteHomeData, IrisError> {
        let url = self.endpoint(&["v1", "home"])?;
        let raw: NativeHomeResponse = parse_json(&self.get_json_text(url.as_str(), cancel).await?, "home")?;
        let recommendations = raw.recommendations.into_iter().map(|c| c.into_media_card(&self.config_id, &self.site.key)).collect();
        Ok(SiteHomeData { categories: raw.categories, filters: raw.filters, recommendations })
    }

    async fn list(
        &self, category_id: &str, filters: &BTreeMap<String, String>, page: u32, cancel: CancellationToken,
    ) -> Result<MediaPage, IrisError> {
        let mut url = self.endpoint(&["v1", "list"])?;
        let page_str = page.to_string();
        let filters_json = serde_json::to_string(filters)
            .map_err(|e| IrisError::Internal(format!("failed to serialize filters: {e}")))?;
        url.query_pairs_mut().append_pair("category", category_id).append_pair("page", &page_str).append_pair("filters", &filters_json);
        let raw: NativePageResponse = parse_json(&self.get_json_text(url.as_str(), cancel).await?, "list")?;
        Ok(raw.into_media_page(&self.config_id, &self.site.key))
    }

    async fn search(&self, keyword: &str, page: u32, cancel: CancellationToken) -> Result<MediaPage, IrisError> {
        let mut url = self.endpoint(&["v1", "search"])?;
        let page_str = page.to_string();
        url.query_pairs_mut().append_pair("q", keyword).append_pair("page", &page_str);
        let raw: NativePageResponse = parse_json(&self.get_json_text(url.as_str(), cancel).await?, "search")?;
        Ok(raw.into_media_page(&self.config_id, &self.site.key))
    }

    async fn detail(&self, item_id: &str, cancel: CancellationToken) -> Result<MediaDetail, IrisError> {
        self.fetch_detail(item_id, cancel).await.map(|d| d.detail)
    }

    async fn resolve(
        &self, media_key: MediaKey, line_key: &str, episode: &EpisodeItem, generation: u64, cancel: CancellationToken,
    ) -> Result<ResolveOutcome, IrisError> {
        self.fetch_resolve(media_key, line_key, episode, generation, cancel).await.map(|r| r.outcome)
    }
}

#[derive(Debug, Deserialize)]
struct NativeCard {
    id: String,
    title: String,
    poster_url: Option<String>,
    remarks: Option<String>,
    year: Option<String>,
    #[serde(default)]
    is_folder: bool,
}

impl NativeCard {
    fn into_media_card(self, config_id: &str, site_key: &str) -> MediaCard {
        MediaCard {
            media_key: MediaKey { config_id: config_id.to_string(), site_key: site_key.to_string(), item_id: self.id },
            title: self.title, poster_url: self.poster_url, remarks: self.remarks, year: self.year, is_folder: self.is_folder,
            backdrop_url: None, synopsis: None,
        }
    }
}

#[derive(Debug, Default, Deserialize)]
#[serde(default)]
struct NativeHomeResponse {
    categories: Vec<CategoryItem>,
    filters: BTreeMap<String, Vec<FilterGroup>>,
    recommendations: Vec<NativeCard>,
}

#[derive(Debug, Deserialize)]
struct NativePageResponse {
    page: u32,
    page_count: Option<u32>,
    #[serde(default)]
    items: Vec<NativeCard>,
}

impl NativePageResponse {
    fn into_media_page(self, config_id: &str, site_key: &str) -> MediaPage {
        MediaPage {
            page: self.page,
            page_count: self.page_count,
            items: self.items.into_iter().map(|c| c.into_media_card(config_id, site_key)).collect(),
        }
    }
}

#[derive(Debug, Deserialize)]
struct NativeDetailResponse {
    id: String,
    title: String,
    poster_url: Option<String>,
    remarks: Option<String>,
    year: Option<String>,
    area: Option<String>,
    actors: Option<String>,
    director: Option<String>,
    description: Option<String>,
    #[serde(default)]
    lines: Vec<PlayLine>,
    skip_intro_ms: Option<u64>,
    skip_outro_ms: Option<u64>,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default)]
struct NativeResolveResponse {
    url: String,
    headers: BTreeMap<String, String>,
    subtitles: Vec<SubtitleTrack>,
    format_hint: Option<String>,
    danmaku_url: Option<String>,
    requires_auth: bool,
}

fn parse_json<T: serde::de::DeserializeOwned>(raw: &str, label: &str) -> Result<T, IrisError> {
    let cleaned = raw.trim_start_matches('\u{feff}').trim();
    serde_json::from_str(cleaned)
        .map_err(|e| IrisError::Parse(format!("invalid iris-native {label} JSON: {e}")))
}

#[cfg(test)]
mod tests {
    use std::sync::Mutex;

    use iris_net::BoxFuture;

    use super::*;

    const SAMPLE_MANIFEST: &str =
        include_str!("../../../fixtures/sample_iris_native_manifest.json");

    struct MockNativeFetcher {
        response: Mutex<String>,
        calls: Mutex<Vec<(String, Vec<HeaderEntry>)>>,
    }

    impl MockNativeFetcher {
        fn new(response: impl Into<String>) -> Arc<Self> {
            Arc::new(Self { response: Mutex::new(response.into()), calls: Mutex::new(Vec::new()) })
        }
        fn set_response(&self, response: impl Into<String>) {
            *self.response.lock().expect("lock") = response.into();
        }
        fn last_call(&self) -> (String, Vec<HeaderEntry>) {
            self.calls.lock().expect("lock").last().cloned().expect("at least one call")
        }
    }

    impl HttpFetcher for MockNativeFetcher {
        fn get_text<'a>(
            &'a self,
            url: &'a str,
            headers: &'a [HeaderEntry],
            cancel: CancellationToken,
        ) -> BoxFuture<'a, Result<String, IrisError>> {
            let (url_owned, headers_owned) = (url.to_string(), headers.to_vec());
            let resp = self.response.lock().expect("lock").clone();
            Box::pin(async move {
                if cancel.is_cancelled() {
                    return Err(IrisError::Cancelled);
                }
                self.calls.lock().expect("lock").push((url_owned, headers_owned));
                Ok(resp)
            })
        }
    }

    fn make_native_site(api: &str) -> SiteDescriptor {
        SiteDescriptor {
            key: "native_demo".to_string(),
            name: "Native Demo".to_string(),
            raw_type: 100,
            protocol: SourceProtocol::IrisNative,
            api: api.to_string(),
            play_url: None,
            ext: None,
            searchable: true,
            quick_search: true,
            filterable: true,
            changeable: true,
            enabled: true,
            support_reason: None,
            jar: None,
            player_type: None,
            timeout_sec: None,
            click: None,
        }
    }

    fn assert_protocol_header(headers: &[HeaderEntry]) {
        assert!(headers.iter().any(|h| h.name == IRIS_PROTOCOL_HEADER && h.value == "1"));
    }

    #[tokio::test]
    async fn manifest_home_list_search_detail_and_resolve_flow() {
        let fetcher = MockNativeFetcher::new(SAMPLE_MANIFEST);
        let site = make_native_site("https://native.example.invalid/api/");
        let adapter = IrisNativeAdapter::new("cfg-native", site, fetcher.clone()).expect("adapter");

        let manifest = adapter.fetch_manifest(CancellationToken::new()).await.expect("manifest");
        let (url, headers) = fetcher.last_call();
        assert_eq!(url, "https://native.example.invalid/api/v1/manifest");
        assert_protocol_header(&headers);
        assert_eq!(manifest.protocol_version, 1);
        assert_eq!(manifest.capabilities.auth_mode, IrisNativeAuthMode::Optional);
        assert!(manifest.capabilities.danmaku && manifest.capabilities.skip_intro_outro);

        fetcher.set_response(r#"{"categories":[{"id":"movie","name":"电影"}],"filters":{"movie":[{"key":"year","name":"年份","options":[{"label":"2026","value":"2026"}]}]},"recommendations":[{"id":"m1","title":"星际归航","remarks":"4K"}]}"#);
        let home = adapter.home(CancellationToken::new()).await.expect("home");
        let (url, headers) = fetcher.last_call();
        assert_eq!(url, "https://native.example.invalid/api/v1/home");
        assert_protocol_header(&headers);
        assert_eq!(home.categories.len(), 1);
        assert_eq!(home.recommendations[0].media_key.item_id, "m1");

        fetcher.set_response(r#"{"page":2,"page_count":5,"items":[{"id":"m2","title":"深海回响","year":"2026"}]}"#);
        let filters = BTreeMap::from([("year".to_string(), "2026".to_string()), ("area".to_string(), "中国".to_string())]);
        let page = adapter.list("movie", &filters, 2, CancellationToken::new()).await.expect("list");
        let (url, _) = fetcher.last_call();
        assert!(url.starts_with("https://native.example.invalid/api/v1/list?category=movie&page=2&filters="));
        assert!(url.contains("%7B") && url.contains("2026"));
        assert_eq!((page.page, page.page_count), (2, Some(5)));

        fetcher.set_response(r#"{"page":1,"page_count":1,"items":[{"id":"m1","title":"星际归航"}]}"#);
        let found = adapter.search("星际", 1, CancellationToken::new()).await.expect("search");
        let (url, _) = fetcher.last_call();
        assert!(url.starts_with("https://native.example.invalid/api/v1/search?q=") && url.ends_with("&page=1"));
        assert_eq!(found.items.len(), 1);

        fetcher.set_response(r#"{"id":"m1","title":"星际归航","lines":[{"key":"main","name":"主线路","episodes":[{"key":"ep1","name":"第1集","token":"tok-1"}]}],"skip_intro_ms":90000,"skip_outro_ms":120000}"#);
        let native_detail = adapter.fetch_detail("m1", CancellationToken::new()).await.expect("detail");
        assert_eq!(fetcher.last_call().0, "https://native.example.invalid/api/v1/detail/m1");
        assert_eq!(native_detail.skip_intro_outro, Some(SkipIntroOutro { intro_ms: 90_000, outro_ms: 120_000 }));

        fetcher.set_response(r#"{"url":"https://cdn.example.invalid/v/m1.m3u8","headers":{"Referer":"https://native.example.invalid/"},"subtitles":[{"url":"https://cdn.example.invalid/sub/zh.vtt","title":"中文","language":"zh","format":"vtt"}],"format_hint":"hls","danmaku_url":"https://native.example.invalid/dm/m1.xml","requires_auth":false}"#);
        let ep = &native_detail.detail.lines[0].episodes[0];
        let resolved = adapter
            .fetch_resolve(native_detail.detail.media_key.clone(), "main", ep, 9, CancellationToken::new())
            .await
            .expect("resolve");
        let (url, headers) = fetcher.last_call();
        assert_eq!(url, "https://native.example.invalid/api/v1/resolve?item=m1&line=main&episode=ep1&token=tok-1");
        assert_protocol_header(&headers);
        assert_eq!(resolved.danmaku_url.as_deref(), Some("https://native.example.invalid/dm/m1.xml"));
        match resolved.outcome {
            ResolveOutcome::Direct(req) => {
                assert_eq!(req.url, "https://cdn.example.invalid/v/m1.m3u8");
                assert_eq!((req.headers.len(), req.subtitles.len(), req.request_generation), (1, 1, 9));
                assert_eq!(req.format_hint.as_deref(), Some("hls"));
            }
            other => panic!("expected Direct, got {other:?}"),
        }

        fetcher.set_response(r#"{"url":"","requires_auth":true}"#);
        let auth_outcome = adapter
            .resolve(native_detail.detail.media_key, "main", ep, 10, CancellationToken::new())
            .await
            .expect("resolve auth");
        assert_eq!(auth_outcome, ResolveOutcome::Unsupported { reason: "auth_required".to_string() });
    }

    #[tokio::test]
    async fn rejects_incompatible_protocol_version_and_handles_cancel() {
        let fetcher = MockNativeFetcher::new(r#"{"protocol_version":99,"source_id":"future","name":"Future","base_url":"https://native.example.invalid","capabilities":{}}"#);
        let adapter = IrisNativeAdapter::new("cfg1", make_native_site("https://native.example.invalid"), fetcher).expect("adapter");

        let err = adapter.fetch_manifest(CancellationToken::new()).await.expect_err("version 99 must be rejected");
        assert!(matches!(err, IrisError::NotSupported(ref m) if m.contains("unsupported iris-native protocol version") && m.contains("99")));

        let cancel = CancellationToken::new();
        cancel.cancel();
        assert_eq!(adapter.home(cancel).await.expect_err("cancelled"), IrisError::Cancelled);
    }
}
