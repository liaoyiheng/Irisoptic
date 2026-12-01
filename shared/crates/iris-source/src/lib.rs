//! Unified VOD source adapter trait and HTTP protocol implementations (CMS XML, CMS JSON, Type 4 HTTP, IrisNative).

pub mod douban;
pub mod douban_catalog;
mod http_adapter;
pub mod iris_native;
mod resolve;
mod url_builder;

use std::collections::BTreeMap;

use async_trait::async_trait;
use iris_model::{
    EpisodeItem, IrisError, MediaDetail, MediaKey, MediaPage, ResolveOutcome, SiteDescriptor,
    SiteHomeData,
};
use tokio_util::sync::CancellationToken;

pub use douban::{
    DOUBAN_CONFIG_ID, DOUBAN_PAGE_LIMIT, DOUBAN_SITE_KEY, build_douban_search_url,
    douban_request_headers, fetch_douban_subjects, normalize_douban_category,
    parse_douban_subjects_json, upgrade_douban_poster_hd,
};
pub use douban_catalog::{
    build_douban_catalog_url, douban_catalog_home, fetch_douban_catalog, parse_douban_catalog_json,
};
pub use http_adapter::HttpSourceAdapter;
pub use iris_native::{
    IRIS_NATIVE_PROTOCOL_VERSION, IRIS_PROTOCOL_HEADER, IrisNativeAdapter, IrisNativeAuthMode,
    IrisNativeCapabilities, IrisNativeDetail, IrisNativeManifest, IrisNativeResolve,
};
pub use resolve::{
    DEFAULT_VIP_FLAGS, infer_format_hint, is_direct_media_url, merge_headers,
    parse_tvbox_player_content, percent_encode_url_component, split_tvbox_inline_headers,
};

/// Unified VOD source adapter interface shared across all source protocol implementations.
#[async_trait]
pub trait SourceAdapter: Send + Sync {
    fn site(&self) -> &SiteDescriptor;

    async fn home(&self, cancel: CancellationToken) -> Result<SiteHomeData, IrisError>;

    async fn list(
        &self,
        category_id: &str,
        filters: &BTreeMap<String, String>,
        page: u32,
        cancel: CancellationToken,
    ) -> Result<MediaPage, IrisError>;

    async fn search(
        &self,
        keyword: &str,
        page: u32,
        cancel: CancellationToken,
    ) -> Result<MediaPage, IrisError>;

    async fn detail(
        &self,
        item_id: &str,
        cancel: CancellationToken,
    ) -> Result<MediaDetail, IrisError>;

    async fn resolve(
        &self,
        media_key: MediaKey,
        line_key: &str,
        episode: &EpisodeItem,
        generation: u64,
        cancel: CancellationToken,
    ) -> Result<ResolveOutcome, IrisError>;
}
