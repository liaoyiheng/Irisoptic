use super::*;
use iris_model::{EpisodeItem, WatchHistoryRecord};
use std::sync::atomic::Ordering;

struct Candidate<'a> {
    line: &'a PlayLine,
    episode: &'a EpisodeItem,
}

impl Candidate<'_> {
    fn tier(&self, row: &WatchHistoryRecord) -> Option<usize> {
        let same_line = self.line.key == row.line_key;
        if same_line && self.episode.key == row.episode_key {
            return Some(0);
        }
        if self.episode.name != row.episode_name {
            return None;
        }
        Some(if same_line {
            1
        } else if !row.line_name.trim().is_empty() && self.line.name == row.line_name {
            2
        } else {
            3
        })
    }

    fn fields(&self) -> Value {
        json!({"lineKey":self.line.key,"lineName":self.line.name,
            "episodeKey":self.episode.key,"episodeName":self.episode.name,"episodeToken":self.episode.token})
    }
}

fn matches<'a>(
    detail: &'a MediaDetail,
    row: &WatchHistoryRecord,
) -> Result<(&'static str, Vec<Candidate<'a>>), IrisError> {
    const TIERS: [&str; 4] = [
        "exact",
        "line_episode_name",
        "line_name_episode_name",
        "cross_line_candidates",
    ];
    let mut best = TIERS.len();
    let mut hits = Vec::new();
    for line in &detail.lines {
        for episode in &line.episodes {
            let candidate = Candidate { line, episode };
            let Some(tier) = candidate.tier(row) else {
                continue;
            };
            if tier < best {
                hits.clear();
                best = tier;
            }
            if tier == best && (tier == 3 || hits.is_empty()) {
                hits.push(candidate);
            }
        }
    }
    let tier = TIERS
        .get(best)
        .ok_or_else(|| IrisError::new(ErrorCode::EpisodeUnavailable, "Episode unavailable"))?;
    Ok((tier, hits))
}

fn detail_error(error: IrisError) -> IrisError {
    match error.code {
        ErrorCode::ShareInvalid | ErrorCode::Cancelled => error,
        _ => IrisError::new(ErrorCode::DetailUnavailable, "Detail unavailable"),
    }
}

impl IrisCore {
    pub(super) async fn resume_history(&self, key: MediaKey) -> Result<Value, IrisError> {
        let row = self
            .store
            .get_watch_history(&key)?
            .ok_or_else(|| IrisError::new(ErrorCode::HistoryNotFound, "History not found"))?;
        let cancel = CancellationToken::new();
        let _guard = cancel.clone().drop_guard();
        let generation = {
            let mut state = self.vod.lock().await;
            if let Some(previous) = state.history_lookup.replace(cancel.clone()) {
                previous.cancel();
            }
            self.playback_generation.load(Ordering::Acquire)
        };
        let lookup = async {
            let pack = self
                .detail_pack(&key)
                .await
                .map_err(|_| IrisError::new(ErrorCode::SiteUnavailable, "Site unavailable"))?;
            self.fetch_detail(pack, &key, None, cancel.clone())
                .await
                .map_err(detail_error)
        };
        let (_, detail, share) = tokio::select! {
            biased;
            _ = cancel.cancelled() => return Err(cancelled()),
            result = lookup => result?,
        };
        self.check_playback_generation(generation)?;
        let (tier, hits) = matches(&detail, &row)?;
        self.cache_vod_detail(key.config_id.clone(), detail.clone(), share)
            .await;
        if cancel.is_cancelled() {
            return Err(cancelled());
        }
        if hits.len() > 1 {
            return Ok(
                json!({"outcome":"episodeChoices","matchTier":tier,"detail":detail,
                "candidates":hits.iter().map(Candidate::fields).collect::<Vec<_>>() }),
            );
        }
        let Candidate { line, episode } = hits[0];
        let target = VodTarget {
            media_key: key,
            title: detail.card.title.clone(),
            poster_url: detail.card.poster_url.clone(),
            line_key: line.key.clone(),
            line_name: line.name.clone(),
            episode_key: episode.key.clone(),
            episode_name: episode.name.clone(),
            episode_token: episode.token.clone(),
            file_id: row.file_id,
            file_name: row.file_name,
            history_scope: Some(row.history_scope),
            season_number: episode.season_number.or(row.season_number),
            episode_number: episode.episode_number.or(row.episode_number),
            catalog_key: row.catalog_key,
            start_position_ms: Some(row.position_ms),
            site_name: detail.card.site_name.clone(),
            pack_name: detail.card.pack_name.clone(),
            from_history: true,
            refresh: None,
        };
        let mut matched = encode(&target)?;
        matched["nextEpisode"] = encode(resolve::episode_selection(&detail, &target)?.1)?;
        // Do not let a late detail response take over a newer playback scene.
        self.playback_generation
            .compare_exchange(
                generation,
                generation.wrapping_add(1),
                Ordering::AcqRel,
                Ordering::Acquire,
            )
            .map_err(|_| cancelled())?;
        let playback = self
            .resolve_generation(target, None, None, generation.wrapping_add(1))
            .await?;
        if playback["outcome"] == "failure" {
            let code = field(&playback["error"], "code")?;
            return Err(IrisError::new(code, "Playback failed"));
        }
        let outcome = playback["outcome"].as_str().unwrap_or("needsAuth");
        Ok(
            json!({"outcome":outcome,"matchTier":tier,"detail":detail,"matchedTarget":matched,
            "candidates":[],"playback":playback}),
        )
    }
}
