use std::collections::BTreeMap;

use iris_model::{ErrorCode, PlaybackPhase, PlaybackScene, PlaybackStats, SeekWindow};
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PlaybackTarget {
    pub scene: PlaybackScene,
    pub site_key: String,
    pub item_key: String,
    pub line_key: String,
    pub episode_key: Option<String>,
    pub next_episode_key: Option<String>,
}

#[derive(Debug, Clone, Default, Serialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct PlaybackProjection {
    pub request_id: u64,
    pub phase: PlaybackPhase,
    pub active_episode: Option<String>,
    pub confirmed_episode: Option<String>,
    pub error_code: Option<ErrorCode>,
}

#[derive(Debug, Clone, Serialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct Commit {
    pub request_id: u64,
    pub episode_key: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct PlaybackStep {
    pub state: PlaybackProjection,
    pub commits: Vec<Commit>,
}

#[derive(Debug, Deserialize)]
#[serde(
    tag = "type",
    rename_all = "camelCase",
    rename_all_fields = "camelCase"
)]
pub enum PlaybackInput {
    Select {
        site_key: String,
        item_key: String,
        line_key: String,
        episode_key: String,
    },
    Resolved {
        request_id: u64,
        #[serde(default)]
        seek_window: Option<SeekWindow>,
    },
    FirstFrame {
        request_id: u64,
    },
    Failed {
        request_id: u64,
        error_code: ErrorCode,
    },
    Retry,
    Stop,
    Seek {
        request_id: u64,
        position_ms: u64,
    },
    NaturalEnd {
        request_id: u64,
    },
    LineSwitch {
        request: LineSwitchRequest,
    },
}

#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SwitchFrom {
    pub line_key: String,
    pub episode_key: String,
    pub position_ms: u64,
    #[serde(default)]
    pub season: Option<u32>,
    #[serde(default)]
    pub episode: Option<u32>,
}

#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LineEpisode {
    pub episode_key: String,
    pub name: String,
    #[serde(default)]
    pub season: Option<u32>,
    #[serde(default)]
    pub episode: Option<u32>,
}

#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SwitchTo {
    pub line_key: String,
    pub episodes: Vec<LineEpisode>,
}

#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LineSwitchRequest {
    pub from: SwitchFrom,
    pub to: SwitchTo,
    pub selected_name: String,
    #[serde(default)]
    pub mapping: BTreeMap<String, String>,
    pub seek_window: Option<SeekWindow>,
}

#[derive(Debug, Clone, Serialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct LineSwitchProjection {
    pub episode_key: String,
    pub can_seek: bool,
    pub seek_calls_ms: Vec<u64>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct NeedsEpisodeSelection;

#[derive(Debug)]
pub struct PlaybackSessionReducer {
    state: PlaybackProjection,
    target: Option<PlaybackTarget>,
    stats: PlaybackStats,
    seek_window: Option<SeekWindow>,
    pending_position_ms: Option<u64>,
    first_frame_confirmed: bool,
    seek_calls_ms: Vec<u64>,
    autoplay: bool,
}

impl Default for PlaybackSessionReducer {
    fn default() -> Self {
        Self {
            state: PlaybackProjection::default(),
            target: None,
            stats: PlaybackStats::default(),
            seek_window: None,
            pending_position_ms: None,
            first_frame_confirmed: false,
            seek_calls_ms: Vec::new(),
            autoplay: true,
        }
    }
}

impl PlaybackSessionReducer {
    pub fn initial() -> Self {
        Self::default()
    }
    pub fn state(&self) -> &PlaybackProjection {
        &self.state
    }
    pub fn target(&self) -> Option<&PlaybackTarget> {
        self.target.as_ref()
    }
    pub fn stats(&self) -> &PlaybackStats {
        &self.stats
    }
    pub fn can_seek(&self) -> bool {
        self.seek_window.is_some()
    }
    pub fn take_seek_calls(&mut self) -> Vec<u64> {
        std::mem::take(&mut self.seek_calls_ms)
    }
    pub fn set_autoplay(&mut self, enabled: bool) {
        self.autoplay = enabled;
    }

    pub fn update_stats(&mut self, request_id: u64, stats: PlaybackStats) {
        if self.is_current(request_id) {
            self.stats = stats;
        }
    }

