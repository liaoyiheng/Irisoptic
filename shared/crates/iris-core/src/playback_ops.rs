use iris_model::{
    DanmakuItem, IrisError, MediaKey, PlayLine, PlaybackRecoveryAction, PlayerErrorKind,
    SkipIntroOutro,
};
use iris_parse::{match_episode_across_lines, parse_danmaku_json, parse_danmaku_xml};

use crate::IrisCore;

impl IrisCore {
    /// Decides how playback should recover from a player error.
    ///
    /// Never blindly aligns episodes across lines by index: if backup lines exist but none match
    /// `current_episode_name`, returns `PlaybackRecoveryAction::PromptSelectEpisode`.
    pub fn decide_playback_recovery(
        &self,
        lines: &[PlayLine],
        current_line_key: &str,
        current_episode_name: &str,
        tried_line_keys: &[String],
        error_kind: &PlayerErrorKind,
        auto_switch_enabled: bool,
    ) -> PlaybackRecoveryAction {
        if !auto_switch_enabled {
            return PlaybackRecoveryAction::ManualIntervention {
                reason: "auto line switching is disabled".to_string(),
            };
        }

        match error_kind {
            PlayerErrorKind::Drm => {
                return PlaybackRecoveryAction::ManualIntervention {
                    reason: "DRM protected stream requires manual intervention".to_string(),
                };
            }
            PlayerErrorKind::Unauthorized => {
                return PlaybackRecoveryAction::ManualIntervention {
                    reason: "unauthorized stream requires manual intervention".to_string(),
                };
            }
            _ => {}
        }

        let untried_lines: Vec<&PlayLine> = lines
            .iter()
            .filter(|line| {
                line.key != current_line_key
                    && !tried_line_keys.iter().any(|tried| tried == &line.key)
            })
            .collect();

        if untried_lines.is_empty() {
            return PlaybackRecoveryAction::ManualIntervention {
                reason: "no untried backup lines remaining".to_string(),
            };
        }

        for line in &untried_lines {
            if let Some(episode) = match_episode_across_lines(line, current_episode_name) {
                return PlaybackRecoveryAction::SwitchLine {
                    line_key: line.key.clone(),
                    episode: episode.clone(),
                };
            }
        }

        let fallback = untried_lines[0];
        PlaybackRecoveryAction::PromptSelectEpisode {
            line_key: fallback.key.clone(),
            reason: format!(
                "episode '{}' was not matched on backup line '{}'; please select an episode manually",
                current_episode_name, fallback.name
            ),
        }
    }

    /// Persists per-media intro/outro skip durations in `app_settings` under
    /// `skip:<config_id>:<site_key>:<item_id>`.
    pub fn set_skip_intro_outro(
        &self,
        key: &MediaKey,
        skip: &SkipIntroOutro,
    ) -> Result<(), IrisError> {
        let setting_key = skip_setting_key(key)?;
        let encoded = format!("{}:{}", skip.intro_ms, skip.outro_ms);
        self.store.set_setting(&setting_key, &encoded)
    }

    /// Loads per-media intro/outro skip durations from `app_settings`.
    pub fn get_skip_intro_outro(&self, key: &MediaKey) -> Result<Option<SkipIntroOutro>, IrisError> {
        let setting_key = skip_setting_key(key)?;
        let Some(raw) = self.store.get_setting(&setting_key)? else {
            return Ok(None);
        };
        let (intro_str, outro_str) = raw.split_once(':').ok_or_else(|| {
            IrisError::Parse(format!("invalid skip_intro_outro value: {raw}"))
        })?;
        let intro_ms = intro_str.trim().parse::<u64>().map_err(|err| {
            IrisError::Parse(format!("invalid skip intro_ms '{intro_str}': {err}"))
        })?;
        let outro_ms = outro_str.trim().parse::<u64>().map_err(|err| {
            IrisError::Parse(format!("invalid skip outro_ms '{outro_str}': {err}"))
        })?;
        Ok(Some(SkipIntroOutro { intro_ms, outro_ms }))
    }

