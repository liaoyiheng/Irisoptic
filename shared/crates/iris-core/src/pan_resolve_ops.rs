use std::collections::{BTreeMap, HashSet};
use std::sync::Arc;

use iris_model::{
    EpisodeItem, IrisError, MediaKey, PanErrorCode, PanNotice, PlayLine, PlayRequest,
    ResolveOutcome, SourcePackDetailOutcome, SourcePackPlayOutcome,
};
use iris_pan::ExpandedShareOutcome;
use iris_pan::detect::parse_share_url;
use iris_pan::driver::{PanError, PanShareRef, decode_pan_token};
use tokio::sync::Semaphore;
use tokio::task::JoinSet;
use tokio_util::sync::CancellationToken;

use crate::IrisCore;
use crate::pan_creds_ops::read_pan_creds_map;

const MAX_PARALLEL_SHARE_EXPANDS: usize = 4;

enum DetailSlot {
    Passthrough(PlayLine),
    ShareTask {
        task_idx: usize,
        pan: String,
        fallback_line_name: String,
        fallback_ep: EpisodeItem,
    },
}

struct ShareExpandTask {
    share: PanShareRef,
    creds: BTreeMap<String, String>,
}

impl IrisCore {
    /// Expands raw cloud-drive share links or placeholder tokens in `outcome.detail.lines` via `PanEngine`.
    /// Distinct share links on a detail page are expanded concurrently (up to 4 in flight) while preserving
    /// deterministic original line ordering.
    pub(crate) async fn expand_pan_detail(
        &self,
        mut outcome: SourcePackDetailOutcome,
        cancel: CancellationToken,
    ) -> Result<SourcePackDetailOutcome, IrisError> {
        if cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }

        let original_lines = std::mem::take(&mut outcome.detail.lines);
        let mut slots = Vec::with_capacity(original_lines.len());
        let mut tasks = Vec::new();
        let mut seen_shares: HashSet<(String, String, Option<String>)> = HashSet::new();
        let mut pan_lines_processed = 0usize;

        for line in original_lines {
            let (pending_shares, passthrough) = partition_line_episodes(&line.episodes);
            if pending_shares.is_empty() {
                slots.push(DetailSlot::Passthrough(line));
                continue;
            }

            pan_lines_processed += 1;
            if !passthrough.is_empty() {
                slots.push(DetailSlot::Passthrough(PlayLine {
                    key: line.key.clone(),
                    name: line.name.clone(),
                    episodes: passthrough,
                }));
            }

            for (share, fallback_ep) in pending_shares {
                let dedup_key = (share.pan.clone(), share.share_id.clone(), share.pwd.clone());
                if !seen_shares.insert(dedup_key) {
                    continue;
                }
                let creds = read_pan_creds_map(self.secure_store.as_ref(), &share.pan)?
                    .unwrap_or_default();
                let task_idx = tasks.len();
                let pan = share.pan.clone();
                tasks.push(ShareExpandTask { share, creds });
                slots.push(DetailSlot::ShareTask {
                    task_idx,
                    pan,
                    fallback_line_name: line.name.clone(),
                    fallback_ep,
                });
            }
        }

        let mut task_results = self.run_share_expand_tasks(tasks, cancel).await?;
        let mut expanded_lines = Vec::with_capacity(slots.len());
        let mut global_line_idx = 0usize;
        let mut first_pan_notice: Option<PanNotice> = None;

        for slot in slots {
            match slot {
                DetailSlot::Passthrough(line) => expanded_lines.push(line),
                DetailSlot::ShareTask {
                    task_idx,
                    pan,
                    fallback_line_name,
                    fallback_ep,
                } => {
                    let Some(res) = task_results[task_idx].take() else {
                        continue;
                    };
                    self.apply_expanded_share_result(
                        &pan,
                        &fallback_line_name,
                        fallback_ep,
                        res,
                        &mut global_line_idx,
                        &mut expanded_lines,
                        &mut first_pan_notice,
                    )?;
                }
            }
        }