    pub fn select(&mut self, target: PlaybackTarget) {
        self.state.request_id = self
            .state
            .request_id
            .checked_add(1)
            .expect("request ID exhausted");
        self.state.phase = PlaybackPhase::Resolving;
        self.state.active_episode.clone_from(&target.episode_key);
        self.state.error_code = None;
        self.target = Some(target);
        self.reset_attempt();
    }

    pub fn stop(&mut self) {
        self.state.phase = PlaybackPhase::Idle;
        self.state.active_episode = None;
        self.state.error_code = None;
        self.target = None;
        self.reset_attempt();
    }

    fn reset_attempt(&mut self) {
        self.stats = PlaybackStats::default();
        self.seek_window = None;
        self.pending_position_ms = None;
        self.first_frame_confirmed = false;
        self.seek_calls_ms.clear();
    }

    fn is_current(&self, request_id: u64) -> bool {
        self.state.request_id == request_id
            && self.target.is_some()
            && !matches!(
                self.state.phase,
                PlaybackPhase::Ended | PlaybackPhase::Failed
            )
    }

    pub fn resolved(&mut self, request_id: u64, window: Option<SeekWindow>) {
        if !self.is_current(request_id) || self.state.phase != PlaybackPhase::Resolving {
            return;
        }
        self.state.phase = PlaybackPhase::WaitingFirstFrame;
        self.seek_window = window.filter(|window| window.start_ms <= window.end_ms);
        if let Some(position) = self.pending_position_ms.take() {
            self.seek(request_id, position);
        }
    }

    pub fn seek(&mut self, request_id: u64, position_ms: u64) {
        if self.is_current(request_id)
            && let Some(window) = self.seek_window
        {
            self.seek_calls_ms
                .push(position_ms.clamp(window.start_ms, window.end_ms));
        }
    }

    pub fn engine_phase(&mut self, request_id: u64, phase: PlaybackPhase) {
        use PlaybackPhase::{Buffering, Connecting, Paused, Playing, WaitingFirstFrame};
        if !self.is_current(request_id) {
            return;
        }
        let allowed = match phase {
            Connecting | Buffering | WaitingFirstFrame => matches!(
                self.state.phase,
                Connecting | Buffering | WaitingFirstFrame | Playing | Paused
            ),
            Playing | Paused => self.first_frame_confirmed,
            _ => false,
        };
        if allowed {
            self.state.phase = phase;
        }
    }

    pub fn first_frame(&mut self, request_id: u64) -> Option<Commit> {
        if !self.is_current(request_id)
            || self.first_frame_confirmed
            || !matches!(
                self.state.phase,
                PlaybackPhase::WaitingFirstFrame
                    | PlaybackPhase::Connecting
                    | PlaybackPhase::Buffering
            )
        {
            return None;
        }
        self.first_frame_confirmed = true;
        self.state.phase = PlaybackPhase::Playing;
        let episode_key = self.state.active_episode.clone()?;
        self.state.confirmed_episode = Some(episode_key.clone());
        Some(Commit {
            request_id,
            episode_key,
        })
    }

    pub fn natural_end(&mut self, request_id: u64) {
        if !self.is_current(request_id) || !self.first_frame_confirmed {
            return;
        }
        self.state.phase = PlaybackPhase::Ended;
        self.seek_window = None;
        let Some(target) = self.target.as_ref() else {
            return;
        };
        if self.autoplay
            && target.scene == PlaybackScene::Vod
            && let Some(next) = target.next_episode_key.as_ref()
        {
            let mut target = target.clone();
            target.episode_key = Some(next.clone());
            target.next_episode_key = None;
            self.select(target);
        }
    }

    pub fn set_next_episode(&mut self, request_id: u64, next: Option<String>) {
        if self.is_current(request_id)
            && let Some(target) = self.target.as_mut()
        {
            target.next_episode_key = next;
        }
    }

    pub fn line_switch(
        &mut self,
        request: &LineSwitchRequest,
    ) -> Result<(), NeedsEpisodeSelection> {
        let mut target = self.target.clone().ok_or(NeedsEpisodeSelection)?;
        if target.scene != PlaybackScene::Vod
            || target.line_key != request.from.line_key
            || target.episode_key.as_deref() != Some(&request.from.episode_key)
        {
            return Err(NeedsEpisodeSelection);
        }
        target.episode_key = Some(select_switch_episode(request)?.episode_key.clone());
        target.line_key.clone_from(&request.to.line_key);
        target.next_episode_key = None;
        self.select(target);
        self.pending_position_ms = Some(request.from.position_ms);
        Ok(())
    }