    /// Computes the effective playback start position, applying `intro_ms` only when starting fresh.
    pub fn compute_effective_start_ms(
        &self,
        saved_pos_ms: u64,
        skip: Option<&SkipIntroOutro>,
    ) -> u64 {
        if saved_pos_ms == 0
            && let Some(skip) = skip
            && skip.intro_ms > 0
        {
            return skip.intro_ms;
        }
        saved_pos_ms
    }

    /// Returns `true` when playback has entered the configured outro skip window.
    pub fn should_skip_outro(
        &self,
        position_ms: u64,
        duration_ms: Option<u64>,
        skip: Option<&SkipIntroOutro>,
    ) -> bool {
        let (Some(duration), Some(skip)) = (duration_ms, skip) else {
            return false;
        };
        if skip.outro_ms == 0 || duration == 0 {
            return false;
        }
        duration.saturating_sub(position_ms) <= skip.outro_ms
    }

    /// Auto-detects XML or JSON danmaku payload and parses it into sorted `DanmakuItem`s.
    pub fn parse_danmaku_auto(raw: &str) -> Result<Vec<DanmakuItem>, IrisError> {
        let cleaned = raw.trim_start_matches('\u{feff}').trim();
        if cleaned.is_empty() {
            return Err(IrisError::Parse("empty danmaku payload".to_string()));
        }
        if cleaned.starts_with('<') {
            parse_danmaku_xml(cleaned)
        } else if cleaned.starts_with('{') || cleaned.starts_with('[') {
            parse_danmaku_json(cleaned)
        } else {
            parse_danmaku_xml(cleaned).or_else(|_| parse_danmaku_json(cleaned))
        }
    }
}

fn skip_setting_key(key: &MediaKey) -> Result<String, IrisError> {
    if key.config_id.trim().is_empty()
        || key.site_key.trim().is_empty()
        || key.item_id.trim().is_empty()
    {
        return Err(IrisError::InvalidInput(
            "media_key fields must not be empty".to_string(),
        ));
    }
    Ok(format!("skip:{}:{}:{}", key.config_id, key.site_key, key.item_id))
}

#[cfg(test)]
mod tests {
    use std::sync::Arc;

    use iris_model::{DanmakuMode, EpisodeItem};
    use iris_parse::parse_play_lines;

    use super::*;
    use crate::{PlatformInfo, SecureStore};

    struct DummyPlatform;
    impl PlatformInfo for DummyPlatform {
        fn platform_name(&self) -> String {
            "test".to_string()
        }
        fn supports_jar_spider(&self) -> bool {
            false
        }
    }

    struct DummySecureStore;
    impl SecureStore for DummySecureStore {
        fn get(&self, _key: &str) -> Result<Option<String>, IrisError> {
            Ok(None)
        }
        fn set(&self, _key: &str, _value: &str) -> Result<(), IrisError> {
            Ok(())
        }
        fn delete(&self, _key: &str) -> Result<(), IrisError> {
            Ok(())
        }
    }

    fn make_core() -> IrisCore {
        IrisCore::new(Arc::new(DummyPlatform), Arc::new(DummySecureStore))
    }

