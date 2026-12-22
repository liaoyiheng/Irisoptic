use super::{VodAttempt, VodState, cancelled};
use crate::IrisCore;
use iris_model::{
    Clock, ErrorCode, IrisError, PlaybackPhase, SeekWindow, VodCheckpoint, VodCommitStarted,
};
use iris_playback::PlaybackInput;
use serde::Deserialize;
use serde_json::{Value, json};
use uuid::Uuid;

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct EngineEvent {
    #[serde(rename = "type")]
    kind: String,
    request_id: u64,
    position_ms: Option<u64>,
    duration_ms: Option<u64>,
    seek_window: Option<SeekWindow>,
    error_code: Option<ErrorCode>,
    load_token: Option<String>,
    seq: Option<u64>,
}

impl IrisCore {
    pub(super) async fn engine_event(&self, event: EngineEvent) -> Result<Value, IrisError> {
        if matches!(event.kind.as_str(), "failed" | "ended") {
            self.stop_iptv(Some(event.request_id)).await?;
        }
        let mut state = self.vod.lock().await;
        let id = event.request_id;
        let step = |state: &VodState| json!({"state":state.player.state(),"commits":[]});
        // A page may report resolution before any playable media exists.
        if state.sniff.is_some()
            && (event.load_token.is_none()
                || !matches!(event.kind.as_str(), "resolved" | "capabilities"))
        {
            return Ok(step(&state));
        }
        if state.player.state().request_id != id
            || !state.attempt.as_ref().is_some_and(|attempt| {
                attempt.request_id == id
                    && (attempt.load_token.is_some() || event.kind == "failed")
                    && event
                        .load_token
                        .as_ref()
                        .is_none_or(|token| Some(token) == attempt.load_token.as_ref())
            })
        {
            return Ok(step(&state));
        }
        match event.kind.as_str() {
            "resolved" | "capabilities" => {
                state.player.resolved(id, event.seek_window);
                Ok(step(&state))
            }
            "firstFrame" => self.first_frame(&mut state, &event),
            "progress" => {
                self.progress(&mut state, &event)?;
                Ok(step(&state))
            }
            "failed" => {
                super::log_playback(id, state.attempt.as_ref().and_then(|a| a.proxy_task.as_deref()),
                    event.error_code.unwrap_or(ErrorCode::DecodeFailed).as_wire_code());
                state.player.apply(PlaybackInput::Failed {
                    request_id: id,
                    error_code: event.error_code.unwrap_or(ErrorCode::DecodeFailed),
                });
                self.release_vod(&mut state, true).await?;
                Ok(step(&state))
            }
            "ended" => {
                let enabled = self.auto_next()?;
                state.player.set_autoplay(enabled);
                state.player.natural_end(id);
                let next = (state.player.state().request_id != id)
                    .then(|| state.next.take())
                    .flatten();
                if state.player.state().phase == PlaybackPhase::Ended || next.is_some() {
                    self.release_vod(&mut state, true).await?;
                }
                Ok(json!({"state":state.player.state(),"commits":[],"nextEpisodeTarget":next}))
            }
            _ => Err(IrisError::invalid_input("Unknown playback engine event")),
        }
    }

    fn first_frame(&self, state: &mut VodState, event: &EngineEvent) -> Result<Value, IrisError> {
        let attempt = state.attempt.as_mut().ok_or_else(cancelled)?;
        let ready = matches!(
            state.player.state().phase,
            PlaybackPhase::WaitingFirstFrame | PlaybackPhase::Connecting | PlaybackPhase::Buffering
        );
        if attempt.saved.is_some() || !ready {
            return Ok(json!({"state":state.player.state(),"commits":[]}));
        }
        super::log_playback(event.request_id, attempt.proxy_task.as_deref(), "first frame");
        let point = checkpoint(attempt, event, self.clock.now_ms());
        let wrote = self.store.commit_vod_started(&VodCommitStarted {
            checkpoint: point.clone(),
        })?;
        let commit = state.player.first_frame(event.request_id);
        attempt.seen_seq = Some(point.seq);
        attempt.saved = Some(point);
        if wrote {
            self.library_changed("watch_history");
        }
        Ok(
            json!({"state":state.player.state(),"commits":commit.filter(|_| wrote).into_iter().collect::<Vec<_>>()}),
        )
    }

    fn progress(&self, state: &mut VodState, event: &EngineEvent) -> Result<(), IrisError> {
        let Some(attempt) = state.attempt.as_mut() else {
            return Ok(());
        };
        let Some(saved) = &attempt.saved else {
            return Ok(());
        };
        if event
            .seq
            .zip(attempt.seen_seq)
            .is_some_and(|(seq, seen)| seq <= seen)
        {
            return Ok(());
        }
        let point = checkpoint(attempt, event, self.clock.now_ms());
        if point.updated_at_ms - saved.updated_at_ms >= 5_000
            || point.position_ms.abs_diff(saved.position_ms) >= 5_000
        {
            if self.store.save_vod_checkpoint(&point)? {
                self.library_changed("watch_history");
            }
            attempt.saved = Some(point.clone());
        }
        attempt.seen_seq = Some(point.seq);
        attempt.latest = Some(point);
        Ok(())
    }
}

fn checkpoint(attempt: &VodAttempt, event: &EngineEvent, now: i64) -> VodCheckpoint {
    let previous = attempt.latest.as_ref().or(attempt.saved.as_ref());
    VodCheckpoint {
        media_key: attempt.media_key.clone(),
        load_token: attempt
            .load_token
            .clone()
            .expect("published playback has a load token"),
        seq: event
            .seq
            .unwrap_or_else(|| attempt.seen_seq.map_or(0, |seq| seq + 1)),
        position_ms: event
            .position_ms
            .or_else(|| previous.map(|point| point.position_ms))
            .unwrap_or(attempt.initial_position_ms),
        duration_ms: event
            .duration_ms
            .or_else(|| previous.and_then(|point| point.duration_ms)),
        checkpoint_id: Uuid::new_v4().to_string(),
        updated_at_ms: now,
    }
}
