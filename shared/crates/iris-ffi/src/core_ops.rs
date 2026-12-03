use std::path::PathBuf;
use std::sync::Arc;

use iris_core::{AppUpdatePackage, IrisCore};
use iris_model::{EpisodeItem, PlayLine, PlayerErrorKind, SkipIntroOutro};

use crate::playback_types::{
    FfiDanmakuItem, FfiEpisodeItem, FfiPlayLine, FfiPlaybackRecoveryAction, FfiPlayerErrorKind,
    FfiSkipIntroOutro,
};
use crate::source_pack_types::{
    FfiPanAccountSummary, FfiSourcePackBenchmarkReport, FfiSourcePackPlayOutcome,
    parse_pan_creds_json,
};
use crate::types::{FfiError, FfiJarPluginInvoker, FfiJarSpiderHost, FfiLineProbeStatus, FfiMediaKey};
use crate::update_types::{FfiAppUpdateDownloadStatus, FfiAppUpdatePackage};
use crate::vod_types::{FfiMediaPage, FfiResolveOutcome};

pub(crate) fn set_jar_spider_host(
    inner: &IrisCore,
    host: Box<dyn FfiJarSpiderHost>,
    cache_dir: String,
    timeout_ms: u64,
) {
    let invoker = Arc::new(FfiJarPluginInvoker {
        host: Arc::from(host),
    });
    inner.set_custom_jar_invoker(Some(invoker));
    let trimmed_cache = cache_dir.trim();
    if !trimmed_cache.is_empty() {
        inner.set_plugin_cache_dir(Some(PathBuf::from(trimmed_cache)));
    }
    if timeout_ms > 0 {
        inner.set_spider_timeout_ms(timeout_ms);
    }
}

pub(crate) fn decide_playback_recovery(
    inner: &IrisCore,
    lines: Vec<FfiPlayLine>,
    current_line_key: &str,
    current_episode_name: &str,
    tried_line_keys: &[String],
    error_kind: FfiPlayerErrorKind,
    auto_switch_enabled: bool,
) -> FfiPlaybackRecoveryAction {
    let model_lines: Vec<PlayLine> = lines.into_iter().map(Into::into).collect();
    let model_err: PlayerErrorKind = error_kind.into();
    inner
        .decide_playback_recovery(
            &model_lines,
            current_line_key,
            current_episode_name,
            tried_line_keys,
            &model_err,
            auto_switch_enabled,
        )
        .into()
}

pub(crate) async fn probe_play_lines(
    inner: &IrisCore,
    lines: Vec<FfiPlayLine>,
    max_lines: u32,
) -> Vec<FfiLineProbeStatus> {
    let model_lines: Vec<PlayLine> = lines.into_iter().map(Into::into).collect();
    let effective_max = if max_lines == 0 {
        iris_core::DEFAULT_PROBE_MAX_LINES
    } else {
        max_lines as usize
    };
    inner
        .probe_play_lines(&model_lines, effective_max)
        .await
        .into_iter()
        .map(Into::into)
        .collect()
}

pub(crate) async fn fetch_danmaku_by_title(
    inner: &IrisCore,
    title: &str,
    episode_name: &str,
    year: Option<&str>,
    direct_url: Option<&str>,
) -> Result<Vec<FfiDanmakuItem>, FfiError> {
    inner
        .fetch_danmaku(title, episode_name, year, direct_url)
        .await
        .map(|items| items.into_iter().map(Into::into).collect())
        .map_err(Into::into)
}

pub(crate) fn set_skip_intro_outro(
    inner: &IrisCore,
    key: FfiMediaKey,
    skip: FfiSkipIntroOutro,
) -> Result<(), FfiError> {
    let model_key = key.into();
    let model_skip: SkipIntroOutro = skip.into();
    inner
        .set_skip_intro_outro(&model_key, &model_skip)
        .map_err(Into::into)
}

