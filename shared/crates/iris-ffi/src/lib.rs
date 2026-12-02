mod config_types;
mod live_types;
mod playback_types;
mod source_pack_types;
mod tmdb_types;
mod types;
mod update_types;
mod vod_types;

#[cfg(test)]
mod source_pack_types_tests;
#[cfg(test)]
mod tests;

use std::path::PathBuf;
use std::sync::Arc;

use iris_core::{AppUpdatePackage, IrisCore};
use iris_model::{EpisodeItem, PlayLine, PlayerErrorKind, SkipIntroOutro};

pub use config_types::{
    FfiConfigCandidate, FfiConfigDocumentKind, FfiConfigRecord, FfiLiveListEntry, FfiParseEntry,
    FfiRepoEntry, FfiSiteDescriptor,
};
pub use live_types::{
    FfiEpgChannel, FfiEpgGuide, FfiEpgProgram, FfiLiveChannel, FfiLiveGroup,
    FfiLiveStreamCandidate, FfiRestoreSummary,
};
pub use playback_types::{
    FfiDanmakuItem, FfiDanmakuMode, FfiEpisodeItem, FfiFavoriteRecord, FfiPlayLine,
    FfiPlaybackRecoveryAction, FfiPlayerErrorKind, FfiSkipIntroOutro, FfiWatchHistoryRecord,
};
pub use source_pack_types::{
    FfiImportUrlOutcome, FfiPanAccountSummary, FfiPanCapability, FfiPanCleanupResult,
    FfiPanFieldSchema, FfiPanNotice, FfiPanQrPollResult, FfiPanQrSession, FfiPanVerifyResult,
    FfiQualityOption, FfiSourcePackBenchmarkReport, FfiSourcePackDetailOutcome,
    FfiSourcePackPlayOutcome, FfiSourcePackSiteTiming, FfiSourcePackStatus,
};
pub use tmdb_types::{FfiTmdbConfig, FfiTmdbTestResult};
pub use types::{
    FfiDlnaDevice, FfiError, FfiHeaderEntry, FfiJarSpiderHost, FfiJarSpiderRequest,
    FfiJarSpiderResponse, FfiLineProbeStatus, FfiMediaKey, FfiPlayRequest, FfiPlatformInfo,
    FfiPlaybackHealth, FfiSecureStore, FfiSourceProtocol, FfiSubtitleTrack,
};
pub use update_types::{
    FfiAppUpdateCheckResult, FfiAppUpdateConfig, FfiAppUpdateDownloadStatus, FfiAppUpdatePackage,
};
pub use vod_types::{
    FfiCategoryItem, FfiFilterGroup, FfiFilterOption, FfiMediaCard, FfiMediaDetail, FfiMediaPage,
    FfiResolveOutcome, FfiSiteHomeData,
};

use source_pack_types::parse_pan_creds_json;
use types::{FfiJarPluginInvoker, PlatformInfoAdapter, SecureStoreAdapter};

uniffi::setup_scaffolding!();

#[derive(uniffi::Object)]
pub struct FfiIrisCore {
    inner: IrisCore,
}

#[uniffi::export(async_runtime = "tokio")]
impl FfiIrisCore {
    #[uniffi::constructor]
    pub fn new(
        platform: Box<dyn FfiPlatformInfo>,
        secure_store: Box<dyn FfiSecureStore>,
    ) -> Arc<Self> {
        Arc::new(Self {
            inner: IrisCore::new(
                Arc::new(PlatformInfoAdapter(platform)),
                Arc::new(SecureStoreAdapter(secure_store)),
            ),
        })
    }

    #[uniffi::constructor]
    pub fn open(
        db_path: String,
        platform: Box<dyn FfiPlatformInfo>,
        secure_store: Box<dyn FfiSecureStore>,
    ) -> Result<Arc<Self>, FfiError> {
        let inner = IrisCore::open(
            db_path,
            Arc::new(PlatformInfoAdapter(platform)),
            Arc::new(SecureStoreAdapter(secure_store)),
        )?;
        Ok(Arc::new(Self { inner }))
    }

    pub fn core_version(&self) -> String {
        self.inner.core_version()
    }

