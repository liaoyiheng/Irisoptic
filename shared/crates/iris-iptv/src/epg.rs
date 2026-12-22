use std::{
    collections::{BTreeMap, BTreeSet},
    io::Read,
};

use chrono::{FixedOffset, NaiveDateTime, TimeZone};
use flate2::read::GzDecoder;
use iris_model::{EpgChannel, EpgProgramme, IptvChannel, IrisError};
use quick_xml::{
    Reader,
    events::{BytesStart, Event},
};
use serde::{Deserialize, Serialize};

use crate::parser::{Catchup, ChannelMetadata};

mod range;
pub(crate) use range::IndexedGuide;

pub(crate) const MAX_GUIDE_BYTES: usize = 32 * 1024 * 1024;

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct XmltvGuide {
    pub channels: BTreeMap<String, EpgChannel>,
    pub programmes: BTreeMap<String, Vec<EpgProgramme>>,
    pub skipped_programmes: usize,
}

#[derive(Debug, Default)]
pub struct Programmes<'a> {
    pub now: Option<&'a EpgProgramme>,
    pub next: Option<&'a EpgProgramme>,
}

pub fn parse_xmltv(xml: &str) -> Result<XmltvGuide, IrisError> {
    let mut reader = Reader::from_str(xml);
    loop {
        match reader.read_event().map_err(xml_error)? {
            Event::Start(node) if node.name().as_ref() == b"tv" => break,
            Event::Decl(_) | Event::Comment(_) | Event::DocType(_) => (),
            Event::Text(text) if text.iter().all(u8::is_ascii_whitespace) => (),
            Event::Empty(node) if node.name().as_ref() == b"tv" => return Ok(XmltvGuide::default()),
            _ => return Err(xml_error("expected tv root")),
        }
    }
    let mut guide = XmltvGuide::default();
    loop {
        match reader.read_event().map_err(xml_error)? {
            Event::Start(node) if node.name().as_ref() == b"channel" => {
                if let Some(channel) = read_channel(&mut reader, node)? {
                    guide.channels.entry(channel.id.clone()).or_insert(channel);
                }
            }
            Event::Start(node) if node.name().as_ref() == b"programme" => {
                if let Some(programme) = read_programme(&mut reader, node)? {
                    guide
                        .programmes
                        .entry(programme.channel_id.clone())
                        .or_default()
                        .push(programme);
                } else {
                    guide.skipped_programmes += 1;
                }
            }
            Event::Empty(node) if node.name().as_ref() == b"programme" => {
                guide.skipped_programmes += 1
            }
            Event::Start(node) => {
                reader.read_to_end(node.name()).map_err(xml_error)?;
            }
            Event::End(node) if node.name().as_ref() == b"tv" => break,
            Event::Eof => return Err(xml_error("missing tv end tag")),
            _ => (),
        }
    }
    for programmes in guide.programmes.values_mut() {
        programmes.sort_by(|a, b| {
            (a.start_at_ms, a.end_at_ms, &a.title, &a.description).cmp(&(
                b.start_at_ms,
                b.end_at_ms,
                &b.title,
                &b.description,
            ))
        });
        programmes.dedup();
    }
    Ok(guide)
}

pub(crate) fn parse_guide_bytes(bytes: &[u8]) -> Result<XmltvGuide, IrisError> {
    let mut decoded = Vec::new();
    let bytes = if bytes.starts_with(&[0x1f, 0x8b]) {
        GzDecoder::new(bytes)
            .take(MAX_GUIDE_BYTES as u64 + 1)
            .read_to_end(&mut decoded)
            .map_err(xml_error)?;
        decoded.as_slice()
    } else {
        bytes
    };
    if bytes.len() > MAX_GUIDE_BYTES {
        return Err(xml_error("guide is too large"));
    }
    parse_xmltv(std::str::from_utf8(bytes).map_err(xml_error)?)
}

fn xml_error(error: impl std::fmt::Display) -> IrisError {
    IrisError::invalid_input(format!("Invalid XMLTV: {error}"))
}

fn attr(node: &BytesStart<'_>, key: &[u8]) -> Option<String> {
    let value = node
        .try_get_attribute(key)
        .ok()??
        .unescape_value()
        .ok()?
        .trim()
        .to_owned();
    (!value.is_empty()).then_some(value)
}