pub(crate) fn get_skip_intro_outro(
    inner: &IrisCore,
    key: FfiMediaKey,
) -> Result<Option<FfiSkipIntroOutro>, FfiError> {
    let model_key = key.into();
    inner
        .get_skip_intro_outro(&model_key)
        .map(|opt| opt.map(Into::into))
        .map_err(Into::into)
}

pub(crate) fn compute_effective_start_ms(
    inner: &IrisCore,
    saved_pos_ms: u64,
    skip: Option<FfiSkipIntroOutro>,
) -> u64 {
    let model_skip: Option<SkipIntroOutro> = skip.map(Into::into);
    inner.compute_effective_start_ms(saved_pos_ms, model_skip.as_ref())
}

pub(crate) fn should_skip_outro(
    inner: &IrisCore,
    position_ms: u64,
    duration_ms: Option<u64>,
    skip: Option<FfiSkipIntroOutro>,
) -> bool {
    let model_skip: Option<SkipIntroOutro> = skip.map(Into::into);
    inner.should_skip_outro(position_ms, duration_ms, model_skip.as_ref())
}

pub(crate) async fn site_list(
    inner: &IrisCore,
    site_key: &str,
    category_id: &str,
    filters_json: &str,
    page: u32,
) -> Result<FfiMediaPage, FfiError> {
    let filters = IrisCore::parse_filter_map_json(filters_json)?;
    inner
        .site_list(site_key, category_id, &filters, page)
        .await
        .map(Into::into)
        .map_err(Into::into)
}

pub(crate) async fn resolve_episode(
    inner: &IrisCore,
    site_key: &str,
    item_id: &str,
    line_key: &str,
    episode: FfiEpisodeItem,
) -> Result<FfiResolveOutcome, FfiError> {
    let model_episode: EpisodeItem = episode.into();
    inner
        .resolve_episode(site_key, item_id, line_key, &model_episode)
        .await
        .map(Into::into)
        .map_err(Into::into)
}

pub(crate) fn save_pan_creds_json(
    inner: &IrisCore,
    pan_id: &str,
    creds_json: &str,
) -> Result<FfiPanAccountSummary, FfiError> {
    let creds = parse_pan_creds_json(creds_json)?;
    inner
        .save_pan_creds(pan_id, &creds)
        .map(Into::into)
        .map_err(Into::into)
}

pub(crate) async fn resolve_episode_rich(
    inner: &IrisCore,
    site_key: &str,
    item_id: &str,
    line_key: &str,
    episode: FfiEpisodeItem,
) -> Result<FfiSourcePackPlayOutcome, FfiError> {
    let model_episode: EpisodeItem = episode.into();
    inner
        .resolve_episode_rich(site_key, item_id, line_key, &model_episode)
        .await
        .map(Into::into)
        .map_err(Into::into)
}

pub(crate) async fn benchmark_source_pack_search(
    inner: &IrisCore,
    keyword: &str,
    max_concurrency: u32,
    cancel_after_ms: Option<u64>,
) -> Result<FfiSourcePackBenchmarkReport, FfiError> {
    let concurrency = usize::try_from(max_concurrency).unwrap_or(usize::MAX);
    inner
        .benchmark_source_pack_search(keyword, concurrency, cancel_after_ms)
        .await
        .map(Into::into)
        .map_err(Into::into)
}

pub(crate) async fn download_app_update(
    inner: &IrisCore,
    version: &str,
    package: FfiAppUpdatePackage,
    cache_dir: &str,
) -> Result<FfiAppUpdateDownloadStatus, FfiError> {
    let trimmed_cache = cache_dir.trim();
    if trimmed_cache.is_empty() {
        return Err(FfiError::InvalidInput {
            detail: "cache_dir cannot be empty".to_string(),
        });
    }
    let model_package: AppUpdatePackage = package.into();
    inner
        .download_app_update(version, &model_package, std::path::Path::new(trimmed_cache))
        .await
        .map(Into::into)
        .map_err(Into::into)
}
