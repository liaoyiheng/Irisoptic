use std::collections::BTreeMap;

use iris_model::{
    EpisodeItem, IrisError, MAX_QUALITY_OPTIONS, MediaDetail, MediaKey, MediaPage,
    PanErrorCode, PanNotice, QualityOption, ResolveOutcome, SiteHomeData,
    SourcePackDetailOutcome, SourcePackPlayOutcome, SourcePackSiteDescriptor,
};
use iris_parse::{parse_cms_json_detail, parse_cms_json_home, parse_cms_json_list};
use iris_source::parse_tvbox_player_content;
use serde_json::{Map, Value};

const SOURCE_PACK_CONFIG_ID: &str = "source-pack";

pub(crate) fn parse_sites_json(raw: &str) -> Result<Vec<SourcePackSiteDescriptor>, IrisError> {
    let cleaned = clean_json(raw);
    if cleaned == "null" || cleaned.is_empty() {
        return Ok(Vec::new());
    }
    serde_json::from_str(cleaned)
        .map_err(|e| IrisError::Parse(format!("invalid source pack sites JSON: {e}")))
}

pub(crate) fn parse_home_json(site_key: &str, raw: &str) -> Result<SiteHomeData, IrisError> {
    parse_cms_json_home(SOURCE_PACK_CONFIG_ID, site_key, raw)
}

pub(crate) fn parse_page_json(
    site_key: &str,
    raw: &str,
    fallback_page: u32,
) -> Result<MediaPage, IrisError> {
    parse_cms_json_list(SOURCE_PACK_CONFIG_ID, site_key, raw, fallback_page)
}

pub(crate) fn parse_detail_outcome_json(
    site_key: &str,
    ids: &[String],
    raw: &str,
) -> Result<SourcePackDetailOutcome, IrisError> {
    let cleaned = clean_json(raw);
    let value: Value = serde_json::from_str(cleaned)
        .map_err(|e| IrisError::Parse(format!("invalid source pack detail JSON: {e}")))?;
    let obj = value
        .as_object()
        .ok_or_else(|| IrisError::Parse("source pack detail JSON must be an object".into()))?;

    let pan_notice = extract_pan_notice(obj);
    let has_first_item = obj
        .get("list")
        .and_then(Value::as_array)
        .and_then(|arr| arr.first())
        .and_then(Value::as_object)
        .is_some();

    if has_first_item {
        let mut detail = parse_cms_json_detail(SOURCE_PACK_CONFIG_ID, site_key, cleaned)?;
        if detail.media_key.item_id.is_empty() {
            if let Some(first_id) = ids.first() {
                detail.media_key.item_id = first_id.clone();
            }
        }
        return Ok(SourcePackDetailOutcome { detail, pan_notice });
    }

    if let Some(notice) = pan_notice {
        let detail = MediaDetail {
            media_key: MediaKey {
                config_id: SOURCE_PACK_CONFIG_ID.to_string(),
                site_key: site_key.to_string(),
                item_id: ids.first().cloned().unwrap_or_default(),
            },
            title: String::new(),
            poster_url: None,
            remarks: None,
            year: None,
            area: None,
            actors: None,
            director: None,
            description: None,
            lines: Vec::new(),
            backdrop_url: None,
        };
        return Ok(SourcePackDetailOutcome {
            detail,
            pan_notice: Some(notice),
        });
    }

    Err(IrisError::Parse(
        "source pack detail response has neither list[0] nor error_code".to_string(),
    ))
}

pub(crate) fn parse_play_outcome_json(
    site_key: &str,
    flag: &str,
    episode_token: &str,
    raw: &str,
) -> Result<SourcePackPlayOutcome, IrisError> {
    let cleaned = clean_json(raw);
    let value: Value = serde_json::from_str(cleaned)
        .map_err(|e| IrisError::Parse(format!("invalid source pack play JSON: {e}")))?;
    let obj = value
        .as_object()
        .ok_or_else(|| IrisError::Parse("source pack play JSON must be an object".into()))?;

    let pan = obj
        .get("pan")
        .and_then(Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToOwned::to_owned);

    let pan_notice = extract_pan_notice(obj);
    if let Some(notice) = pan_notice {
        let reason = if notice.message.trim().is_empty() {
            notice.error_code.as_str().to_string()
        } else {
            notice.message.clone()
        };
        return Ok(SourcePackPlayOutcome {
            outcome: ResolveOutcome::Unsupported { reason },
            quality_options: Vec::new(),
            pan_notice: Some(notice),
            pan,
        });
    }

    let quality_options = extract_quality_options(obj);
    let media_key = MediaKey {
        config_id: SOURCE_PACK_CONFIG_ID.to_string(),
        site_key: site_key.to_string(),
        item_id: episode_token.to_string(),
    };
    let episode = EpisodeItem {
        key: format!("{flag}#1"),
        name: flag.to_string(),
        token: episode_token.to_string(),
    };

    let mut outcome =
        parse_tvbox_player_content(cleaned, "source pack play", media_key, flag, &episode, 0)?;

    if let (ResolveOutcome::Direct(req), Some(first_q)) = (&mut outcome, quality_options.first()) {
        req.url = first_q.url.clone();
        if req.format_hint_override.is_none() {
            if let Some(fmt) = first_q.format.as_ref().filter(|s| !s.trim().is_empty()) {
                req.format_hint_override = Some(fmt.clone());
            }
        }
    }

    Ok(SourcePackPlayOutcome {
        outcome,
        quality_options,
        pan_notice: None,
        pan,
    })
}

