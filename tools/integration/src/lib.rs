use std::{
    error::Error,
    ffi::{CStr, CString},
    path::Path,
};

use iris_desktop_bridge::{
    iris_bridge_call_json, iris_bridge_create_preview, iris_bridge_destroy, iris_bridge_free_string,
};
use iris_ffi::FfiIrisCore;
use serde_json::{Value, json};

pub const FIXTURE: &str = include_str!("../../../docs/rebuild/fixtures/playback-contract.json");

pub fn bridge_capture(cache: &Path, fixture: &str) -> Result<Value, Box<dyn Error>> {
    let cache = cache.to_str().ok_or("Cache directory is not UTF-8")?;
    let ffi = FfiIrisCore::open_preview(cache.into())?;
    let ffi_capture = ffi.playback_contract_replay(fixture.into())?;
    let android: Value = serde_json::from_str(&ffi_capture)?;
    let cache = CString::new(cache)?;
    let method = c"playback.contract_replay";
    let input = CString::new(json!({"fixtureJson":fixture}).to_string())?;
    let windows = unsafe {
        let handle = iris_bridge_create_preview(cache.as_ptr());
        if handle.is_null() {
            return Err("Desktop bridge creation failed".into());
        }
        let raw = iris_bridge_call_json(handle, method.as_ptr(), input.as_ptr());
        let response = if raw.is_null() {
            Err("Desktop bridge returned NULL".into())
        } else {
            let parsed = serde_json::from_slice::<Value>(CStr::from_ptr(raw).to_bytes())
                .map_err(Box::<dyn Error>::from);
            iris_bridge_free_string(raw);
            parsed
        };
        iris_bridge_destroy(handle);
        response?
    };
    if windows["ok"] != true || windows["data"] != android {
        return Err("Android and Windows playback captures differ".into());
    }
    Ok(android)
}

pub fn check_fixture(capture: &Value, fixture: &str) -> Result<(), Box<dyn Error>> {
    let fixture: Value = serde_json::from_str(fixture)?;
    let steps = fixture["steps"]
        .as_array()
        .ok_or("Fixture requires steps")?;
    let actual = capture["steps"]
        .as_array()
        .ok_or("Capture requires steps")?;
    if actual.len() != steps.len() || capture["initial"] != fixture["initial"] {
        return Err("Playback initial state or step count differs".into());
    }
    for (index, (actual, expected)) in actual.iter().zip(steps).enumerate() {
        if actual["state"] != expected["expected"] || actual["commits"] != expected["commits"] {
            return Err(format!("Playback step {} differs", index + 1).into());
        }
    }
    let switches: Vec<_> = fixture["lineSwitchCases"]
        .as_array()
        .ok_or("Fixture requires line switches")?
        .iter()
        .map(|case| case["expected"].clone())
        .collect();
    if capture["lineSwitchCases"] != json!(switches) {
        return Err("Line switch projections differ".into());
    }
    Ok(())
}
