use std::collections::{BTreeMap, VecDeque};
use std::sync::Arc;

use iris_model::{
    HeaderEntry, IrisError, MAX_QUALITY_OPTIONS, PanCapability, PanErrorCode, PanNotice,
    QualityOption,
};
use iris_net::{HttpFetcher, ProxyStreamSpec, StreamProxyRegistrar};
use tokio_util::sync::CancellationToken;

pub(crate) mod cache;
pub mod cleanup;
pub mod detect;
pub mod driver;
pub mod drivers;

#[cfg(test)]
mod engine_tests;

use crate::detect::{clean_episode_label, is_video_filename, sort_share_files};
use crate::driver::{
    PanContext, PanDriver, PanEpisodeToken, PanError, PanShareFile, PanShareRef, PanVerifyOutcome,
    encode_pan_token,
};

const MAX_EXPAND_SUBDIRS: usize = 5;
const MAX_EXPAND_LINES: usize = 6;

/// One playable line (directory or root) expanded from a cloud-drive share.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ExpandedShareLine {
    pub line_name: String,
    pub episodes: Vec<(String, String)>,
}

/// Result of expanding a cloud-drive share link into playable episode lines.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ExpandedShareOutcome {
    pub lines: Vec<ExpandedShareLine>,
    pub notice: Option<PanNotice>,
    pub updated_creds: Option<BTreeMap<String, String>>,
    pub truncated: bool,
}

/// Final playback resolution with local `StreamProxyRegistrar` URLs applied.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PanProxiedPlayOutcome {
    pub pan: String,
    pub primary_url: String,
    pub primary_headers: Vec<HeaderEntry>,
    pub primary_format: Option<String>,
    pub quality_options: Vec<QualityOption>,
    pub updated_creds: Option<BTreeMap<String, String>>,
}

/// Facade coordinating all 9 native cloud-drive drivers.
pub struct PanEngine {
    drivers: Vec<Arc<dyn PanDriver>>,
}

impl Default for PanEngine {
    fn default() -> Self {
        Self::new()
    }
}

impl PanEngine {
    /// Creates a `PanEngine` loaded with all 9 canonical cloud-drive drivers.
    pub fn new() -> Self {
        Self {
            drivers: drivers::all_drivers(),
        }
    }

    #[cfg(test)]
    pub(crate) fn with_drivers(drivers: Vec<Arc<dyn PanDriver>>) -> Self {
        Self { drivers }
    }

    /// Returns capability metadata and credential field schemas for all 9 cloud drives.
    pub fn all_capabilities(&self) -> Vec<PanCapability> {
        self.drivers.iter().map(|d| d.capability()).collect()
    }

    /// Looks up a driver by canonical pan ID (e.g. `"quark"`, `"p189"`).
    pub fn driver(&self, pan_id: &str) -> Option<&dyn PanDriver> {
        self.drivers
            .iter()
            .find(|d| d.id() == pan_id)
            .map(Arc::as_ref)
    }

    /// Verifies stored credentials against the target cloud-drive API.
    pub async fn verify(
        &self,
        fetcher: &dyn HttpFetcher,
        pan_id: &str,
        creds: &BTreeMap<String, String>,
        cancel: CancellationToken,
    ) -> Result<PanVerifyOutcome, PanError> {
        let driver = self.require_driver(pan_id)?;
        let ctx = PanContext {
            fetcher,
            creds,
            cancel,
        };
        driver.verify(&ctx).await
    }

    /// Expands a cloud-drive share link via bounded BFS (max 5 subdirs, max 6 video lines).
    pub async fn expand_share(
        &self,
        fetcher: &dyn HttpFetcher,
        share: &PanShareRef,
        creds: &BTreeMap<String, String>,
        cancel: CancellationToken,
    ) -> Result<ExpandedShareOutcome, PanError> {
        let driver = self.require_driver(&share.pan)?;
        let has_creds = creds.values().any(|v| !v.trim().is_empty());
        if driver.requires_auth_for_list() && !has_creds {
            return Ok(auth_placeholder_outcome(
                driver,
                share,
                PanErrorCode::PanAuthRequired,
                format!("{} 未配置凭证，请在设置中登录", driver.display_name()),
                None,
            ));
        }

        let mut state = ExpandState::new(creds);
        let root_res = list_share_with_creds(driver, fetcher, share, None, &state.creds, &cancel).await;
        let root_files = match root_res {
            Ok(outcome) => {
                state.apply_creds(outcome.updated_creds);
                outcome.files
            }
            Err(err) => return handle_expand_error(driver, share, err, state),
        };

        collect_dir_listing(
            share,
            driver.display_name(),
            root_files,
            &mut state.lines,
            &mut state.queue,
        );

        expand_subdirs(driver, fetcher, share, &cancel, &mut state).await
    }

