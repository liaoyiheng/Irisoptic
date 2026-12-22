use super::VodTarget;
use crate::{IrisCore, encode, field};
use iris_model::{CancellationToken, ErrorCode, IrisError};
use iris_playback::{LineEpisode, LineSwitchRequest, SwitchFrom, SwitchTo};
use serde_json::{Value, json};

impl IrisCore {
    pub(super) async fn line_switch(&self, params: &Value) -> Result<Value, IrisError> {
        let (selected, epoch) = {
            let state = self.vod.lock().await;
            (
                state
                    .selected
                    .clone()
                    .ok_or_else(|| IrisError::invalid_input("No selected VOD episode"))?,
                state.player.state().request_id,
            )
        };
        let key: String = field(params, "targetLineKey")?;
        let episodes: Vec<LineEpisode> = field(params, "targetEpisodes")?;
        let window = field(params, "seekWindow")?;
        let selection = iris_playback::capture_line_switch(LineSwitchRequest {
            from: SwitchFrom {
                line_key: selected.line_key.clone(),
                episode_key: selected.episode_key.clone(),
                position_ms: field(params, "currentPositionMs")?,
                season: None,
                episode: None,
            },
            to: SwitchTo {
                line_key: key.clone(),
                episodes,
            },
            selected_name: selected.episode_name.clone(),
            mapping: Default::default(),
            seek_window: window,
        });
        let Ok(selection) = selection else {
            return Ok(
                json!({"ambiguous":true,"canSeek":false,"state":self.vod.lock().await.player.state()}),
            );
        };
        let line_name: String = field(params, "targetLineName")?;
        // An accepted switch invalidates page callbacks before the detail fetch.
        // Keep the selection for the epoch check and for retry if the lookup fails.
        {
            let mut state = self.vod.lock().await;
            if state.player.state().request_id != epoch || state.selected.is_none() {
                return Err(super::cancelled());
            }
            if state.sniff.is_some() {
                self.end_sniff(&mut state, Some(ErrorCode::Cancelled)).await?;
            }
        }
        let (_, detail, _) = self
            .vod_detail(&selected.media_key, None, CancellationToken::new())
            .await?;
        let episode = detail
            .lines
            .iter()
            .find(|line| line.key == key)
            .and_then(|line| {
                line.episodes.iter().find(|episode| {
                    episode.key == selection.episode_key || episode.token == selection.episode_key
                })
            })
            .ok_or_else(|| IrisError::invalid_input("Unknown alternate episode"))?;
        let seek = selection.seek_calls_ms.first().copied();
        let mut result = self
            .resolve_episode_at(
                VodTarget {
                    line_key: key,
                    line_name,
                    episode_key: episode.key.clone(),
                    episode_name: episode.name.clone(),
                    episode_token: episode.token.clone(),
                    file_id: None,
                    file_name: None,
                    season_number: episode.season_number,
                    episode_number: episode.episode_number,
                    from_history: false,
                    start_position_ms: Some(seek.unwrap_or(0)),
                    ..selected
                },
                Some(epoch),
            )
            .await?;
        result["matchedEpisode"] = encode(episode)?;
        result["ambiguous"] = json!(false);
        result["canSeek"] = json!(selection.can_seek);
        result["seekTargetMs"] = json!(seek);
        Ok(result)
    }
}