        if pan_lines_processed > 0 {
            if let Some(notice) = first_pan_notice {
                outcome.pan_notice = Some(notice);
            } else if outcome
                .pan_notice
                .as_ref()
                .is_some_and(|n| n.error_code == PanErrorCode::PanAuthRequired)
            {
                // Clear stale PAN_AUTH_REQUIRED emitted when bundle.js received empty creds.
                outcome.pan_notice = None;
            }
        }

        outcome.detail.lines = expanded_lines;
        Ok(outcome)
    }

    async fn run_share_expand_tasks(
        &self,
        tasks: Vec<ShareExpandTask>,
        cancel: CancellationToken,
    ) -> Result<Vec<Option<Result<ExpandedShareOutcome, PanError>>>, IrisError> {
        if tasks.is_empty() {
            return Ok(Vec::new());
        }
        if tasks.len() == 1 {
            let task = tasks.into_iter().next().unwrap();
            let res = self
                .pan_engine
                .expand_share(self.fetcher.as_ref(), &task.share, &task.creds, cancel)
                .await;
            return Ok(vec![Some(res)]);
        }

        let task_count = tasks.len();
        let semaphore = Arc::new(Semaphore::new(MAX_PARALLEL_SHARE_EXPANDS));
        let group_cancel = cancel.child_token();
        let mut join_set = JoinSet::new();

        for (idx, task) in tasks.into_iter().enumerate() {
            let sem = Arc::clone(&semaphore);
            let pan_engine = Arc::clone(&self.pan_engine);
            let fetcher = Arc::clone(&self.fetcher);
            let token = group_cancel.clone();
            join_set.spawn(async move {
                let _permit = tokio::select! {
                    biased;
                    _ = token.cancelled() => return (idx, Err(PanError::Cancelled)),
                    permit = sem.acquire_owned() => match permit {
                        Ok(p) => p,
                        Err(_) => return (idx, Err(PanError::Cancelled)),
                    },
                };
                let res = pan_engine
                    .expand_share(fetcher.as_ref(), &task.share, &task.creds, token)
                    .await;
                (idx, res)
            });
        }

        let mut results: Vec<Option<Result<ExpandedShareOutcome, PanError>>> =
            (0..task_count).map(|_| None).collect();
        while let Some(joined) = join_set.join_next().await {
            match joined {
                Ok((idx, Err(PanError::Cancelled))) => {
                    group_cancel.cancel();
                    join_set.abort_all();
                    return Err(IrisError::Cancelled);
                }
                Ok((idx, res)) => {
                    results[idx] = Some(res);
                }
                Err(err) => {
                    tracing::warn!(error = %err, "pan share expand task panicked or was aborted");
                }
            }
        }
        Ok(results)
    }

    #[allow(clippy::too_many_arguments)]
    fn apply_expanded_share_result(
        &self,
        pan: &str,
        fallback_line_name: &str,
        fallback_ep: EpisodeItem,
        res: Result<ExpandedShareOutcome, PanError>,
        global_line_idx: &mut usize,
        out_lines: &mut Vec<PlayLine>,
        first_pan_notice: &mut Option<PanNotice>,
    ) -> Result<(), IrisError> {
        match res {
            Ok(expanded) => {
                self.persist_updated_pan_creds(pan, expanded.updated_creds);
                if first_pan_notice.is_none()
                    && let Some(notice) = expanded.notice
                {
                    *first_pan_notice = Some(notice);
                }
                for exp_line in expanded.lines {
                    let line_key = format!("pan_{pan}_{}", *global_line_idx);
                    *global_line_idx += 1;
                    let episodes = exp_line
                        .episodes
                        .into_iter()
                        .enumerate()
                        .map(|(ep_idx, (ep_name, ep_token))| EpisodeItem {
                            key: format!("{line_key}::ep{ep_idx}"),
                            name: ep_name,
                            token: ep_token,
                        })
                        .collect();
                    out_lines.push(PlayLine {
                        key: line_key,
                        name: exp_line.line_name,
                        episodes,
                    });
                }
                Ok(())
            }
            Err(PanError::Cancelled) => Err(IrisError::Cancelled),
            Err(pan_err) => {
                let notice = pan_error_to_notice(&pan_err);
                if first_pan_notice.is_none() {
                    *first_pan_notice = Some(notice);
                }
                let line_key = format!("pan_{pan}_{}", *global_line_idx);
                *global_line_idx += 1;
                out_lines.push(PlayLine {
                    key: line_key,
                    name: fallback_line_name.to_string(),
                    episodes: vec![fallback_ep],
                });
                Ok(())
            }
        }
    }

    /// Intercepts `iris-pan:`, raw share URLs, or legacy Batch 12 tokens before source-pack / TVBox adapters.
    pub(crate) async fn try_resolve_pan_episode(
        &self,
        media_key: &MediaKey,
        line_key: &str,
        episode: &EpisodeItem,
        generation: u64,
        cancel: CancellationToken,
    ) -> Result<Option<SourcePackPlayOutcome>, IrisError> {
        let Some(pan_token) = decode_pan_token(&episode.token) else {
            return Ok(None);
        };
        if cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }

        let creds = read_pan_creds_map(self.secure_store.as_ref(), &pan_token.pan)?
            .unwrap_or_default();
        let resolved = self
            .pan_engine
            .resolve_play_with_proxy(
                self.fetcher.as_ref(),
                self.stream_proxy.as_ref(),
                &pan_token,
                &creds,
                cancel,
            )
            .await;

        match resolved {
            Ok(proxied) => {
                self.persist_updated_pan_creds(&proxied.pan, proxied.updated_creds);
                let outcome = ResolveOutcome::Direct(PlayRequest {
                    media_key: media_key.clone(),
                    episode_key: episode.key.clone(),
                    line_key: line_key.to_string(),
                    format_hint: proxied.primary_format,
                    url: proxied.primary_url,
                    headers: proxied.primary_headers,
                    subtitles: Vec::new(),
                    start_position_ms: 0,
                    request_generation: generation,
                    danmaku_url: None,
                    format_hint_override: None,
                });
                Ok(Some(SourcePackPlayOutcome {
                    outcome,
                    quality_options: proxied.quality_options,
                    pan_notice: None,
                    pan: Some(proxied.pan),
                }))
            }
            Err(PanError::Cancelled) => Err(IrisError::Cancelled),
            Err(pan_err) => {
                let notice = pan_error_to_notice(&pan_err);
                let reason = format!("{}: {}", notice.error_code.as_str(), notice.message);
                Ok(Some(SourcePackPlayOutcome {
                    outcome: ResolveOutcome::Unsupported { reason },
                    quality_options: Vec::new(),
                    pan_notice: Some(notice),
                    pan: pan_err.pan().map(str::to_string),
                }))
            }
        }
    }
}

fn partition_line_episodes(episodes: &[EpisodeItem]) -> (Vec<(PanShareRef, EpisodeItem)>, Vec<EpisodeItem>) {
    let mut pending = Vec::new();
    let mut passthrough = Vec::new();
    for ep in episodes {
        if let Some(share) = extract_pending_pan_share(&ep.token) {
            pending.push((share, ep.clone()));
        } else {
            passthrough.push(ep.clone());
        }
    }
    (pending, passthrough)
}

fn extract_pending_pan_share(token: &str) -> Option<PanShareRef> {
    if let Some(share) = parse_share_url(token) {
        return Some(share);
    }
    let tok = decode_pan_token(token)?;
    if tok.fid.is_some() {
        return None;
    }
    Some(PanShareRef {
        pan: tok.pan,
        share_id: tok.share_id,
        pwd: tok.pwd,
        raw_url: String::new(),
    })
}

fn pan_error_to_notice(err: &PanError) -> PanNotice {
    PanNotice {
        error_code: err.error_code(),
        pan: err.pan().map(str::to_string),
        message: err.message().to_string(),
    }
}
