//! Streaming XMLTV EPG parser and channel/program matching helpers.
//!
//! Uses `quick_xml::Reader` event-by-event parsing for low memory usage. All timestamps are
//! normalized to UTC Unix epoch milliseconds.

use iris_model::IrisError;
use quick_xml::Reader;
use quick_xml::events::{BytesStart, Event};
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct EpgChannel {
    pub id: String,
    pub display_names: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct EpgProgram {
    pub channel_id: String,
    pub title: String,
    pub description: Option<String>,
    pub start_ms: i64,
    pub end_ms: i64,
}

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct EpgGuide {
    pub channels: Vec<EpgChannel>,
    pub programs: Vec<EpgProgram>,
}

/// Parses an XMLTV timestamp (`20261130190000 +0800`, `20261130110000 Z`, `20261130190000`)
/// into UTC Unix epoch milliseconds.
pub fn parse_xmltv_timestamp_ms(raw: &str) -> Result<i64, IrisError> {
    let trimmed = raw.trim();
    if trimmed.len() < 12 || !trimmed.is_ascii() {
        return Err(IrisError::Parse(format!("invalid XMLTV timestamp: '{raw}'")));
    }

    let digits = trimmed.bytes().take_while(|b| b.is_ascii_digit()).count();
    if digits != 14 && digits != 12 {
        return Err(IrisError::Parse(format!("invalid XMLTV timestamp: '{raw}'")));
    }

    let (date_part, tz_part) = trimmed.split_at(digits);
    let year: i64 = parse_digits(&date_part[0..4], raw)?;
    let month: u32 = parse_digits(&date_part[4..6], raw)?;
    let day: u32 = parse_digits(&date_part[6..8], raw)?;
    let hour: u32 = parse_digits(&date_part[8..10], raw)?;
    let minute: u32 = parse_digits(&date_part[10..12], raw)?;
    let second: u32 = if digits == 14 {
        parse_digits(&date_part[12..14], raw)?
    } else {
        0
    };

    if !(1..=12).contains(&month)
        || day < 1
        || day > days_in_month(year, month)
        || hour > 23
        || minute > 59
        || second > 59
    {
        return Err(IrisError::Parse(format!("out-of-range XMLTV date/time: '{raw}'")));
    }

    let offset_secs = parse_tz_offset_secs(tz_part.trim(), raw)?;
    let day_secs = i64::from(hour) * 3_600 + i64::from(minute) * 60 + i64::from(second);
    let local_secs = days_from_civil(year, month, day)
        .checked_mul(86_400)
        .and_then(|s| s.checked_add(day_secs))
        .ok_or_else(|| IrisError::Parse(format!("XMLTV timestamp overflow: '{raw}'")))?;
    let utc_secs = local_secs
        .checked_sub(offset_secs)
        .ok_or_else(|| IrisError::Parse(format!("XMLTV timestamp overflow: '{raw}'")))?;

    utc_secs
        .checked_mul(1_000)
        .ok_or_else(|| IrisError::Parse(format!("XMLTV timestamp ms overflow: '{raw}'")))
}

/// Streams an XMLTV document with `quick_xml::Reader` into an `EpgGuide`, skipping malformed
/// `<programme>` entries gracefully.
pub fn parse_xmltv_streaming(raw_xml: &str) -> Result<EpgGuide, IrisError> {
    let cleaned = raw_xml.trim_start_matches('\u{feff}').trim();
    if cleaned.is_empty() || !cleaned.starts_with('<') {
        return Err(IrisError::Parse("invalid or empty XMLTV document".to_string()));
    }

    let mut reader = Reader::from_str(cleaned);
    let mut guide = EpgGuide::default();
    let mut scope = ParseScope::Idle;
    let mut text_buf = String::new();

    loop {
        match reader.read_event() {
            Ok(Event::Start(e)) => scope.on_start(&e, &mut text_buf),
            Ok(Event::Text(e)) if scope.capturing_text() => {
                if let Ok(unescaped) = e.unescape() {
                    text_buf.push_str(&unescaped);
                }
            }
            Ok(Event::CData(e)) if scope.capturing_text() => {
                text_buf.push_str(&String::from_utf8_lossy(e.as_ref()));
            }
            Ok(Event::End(e)) => scope.on_end(e.local_name().as_ref(), &mut guide, &mut text_buf),
            Ok(Event::Eof) => break,
            Err(err) => return Err(IrisError::Parse(format!("invalid XMLTV document: {err}"))),
            _ => {}
        }
    }

    guide.programs.sort_by_key(|p| (p.start_ms, p.end_ms));
    Ok(guide)
}

/// Matches a live channel to an EPG `channel_id`.
///
/// Exact `tvg_id` match takes precedence; falls back to normalized `display_name` (whitespace
/// removed, case-insensitive) **only** when uniquely matching a single `channel_id`.
pub fn match_epg_channel<'a>(
    guide: &'a EpgGuide,
    tvg_id: Option<&str>,
    channel_name: &str,
) -> Option<&'a str> {
    if let Some(trimmed) = tvg_id.map(str::trim).filter(|s| !s.is_empty()) {
        if let Some(found) = guide.channels.iter().find(|c| c.id == trimmed) {
            return Some(found.id.as_str());
        }
    }

    let normalized_target = normalize_channel_name(channel_name);
    if normalized_target.is_empty() {
        return None;
    }

    let mut matched_id: Option<&'a str> = None;
    for channel in &guide.channels {
        if !channel
            .display_names
            .iter()
            .any(|name| normalize_channel_name(name) == normalized_target)
        {
            continue;
        }
        match matched_id {
            None => matched_id = Some(channel.id.as_str()),
            Some(prev) if prev == channel.id => {}
            Some(_) => return None,
        }
    }

    matched_id
}

