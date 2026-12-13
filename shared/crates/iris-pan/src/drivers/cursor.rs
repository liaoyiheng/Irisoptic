use base64::{Engine as _, engine::general_purpose::URL_SAFE_NO_PAD};

use crate::driver::PanError;

const PREFIX: &str = "iris-page:";

pub(super) fn decode(
    cursor: Option<&str>,
    root: &str,
    pan: &str,
) -> Result<(String, String), PanError> {
    let raw = cursor.unwrap_or(root);
    let Some(encoded) = raw.strip_prefix(PREFIX) else {
        return Ok((raw.into(), String::new()));
    };
    URL_SAFE_NO_PAD
        .decode(encoded)
        .ok()
        .and_then(|decoded| serde_json::from_slice::<(String, String)>(&decoded).ok())
        .filter(|(directory, marker)| {
            directory.len() <= 512 && !marker.is_empty() && marker.len() <= 2048
        })
        .ok_or_else(|| PanError::ShareInvalid {
            pan: pan.into(),
            message: "分享分页游标无效".into(),
        })
}

pub(super) fn encode(directory: &str, marker: Option<&str>) -> Option<String> {
    let marker = marker.filter(|marker| !marker.is_empty() && marker.len() <= 2048)?;
    let bytes = serde_json::to_vec(&(directory, marker)).expect("cursor tuple serializes");
    Some(format!("{PREFIX}{}", URL_SAFE_NO_PAD.encode(bytes)))
}
