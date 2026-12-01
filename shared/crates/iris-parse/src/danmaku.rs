use iris_model::{DanmakuItem, DanmakuMode, IrisError};
use quick_xml::Reader;
use quick_xml::events::{BytesStart, Event};
use serde_json::Value;

const DEFAULT_COLOR_RGB: u32 = 0x00FF_FFFF;

/// Parses Bilibili / common XML danmaku documents (`<d p="time_sec,mode,size,color,...">text</d>`).
///
/// Results are sorted in ascending order of `time_ms`. Malformed individual `<d>` items are
/// tolerated and skipped, and XML entities in comment text are unescaped.
pub fn parse_danmaku_xml(raw_xml: &str) -> Result<Vec<DanmakuItem>, IrisError> {
    let cleaned = raw_xml.trim_start_matches('\u{feff}').trim();
    if cleaned.is_empty() {
        return Err(IrisError::Parse("empty danmaku XML document".to_string()));
    }
    if !cleaned.starts_with('<') {
        return Err(IrisError::Parse(
            "danmaku XML document must start with '<'".to_string(),
        ));
    }

    let mut reader = Reader::from_str(cleaned);
    let mut items = Vec::new();
    let mut current_meta: Option<(u64, DanmakuMode, u32)> = None;
    let mut text_buf = String::new();
    let mut current_invalid = false;

    loop {
        match reader.read_event() {
            Ok(Event::Start(e)) => {
                if e.local_name().as_ref().eq_ignore_ascii_case(b"d") {
                    current_meta = get_attr(&e, b"p").and_then(|p| parse_p_attribute(&p));
                    text_buf.clear();
                    current_invalid = false;
                }
            }
            Ok(Event::Text(e)) => {
                if current_meta.is_some() && !current_invalid {
                    match e.unescape() {
                        Ok(unescaped) => text_buf.push_str(&unescaped),
                        Err(_) => current_invalid = true,
                    }
                }
            }
            Ok(Event::CData(e)) => {
                if current_meta.is_some() && !current_invalid {
                    text_buf.push_str(&String::from_utf8_lossy(e.as_ref()));
                }
            }
            Ok(Event::End(e)) => {
                if e.local_name().as_ref().eq_ignore_ascii_case(b"d") {
                    if let Some((time_ms, mode, color_rgb)) = current_meta.take()
                        && !current_invalid
                    {
                        let text = text_buf.trim().to_string();
                        if !text.is_empty() {
                            items.push(DanmakuItem {
                                time_ms,
                                mode,
                                color_rgb,
                                text,
                            });
                        }
                    }
                    text_buf.clear();
                    current_invalid = false;
                }
            }
            Ok(Event::Eof) => break,
            Err(err) => {
                return Err(IrisError::Parse(format!("invalid danmaku XML: {err}")));
            }
            _ => {}
        }
    }

    items.sort_by_key(|item| item.time_ms);
    Ok(items)
}

/// Parses common JSON danmaku API payloads:
/// - Array of objects: `[{"time":1.5,"mode":1,"color":16777215,"text":"..."}]`
/// - Wrapped tuple/object arrays: `{"danmuku":[[time,mode,color,author,text], ...]}`
///   (also accepts `"danmaku"` or `"data"` as the array field name).
///
/// Results are sorted in ascending order of `time_ms`. Malformed entries are skipped.
pub fn parse_danmaku_json(raw_json: &str) -> Result<Vec<DanmakuItem>, IrisError> {
    let cleaned = raw_json.trim_start_matches('\u{feff}').trim();
    if cleaned.is_empty() {
        return Err(IrisError::Parse("empty danmaku JSON document".to_string()));
    }

    let root: Value = serde_json::from_str(cleaned)
        .map_err(|err| IrisError::Parse(format!("invalid danmaku JSON: {err}")))?;

    let entries = extract_json_entries(&root).ok_or_else(|| {
        IrisError::Parse(
            "danmaku JSON must be an array or an object with a 'danmuku'/'danmaku'/'data' array"
                .to_string(),
        )
    })?;

    let mut items = Vec::with_capacity(entries.len());
    for entry in entries {
        if let Some(item) = parse_json_entry(entry) {
            items.push(item);
        }
    }

    items.sort_by_key(|item| item.time_ms);
    Ok(items)
}