/// Returns `(current_program, next_program)` for `channel_id` at `now_ms`.
///
/// Current programme satisfies `start_ms <= now_ms && now_ms < end_ms`.
pub fn current_and_next_program<'a>(
    guide: &'a EpgGuide,
    channel_id: &str,
    now_ms: i64,
) -> (Option<&'a EpgProgram>, Option<&'a EpgProgram>) {
    let mut current: Option<&'a EpgProgram> = None;
    let mut next: Option<&'a EpgProgram> = None;

    for program in guide.programs.iter().filter(|p| p.channel_id == channel_id) {
        if program.start_ms <= now_ms && now_ms < program.end_ms {
            if current.is_none_or(|c| program.start_ms < c.start_ms) {
                current = Some(program);
            }
        } else if program.start_ms > now_ms && next.is_none_or(|n| program.start_ms < n.start_ms) {
            next = Some(program);
        }
    }

    (current, next)
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum ProgramField {
    None,
    Title,
    Desc,
}

enum ParseScope {
    Idle,
    Channel {
        id: String,
        display_names: Vec<String>,
        in_display_name: bool,
    },
    Program {
        channel_id: String,
        start_ms: i64,
        end_ms: i64,
        title: Option<String>,
        description: Option<String>,
        field: ProgramField,
    },
}

impl ParseScope {
    fn capturing_text(&self) -> bool {
        match self {
            Self::Channel { in_display_name, .. } => *in_display_name,
            Self::Program { field, .. } => *field != ProgramField::None,
            Self::Idle => false,
        }
    }

    fn on_start(&mut self, e: &BytesStart<'_>, text_buf: &mut String) {
        let local = e.local_name();
        let tag = local.as_ref();

        if tag.eq_ignore_ascii_case(b"channel") {
            *self = match get_attr(e, b"id") {
                Some(id) => Self::Channel {
                    id,
                    display_names: Vec::new(),
                    in_display_name: false,
                },
                None => Self::Idle,
            };
            text_buf.clear();
            return;
        }
        if tag.eq_ignore_ascii_case(b"programme") {
            *self = build_program_scope(e).unwrap_or(Self::Idle);
            text_buf.clear();
            return;
        }

        match self {
            Self::Channel { in_display_name, .. } if tag.eq_ignore_ascii_case(b"display-name") => {
                *in_display_name = true;
                text_buf.clear();
            }
            Self::Program { field, .. } if tag.eq_ignore_ascii_case(b"title") => {
                *field = ProgramField::Title;
                text_buf.clear();
            }
            Self::Program { field, .. } if tag.eq_ignore_ascii_case(b"desc") => {
                *field = ProgramField::Desc;
                text_buf.clear();
            }
            _ => {}
        }
    }

    fn on_end(&mut self, tag: &[u8], guide: &mut EpgGuide, text_buf: &mut String) {
        match self {
            Self::Channel { display_names, in_display_name, .. }
                if tag.eq_ignore_ascii_case(b"display-name") =>
            {
                let name = text_buf.trim().to_string();
                if *in_display_name && !name.is_empty() && !display_names.contains(&name) {
                    display_names.push(name);
                }
                *in_display_name = false;
                text_buf.clear();
            }
            Self::Channel { .. } if tag.eq_ignore_ascii_case(b"channel") => {
                if let Self::Channel { id, display_names, .. } = std::mem::replace(self, Self::Idle) {
                    upsert_epg_channel(&mut guide.channels, id, display_names);
                }
                text_buf.clear();
            }
            Self::Program { title, field, .. } if tag.eq_ignore_ascii_case(b"title") => {
                let text = text_buf.trim().to_string();
                if *field == ProgramField::Title && title.is_none() && !text.is_empty() {
                    *title = Some(text);
                }
                *field = ProgramField::None;
                text_buf.clear();
            }
            Self::Program { description, field, .. } if tag.eq_ignore_ascii_case(b"desc") => {
                let text = text_buf.trim().to_string();
                if *field == ProgramField::Desc && description.is_none() && !text.is_empty() {
                    *description = Some(text);
                }
                *field = ProgramField::None;
                text_buf.clear();
            }
            Self::Program { .. } if tag.eq_ignore_ascii_case(b"programme") => {
                if let Self::Program {
                    channel_id,
                    start_ms,
                    end_ms,
                    title: Some(title),
                    description,
                    ..
                } = std::mem::replace(self, Self::Idle)
                {
                    guide.programs.push(EpgProgram {
                        channel_id,
                        title,
                        description,
                        start_ms,
                        end_ms,
                    });
                }
                text_buf.clear();
            }
            _ => {}
        }
    }
}

fn build_program_scope(e: &BytesStart<'_>) -> Option<ParseScope> {
    let channel_id = get_attr(e, b"channel")?;
    let start_ms = parse_xmltv_timestamp_ms(&get_attr(e, b"start")?).ok()?;
    let end_ms = parse_xmltv_timestamp_ms(&get_attr(e, b"stop")?).ok()?;
    if end_ms <= start_ms {
        return None;
    }
    Some(ParseScope::Program {
        channel_id,
        start_ms,
        end_ms,
        title: None,
        description: None,
        field: ProgramField::None,
    })
}

fn upsert_epg_channel(channels: &mut Vec<EpgChannel>, id: String, display_names: Vec<String>) {
    if let Some(existing) = channels.iter_mut().find(|c| c.id == id) {
        for name in display_names {
            if !existing.display_names.contains(&name) {
                existing.display_names.push(name);
            }
        }
    } else {
        channels.push(EpgChannel { id, display_names });
    }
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

fn normalize_channel_name(raw: &str) -> String {
    raw.chars()
        .filter(|ch| !ch.is_whitespace())
        .flat_map(char::to_lowercase)
        .collect()
}

fn parse_digits<T: std::str::FromStr>(slice: &str, raw: &str) -> Result<T, IrisError> {
    slice
        .parse::<T>()
        .map_err(|_| IrisError::Parse(format!("invalid XMLTV numeric field in '{raw}'")))
}

fn parse_tz_offset_secs(tz: &str, raw: &str) -> Result<i64, IrisError> {
    if tz.is_empty() || tz.eq_ignore_ascii_case("Z") || tz.eq_ignore_ascii_case("UTC") {
        return Ok(0);
    }
    let sign: i64 = match tz.as_bytes().first().copied() {
        Some(b'+') => 1,
        Some(b'-') => -1,
        _ => return Err(IrisError::Parse(format!("invalid XMLTV timezone in '{raw}'"))),
    };
    let digits = &tz[1..];
    if digits.len() != 4 || !digits.bytes().all(|b| b.is_ascii_digit()) {
        return Err(IrisError::Parse(format!("invalid XMLTV timezone in '{raw}'")));
    }
    let hours: i64 = parse_digits(&digits[0..2], raw)?;
    let mins: i64 = parse_digits(&digits[2..4], raw)?;
    if hours > 23 || mins > 59 {
        return Err(IrisError::Parse(format!("out-of-range XMLTV timezone in '{raw}'")));
    }
    Ok(sign * (hours * 3_600 + mins * 60))
}

fn days_in_month(year: i64, month: u32) -> u32 {
    match month {
        1 | 3 | 5 | 7 | 8 | 10 | 12 => 31,
        4 | 6 | 9 | 11 => 30,
        2 if (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0) => 29,
        2 => 28,
        _ => 0,
    }
}

/// Howard Hinnant's civil-from-epoch algorithm: days since 1970-01-01.
fn days_from_civil(year: i64, month: u32, day: u32) -> i64 {
    let y = if month <= 2 { year - 1 } else { year };
    let era = if y >= 0 { y } else { y - 399 } / 400;
    let yoe = (y - era * 400) as u64;
    let m = u64::from(month);
    let d = u64::from(day);
    let doy = (153 * (if m > 2 { m - 3 } else { m + 9 }) + 2) / 5 + d - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    era * 146_097 + (doe as i64) - 719_468
}

#[cfg(test)]
mod tests {
    use super::*;

    const SAMPLE_EPG_XML: &str = include_str!("../../../fixtures/sample_epg.xml");

    #[test]
    fn parses_xmltv_timestamps_across_timezones() {
        let plus8 = parse_xmltv_timestamp_ms("20261130190000 +0800").expect("+0800");
        let utc_z = parse_xmltv_timestamp_ms("20261130110000 Z").expect("Z");
        let utc_bare = parse_xmltv_timestamp_ms("20261130110000").expect("bare");
        let minus5 = parse_xmltv_timestamp_ms("20261130060000 -0500").expect("-0500");
        assert_eq!(plus8, utc_z);
        assert_eq!(utc_z, utc_bare);
        assert_eq!(minus5, utc_z);
        assert!(parse_xmltv_timestamp_ms("20261330110000 Z").is_err());
        assert!(parse_xmltv_timestamp_ms("invalid").is_err());
    }

    #[test]
    fn streams_sample_epg_and_skips_malformed_programmes() {
        let guide = parse_xmltv_streaming(SAMPLE_EPG_XML).expect("parse sample epg");
        assert_eq!(guide.channels.len(), 4);
        assert_eq!(guide.programs.len(), 4);

        let cctv1: Vec<&EpgProgram> = guide
            .programs
            .iter()
            .filter(|p| p.channel_id == "cctv1")
            .collect();
        assert_eq!(cctv1.len(), 3);
        assert_eq!(cctv1[0].title, "晚间新闻 & 联播");
        assert_eq!(cctv1[0].description.as_deref(), Some("每日要闻综述"));
        assert_eq!(cctv1[0].end_ms, cctv1[1].start_ms);
    }

    #[test]
    fn matches_epg_channel_with_tvg_id_priority_and_ambiguity_rejection() {
        let guide = parse_xmltv_streaming(SAMPLE_EPG_XML).expect("parse sample epg");
        assert_eq!(match_epg_channel(&guide, Some("cctv5"), "CCTV-1 综合"), Some("cctv5"));
        assert_eq!(match_epg_channel(&guide, None, "  cctv-1综合 "), Some("cctv1"));
        assert_eq!(match_epg_channel(&guide, Some("unknown-id"), "cctv1"), Some("cctv1"));
        // Ambiguous display-name shared by local-hd and local-sd must return None.
        assert_eq!(match_epg_channel(&guide, None, "本地新闻"), None);
        assert_eq!(match_epg_channel(&guide, Some("local-hd"), "本地新闻"), Some("local-hd"));
    }

    #[test]
    fn current_and_next_program_respects_half_open_interval_boundaries() {
        let guide = parse_xmltv_streaming(SAMPLE_EPG_XML).expect("parse sample epg");
        let start_1 = parse_xmltv_timestamp_ms("20261130110000 Z").unwrap();
        let boundary = parse_xmltv_timestamp_ms("20261130113000 Z").unwrap();
        let end_2 = parse_xmltv_timestamp_ms("20261130123000 Z").unwrap();

        let (cur, next) = current_and_next_program(&guide, "cctv1", start_1);
        assert_eq!(cur.map(|p| p.title.as_str()), Some("晚间新闻 & 联播"));
        assert_eq!(next.map(|p| p.title.as_str()), Some("焦点访谈"));

        let (cur, next) = current_and_next_program(&guide, "cctv1", boundary);
        assert_eq!(cur.map(|p| p.title.as_str()), Some("焦点访谈"));
        assert_eq!(next.map(|p| p.title.as_str()), Some("纪录片剧场"));

        let (cur, next) = current_and_next_program(&guide, "cctv1", end_2);
        assert_eq!(cur.map(|p| p.title.as_str()), Some("纪录片剧场"));
        assert!(next.is_none());
    }
}
