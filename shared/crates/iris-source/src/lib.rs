//! Unified VOD source adapter trait and HTTP protocol implementations (CMS XML, CMS JSON, Type 4 HTTP, IrisNative).

mod http_adapter;
pub mod iris_native;
mod resolve;
pub mod tmdb;
pub mod tmdb_catalog;
pub mod tmdb_detail;
mod tmdb_detail_schema;
mod url_builder;

use std::collections::BTreeMap;

use async_trait::async_trait;
use iris_model::{
    EpisodeItem, IrisError, MediaDetail, MediaKey, MediaPage, ResolveOutcome, SiteDescriptor,
    SiteHomeData,
};
use tokio_util::sync::CancellationToken;

pub use http_adapter::HttpSourceAdapter;
pub use iris_native::{
    IRIS_NATIVE_PROTOCOL_VERSION, IRIS_PROTOCOL_HEADER, IrisNativeAdapter, IrisNativeAuthMode,
    IrisNativeCapabilities, IrisNativeDetail, IrisNativeManifest, IrisNativeResolve,
};
pub use resolve::{
    DEFAULT_VIP_FLAGS, infer_format_hint, is_direct_media_url, merge_headers,
    parse_tvbox_player_content, percent_encode_url_component, split_tvbox_inline_headers,
};
pub use tmdb::{
    TMDB_CONFIG_ID, TMDB_DEFAULT_API_BASE, TMDB_DEFAULT_IMAGE_BASE, TMDB_DEFAULT_LANGUAGE,
    TMDB_DEFAULT_REGION, TMDB_KEY_MISSING_PREFIX, TMDB_SITE_KEY, build_tmdb_request,
    fetch_tmdb_home_feed, normalize_tmdb_region, parse_tmdb_item_id, test_tmdb_connection,
    tmdb_image_url,
};
pub use tmdb_catalog::{build_tmdb_discover_url, fetch_tmdb_catalog, tmdb_catalog_home};
pub use tmdb_detail::{
    fetch_tmdb_collection_detail, fetch_tmdb_detail, fetch_tmdb_season_detail,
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
