use std::collections::HashMap;

use crate::{IrisCore, ProbeRecord};

pub(super) type PlaybackHealth = HashMap<String, ProbeRecord>;

impl IrisCore {
    /// Records successful startup on the local player for a stable caller-provided
    /// candidate ID. Evidence is held in memory for this core instance.
    pub fn report_playback_verified(
        &self,
        candidate_id: &str,
        startup_latency_ms: Option<u32>,
        checked_at_ms: i64,
    ) {
        let mut health = self.playback_health.lock().expect("lock playback health");
        let record = health
            .entry(candidate_id.to_owned())
            .or_insert_with(|| ProbeRecord::new(candidate_id, checked_at_ms));
        if checked_at_ms >= record.last_checked_ms {
            record.mark_playback_verified(checked_at_ms, startup_latency_ms);
        }
    }

    /// Returns the last recorded local playback success for this candidate.
    pub fn playback_health(&self, candidate_id: &str) -> Option<ProbeRecord> {
        self.playback_health
            .lock()
            .expect("lock playback health")
            .get(candidate_id)
            .cloned()
    }
}

#[cfg(test)]
mod tests {
    use crate::tests::make_core;
    use iris_probe::ProbeStage;

    #[test]
    fn reports_local_playback_success_by_candidate() {
        let core = make_core();
        let candidate = "config/site/item/line";
        assert!(core.playback_health(candidate).is_none());

        core.report_playback_verified(candidate, Some(150), 1_000);
        let record = core.playback_health(candidate).unwrap();
        assert_eq!(record.candidate_id, candidate);
        assert_eq!(record.highest_stage(), Some(ProbeStage::PlaybackVerified));
        assert_eq!(record.latency_ms, Some(150));
        assert_eq!(record.last_checked_ms, 1_000);
        assert!(!record.manifest_ok);
        assert!(core.playback_health("other-line").is_none());

        core.report_playback_verified(candidate, Some(80), 2_000);
        core.report_playback_verified(candidate, None, 3_000);
        core.report_playback_verified(candidate, Some(300), 1_500);
        let record = core.playback_health(candidate).unwrap();
        assert_eq!(record.latency_ms, Some(80));
        assert_eq!(record.last_checked_ms, 3_000);
        assert!(make_core().playback_health(candidate).is_none());
    }
}
