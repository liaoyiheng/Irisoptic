use axum::http::{StatusCode, header};
use bytes::BytesMut;

use super::{Task, Upstream, header_text, until_cancelled};

const PROBE_BYTES: usize = 512;

pub(super) enum Detected {
    Format(&'static str),
    NonMedia,
    Unknown,
}

pub(super) fn non_media_type(upstream: &Upstream) -> bool {
    header_text(upstream.response.headers(), header::CONTENT_TYPE)
        .and_then(|value| value.split(';').next())
        .is_some_and(|mime| {
            matches!(
                mime.trim().to_ascii_lowercase().as_str(),
                "text/html"
                    | "application/xhtml+xml"
                    | "application/json"
                    | "application/xml"
                    | "text/plain"
            )
        })
}

pub(super) async fn probe(task: &Task, upstream: &mut Upstream) -> Result<Detected, StatusCode> {
    let mut prefix = BytesMut::with_capacity(PROBE_BYTES);
    let suspect = non_media_type(upstream);
    while prefix.len() < PROBE_BYTES {
        let chunk = match until_cancelled(task, upstream.response.chunk()).await {
            Ok(Some(chunk)) => chunk,
            Ok(None) => break,
            Err(error) if error != StatusCode::GONE && !suspect && !prefix.is_empty() => {
                // Replay the bytes before handing the interruption to the Range resume path.
                upstream.probe_error = Some(error);
                break;
            }
            Err(error) => return Err(error),
        };
        prefix.extend_from_slice(&chunk[..chunk.len().min(PROBE_BYTES - prefix.len())]);
        upstream.replay.push_back(chunk);
        if let Some(result) = classify(&prefix, suspect) {
            return Ok(result);
        }
    }
    Ok(classify(&prefix, suspect).unwrap_or(if suspect {
        Detected::NonMedia
    } else {
        Detected::Unknown
    }))
}

fn classify(prefix: &[u8], suspect: bool) -> Option<Detected> {
    let (text, could_be_utf8) = match std::str::from_utf8(prefix) {
        Ok(text) => (text, true),
        Err(error) => (
            std::str::from_utf8(&prefix[..error.valid_up_to()]).expect("valid UTF-8 prefix"),
            error.error_len().is_none(),
        ),
    };
    let text = text
        .trim_start()
        .trim_start_matches('\u{FEFF}')
        .trim_start();
    if text.starts_with("#EXTM3U") {
        return Some(Detected::Format("hls"));
    }
    if suspect {
        if could_be_utf8 && "#EXTM3U".starts_with(text) {
            return None;
        }
        return Some(Detected::NonMedia);
    }
    let text = text.as_bytes();
    if [b"<html".as_slice(), b"<!doctype", b"<?xml"]
        .iter()
        .any(|tag| {
            text.get(..tag.len())
                .is_some_and(|start| start.eq_ignore_ascii_case(tag))
        })
        || text
            .strip_prefix(b"{")
            .is_some_and(|rest| matches!(rest.trim_ascii_start().first(), Some(b'"' | b'}')))
    {
        return Some(Detected::NonMedia);
    }
    let format = if prefix.get(4..8) == Some(b"ftyp") {
        "mp4"
    } else if prefix.starts_with(b"\x1a\x45\xdf\xa3") {
        "mkv"
    } else if prefix.starts_with(b"FLV") {
        "flv"
    } else if prefix.starts_with(b"\x47") {
        "ts"
    } else {
        return None;
    };
    Some(Detected::Format(format))
}
