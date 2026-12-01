use std::collections::VecDeque;
use std::ffi::{c_char, c_void};
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::sync::{Arc, Mutex};
use std::time::Duration;

use souvlaki::{MediaControlEvent, MediaControls, MediaMetadata, MediaPlayback, MediaPosition, PlatformConfig};

use crate::{BridgeHandle, c_str_to_string, handle_ref};

pub const SMTC_ACTION_NONE: i32 = 0;
pub const SMTC_ACTION_PLAY: i32 = 1;
pub const SMTC_ACTION_PAUSE: i32 = 2;
pub const SMTC_ACTION_TOGGLE: i32 = 3;
pub const SMTC_ACTION_NEXT: i32 = 4;
pub const SMTC_ACTION_PREV: i32 = 5;
pub const SMTC_ACTION_STOP: i32 = 6;

const MAX_PENDING_ACTIONS: usize = 64;

pub(crate) struct SmtcController {
    controls: Option<MediaControls>,
    actions: Arc<Mutex<VecDeque<i32>>>,
}

impl Default for SmtcController {
    fn default() -> Self {
        Self {
            controls: None,
            actions: Arc::new(Mutex::new(VecDeque::new())),
        }
    }
}

fn map_media_event(event: MediaControlEvent) -> Option<i32> {
    match event {
        MediaControlEvent::Play => Some(SMTC_ACTION_PLAY),
        MediaControlEvent::Pause => Some(SMTC_ACTION_PAUSE),
        MediaControlEvent::Toggle => Some(SMTC_ACTION_TOGGLE),
        MediaControlEvent::Next => Some(SMTC_ACTION_NEXT),
        MediaControlEvent::Previous => Some(SMTC_ACTION_PREV),
        MediaControlEvent::Stop => Some(SMTC_ACTION_STOP),
        _ => None,
    }
}

impl SmtcController {
    pub(crate) fn init(&mut self, hwnd_ptr: *mut c_void) -> bool {
        if hwnd_ptr.is_null() {
            return false;
        }
        self.controls = None;

        let config = PlatformConfig {
            display_name: "Irisoptic",
            dbus_name: "irisoptic",
            hwnd: Some(hwnd_ptr),
        };
        let mut controls = match MediaControls::new(config) {
            Ok(c) => c,
            Err(_) => return false,
        };

        let queue = Arc::clone(&self.actions);
        let attach_res = controls.attach(move |event| {
            let Some(code) = map_media_event(event) else {
                return;
            };
            if let Ok(mut guard) = queue.lock() {
                if guard.len() >= MAX_PENDING_ACTIONS {
                    guard.pop_front();
                }
                guard.push_back(code);
            }
        });
        if attach_res.is_err() {
            return false;
        }

        self.controls = Some(controls);
        true
    }

    pub(crate) fn update_metadata(&mut self, title: Option<&str>, artist: Option<&str>, duration_ms: i64) {
        let Some(controls) = self.controls.as_mut() else {
            return;
        };
        let duration = if duration_ms > 0 {
            Some(Duration::from_millis(duration_ms as u64))
        } else {
            None
        };
        let metadata = MediaMetadata {
            title: title.filter(|s| !s.is_empty()),
            artist: artist.filter(|s| !s.is_empty()),
            duration,
            ..Default::default()
        };
        let _ = controls.set_metadata(metadata);
    }

    pub(crate) fn set_playback(&mut self, is_playing: bool, position_ms: i64) {
        let Some(controls) = self.controls.as_mut() else {
            return;
        };
        let progress = if position_ms >= 0 {
            Some(MediaPosition(Duration::from_millis(position_ms as u64)))
        } else {
            None
        };
        let playback = if is_playing {
            MediaPlayback::Playing { progress }
        } else {
            MediaPlayback::Paused { progress }
        };
        let _ = controls.set_playback(playback);
    }