fn extract_json_entries(root: &Value) -> Option<&Vec<Value>> {
    if let Some(arr) = root.as_array() {
        return Some(arr);
    }
    let obj = root.as_object()?;
    for key in ["danmuku", "danmaku", "data"] {
        if let Some(arr) = obj.get(key).and_then(Value::as_array) {
            return Some(arr);
        }
    }
    None
}

fn parse_json_entry(entry: &Value) -> Option<DanmakuItem> {
    if let Some(obj) = entry.as_object() {
        let time_ms = if let Some(v) = obj.get("time") {
            seconds_to_ms(value_to_f64(v)?)?
        } else if let Some(v) = obj.get("time_ms") {
            v.as_u64()?
        } else {
            return None;
        };

        let text = obj
            .get("text")
            .or_else(|| obj.get("content"))
            .and_then(Value::as_str)?
            .trim()
            .to_string();
        if text.is_empty() {
            return None;
        }

        let mode = obj
            .get("mode")
            .or_else(|| obj.get("type"))
            .map(parse_mode_value)
            .unwrap_or(DanmakuMode::Scroll);
        let color_rgb = obj
            .get("color")
            .or_else(|| obj.get("color_rgb"))
            .and_then(parse_color_value)
            .unwrap_or(DEFAULT_COLOR_RGB);

        return Some(DanmakuItem {
            time_ms,
            mode,
            color_rgb,
            text,
        });
    }

    if let Some(arr) = entry.as_array() {
        if arr.len() < 5 {
            return None;
        }
        let time_ms = seconds_to_ms(value_to_f64(&arr[0])?)?;
        let mode = parse_mode_value(&arr[1]);
        let color_rgb = parse_color_value(&arr[2]).unwrap_or(DEFAULT_COLOR_RGB);
        let text = arr[4].as_str()?.trim().to_string();
        if text.is_empty() {
            return None;
        }
        return Some(DanmakuItem {
            time_ms,
            mode,
            color_rgb,
            text,
        });
    }

    None
}

fn get_attr(e: &BytesStart<'_>, name: &[u8]) -> Option<String> {
    for attr in e.attributes().flatten() {
        if attr.key.local_name().as_ref().eq_ignore_ascii_case(name) {
            if let Ok(val) = attr.unescape_value() {
                let trimmed = val.trim();
                if !trimmed.is_empty() {
                    return Some(trimmed.to_string());
                }
            }
        }
    }
    None
}

fn parse_p_attribute(raw_p: &str) -> Option<(u64, DanmakuMode, u32)> {
    let mut parts = raw_p.split(',');
    let time_sec = parts.next()?.trim().parse::<f64>().ok()?;
    let time_ms = seconds_to_ms(time_sec)?;

    let mode = parts
        .next()
        .map(str::trim)
        .map(parse_mode_str)
        .unwrap_or(DanmakuMode::Scroll);

    // parts[2] is font size; skip it.
    let _font_size = parts.next();

    let color_rgb = parts
        .next()
        .map(str::trim)
        .and_then(parse_color_str)
        .unwrap_or(DEFAULT_COLOR_RGB);

    Some((time_ms, mode, color_rgb))
}

fn seconds_to_ms(sec: f64) -> Option<u64> {
    if !sec.is_finite() || sec < 0.0 {
        return None;
    }
    let ms = (sec * 1000.0).round();
    if !ms.is_finite() || ms > u64::MAX as f64 {
        return None;
    }
    Some(ms as u64)
}

fn value_to_f64(value: &Value) -> Option<f64> {
    if let Some(n) = value.as_f64() {
        return Some(n);
    }
    value.as_str()?.trim().parse::<f64>().ok()
}

fn parse_mode_value(value: &Value) -> DanmakuMode {
    if let Some(n) = value.as_i64() {
        return match n {
            4 => DanmakuMode::Bottom,
            5 => DanmakuMode::Top,
            _ => DanmakuMode::Scroll,
        };
    }
    if let Some(s) = value.as_str() {
        return parse_mode_str(s.trim());
    }
    DanmakuMode::Scroll
}

fn parse_mode_str(s: &str) -> DanmakuMode {
    match s.to_ascii_lowercase().as_str() {
        "4" | "bottom" => DanmakuMode::Bottom,
        "5" | "top" => DanmakuMode::Top,
        _ => DanmakuMode::Scroll,
    }
}

fn parse_color_value(value: &Value) -> Option<u32> {
    if let Some(n) = value.as_u64() {
        return Some((n as u32) & 0x00FF_FFFF);
    }
    parse_color_str(value.as_str()?.trim())
}

