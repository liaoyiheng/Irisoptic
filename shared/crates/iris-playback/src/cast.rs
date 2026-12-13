use iris_model::{CastDeviceInfo, ErrorCode, IrisError, PlaybackScene};

#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub enum CastPhase {
    #[default]
    Local,
    Discovering,
    PreparingMedia,
    Sending,
    WaitingRemotePlayback,
    RemotePlaying,
    RemotePaused,
    RemoteUnconfirmed,
    Stopping,
    LocalPlayback,
    Ended,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum RemotePlayback {
    Playing,
    Paused,
    Unconfirmed,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum StopDestination {
    LocalPlayback,
    Ended,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CastEffect {
    Discover,
    PrepareMedia,
    PauseLocalAndSend,
    PollRemote,
    CollectRemotePosition,
    StopRemote,
    ResumeLocal { position_ms: u64 },
    Ended,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum StopProgress {
    Sampling,
    Sending,
    Failed,
}

#[derive(Debug, Default)]
pub struct CastSessionMachine {
    phase: CastPhase,
    generation: u64,
    scene: Option<PlaybackScene>,
    device: Option<CastDeviceInfo>,
    last_position_ms: u64,
    stop: Option<(StopDestination, StopProgress)>,
}

impl CastSessionMachine {
    pub fn phase(&self) -> CastPhase {
        self.phase
    }
    pub fn generation(&self) -> u64 {
        self.generation
    }
    pub fn device(&self) -> Option<&CastDeviceInfo> {
        self.device.as_ref()
    }
    pub fn last_position_ms(&self) -> u64 {
        self.last_position_ms
    }
    pub fn stop_failed(&self) -> bool {
        self.stop
            .is_some_and(|(_, progress)| progress == StopProgress::Failed)
    }

    pub fn begin(
        &mut self,
        scene: PlaybackScene,
        position_ms: u64,
    ) -> Result<CastEffect, IrisError> {
        if scene == PlaybackScene::PlatformLive {
            return Err(IrisError::new(
                ErrorCode::PlaybackUnsupported,
                "Platform live casting is unavailable",
            ));
        }
        if !matches!(
            self.phase,
            CastPhase::Local | CastPhase::LocalPlayback | CastPhase::Ended
        ) {
            return Err(IrisError::new(
                ErrorCode::CastFailed,
                "A cast session is already active",
            ));
        }
        self.generation = self
            .generation
            .checked_add(1)
            .expect("cast generation exhausted");
        self.phase = CastPhase::Discovering;
        self.scene = Some(scene);
        self.last_position_ms = position_ms;
        Ok(CastEffect::Discover)
    }

    pub fn choose_device(&mut self, generation: u64, device: CastDeviceInfo) -> Option<CastEffect> {
        if self.generation != generation || self.phase != CastPhase::Discovering {
            return None;
        }
        self.device = Some(device);
        self.phase = CastPhase::PreparingMedia;
        Some(CastEffect::PrepareMedia)
    }

    pub fn media_ready(&mut self, generation: u64) -> Option<CastEffect> {
        if self.generation != generation || self.phase != CastPhase::PreparingMedia {
            return None;
        }
        self.phase = CastPhase::Sending;
        Some(CastEffect::PauseLocalAndSend)
    }

    pub fn sent(&mut self, generation: u64) -> Option<CastEffect> {
        if self.generation != generation || self.phase != CastPhase::Sending {
            return None;
        }
        self.phase = CastPhase::WaitingRemotePlayback;
        Some(CastEffect::PollRemote)
    }

    /// Report feedback only after matching it to this generation's media URI.
    pub fn remote_feedback(
        &mut self,
        generation: u64,
        state: RemotePlayback,
        position_ms: Option<u64>,
    ) {
        if self.generation != generation
            || !matches!(
                self.phase,
                CastPhase::WaitingRemotePlayback
                    | CastPhase::RemotePlaying
                    | CastPhase::RemotePaused
                    | CastPhase::RemoteUnconfirmed
            )
        {
            return;
        }
        self.phase = match state {
            RemotePlayback::Playing => CastPhase::RemotePlaying,
            RemotePlayback::Paused => CastPhase::RemotePaused,
            RemotePlayback::Unconfirmed => CastPhase::RemoteUnconfirmed,
        };
        if self.phase != CastPhase::RemoteUnconfirmed
            && let Some(position) = position_ms
        {
            self.last_position_ms = position;
        }
    }

    /// Closing the controls does not signal the renderer or cancel its polling.
    pub fn leave_controls(&self) {}

    pub fn request_stop(&mut self, destination: StopDestination) -> Option<CastEffect> {
        if !matches!(
            self.phase,
            CastPhase::Sending
                | CastPhase::WaitingRemotePlayback
                | CastPhase::RemotePlaying
                | CastPhase::RemotePaused
                | CastPhase::RemoteUnconfirmed
        ) {
            return None;
        }
        self.phase = CastPhase::Stopping;
        let (progress, effect) = match destination {
            StopDestination::LocalPlayback => {
                (StopProgress::Sampling, CastEffect::CollectRemotePosition)
            }
            StopDestination::Ended => (StopProgress::Sending, CastEffect::StopRemote),
        };
        self.stop = Some((destination, progress));
        Some(effect)
    }

    /// Pass `None` when the renderer cannot confirm a current position.
    pub fn stop_position(
        &mut self,
        generation: u64,
        position_ms: Option<u64>,
    ) -> Option<CastEffect> {
        let (destination, StopProgress::Sampling) = self.stop? else {
            return None;
        };
        if self.generation != generation {
            return None;
        }
        if let Some(position) = position_ms {
            self.last_position_ms = position;
        }
        self.stop = Some((destination, StopProgress::Sending));
        Some(CastEffect::StopRemote)
    }

    pub fn stop_result(&mut self, generation: u64, confirmed_stopped: bool) -> Option<CastEffect> {
        let (destination, StopProgress::Sending) = self.stop? else {
            return None;
        };
        if self.generation != generation {
            return None;
        }
        if !confirmed_stopped {
            self.stop = Some((destination, StopProgress::Failed));
            return None;
        }
        self.stop = None;
        self.device = None;
        match destination {
            StopDestination::LocalPlayback => {
                self.phase = CastPhase::LocalPlayback;
                let position_ms = if self.scene == Some(PlaybackScene::Iptv) {
                    0
                } else {
                    self.last_position_ms
                };
                Some(CastEffect::ResumeLocal { position_ms })
            }
            StopDestination::Ended => {
                self.phase = CastPhase::Ended;
                Some(CastEffect::Ended)
            }
        }
    }

    pub fn retry_stop(&mut self) -> Option<CastEffect> {
        let (destination, StopProgress::Failed) = self.stop? else {
            return None;
        };
        self.stop = Some((destination, StopProgress::Sending));
        self.generation = self
            .generation
            .checked_add(1)
            .expect("cast generation exhausted");
        Some(CastEffect::StopRemote)
    }

    pub fn cancel_before_sending(&mut self, generation: u64) {
        if self.generation == generation
            && matches!(
                self.phase,
                CastPhase::Discovering | CastPhase::PreparingMedia
            )
        {
            self.phase = CastPhase::Local;
            self.device = None;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn failed_stop_keeps_device_and_last_confirmed_position() {
        let mut cast = CastSessionMachine::default();
        assert_eq!(
            cast.begin(PlaybackScene::PlatformLive, 0).unwrap_err().code,
            ErrorCode::PlaybackUnsupported
        );
        cast.begin(PlaybackScene::Vod, 200).unwrap();
        let id = cast.generation();
        cast.choose_device(
            id,
            CastDeviceInfo {
                id: "renderer".into(),
                name: "TV".into(),
                supports_seek: true,
            },
        );
        cast.media_ready(id);
        cast.sent(id);
        cast.remote_feedback(id, RemotePlayback::Playing, Some(300));
        cast.remote_feedback(id, RemotePlayback::Unconfirmed, None);
        cast.leave_controls();
        assert_eq!(cast.phase(), CastPhase::RemoteUnconfirmed);
        assert_eq!(
            cast.request_stop(StopDestination::LocalPlayback),
            Some(CastEffect::CollectRemotePosition)
        );
        assert_eq!(cast.stop_result(id, true), None);
        assert_eq!(cast.stop_position(id, None), Some(CastEffect::StopRemote));
        assert_eq!(cast.stop_result(id, false), None);
        assert!(cast.device().is_some());
        cast.retry_stop();
        assert_eq!(cast.stop_result(id, true), None);
        assert_eq!(
            cast.stop_result(cast.generation(), true),
            Some(CastEffect::ResumeLocal { position_ms: 300 })
        );
    }
}