fn read_channel(
    reader: &mut Reader<&[u8]>,
    node: BytesStart<'_>,
) -> Result<Option<EpgChannel>, IrisError> {
    let mut names = Vec::new();
    let mut icon = None;
    loop {
        match reader.read_event().map_err(xml_error)? {
            Event::Start(field) if field.name().as_ref() == b"display-name" => {
                names.extend(read_text(reader, &field)?);
            }
            Event::Empty(field) if field.name().as_ref() == b"icon" => {
                icon = icon.or_else(|| attr(&field, b"src"))
            }
            Event::Start(field) => {
                reader.read_to_end(field.name()).map_err(xml_error)?;
            }
            Event::End(end) if end.name() == node.name() => break,
            Event::Eof => return Err(xml_error("missing channel end tag")),
            _ => (),
        }
    }
    Ok(attr(&node, b"id").map(|id| EpgChannel {
        id,
        display_names: names,
        icon_url: icon,
    }))
}

fn read_programme(
    reader: &mut Reader<&[u8]>,
    node: BytesStart<'_>,
) -> Result<Option<EpgProgramme>, IrisError> {
    let mut title = None;
    let mut description = None;
    loop {
        match reader.read_event().map_err(xml_error)? {
            Event::Start(field) if field.name().as_ref() == b"title" => {
                title = title.or(read_text(reader, &field)?);
            }
            Event::Start(field) if field.name().as_ref() == b"desc" => {
                description = description.or(read_text(reader, &field)?);
            }
            Event::Start(field) => {
                reader.read_to_end(field.name()).map_err(xml_error)?;
            }
            Event::End(end) if end.name() == node.name() => break,
            Event::Eof => return Err(xml_error("missing programme end tag")),
            _ => (),
        }
    }
    Ok((|| {
        let start_at_ms = timestamp(&attr(&node, b"start")?)?;
        let end_at_ms = timestamp(&attr(&node, b"stop")?)?;
        if end_at_ms <= start_at_ms {
            return None;
        }
        Some(EpgProgramme {
            channel_id: attr(&node, b"channel")?,
            title: title?,
            start_at_ms,
            end_at_ms,
            description,
        })
    })())
}

fn read_text(
    reader: &mut Reader<&[u8]>,
    field: &BytesStart<'_>,
) -> Result<Option<String>, IrisError> {
    let mut value = String::new();
    loop {
        match reader.read_event().map_err(xml_error)? {
            Event::Text(text) => value.push_str(&text.unescape().map_err(xml_error)?),
            Event::CData(text) => value.push_str(std::str::from_utf8(&text).map_err(xml_error)?),
            Event::Start(child) => {
                reader.read_to_end(child.name()).map_err(xml_error)?;
            }
            Event::End(end) if end.name() == field.name() => break,
            Event::Eof => return Err(xml_error("missing text end tag")),
            _ => (),
        }
    }
    let value = value.trim();
    Ok((!value.is_empty()).then(|| value.to_owned()))
}

fn timestamp(value: &str) -> Option<i64> {
    let digits = value.bytes().take_while(u8::is_ascii_digit).count();
    let format = match digits {
        12 => "%Y%m%d%H%M",
        14 => "%Y%m%d%H%M%S",
        _ => return None,
    };
    let naive = NaiveDateTime::parse_from_str(&value[..digits], format).ok()?;
    let suffix = value[digits..].trim();
    if matches!(suffix, "" | "Z" | "UTC") {
        return Some(naive.and_utc().timestamp_millis());
    }
    let bytes = suffix.as_bytes();
    let minutes = match bytes {
        [b'+' | b'-', _, _, _, _] => &bytes[3..5],
        [b'+' | b'-', _, _, b':', _, _] => &bytes[4..6],
        _ => return None,
    };
    let hours: i32 = std::str::from_utf8(&bytes[1..3]).ok()?.parse().ok()?;
    if !bytes[1..3].iter().chain(minutes).all(u8::is_ascii_digit) {
        return None;
    }
    let minutes: i32 = std::str::from_utf8(minutes).ok()?.parse().ok()?;
    if minutes > 59 {
        return None;
    }
    let sign = if bytes[0] == b'-' { -1 } else { 1 };
    let offset = FixedOffset::east_opt(sign * (hours * 3600 + minutes * 60))?;
    Some(
        offset
            .from_local_datetime(&naive)
            .single()?
            .timestamp_millis(),
    )
}