fn parse_color_str(s: &str) -> Option<u32> {
    if let Some(hex) = s.strip_prefix('#') {
        return u32::from_str_radix(hex, 16)
            .ok()
            .map(|c| c & 0x00FF_FFFF);
    }
    if let Some(hex) = s.strip_prefix("0x").or_else(|| s.strip_prefix("0X")) {
        return u32::from_str_radix(hex, 16)
            .ok()
            .map(|c| c & 0x00FF_FFFF);
    }
    s.parse::<u32>().ok().map(|c| c & 0x00FF_FFFF)
}

#[cfg(test)]
mod tests {
    use super::*;

    const SAMPLE_DANMAKU_XML: &str = include_str!("../../../fixtures/sample_danmaku.xml");

    #[test]
    fn parses_sample_danmaku_xml_sorted_and_unescaped() {
        let items = parse_danmaku_xml(SAMPLE_DANMAKU_XML).expect("parse sample danmaku xml");
        assert_eq!(items.len(), 4);

        assert_eq!(items[0].time_ms, 500);
        assert_eq!(items[0].mode, DanmakuMode::Scroll);
        assert_eq!(items[0].color_rgb, 255);
        assert_eq!(items[0].text, "开场第一条");

        assert_eq!(items[1].time_ms, 2250);
        assert_eq!(items[1].mode, DanmakuMode::Top);
        assert_eq!(items[1].color_rgb, 0xFF0000);
        assert_eq!(items[1].text, "顶部红字 \"名场面\"");

        assert_eq!(items[2].time_ms, 5000);
        assert_eq!(items[2].mode, DanmakuMode::Bottom);
        assert_eq!(items[2].color_rgb, 0x00FF00);
        assert_eq!(items[2].text, "底部绿字 '完结撒花'");

        assert_eq!(items[3].time_ms, 12500);
        assert_eq!(items[3].mode, DanmakuMode::Scroll);
        assert_eq!(items[3].color_rgb, 0xFFFFFF);
        assert_eq!(items[3].text, "后发先至的滚动弹幕 & 特殊符号 <ok>");
    }

    #[test]
    fn parses_danmaku_json_object_array_and_danmuku_tuples() {
        let raw_array = r##"[
            {"time": 3.5, "mode": 5, "color": 16711680, "text": "高能预警"},
            {"time": 1.2, "mode": 1, "color": "#00ff00", "text": "前排"},
            {"time": -1, "mode": 1, "color": 16777215, "text": "非法负数应跳过"}
        ]"##;
        let items = parse_danmaku_json(raw_array).expect("parse json array");
        assert_eq!(items.len(), 2);
        assert_eq!(items[0].time_ms, 1200);
        assert_eq!(items[0].mode, DanmakuMode::Scroll);
        assert_eq!(items[0].color_rgb, 0x00FF00);
        assert_eq!(items[0].text, "前排");

        assert_eq!(items[1].time_ms, 3500);
        assert_eq!(items[1].mode, DanmakuMode::Top);
        assert_eq!(items[1].color_rgb, 0xFF0000);
        assert_eq!(items[1].text, "高能预警");

        let raw_danmuku = r##"{
            "code": 23,
            "danmuku": [
                [8.0, "bottom", "#0000ff", "u2", "底部蓝字"],
                [2.0, "right", 16777215, "u1", "滚动白字"],
                [4.0, "top", "#ffffff", "u3", "   "]
            ]
        }"##;
        let items2 = parse_danmaku_json(raw_danmuku).expect("parse danmuku object");
        assert_eq!(items2.len(), 2);
        assert_eq!(items2[0].time_ms, 2000);
        assert_eq!(items2[0].mode, DanmakuMode::Scroll);
        assert_eq!(items2[0].text, "滚动白字");

        assert_eq!(items2[1].time_ms, 8000);
        assert_eq!(items2[1].mode, DanmakuMode::Bottom);
        assert_eq!(items2[1].color_rgb, 0x0000FF);
        assert_eq!(items2[1].text, "底部蓝字");
    }

    #[test]
    fn rejects_empty_or_malformed_danmaku_documents() {
        assert!(parse_danmaku_xml("   ").is_err());
        assert!(parse_danmaku_xml("not xml").is_err());
        assert!(parse_danmaku_json("").is_err());
        assert!(parse_danmaku_json("{}").is_err());
    }
}