    pub(crate) fn poll_action(&self) -> i32 {
        match self.actions.lock() {
            Ok(mut guard) => guard.pop_front().unwrap_or(SMTC_ACTION_NONE),
            Err(_) => SMTC_ACTION_NONE,
        }
    }
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_bridge_smtc_init(
    handle: *mut BridgeHandle,
    hwnd_ptr: *mut c_void,
) -> bool {
    catch_unwind(AssertUnwindSafe(|| {
        let Ok(bridge) = handle_ref(handle) else {
            return false;
        };
        let Ok(mut smtc) = bridge.smtc.lock() else {
            return false;
        };
        smtc.init(hwnd_ptr)
    }))
    .unwrap_or(false)
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_bridge_smtc_update_metadata(
    handle: *mut BridgeHandle,
    title: *const c_char,
    artist: *const c_char,
    duration_ms: i64,
) {
    let _ = catch_unwind(AssertUnwindSafe(|| {
        let Ok(bridge) = handle_ref(handle) else {
            return;
        };
        let title_str = if title.is_null() {
            None
        } else {
            c_str_to_string(title, "title").ok()
        };
        let artist_str = if artist.is_null() {
            None
        } else {
            c_str_to_string(artist, "artist").ok()
        };
        if let Ok(mut smtc) = bridge.smtc.lock() {
            smtc.update_metadata(title_str.as_deref(), artist_str.as_deref(), duration_ms);
        }
    }));
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_bridge_smtc_set_playback(
    handle: *mut BridgeHandle,
    is_playing: bool,
    position_ms: i64,
) {
    let _ = catch_unwind(AssertUnwindSafe(|| {
        let Ok(bridge) = handle_ref(handle) else {
            return;
        };
        if let Ok(mut smtc) = bridge.smtc.lock() {
            smtc.set_playback(is_playing, position_ms);
        }
    }));
}

#[unsafe(no_mangle)]
pub extern "C" fn iris_bridge_smtc_poll_action(handle: *mut BridgeHandle) -> i32 {
    catch_unwind(AssertUnwindSafe(|| {
        let Ok(bridge) = handle_ref(handle) else {
            return SMTC_ACTION_NONE;
        };
        let Ok(smtc) = bridge.smtc.lock() else {
            return SMTC_ACTION_NONE;
        };
        smtc.poll_action()
    }))
    .unwrap_or(SMTC_ACTION_NONE)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{iris_bridge_create, iris_bridge_destroy};

    #[test]
    fn smtc_null_handles_are_safe() {
        assert!(!iris_bridge_smtc_init(std::ptr::null_mut(), std::ptr::null_mut()));
        assert_eq!(iris_bridge_smtc_poll_action(std::ptr::null_mut()), SMTC_ACTION_NONE);

        let handle = iris_bridge_create(std::ptr::null());
        assert!(!handle.is_null());
        assert!(!iris_bridge_smtc_init(handle, std::ptr::null_mut()));
        iris_bridge_smtc_update_metadata(handle, std::ptr::null(), std::ptr::null(), 0);
        iris_bridge_smtc_set_playback(handle, true, 1200);
        assert_eq!(iris_bridge_smtc_poll_action(handle), SMTC_ACTION_NONE);
        iris_bridge_destroy(handle);
    }

    #[test]
    fn smtc_event_mapping_and_queue_work() {
        assert_eq!(map_media_event(MediaControlEvent::Play), Some(SMTC_ACTION_PLAY));
        assert_eq!(map_media_event(MediaControlEvent::Pause), Some(SMTC_ACTION_PAUSE));
        assert_eq!(map_media_event(MediaControlEvent::Toggle), Some(SMTC_ACTION_TOGGLE));
        assert_eq!(map_media_event(MediaControlEvent::Next), Some(SMTC_ACTION_NEXT));
        assert_eq!(map_media_event(MediaControlEvent::Previous), Some(SMTC_ACTION_PREV));
        assert_eq!(map_media_event(MediaControlEvent::Stop), Some(SMTC_ACTION_STOP));
        assert_eq!(map_media_event(MediaControlEvent::Raise), None);

        let ctrl = SmtcController::default();
        assert_eq!(ctrl.poll_action(), SMTC_ACTION_NONE);
        {
            let mut q = ctrl.actions.lock().unwrap();
            q.push_back(SMTC_ACTION_PLAY);
            q.push_back(SMTC_ACTION_PAUSE);
        }
        assert_eq!(ctrl.poll_action(), SMTC_ACTION_PLAY);
        assert_eq!(ctrl.poll_action(), SMTC_ACTION_PAUSE);
        assert_eq!(ctrl.poll_action(), SMTC_ACTION_NONE);
    }
}