    pub fn apply(&mut self, input: PlaybackInput) -> PlaybackStep {
        let mut commits = Vec::new();
        match input {
            PlaybackInput::Select {
                site_key,
                item_key,
                line_key,
                episode_key,
            } => self.select(PlaybackTarget {
                scene: PlaybackScene::Vod,
                site_key,
                item_key,
                line_key,
                episode_key: Some(episode_key),
                next_episode_key: None,
            }),
            PlaybackInput::Resolved {
                request_id,
                seek_window,
            } => self.resolved(request_id, seek_window),
            PlaybackInput::FirstFrame { request_id } => {
                commits.extend(self.first_frame(request_id))
            }
            PlaybackInput::Failed {
                request_id,
                error_code,
            } if self.is_current(request_id) => {
                self.state.phase = PlaybackPhase::Failed;
                self.state.error_code = Some(error_code);
                self.seek_window = None;
                self.seek_calls_ms.clear();
            }
            PlaybackInput::Retry if self.state.phase == PlaybackPhase::Failed => {
                if let Some(target) = self.target.clone() {
                    let pending_position_ms = self.pending_position_ms;
                    self.select(target);
                    self.pending_position_ms = pending_position_ms;
                }
            }
            PlaybackInput::Stop => self.stop(),
            PlaybackInput::Seek {
                request_id,
                position_ms,
            } => self.seek(request_id, position_ms),
            PlaybackInput::NaturalEnd { request_id } => self.natural_end(request_id),
            PlaybackInput::LineSwitch { request } => {
                if self.line_switch(&request).is_ok() {
                    self.resolved(self.state.request_id, request.seek_window);
                }
            }
            _ => {}
        }
        PlaybackStep {
            state: self.state.clone(),
            commits,
        }
    }
}

fn select_switch_episode(
    request: &LineSwitchRequest,
) -> Result<&LineEpisode, NeedsEpisodeSelection> {
    if let Some(mapped) = request.mapping.get(&request.from.episode_key) {
        return request
            .to
            .episodes
            .iter()
            .find(|episode| &episode.episode_key == mapped)
            .ok_or(NeedsEpisodeSelection);
    }
    let name = request.selected_name.trim();
    let mut matches = request.to.episodes.iter().filter(|episode| {
        (!name.is_empty() && episode.name.trim().eq_ignore_ascii_case(name))
            || (request.from.episode.is_some()
                && request.from.episode == episode.episode
                && request.from.season == episode.season)
    });
    let selected = matches.next().ok_or(NeedsEpisodeSelection)?;
    if matches.next().is_some() {
        return Err(NeedsEpisodeSelection);
    }
    Ok(selected)
}

pub fn capture_line_switch(
    request: LineSwitchRequest,
) -> Result<LineSwitchProjection, NeedsEpisodeSelection> {
    let mut reducer = PlaybackSessionReducer::initial();
    reducer.select(PlaybackTarget {
        scene: PlaybackScene::Vod,
        site_key: String::new(),
        item_key: String::new(),
        line_key: request.from.line_key.clone(),
        episode_key: Some(request.from.episode_key.clone()),
        next_episode_key: None,
    });
    reducer.line_switch(&request)?;
    reducer.resolved(reducer.state.request_id, request.seek_window);
    Ok(LineSwitchProjection {
        episode_key: reducer
            .state
            .active_episode
            .take()
            .expect("switch selects an episode"),
        can_seek: reducer.can_seek(),
        seek_calls_ms: reducer.take_seek_calls(),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn autoplay_only_accepts_current_playing_request_once() {
        let mut reducer = PlaybackSessionReducer::initial();
        reducer.select(PlaybackTarget {
            scene: PlaybackScene::Vod,
            site_key: "site".into(),
            item_key: "item".into(),
            line_key: "line".into(),
            episode_key: Some("one".into()),
            next_episode_key: Some("two".into()),
        });
        reducer.resolved(1, None);
        assert!(reducer.first_frame(1).is_some());
        assert!(reducer.first_frame(1).is_none());
        reducer.natural_end(1);
        reducer.natural_end(1);
        assert_eq!(reducer.state().request_id, 2);
        assert_eq!(reducer.state().active_episode.as_deref(), Some("two"));
        assert_eq!(reducer.state().confirmed_episode.as_deref(), Some("one"));
    }
}