pub(crate) fn serialize_creds_map(
    creds: &BTreeMap<String, BTreeMap<String, String>>,
) -> Result<Value, IrisError> {
    serde_json::to_value(creds)
        .map_err(|e| IrisError::InvalidInput(format!("failed to serialize creds: {e}")))
}

fn clean_json(raw: &str) -> &str {
    raw.trim_start_matches('\u{feff}').trim()
}

fn extract_pan_notice(obj: &Map<String, Value>) -> Option<PanNotice> {
    let raw_code = obj
        .get("error_code")
        .or_else(|| obj.get("errorCode"))
        .and_then(Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())?;

    let pan = obj
        .get("pan")
        .and_then(Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToOwned::to_owned);

    let message = obj
        .get("message")
        .and_then(Value::as_str)
        .map(str::trim)
        .unwrap_or_default()
        .to_string();

    Some(PanNotice {
        error_code: PanErrorCode::from_wire(raw_code),
        pan,
        message,
    })
}

fn extract_quality_options(obj: &Map<String, Value>) -> Vec<QualityOption> {
    if let Some(streams) = obj.get("streams").and_then(Value::as_array) {
        let mut options = Vec::with_capacity(streams.len().min(MAX_QUALITY_OPTIONS));
        for entry in streams {
            let Some(item) = entry.as_object() else {
                continue;
            };
            let Some(url) = item
                .get("url")
                .and_then(Value::as_str)
                .map(str::trim)
                .filter(|s| !s.is_empty())
            else {
                continue;
            };
            let quality = item
                .get("quality")
                .and_then(Value::as_str)
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(|s| s.to_ascii_lowercase())
                .unwrap_or_else(|| "unknown".to_string());
            let label = item
                .get("label")
                .and_then(Value::as_str)
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(ToOwned::to_owned)
                .unwrap_or_else(|| {
                    if quality == "unknown" {
                        "默认".to_string()
                    } else {
                        quality.to_uppercase()
                    }
                });
            let format = item
                .get("format")
                .and_then(Value::as_str)
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(ToOwned::to_owned);
            let adaptive = item
                .get("adaptive")
                .and_then(Value::as_bool)
                .unwrap_or(false);
            options.push(QualityOption {
                quality,
                label,
                url: url.to_string(),
                format,
                adaptive,
            });
            if options.len() >= MAX_QUALITY_OPTIONS {
                break;
            }
        }
        if !options.is_empty() {
            return options;
        }
    }

    let Some(arr) = obj.get("url").and_then(Value::as_array) else {
        return Vec::new();
    };

    let mut options = Vec::with_capacity(MAX_QUALITY_OPTIONS);
    for pair in arr.chunks_exact(2) {
        let Some(label) = pair[0].as_str().map(str::trim).filter(|s| !s.is_empty()) else {
            continue;
        };
        let Some(url) = pair[1].as_str().map(str::trim).filter(|s| !s.is_empty()) else {
            continue;
        };
        options.push(QualityOption {
            quality: label.to_ascii_lowercase(),
            label: label.to_string(),
            url: url.to_string(),
            format: None,
            adaptive: false,
        });
        if options.len() >= MAX_QUALITY_OPTIONS {
            break;
        }
    }
    options
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parse_play_outcome_extracts_batch12_streams_and_pan() {
        let raw = r#"{
            "parse": 0,
            "url": "http://127.0.0.1:9001/proxy/stream/tok-a",
            "pan": "quark",
            "format": "mp4",
            "streams": [
                { "quality": "original", "label": "原画", "url": "http://127.0.0.1:9001/proxy/stream/tok-a", "format": "mp4" },
                { "quality": "4k", "label": "4K", "url": "http://127.0.0.1:9001/proxy/stream/tok-b", "format": "m3u8" },
                { "quality": "1080", "label": "1080P", "url": "http://127.0.0.1:9001/proxy/stream/tok-c", "format": "m3u8" }
            ]
        }"#;
        let parsed = parse_play_outcome_json("wogg", "夸克", "ep1", raw).expect("parse streams");
        assert_eq!(parsed.pan.as_deref(), Some("quark"));
        assert_eq!(parsed.quality_options.len(), 3);
        assert_eq!(parsed.quality_options[0].quality, "original");
        assert_eq!(parsed.quality_options[0].label, "原画");
        assert_eq!(parsed.quality_options[0].format.as_deref(), Some("mp4"));
        assert!(!parsed.quality_options[0].adaptive);
        assert_eq!(parsed.quality_options[1].quality, "4k");
        assert_eq!(parsed.quality_options[1].label, "4K");
        match parsed.outcome {
            ResolveOutcome::Direct(req) => {
                assert_eq!(req.url, "http://127.0.0.1:9001/proxy/stream/tok-a");
                assert_eq!(req.format_hint_override.as_deref(), Some("mp4"));
            }
            other => panic!("expected Direct, got {other:?}"),
        }
    }

    #[test]
    fn parse_play_outcome_preserves_adaptive_hls_master_flag() {
        let raw = r#"{
            "parse": 0,
            "url": "https://cdn.example/master.m3u8",
            "format": "m3u8",
            "streams": [
                { "quality": "unknown", "label": "默认", "url": "https://cdn.example/master.m3u8", "format": "m3u8", "adaptive": true }
            ]
        }"#;
        let parsed = parse_play_outcome_json("direct", "主线", "ep1", raw).expect("parse adaptive");
        assert_eq!(parsed.pan, None);
        assert_eq!(parsed.quality_options.len(), 1);
        assert!(parsed.quality_options[0].adaptive);
        assert_eq!(parsed.quality_options[0].quality, "unknown");
    }
}
