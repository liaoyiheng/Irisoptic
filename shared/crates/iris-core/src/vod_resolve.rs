use std::sync::Arc;

use iris_model::{
    EpisodeItem, IrisError, MediaKey, PanErrorCode, PanNotice, ParseEntry, ResolveOutcome,
    SiteDescriptor, SourcePackPlayOutcome,
};
use iris_parse::normalize_episode_name;
use tokio_util::sync::CancellationToken;

#[path = "play_parser.rs"]
mod play_parser;

use crate::site_meta_ops::{ensure_play_referer, is_site_unplayable};
#[cfg(feature = "js-runtime")]
use crate::source_pack_adapter::build_source_pack_adapter_with_deps;
use crate::source_pack_adapter::{format_pan_notice_reason, is_source_pack_site};
use crate::IrisCore;

impl IrisCore {
    /// Resolves a single episode to a playback outcome, incrementing generation, cancelling any previous
    /// in-flight resolve task, and injecting saved resume `start_position_ms` when matching watch history exists.
    pub async fn resolve_episode(
        &self,
        site_key: &str,
        item_id: &str,
        line_key: &str,
        episode: &EpisodeItem,
    ) -> Result<ResolveOutcome, IrisError> {
        let rich = self
            .resolve_episode_rich(site_key, item_id, line_key, episode)
            .await?;
        if let (Some(notice), ResolveOutcome::Unsupported { reason }) =
            (rich.pan_notice, &rich.outcome)
        {
            let code = notice.error_code.as_str();
            let preserved = if reason.contains(code) {
                reason.clone()
            } else if reason.trim().is_empty() {
                code.to_string()
            } else {
                format!("{code}: {reason}")
            };
            return Ok(ResolveOutcome::Unsupported { reason: preserved });
        }
        Ok(rich.outcome)
    }

    /// Resolves a single episode with optional selectable quality options and structured cloud-drive notices.
    pub async fn resolve_episode_rich(
        &self,
        site_key: &str,
        item_id: &str,
        line_key: &str,
        episode: &EpisodeItem,
    ) -> Result<SourcePackPlayOutcome, IrisError> {
        let generation = self.next_generation();
        let cancel = self.replace_resolve_cancel()?;

        let (config_id, site, spider_spec, parses, config_flags) =
            self.resolve_active_site(site_key)?;
        let site_for_meta = site.clone();
        if is_site_unplayable(&site_for_meta) {
            return Ok(unavailable_site_outcome());
        }

        let media_key = MediaKey {
            config_id: config_id.clone(),
            site_key: site.key.clone(),
            item_id: item_id.to_string(),
        };

        let mut play_outcome = self
            .resolve_episode_initial(
                config_id,
                site,
                spider_spec.as_deref(),
                &media_key,
                line_key,
                episode,
                generation,
                cancel.clone(),
            )
            .await?;

        if cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }

        play_outcome = self
            .try_post_play_pan_handoff(
                play_outcome,
                &media_key,
                line_key,
                episode,
                generation,
                cancel.clone(),
            )
            .await?;

        let fallback_page_url = self
            .try_resolve_needs_parser(
                &mut play_outcome,
                &media_key,
                line_key,
                episode,
                generation,
                &parses,
                &config_flags,
                cancel,
            )
            .await?;

        self.finalize_direct_play_request(
            &mut play_outcome,
            &site_for_meta,
            &media_key,
            episode,
            fallback_page_url.as_deref(),
        )?;