    /// Resolves a playback token and registers streams that require local proxying.
    pub async fn resolve_play_with_proxy(
        &self,
        fetcher: &dyn HttpFetcher,
        proxy: &dyn StreamProxyRegistrar,
        token: &PanEpisodeToken,
        creds: &BTreeMap<String, String>,
        cancel: CancellationToken,
    ) -> Result<PanProxiedPlayOutcome, PanError> {
        let driver = self.require_driver(&token.pan)?;
        let ctx = PanContext {
            fetcher,
            creds,
            cancel: cancel.clone(),
        };
        let resolved = driver.resolve_play(&ctx, token).await?;
        if resolved.streams.is_empty() {
            return Err(PanError::ShareInvalid {
                pan: token.pan.clone(),
                message: "未获取到可播放视频流".to_string(),
            });
        }

        let mut quality_options = Vec::with_capacity(resolved.streams.len().min(MAX_QUALITY_OPTIONS));
        let mut primary: Option<(String, Vec<HeaderEntry>, Option<String>)> = None;

        for stream in resolved.streams.into_iter().take(MAX_QUALITY_OPTIONS) {
            if cancel.is_cancelled() {
                return Err(PanError::Cancelled);
            }
            let (final_url, final_headers) = if stream.needs_proxy {
                let proxied = proxy
                    .register_stream(ProxyStreamSpec {
                        url: stream.url,
                        headers: stream.headers,
                        ttl_seconds: stream.ttl_seconds,
                        preserve_headers_on_redirect: true,
                    })
                    .await
                    .map_err(|err| map_iris_error(&token.pan, err))?;
                if primary.is_none() {
                    proxy.warm_stream(&proxied);
                }
                (proxied, Vec::new())
            } else {
                (stream.url, stream.headers)
            };

            if primary.is_none() {
                primary = Some((final_url.clone(), final_headers, stream.format.clone()));
            }
            quality_options.push(QualityOption {
                quality: stream.quality,
                label: stream.label,
                url: final_url,
                format: stream.format,
                adaptive: stream.adaptive,
            });
        }

        let (primary_url, primary_headers, primary_format) = primary.ok_or_else(|| {
            PanError::ShareInvalid {
                pan: token.pan.clone(),
                message: "未获取到可播放视频流".to_string(),
            }
        })?;

        Ok(PanProxiedPlayOutcome {
            pan: resolved.pan,
            primary_url,
            primary_headers,
            primary_format,
            quality_options,
            updated_creds: resolved.updated_creds,
        })
    }

    fn require_driver(&self, pan_id: &str) -> Result<&dyn PanDriver, PanError> {
        self.driver(pan_id).ok_or_else(|| PanError::Unsupported {
            pan: pan_id.to_string(),
            message: format!("不支持的网盘: {pan_id}"),
        })
    }
}

struct ExpandState {
    creds: BTreeMap<String, String>,
    updated_creds: Option<BTreeMap<String, String>>,
    lines: Vec<ExpandedShareLine>,
    queue: VecDeque<(String, String)>,
}

impl ExpandState {
    fn new(creds: &BTreeMap<String, String>) -> Self {
        Self {
            creds: creds.clone(),
            updated_creds: None,
            lines: Vec::new(),
            queue: VecDeque::new(),
        }
    }

    fn apply_creds(&mut self, incoming: Option<BTreeMap<String, String>>) {
        if let Some(updated) = incoming {
            self.creds = updated.clone();
            self.updated_creds = Some(updated);
        }
    }
}

async fn list_share_with_creds(
    driver: &dyn PanDriver,
    fetcher: &dyn HttpFetcher,
    share: &PanShareRef,
    dir_fid: Option<&str>,
    creds: &BTreeMap<String, String>,
    cancel: &CancellationToken,
) -> Result<driver::PanShareListOutcome, PanError> {
    let ctx = PanContext {
        fetcher,
        creds,
        cancel: cancel.clone(),
    };
    driver.list_share(&ctx, share, dir_fid).await
}

