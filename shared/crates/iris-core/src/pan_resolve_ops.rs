use std::collections::HashSet;

use iris_model::{
    EpisodeItem, IrisError, MediaKey, PanErrorCode, PanNotice, PlayLine, PlayRequest,
    ResolveOutcome, SourcePackDetailOutcome, SourcePackPlayOutcome,
};
use iris_pan::detect::parse_share_url;
use iris_pan::driver::{PanError, PanShareRef, decode_pan_token};
use tokio_util::sync::CancellationToken;

use crate::IrisCore;
use crate::pan_creds_ops::read_pan_creds_map;

impl IrisCore {
    /// Expands raw cloud-drive share links or placeholder tokens in `outcome.detail.lines` via `PanEngine`.
    pub(crate) async fn expand_pan_detail(
        &self,
        mut outcome: SourcePackDetailOutcome,
        cancel: CancellationToken,
    ) -> Result<SourcePackDetailOutcome, IrisError> {
        if cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }

        let original_lines = std::mem::take(&mut outcome.detail.lines);
        let mut expanded_lines = Vec::with_capacity(original_lines.len());
        let mut seen_shares: HashSet<(String, String, Option<String>)> = HashSet::new();
        let mut global_line_idx = 0usize;
        let mut pan_lines_processed = 0usize;
        let mut first_pan_notice: Option<PanNotice> = None;

        for line in original_lines {
            let (pending_shares, passthrough) = partition_line_episodes(&line.episodes);
            if pending_shares.is_empty() {
                expanded_lines.push(line);
                continue;
            }

            pan_lines_processed += 1;
            if !passthrough.is_empty() {
                expanded_lines.push(PlayLine {
                    key: line.key.clone(),
                    name: line.name.clone(),
                    episodes: passthrough,
                });
            }

            for (share, fallback_ep) in pending_shares {
                if cancel.is_cancelled() {
                    return Err(IrisError::Cancelled);
                }
                let dedup_key = (share.pan.clone(), share.share_id.clone(), share.pwd.clone());
                if !seen_shares.insert(dedup_key) {
                    continue;
                }
                self.expand_single_share_into(
                    &share,
                    &line.name,
                    fallback_ep,
                    &mut global_line_idx,
                    &mut expanded_lines,
                    &mut first_pan_notice,
                    cancel.clone(),
                )
                .await?;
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

    #[allow(clippy::too_many_arguments)]
    async fn expand_single_share_into(
        &self,
        share: &PanShareRef,
        fallback_line_name: &str,
        fallback_ep: EpisodeItem,
        global_line_idx: &mut usize,
        out_lines: &mut Vec<PlayLine>,
        first_pan_notice: &mut Option<PanNotice>,
        cancel: CancellationToken,
    ) -> Result<(), IrisError> {
        let creds = read_pan_creds_map(self.secure_store.as_ref(), &share.pan)?
            .unwrap_or_default();
        match self
            .pan_engine
            .expand_share(self.fetcher.as_ref(), share, &creds, cancel)
            .await
        {
            Ok(expanded) => {
                self.persist_updated_pan_creds(&share.pan, expanded.updated_creds);
                if first_pan_notice.is_none()
                    && let Some(notice) = expanded.notice
                {
                    *first_pan_notice = Some(notice);
                }
                for exp_line in expanded.lines {
                    let line_key = format!("pan_{}_{}", share.pan, *global_line_idx);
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
                let line_key = format!("pan_{}_{}", share.pan, *global_line_idx);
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