fn normalize(value: &str) -> String {
    value
        .chars()
        .filter(|c| !c.is_whitespace())
        .flat_map(char::to_lowercase)
        .collect()
}

impl XmltvGuide {
    fn candidate<'a>(
        &'a self,
        channel: &IptvChannel,
        metadata: Option<&ChannelMetadata>,
        source: &[IptvChannel],
    ) -> Option<(&'a str, bool)> {
        if let Some(id) = channel.epg_channel_id.as_deref() {
            if source
                .iter()
                .filter(|other| {
                    other.key.source_id == channel.key.source_id
                        && other.epg_channel_id.as_deref() == Some(id)
                })
                .count()
                == 1
            {
                if let Some(epg) = self.channels.get(id) {
                    return Some((&epg.id, true));
                }
            }
        }
        for name in [
            metadata.and_then(|data| data.tvg_name.as_deref()),
            Some(channel.name.as_str()),
        ]
        .into_iter()
        .flatten()
        {
            let name = normalize(name);
            let mut matches = self.channels.values().filter(|epg| {
                normalize(&epg.id) == name
                    || epg
                        .display_names
                        .iter()
                        .any(|display| normalize(display) == name)
            });
            if let Some(first) = matches.next() {
                if matches.next().is_none() {
                    return Some((&first.id, false));
                }
            }
        }
        None
    }

    pub fn match_channel<'a>(
        &'a self,
        channel: &IptvChannel,
        source: &[IptvChannel],
        metadata: &BTreeMap<String, ChannelMetadata>,
    ) -> Option<&'a str> {
        let (id, strong) =
            self.candidate(channel, metadata.get(&channel.key.channel_id), source)?;
        if strong {
            return Some(id);
        }
        let mut claims = BTreeSet::new();
        for other in source
            .iter()
            .filter(|other| other.key.source_id == channel.key.source_id)
        {
            if self
                .candidate(other, metadata.get(&other.key.channel_id), source)
                .is_some_and(|(other_id, _)| other_id == id)
            {
                claims.insert(&other.key);
            }
        }
        (claims.len() == 1).then_some(id)
    }

    pub fn current_program(&self, channel: &str, now_unix: i64) -> Option<&EpgProgramme> {
        self.programmes_at(channel, now_unix.saturating_mul(1000)).now
    }

    pub fn next_program(&self, channel: &str, now_unix: i64) -> Option<&EpgProgramme> {
        self.programmes_at(channel, now_unix.saturating_mul(1000)).next
    }

    pub fn programs_in_range(&self, channel: &str, start_unix: i64, end_unix: i64) -> Vec<&EpgProgramme> {
        if end_unix <= start_unix { return Vec::new(); }
        let start = start_unix.saturating_mul(1000);
        let end = end_unix.saturating_mul(1000);
        self.programmes.get(channel).into_iter().flatten()
            .filter(|p| p.start_at_ms < end && p.end_at_ms > start).collect()
    }

    pub fn programmes_at(&self, epg_id: &str, time_ms: i64) -> Programmes<'_> {
        let Some(programmes) = self.programmes.get(epg_id) else {
            return Programmes::default();
        };
        let next = programmes.partition_point(|programme| programme.start_at_ms <= time_ms);
        Programmes {
            now: programmes[..next]
                .iter()
                .find(|programme| time_ms < programme.end_at_ms),
            next: programmes.get(next),
        }
    }
}

pub fn can_catchup_program(
    catchup: &Catchup,
    authorized: bool,
    programme: &EpgProgramme,
    now_ms: i64,
) -> bool {
    authorized
        && catchup
            .template
            .as_ref()
            .is_some_and(|template| !template.trim().is_empty())
        && catchup.window_hours.is_some_and(|hours| {
            hours > 0
                && now_ms
                    .checked_sub(programme.end_at_ms)
                    .is_some_and(|elapsed| {
                        let active_programme = elapsed < 0
                            && now_ms >= programme.start_at_ms;
                        active_programme
                            || (0..=i64::from(hours) * 3_600_000).contains(&elapsed)
                    })
        })
}