        Ok(play_outcome)
    }

    #[allow(clippy::too_many_arguments)]
    async fn resolve_episode_initial(
        &self,
        config_id: String,
        site: SiteDescriptor,
        spider_spec: Option<&str>,
        media_key: &MediaKey,
        line_key: &str,
        episode: &EpisodeItem,
        generation: u64,
        cancel: CancellationToken,
    ) -> Result<SourcePackPlayOutcome, IrisError> {
        if let Some(pan_play) = self
            .try_resolve_pan_episode(media_key, line_key, episode, generation, cancel.clone())
            .await?
        {
            return Ok(pan_play);
        }

        if is_source_pack_site(&site) {
            #[cfg(feature = "js-runtime")]
            {
                let adapter = build_source_pack_adapter_with_deps(
                    &self.source_pack,
                    Arc::clone(&self.secure_store),
                    site,
                )?;
                return adapter
                    .resolve_rich(media_key.clone(), line_key, episode, generation, cancel)
                    .await;
            }
            #[cfg(not(feature = "js-runtime"))]
            {
                let _ = (line_key, episode, generation, cancel);
                return Err(IrisError::NotSupported(
                    "js-runtime feature is disabled".to_string(),
                ));
            }
        }

        let adapter = self
            .build_source_adapter(config_id, site, spider_spec, cancel.clone())
            .await?;
        let outcome = adapter
            .resolve(media_key.clone(), line_key, episode, generation, cancel)
            .await?;
        Ok(SourcePackPlayOutcome {
            outcome,
            quality_options: Vec::new(),
            pan_notice: None,
            pan: None,
        })
    }

    async fn try_post_play_pan_handoff(
        &self,
        play_outcome: SourcePackPlayOutcome,
        media_key: &MediaKey,
        line_key: &str,
        episode: &EpisodeItem,
        generation: u64,
        cancel: CancellationToken,
    ) -> Result<SourcePackPlayOutcome, IrisError> {
        // Round 15 contract §2.2: if play() returns a pan share URL (with or without `pan` field),
        // hand it off to PanEngine for transfer + local proxy instead of passing the share page to the player.
        let post_play_pan_url = match &play_outcome.outcome {
            ResolveOutcome::Direct(req) => Some(req.url.clone()),
            ResolveOutcome::NeedsParser { raw_url, .. } => Some(raw_url.clone()),
            ResolveOutcome::Unsupported { .. } => None,
        };
        let Some(candidate_url) = post_play_pan_url else {
            return Ok(play_outcome);
        };
        let pan_ep = EpisodeItem {
            key: episode.key.clone(),
            name: episode.name.clone(),
            token: candidate_url,
        };
        if let Some(pan_play) = self
            .try_resolve_pan_episode(media_key, line_key, &pan_ep, generation, cancel)
            .await?
        {
            return Ok(pan_play);
        }
        Ok(play_outcome)
    }

    #[allow(clippy::too_many_arguments)]
    async fn try_resolve_needs_parser(
        &self,
        play_outcome: &mut SourcePackPlayOutcome,
        media_key: &MediaKey,
        line_key: &str,
        episode: &EpisodeItem,
        generation: u64,
        parses: &[ParseEntry],
        config_flags: &[String],
        cancel: CancellationToken,
    ) -> Result<Option<String>, IrisError> {
        let ResolveOutcome::NeedsParser {
            ref mut raw_url,
            ref mut headers,
        } = play_outcome.outcome
        else {
            return Ok(None);
        };

        let (clean_url, inline_headers) = iris_source::split_tvbox_inline_headers(raw_url);
        if !clean_url.is_empty() {
            *raw_url = clean_url;
            iris_source::merge_headers(headers, inline_headers);
        }
        if !raw_url.starts_with("http://") && !raw_url.starts_with("https://") {
            return Ok(None);
        }

        let fallback_page_url = Some(raw_url.clone());
        let resolved = play_parser::resolve_needs_parser(
            Arc::clone(&self.fetcher),
            raw_url,
            headers,
            parses,
            line_key,
            config_flags,
            cancel.clone(),
        )
        .await;
        if cancel.is_cancelled() {
            return Err(IrisError::Cancelled);
        }
        if let Some(parsed) = resolved {
            let format_hint = parsed
                .format_hint_override
                .clone()
                .or_else(|| iris_source::infer_format_hint(&parsed.url));
            play_outcome.outcome = ResolveOutcome::Direct(iris_model::PlayRequest {
                media_key: media_key.clone(),
                episode_key: episode.key.clone(),
                line_key: line_key.to_string(),
                format_hint,
                url: parsed.url,
                headers: parsed.headers,
                subtitles: parsed.subtitles,
                start_position_ms: 0,
                request_generation: generation,
                danmaku_url: parsed.danmaku_url,
                format_hint_override: parsed.format_hint_override,
            });
        }
        Ok(fallback_page_url)
    }

    fn finalize_direct_play_request(
        &self,
        play_outcome: &mut SourcePackPlayOutcome,
        site_for_meta: &SiteDescriptor,
        media_key: &MediaKey,
        episode: &EpisodeItem,
        fallback_page_url: Option<&str>,
    ) -> Result<(), IrisError> {
        let ResolveOutcome::Direct(ref mut req) = play_outcome.outcome else {
            return Ok(());
        };

        let (clean_url, inline_headers) = iris_source::split_tvbox_inline_headers(&req.url);
        if !clean_url.is_empty() {
            if clean_url != req.url {
                req.url = clean_url;
                req.format_hint = iris_source::infer_format_hint(&req.url);
            }
            iris_source::merge_headers(&mut req.headers, inline_headers);
        }
        ensure_play_referer(&mut req.headers, site_for_meta, fallback_page_url, &req.url);
        if let Some(history) = self.store.get_watch_history(media_key)?
            && matches_history_episode(&history.episode_key, &history.episode_name, episode)
        {
            req.start_position_ms = history.position_ms;
        }
        self.stream_proxy.warm_stream(&req.url);
        Ok(())
    }
}

fn unavailable_site_outcome() -> SourcePackPlayOutcome {
    let notice = PanNotice {
        error_code: PanErrorCode::SiteUnavailable,
        pan: None,
        message: "该源暂不可用".to_string(),
    };
    SourcePackPlayOutcome {
        outcome: ResolveOutcome::Unsupported {
            reason: format_pan_notice_reason(&notice),
        },
        quality_options: Vec::new(),
        pan_notice: Some(notice),
        pan: None,
    }
}

fn matches_history_episode(
    history_episode_key: &str,
    history_episode_name: &str,
    episode: &EpisodeItem,
) -> bool {
    if history_episode_key == episode.key {
        return true;
    }
    let hist_norm = normalize_episode_name(history_episode_name);
    !hist_norm.is_empty() && hist_norm == normalize_episode_name(&episode.name)
}