async fn expand_subdirs(
    driver: &dyn PanDriver,
    fetcher: &dyn HttpFetcher,
    share: &PanShareRef,
    cancel: &CancellationToken,
    state: &mut ExpandState,
) -> Result<ExpandedShareOutcome, PanError> {
    let mut subdirs_visited = 0usize;
    while let Some((dir_fid, line_label)) = state.queue.pop_front() {
        if subdirs_visited >= MAX_EXPAND_SUBDIRS || state.lines.len() >= MAX_EXPAND_LINES {
            state.queue.push_front((dir_fid, line_label));
            break;
        }
        if cancel.is_cancelled() {
            return Err(PanError::Cancelled);
        }
        subdirs_visited += 1;

        let res = list_share_with_creds(
            driver,
            fetcher,
            share,
            Some(&dir_fid),
            &state.creds,
            cancel,
        )
        .await;

        match res {
            Ok(outcome) => {
                state.apply_creds(outcome.updated_creds);
                collect_dir_listing(
                    share,
                    &line_label,
                    outcome.files,
                    &mut state.lines,
                    &mut state.queue,
                );
            }
            Err(err) => {
                let mut outcome = handle_expand_error(driver, share, err, std::mem::replace(state, ExpandState::new(&BTreeMap::new())))?;
                outcome.truncated = false;
                return Ok(outcome);
            }
        }
    }

    Ok(ExpandedShareOutcome {
        truncated: !state.queue.is_empty(),
        lines: std::mem::take(&mut state.lines),
        notice: None,
        updated_creds: state.updated_creds.take(),
    })
}

fn handle_expand_error(
    driver: &dyn PanDriver,
    share: &PanShareRef,
    err: PanError,
    state: ExpandState,
) -> Result<ExpandedShareOutcome, PanError> {
    let (error_code, message) = match err {
        PanError::AuthRequired { message, .. } => (PanErrorCode::PanAuthRequired, message),
        PanError::AuthExpired { message, .. } => (PanErrorCode::PanAuthExpired, message),
        other => return Err(other),
    };
    if state.lines.is_empty() {
        return Ok(auth_placeholder_outcome(
            driver,
            share,
            error_code,
            message,
            state.updated_creds,
        ));
    }
    Ok(ExpandedShareOutcome {
        lines: state.lines,
        notice: Some(PanNotice {
            error_code,
            pan: Some(share.pan.clone()),
            message,
        }),
        updated_creds: state.updated_creds,
        truncated: false,
    })
}

fn map_iris_error(pan: &str, err: IrisError) -> PanError {
    match err {
        IrisError::Cancelled => PanError::Cancelled,
        other => PanError::Network {
            pan: pan.to_string(),
            message: other.to_string(),
        },
    }
}

fn auth_placeholder_outcome(
    driver: &dyn PanDriver,
    share: &PanShareRef,
    error_code: PanErrorCode,
    message: String,
    updated_creds: Option<BTreeMap<String, String>>,
) -> ExpandedShareOutcome {
    let token = PanEpisodeToken {
        pan: share.pan.clone(),
        share_id: share.share_id.clone(),
        pwd: share.pwd.clone(),
        fid: None,
        name: None,
        size: 0,
        fid_token: None,
        pdir_fid: None,
        extra: BTreeMap::new(),
    };
    ExpandedShareOutcome {
        lines: vec![ExpandedShareLine {
            line_name: driver.display_name().to_string(),
            episodes: vec![("整季".to_string(), encode_pan_token(&token))],
        }],
        notice: Some(PanNotice {
            error_code,
            pan: Some(share.pan.clone()),
            message,
        }),
        updated_creds,
        truncated: false,
    }
}

fn collect_dir_listing(
    share: &PanShareRef,
    line_label: &str,
    files: Vec<PanShareFile>,
    lines: &mut Vec<ExpandedShareLine>,
    queue: &mut VecDeque<(String, String)>,
) {
    let mut dirs = Vec::new();
    let mut videos = Vec::new();
    for file in files {
        if file.is_dir {
            dirs.push(file);
        } else if is_video_filename(&file.name) {
            videos.push(file);
        }
    }

    sort_share_files(&mut videos);
    sort_share_files(&mut dirs);

    if !videos.is_empty() && lines.len() < MAX_EXPAND_LINES {
        let episodes = videos
            .into_iter()
            .map(|f| {
                let label = clean_episode_label(&f.name);
                let token = PanEpisodeToken {
                    pan: share.pan.clone(),
                    share_id: share.share_id.clone(),
                    pwd: share.pwd.clone(),
                    fid: Some(f.fid),
                    name: Some(f.name),
                    size: f.size,
                    fid_token: f.fid_token,
                    pdir_fid: f.pdir_fid,
                    extra: f.extra,
                };
                (label, encode_pan_token(&token))
            })
            .collect();
        lines.push(ExpandedShareLine {
            line_name: line_label.to_string(),
            episodes,
        });
    }

    if lines.len() < MAX_EXPAND_LINES {
        for dir in dirs {
            queue.push_back((dir.fid, format!("{line_label} / {}", dir.name)));
        }
    }
}