    pub fn ping(&self) -> String {
        format!("pong:{}", self.inner.core_version())
    }

    pub fn classify_source_hint(&self, raw_type: i32, api: String) -> FfiSourceProtocol {
        IrisCore::classify_source_hint(raw_type, &api).into()
    }

    pub fn set_jar_spider_host(
        &self,
        host: Box<dyn FfiJarSpiderHost>,
        cache_dir: String,
        timeout_ms: u64,
    ) {
        let invoker = Arc::new(FfiJarPluginInvoker {
            host: Arc::from(host),
        });
        self.inner.set_custom_jar_invoker(Some(invoker));
        let trimmed_cache = cache_dir.trim();
        if !trimmed_cache.is_empty() {
            self.inner
                .set_plugin_cache_dir(Some(PathBuf::from(trimmed_cache)));
        }
        if timeout_ms > 0 {
            self.inner.set_spider_timeout_ms(timeout_ms);
        }
    }

    pub fn clear_jar_spider_host(&self) {
        self.inner.set_custom_jar_invoker(None);
    }

    pub async fn demo_resolve_play(
        &self,
        media_key: FfiMediaKey,
        episode_key: String,
        line_key: String,
        test_url: String,
    ) -> Result<FfiPlayRequest, FfiError> {
        self.inner
            .demo_resolve_play(media_key.into(), episode_key, line_key, test_url)
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    // ---- Configuration & Sites ----

    pub fn preview_config_text(
        &self,
        source_url: String,
        raw_text: String,
    ) -> Result<FfiConfigCandidate, FfiError> {
        self.inner
            .preview_config_text(&source_url, &raw_text)
            .map(Into::into)
            .map_err(Into::into)
    }

    pub async fn preview_config_url(
        &self,
        source_url: String,
    ) -> Result<FfiConfigCandidate, FfiError> {
        self.inner
            .preview_config_url(&source_url)
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    pub fn activate_config(
        &self,
        id: String,
        name: String,
        candidate: FfiConfigCandidate,
        now_ms: i64,
    ) -> Result<FfiConfigRecord, FfiError> {
        self.inner
            .activate_config(id, name, candidate.into(), now_ms)
            .map(Into::into)
            .map_err(Into::into)
    }

    pub fn list_configs(&self) -> Result<Vec<FfiConfigRecord>, FfiError> {
        self.inner
            .list_configs()
            .map(|items| items.into_iter().map(Into::into).collect())
            .map_err(Into::into)
    }

    pub fn switch_active_config(&self, config_id: String) -> Result<(), FfiError> {
        self.inner
            .switch_active_config(&config_id)
            .map_err(Into::into)
    }

    pub fn active_sites(&self) -> Result<Vec<FfiSiteDescriptor>, FfiError> {
        self.inner
            .active_sites()
            .map(|items| items.into_iter().map(Into::into).collect())
            .map_err(Into::into)
    }

    pub fn set_site_enabled(&self, site_key: String, enabled: bool) -> Result<(), FfiError> {
        self.inner
            .set_site_enabled(&site_key, enabled)
            .map_err(Into::into)
    }

    // ---- Favorites, Watch History & Search History ----

    pub fn upsert_favorite(&self, fav: FfiFavoriteRecord) -> Result<(), FfiError> {
        let model = fav.into();
        self.inner.upsert_favorite(&model).map_err(Into::into)
    }

    pub fn is_favorite(&self, key: FfiMediaKey) -> Result<bool, FfiError> {
        let model = key.into();
        self.inner.is_favorite(&model).map_err(Into::into)
    }

    pub fn list_favorites(&self, limit: u32) -> Result<Vec<FfiFavoriteRecord>, FfiError> {
        self.inner
            .list_favorites(limit)
            .map(|items| items.into_iter().map(Into::into).collect())
            .map_err(Into::into)
    }

    pub fn remove_favorite(&self, key: FfiMediaKey) -> Result<(), FfiError> {
        let model = key.into();
        self.inner.remove_favorite(&model).map_err(Into::into)
    }

    pub fn list_watch_history(&self, limit: u32) -> Result<Vec<FfiWatchHistoryRecord>, FfiError> {
        self.inner
            .list_watch_history(limit)
            .map(|items| items.into_iter().map(Into::into).collect())
            .map_err(Into::into)
    }

    pub fn save_watch_history(&self, record: FfiWatchHistoryRecord) -> Result<(), FfiError> {
        let model = record.into();
        self.inner.save_watch_history(&model).map_err(Into::into)
    }

    pub fn clear_watch_history(&self) -> Result<(), FfiError> {
        self.inner.clear_watch_history().map_err(Into::into)
    }

    pub fn list_search_history(&self, limit: u32) -> Result<Vec<String>, FfiError> {
        self.inner.list_search_history(limit).map_err(Into::into)
    }

    pub fn clear_search_history(&self) -> Result<(), FfiError> {
        self.inner.clear_search_history().map_err(Into::into)
    }

    // ---- Playback Coordination, Danmaku & Settings ----

    pub fn decide_playback_recovery(
        &self,
        lines: Vec<FfiPlayLine>,
        current_line_key: String,
        current_episode_name: String,
        tried_line_keys: Vec<String>,
        error_kind: FfiPlayerErrorKind,
        auto_switch_enabled: bool,
    ) -> FfiPlaybackRecoveryAction {
        let model_lines: Vec<PlayLine> = lines.into_iter().map(Into::into).collect();
        let model_err: PlayerErrorKind = error_kind.into();
        self.inner
            .decide_playback_recovery(
                &model_lines,
                &current_line_key,
                &current_episode_name,
                &tried_line_keys,
                &model_err,
                auto_switch_enabled,
            )
            .into()
    }

    pub fn parse_danmaku_auto(&self, raw: String) -> Result<Vec<FfiDanmakuItem>, FfiError> {
        IrisCore::parse_danmaku_auto(&raw)
            .map(|items| items.into_iter().map(Into::into).collect())
            .map_err(Into::into)
    }

    pub async fn probe_play_lines(
        &self,
        lines: Vec<FfiPlayLine>,
        max_lines: u32,
    ) -> Vec<FfiLineProbeStatus> {
        let model_lines: Vec<PlayLine> = lines.into_iter().map(Into::into).collect();
        let effective_max = if max_lines == 0 {
            iris_core::DEFAULT_PROBE_MAX_LINES
        } else {
            max_lines as usize
        };
        self.inner
            .probe_play_lines(&model_lines, effective_max)
            .await
            .into_iter()
            .map(Into::into)
            .collect()
    }

    pub fn report_playback_verified(
        &self,
        candidate_id: String,
        startup_latency_ms: Option<u32>,
        checked_at_ms: i64,
    ) {
        self.inner
            .report_playback_verified(&candidate_id, startup_latency_ms, checked_at_ms);
    }

    pub fn playback_health(&self, candidate_id: String) -> Option<FfiPlaybackHealth> {
        self.inner.playback_health(&candidate_id).map(Into::into)
    }

    pub async fn fetch_danmaku_by_title(
        &self,
        title: String,
        episode_name: String,
        year: Option<String>,
        direct_url: Option<String>,
    ) -> Result<Vec<FfiDanmakuItem>, FfiError> {
        self.inner
            .fetch_danmaku(
                &title,
                &episode_name,
                year.as_deref(),
                direct_url.as_deref(),
            )
            .await
            .map(|items| items.into_iter().map(Into::into).collect())
            .map_err(Into::into)
    }

    pub fn set_skip_intro_outro(
        &self,
        key: FfiMediaKey,
        skip: FfiSkipIntroOutro,
    ) -> Result<(), FfiError> {
        let model_key = key.into();
        let model_skip: SkipIntroOutro = skip.into();
        self.inner
            .set_skip_intro_outro(&model_key, &model_skip)
            .map_err(Into::into)
    }

    pub fn get_skip_intro_outro(
        &self,
        key: FfiMediaKey,
    ) -> Result<Option<FfiSkipIntroOutro>, FfiError> {
        let model_key = key.into();
        self.inner
            .get_skip_intro_outro(&model_key)
            .map(|opt| opt.map(Into::into))
            .map_err(Into::into)
    }

    pub fn compute_effective_start_ms(
        &self,
        saved_pos_ms: u64,
        skip: Option<FfiSkipIntroOutro>,
    ) -> u64 {
        let model_skip: Option<SkipIntroOutro> = skip.map(Into::into);
        self.inner
            .compute_effective_start_ms(saved_pos_ms, model_skip.as_ref())
    }

    pub fn should_skip_outro(
        &self,
        position_ms: u64,
        duration_ms: Option<u64>,
        skip: Option<FfiSkipIntroOutro>,
    ) -> bool {
        let model_skip: Option<SkipIntroOutro> = skip.map(Into::into);
        self.inner
            .should_skip_outro(position_ms, duration_ms, model_skip.as_ref())
    }

    pub fn get_setting(&self, key: String) -> Result<Option<String>, FfiError> {
        self.inner.get_setting(&key).map_err(Into::into)
    }

    pub fn set_setting(&self, key: String, value: String) -> Result<(), FfiError> {
        self.inner.set_setting(&key, &value).map_err(Into::into)
    }

    pub fn get_home_recommend_mode(&self) -> Result<String, FfiError> {
        self.inner.get_home_recommend_mode().map_err(Into::into)
    }

    pub fn set_home_recommend_mode(&self, mode: String) -> Result<(), FfiError> {
        self.inner
            .set_home_recommend_mode(&mode)
            .map_err(Into::into)
    }

    // ---- TMDB Metadata & Configuration ----

    pub fn get_tmdb_config(&self) -> Result<FfiTmdbConfig, FfiError> {
        self.inner
            .get_tmdb_config()
            .map(Into::into)
            .map_err(Into::into)
    }

    pub fn set_tmdb_config(&self, config: FfiTmdbConfig) -> Result<(), FfiError> {
        self.inner
            .set_tmdb_config(config.into())
            .map_err(Into::into)
    }

    pub async fn test_tmdb_connection(
        &self,
        config: Option<FfiTmdbConfig>,
    ) -> Result<FfiTmdbTestResult, FfiError> {
        self.inner
            .test_tmdb_connection(config.map(Into::into))
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    pub async fn tmdb_home_feed_json(&self) -> Result<String, FfiError> {
        self.inner.tmdb_home_feed_json().await.map_err(Into::into)
    }

    pub async fn tmdb_detail_json(
        &self,
        media_type: String,
        tmdb_id: u64,
    ) -> Result<String, FfiError> {
        self.inner
            .tmdb_detail_json(&media_type, tmdb_id)
            .await
            .map_err(Into::into)
    }

    pub async fn tmdb_season_detail_json(
        &self,
        series_id: u64,
        season_number: u32,
    ) -> Result<String, FfiError> {
        self.inner
            .tmdb_season_detail_json(series_id, season_number)
            .await
            .map_err(Into::into)
    }

    pub async fn tmdb_collection_detail_json(&self, collection_id: u64) -> Result<String, FfiError> {
        self.inner
            .tmdb_collection_detail_json(collection_id)
            .await
            .map_err(Into::into)
    }

    // ---- VOD Browsing, Search & Resolution ----

    pub async fn site_home(&self, site_key: String) -> Result<FfiSiteHomeData, FfiError> {
        self.inner
            .site_home(&site_key)
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    pub async fn site_list(
        &self,
        site_key: String,
        category_id: String,
        filters_json: String,
        page: u32,
    ) -> Result<FfiMediaPage, FfiError> {
        let filters = IrisCore::parse_filter_map_json(&filters_json)?;
        self.inner
            .site_list(&site_key, &category_id, &filters, page)
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    pub async fn site_detail(
        &self,
        site_key: String,
        item_id: String,
    ) -> Result<FfiMediaDetail, FfiError> {
        self.inner
            .site_detail(&site_key, &item_id)
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    pub async fn search_site(
        &self,
        site_key: String,
        keyword: String,
        page: u32,
    ) -> Result<FfiMediaPage, FfiError> {
        self.inner
            .search_site(&site_key, &keyword, page)
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    pub async fn resolve_episode(
        &self,
        site_key: String,
        item_id: String,
        line_key: String,
        episode: FfiEpisodeItem,
    ) -> Result<FfiResolveOutcome, FfiError> {
        let model_episode: EpisodeItem = episode.into();
        self.inner
            .resolve_episode(&site_key, &item_id, &line_key, &model_episode)
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    // ---- DLNA Casting ----

    pub async fn discover_dlna_renderers(&self, timeout_ms: u64) -> Vec<FfiDlnaDevice> {
        self.inner
            .discover_dlna_renderers(timeout_ms)
            .await
            .into_iter()
            .map(Into::into)
            .collect()
    }

    pub async fn cast_to_dlna_renderer(
        &self,
        location: String,
        uri: String,
        metadata: Option<String>,
    ) -> Result<(), FfiError> {
        self.inner
            .cast_to_dlna_renderer(&location, &uri, metadata.as_deref())
            .await
            .map_err(Into::into)
    }

    // ---- Local Backup & Live/EPG Parsing ----

    pub fn export_local_backup_json(&self, now_ms: i64) -> Result<String, FfiError> {
        self.inner
            .export_local_backup_json(now_ms)
            .map_err(Into::into)
    }

    pub fn restore_local_backup_json(
        &self,
        json: String,
        overwrite_existing: bool,
    ) -> Result<FfiRestoreSummary, FfiError> {
        self.inner
            .restore_local_backup_json(&json, overwrite_existing)
            .map(Into::into)
            .map_err(Into::into)
    }

    pub fn parse_live_playlist(&self, raw_text: String) -> Result<Vec<FfiLiveGroup>, FfiError> {
        self.inner
            .parse_live_playlist(&raw_text)
            .map(|groups| groups.into_iter().map(Into::into).collect())
            .map_err(Into::into)
    }

    pub fn parse_xmltv_guide(&self, raw_xml: String) -> Result<FfiEpgGuide, FfiError> {
        self.inner
            .parse_xmltv_guide(&raw_xml)
            .map(Into::into)
            .map_err(Into::into)
    }

    // ---- Source Pack v2 & Pan Credentials ----

    pub async fn install_or_update_source_pack(
        &self,
        manifest_url: String,
    ) -> Result<FfiSourcePackStatus, FfiError> {
        self.inner
            .install_or_update_source_pack(&manifest_url)
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    pub async fn check_source_pack_update(&self) -> Result<FfiSourcePackStatus, FfiError> {
        self.inner
            .check_source_pack_update()
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    pub async fn restore_cached_source_pack(&self) -> Result<FfiSourcePackStatus, FfiError> {
        self.inner
            .restore_cached_source_pack()
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    pub fn source_pack_status(&self) -> FfiSourcePackStatus {
        self.inner.source_pack_status().into()
    }

    pub fn uninstall_source_pack(&self) -> Result<(), FfiError> {
        self.inner.uninstall_source_pack().map_err(Into::into)
    }

    pub async fn get_pan_capabilities(&self) -> Result<Vec<FfiPanCapability>, FfiError> {
        self.inner
            .get_pan_capabilities()
            .await
            .map(|caps| caps.into_iter().map(Into::into).collect())
            .map_err(Into::into)
    }

    pub fn save_pan_creds_json(
        &self,
        pan_id: String,
        creds_json: String,
    ) -> Result<FfiPanAccountSummary, FfiError> {
        let creds = parse_pan_creds_json(&creds_json)?;
        self.inner
            .save_pan_creds(&pan_id, &creds)
            .map(Into::into)
            .map_err(Into::into)
    }

    pub fn delete_pan_creds(&self, pan_id: String) -> Result<(), FfiError> {
        self.inner.delete_pan_creds(&pan_id).map_err(Into::into)
    }

    pub fn list_pan_account_summaries(&self) -> Result<Vec<FfiPanAccountSummary>, FfiError> {
        self.inner
            .list_pan_account_summaries()
            .map(|items| items.into_iter().map(Into::into).collect())
            .map_err(Into::into)
    }

    pub async fn verify_pan_creds(&self, pan_id: String) -> Result<FfiPanVerifyResult, FfiError> {
        self.inner
            .verify_pan_creds(&pan_id)
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    pub async fn cleanup_pan_temp(&self, pan_id: String) -> Result<FfiPanCleanupResult, FfiError> {
        self.inner
            .cleanup_pan_temp(&pan_id)
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    pub async fn site_detail_rich(
        &self,
        site_key: String,
        item_id: String,
    ) -> Result<FfiSourcePackDetailOutcome, FfiError> {
        self.inner
            .site_detail_rich(&site_key, &item_id)
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    pub async fn resolve_episode_rich(
        &self,
        site_key: String,
        item_id: String,
        line_key: String,
        episode: FfiEpisodeItem,
    ) -> Result<FfiSourcePackPlayOutcome, FfiError> {
        let model_episode: EpisodeItem = episode.into();
        self.inner
            .resolve_episode_rich(&site_key, &item_id, &line_key, &model_episode)
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    pub async fn benchmark_source_pack_search(
        &self,
        keyword: String,
        max_concurrency: u32,
        cancel_after_ms: Option<u64>,
    ) -> Result<FfiSourcePackBenchmarkReport, FfiError> {
        let concurrency = usize::try_from(max_concurrency).unwrap_or(usize::MAX);
        self.inner
            .benchmark_source_pack_search(&keyword, concurrency, cancel_after_ms)
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    pub async fn import_config_or_source_pack_url(
        &self,
        id: String,
        name: String,
        source_url: String,
        now_ms: i64,
    ) -> Result<FfiImportUrlOutcome, FfiError> {
        self.inner
            .import_config_or_source_pack_url(id, name, &source_url, now_ms)
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    pub fn supported_pan_qr_ids(&self) -> Vec<String> {
        self.inner.supported_pan_qr_ids()
    }

    pub async fn start_pan_qr_login(&self, pan_id: String) -> Result<FfiPanQrSession, FfiError> {
        self.inner
            .start_pan_qr_login(&pan_id)
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    pub async fn poll_pan_qr_login(
        &self,
        session_id: String,
    ) -> Result<FfiPanQrPollResult, FfiError> {
        self.inner
            .poll_pan_qr_login(&session_id)
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    pub fn cancel_pan_qr_login(&self, session_id: String) -> bool {
        self.inner.cancel_pan_qr_login(&session_id)
    }

    pub fn get_app_update_config(&self) -> Result<FfiAppUpdateConfig, FfiError> {
        self.inner
            .get_app_update_config()
            .map(Into::into)
            .map_err(Into::into)
    }

    pub fn save_app_update_config(
        &self,
        manifest_url: String,
        mirror_urls: Vec<String>,
    ) -> Result<FfiAppUpdateConfig, FfiError> {
        self.inner
            .save_app_update_config(&manifest_url, &mirror_urls)
            .map(Into::into)
            .map_err(Into::into)
    }

    pub fn set_ignored_update_version(&self, version: String) -> Result<(), FfiError> {
        self.inner
            .set_ignored_update_version(&version)
            .map_err(Into::into)
    }

    pub async fn check_app_update(
        &self,
        current_version: String,
        current_version_code: u64,
        platform: String,
        arch: String,
        include_ignored: bool,
    ) -> Result<FfiAppUpdateCheckResult, FfiError> {
        self.inner
            .check_app_update(
                &current_version,
                current_version_code,
                &platform,
                &arch,
                include_ignored,
            )
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    pub async fn download_app_update(
        &self,
        version: String,
        package: FfiAppUpdatePackage,
        cache_dir: String,
    ) -> Result<FfiAppUpdateDownloadStatus, FfiError> {
        let trimmed_cache = cache_dir.trim();
        if trimmed_cache.is_empty() {
            return Err(FfiError::InvalidInput {
                detail: "cache_dir cannot be empty".to_string(),
            });
        }
        let model_package: AppUpdatePackage = package.into();
        self.inner
            .download_app_update(
                &version,
                &model_package,
                std::path::Path::new(trimmed_cache),
            )
            .await
            .map(Into::into)
            .map_err(Into::into)
    }

    pub fn get_app_update_download_status(&self) -> FfiAppUpdateDownloadStatus {
        self.inner.get_app_update_download_status().into()
    }

    pub fn cancel_app_update_download(&self) -> bool {
        self.inner.cancel_app_update_download()
    }

    pub fn reset_app_update_download_status(&self) {
        self.inner.reset_app_update_download_status()
    }
}