    #[test]
    fn playback_recovery_handles_auto_switch_match_prompt_and_manual_cases() {
        let core = make_core();
        let lines = parse_play_lines(
            "A$$$B$$$C",
            "第1集$a01#第2集$a02$$$第2集$b02#第3集$b03$$$花絮$c01",
        );

        // Matches "第2集" on backup line B by normalized name (not by index).
        let switched = core.decide_playback_recovery(
            &lines,
            "A",
            " 第２集 ",
            &[],
            &PlayerErrorKind::Network,
            true,
        );
        assert_eq!(
            switched,
            PlaybackRecoveryAction::SwitchLine {
                line_key: "B".to_string(),
                episode: EpisodeItem {
                    key: "B#1".to_string(),
                    name: "第2集".to_string(),
                    token: "b02".to_string(),
                },
            }
        );

        // When B and C do not contain "第1集", must prompt instead of blindly picking index 0.
        let prompt = core.decide_playback_recovery(
            &lines,
            "A",
            "第1集",
            &[],
            &PlayerErrorKind::Http { status_code: 502 },
            true,
        );
        assert!(matches!(
            prompt,
            PlaybackRecoveryAction::PromptSelectEpisode { ref line_key, .. } if line_key == "B"
        ));

        // Disabled auto switch -> ManualIntervention.
        let disabled = core.decide_playback_recovery(
            &lines,
            "A",
            "第2集",
            &[],
            &PlayerErrorKind::Network,
            false,
        );
        assert!(matches!(
            disabled,
            PlaybackRecoveryAction::ManualIntervention { .. }
        ));

        // DRM / Unauthorized -> ManualIntervention even if backup lines exist.
        let drm = core.decide_playback_recovery(
            &lines,
            "A",
            "第2集",
            &[],
            &PlayerErrorKind::Drm,
            true,
        );
        assert!(matches!(drm, PlaybackRecoveryAction::ManualIntervention { .. }));

        let unauth = core.decide_playback_recovery(
            &lines,
            "A",
            "第2集",
            &[],
            &PlayerErrorKind::Unauthorized,
            true,
        );
        assert!(matches!(
            unauth,
            PlaybackRecoveryAction::ManualIntervention { .. }
        ));

        // All backup lines already tried -> ManualIntervention.
        let exhausted = core.decide_playback_recovery(
            &lines,
            "A",
            "第2集",
            &["B".to_string(), "C".to_string()],
            &PlayerErrorKind::Decode,
            true,
        );
        assert!(matches!(
            exhausted,
            PlaybackRecoveryAction::ManualIntervention { .. }
        ));
    }

    #[test]
    fn skip_intro_outro_storage_and_calculations_work() {
        let core = make_core();
        let key = MediaKey {
            config_id: "cfg1".to_string(),
            site_key: "site1".to_string(),
            item_id: "item42".to_string(),
        };

        assert_eq!(core.get_skip_intro_outro(&key).expect("get empty"), None);

        let skip = SkipIntroOutro {
            intro_ms: 90_000,
            outro_ms: 120_000,
        };
        core.set_skip_intro_outro(&key, &skip).expect("set skip");
        assert_eq!(
            core.get_skip_intro_outro(&key).expect("get saved"),
            Some(skip.clone())
        );
        assert_eq!(
            core.get_setting("skip:cfg1:site1:item42")
                .expect("raw setting"),
            Some("90000:120000".to_string())
        );

        assert_eq!(core.compute_effective_start_ms(0, Some(&skip)), 90_000);
        assert_eq!(core.compute_effective_start_ms(45_000, Some(&skip)), 45_000);
        assert_eq!(core.compute_effective_start_ms(0, None), 0);

        assert!(!core.should_skip_outro(100_000, Some(1_000_000), Some(&skip)));
        assert!(core.should_skip_outro(880_000, Some(1_000_000), Some(&skip)));
        assert!(core.should_skip_outro(950_000, Some(1_000_000), Some(&skip)));
        assert!(!core.should_skip_outro(950_000, None, Some(&skip)));
    }

    #[test]
    fn parse_danmaku_auto_detects_xml_and_json() {
        let xml = r#"<i><d p="1.5,5,25,16777215">XML弹幕</d></i>"#;
        let from_xml = IrisCore::parse_danmaku_auto(xml).expect("auto xml");
        assert_eq!(from_xml.len(), 1);
        assert_eq!(from_xml[0].mode, DanmakuMode::Top);
        assert_eq!(from_xml[0].text, "XML弹幕");

        let json = r#"[{"time":2.0,"mode":4,"color":255,"text":"JSON弹幕"}]"#;
        let from_json = IrisCore::parse_danmaku_auto(json).expect("auto json");
        assert_eq!(from_json.len(), 1);
        assert_eq!(from_json[0].mode, DanmakuMode::Bottom);
        assert_eq!(from_json[0].time_ms, 2000);
    }
}
