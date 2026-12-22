use std::{
    collections::{BTreeMap, HashMap},
    sync::LazyLock,
};

use iris_model::{IptvChannel, IptvChannelKey, IptvChannelLine, IrisError};
use regex::Regex;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use url::Url;

const DEFAULT_GROUP: &str = "默认频道";
const DEFAULT_M3U_GROUP: &str = "默认分组";
static ATTRIBUTE: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r#"([\w-]+)\s*=\s*(?:"([^"]*)"|([^\s"]+))"#).unwrap());

#[derive(Clone, Default, Serialize, Deserialize)]
pub struct ChannelMetadata {
    pub tvg_name: Option<String>,
    pub number: Option<String>,
    pub catchup: Catchup,
}

#[derive(Clone, Default, Serialize, Deserialize)]
pub struct Catchup {
    pub mode: Option<String>,
    pub template: Option<String>,
    pub window_hours: Option<u32>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PlaylistSourceKind { ChannelPlaylist, SingleHlsStream }

pub fn classify_playlist_source(content: &str) -> PlaylistSourceKind {
    let content = content.trim_start_matches('\u{feff}').trim_start();
    let lines: Vec<&str> = content.lines().map(str::trim).collect();
    if lines.iter().any(|line| line.starts_with("#EXT-X-TARGETDURATION") || line.starts_with("#EXT-X-MEDIA-SEQUENCE") || line.starts_with("#EXT-X-STREAM-INF")) {
        return PlaylistSourceKind::SingleHlsStream;
    }
    if lines.iter().any(|line| {
        tag(line, "#EXTINF:").is_some()
            || line.split_once(',').is_some_and(|(name, value)| {
                !name.trim().is_empty()
                    && !name.starts_with('#')
                    && (value.trim().eq_ignore_ascii_case("#genre#")
                        || txt_urls(value.trim(), None).next().is_some())
            })
    }) {
        PlaylistSourceKind::ChannelPlaylist
    } else {
        PlaylistSourceKind::SingleHlsStream
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn distinguishes_channel_lists_from_single_hls_streams() {
        assert_eq!(classify_playlist_source("#EXTM3U\n#EXTINF:-1,News\nhttps://x/live"), PlaylistSourceKind::ChannelPlaylist);
        assert_eq!(classify_playlist_source("#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6,\na.ts"), PlaylistSourceKind::SingleHlsStream);
        assert_eq!(classify_playlist_source("新闻,#genre#\nCCTV,https://x/live"), PlaylistSourceKind::ChannelPlaylist);
    }
}

pub struct ParsedPlaylist {
    pub channels: Vec<IptvChannel>,
    pub metadata: BTreeMap<String, ChannelMetadata>,
    pub epg_urls: Vec<String>,
}

#[derive(Default)]
struct PlaylistBuilder {
    channels: Vec<IptvChannel>,
    metadata: BTreeMap<String, ChannelMetadata>,
    indices: HashMap<(String, String), usize>,
}

struct Entry {
    group: String,
    name: String,
    tvg_id: Option<String>,
    logo: Option<String>,
    metadata: ChannelMetadata,
    headers: BTreeMap<String, String>,
}

impl PlaylistBuilder {
    fn add(&mut self, entry: Entry, source: &str, url: String) {
        let Entry {
            group,
            name,
            tvg_id,
            logo,
            metadata,
            headers,
        } = entry;
        let channel_id = stable_id([
            group.as_str(),
            name.as_str(),
            tvg_id.as_deref().unwrap_or_default(),
        ]);
        let number = metadata.number.as_deref().and_then(|raw| raw.parse().ok());
        let index = *self
            .indices
            .entry((group.clone(), channel_id.clone()))
            .or_insert_with(|| {
                self.metadata.insert(channel_id.clone(), metadata);
                let index = self.channels.len();
                self.channels.push(IptvChannel {
                    key: IptvChannelKey {
                        source_id: source.into(),
                        group_name: group,
                        channel_id,
                    },
                    name,
                    logo_url: logo,
                    epg_channel_id: tvg_id,
                    number,
                    lines: Vec::new(),
                });
                index
            });
        let channel = &mut self.channels[index];
        channel.number = channel.number.or(number);
        let lines = &mut channel.lines;
        if !lines
            .iter()
            .any(|line| line.url == url && line.headers == headers)
        {
            lines.push(IptvChannelLine {
                line_id: stable_id(
                    std::iter::once(url.as_str()).chain(
                        headers
                            .iter()
                            .flat_map(|(name, value)| [name.as_str(), value.as_str()]),
                    ),
                ),
                url,
                headers,
            });
        }
    }

    fn finish(self, epg_urls: Vec<String>) -> Result<ParsedPlaylist, IrisError> {
        if self.channels.is_empty() {
            return Err(IrisError::invalid_input("Playlist has no valid channels"));
        }
        Ok(ParsedPlaylist {
            channels: self.channels,
            metadata: self.metadata,
            epg_urls,
        })
    }
}

fn stable_id<'a>(fields: impl IntoIterator<Item = &'a str>) -> String {
    let mut hash = Sha256::new();
    for field in fields {
        hash.update((field.len() as u64).to_be_bytes());
        hash.update(field.as_bytes());
    }
    hex::encode(hash.finalize())
}

pub fn parse_playlist(content: &str, source_id: &str) -> Result<ParsedPlaylist, IrisError> {
    parse_with_base(content, source_id, None)
}

pub(crate) fn parse_with_base(
    content: &str,
    source_id: &str,
    base: Option<&Url>,
) -> Result<ParsedPlaylist, IrisError> {
    let content = content.trim().trim_start_matches('\u{feff}').trim_start();
    if content
        .lines()
        .next()
        .and_then(|line| tag(line, "#EXTM3U"))
        .is_some()
    {
        parse_m3u_at(content, source_id, base)
    } else {
        parse_txt_at(content, source_id, base)
    }
}

pub fn parse_m3u(content: &str, source_id: &str) -> Result<ParsedPlaylist, IrisError> {
    parse_m3u_at(
        content.trim().trim_start_matches('\u{feff}').trim_start(),
        source_id,
        None,
    )
}

fn tag<'a>(line: &'a str, expected: &str) -> Option<&'a str> {
    let prefix = line.get(..expected.len())?;
    let tail = &line[expected.len()..];
    (prefix.eq_ignore_ascii_case(expected)
        && (expected.ends_with(':') || tail.is_empty() || tail.starts_with(char::is_whitespace)))
    .then_some(tail)
}

fn attributes(line: &str) -> BTreeMap<String, String> {
    ATTRIBUTE
        .captures_iter(line)
        .filter_map(|capture| {
            let value = capture.get(2).or_else(|| capture.get(3))?.as_str().trim();
            (!value.is_empty()).then(|| (capture[1].to_ascii_lowercase(), value.into()))
        })
        .collect()
}

fn catchup(attrs: &BTreeMap<String, String>, parent: &Catchup) -> Catchup {
    Catchup {
        mode: attrs
            .get("catchup")
            .cloned()
            .or_else(|| parent.mode.clone()),
        template: attrs
            .get("catchup-source")
            .cloned()
            .or_else(|| parent.template.clone()),
        window_hours: attrs
            .get("catchup-days")
            .map_or(parent.window_hours, |value| {
                value.parse::<u32>().ok()?.checked_mul(24)
            }),
    }
}

fn parse_extinf(line: &str, parent: &Catchup, base: Option<&Url>) -> Option<Entry> {
    let mut quoted = false;
    let comma = line.char_indices().find_map(|(index, character)| {
        if character == '"' {
            quoted = !quoted;
        }
        (character == ',' && !quoted).then_some(index)
    })?;
    let attrs = attributes(&line[..comma]);
    let tvg_name = attrs.get("tvg-name").cloned();
    let name = line[comma + 1..].trim();
    let name = if name.is_empty() {
        tvg_name.clone()?
    } else {
        name.into()
    };
    Some(Entry {
        group: attrs.get("group-title").cloned().unwrap_or_default(),
        name,
        tvg_id: attrs.get("tvg-id").cloned(),
        logo: attrs
            .get("tvg-logo")
            .and_then(|value| uri(value, base, true)),
        metadata: ChannelMetadata {
            tvg_name,
            number: attrs
                .get("tvg-chno")
                .filter(|value| value.parse::<u32>().is_ok() || !attrs.contains_key("channel-number"))
                .or_else(|| attrs.get("channel-number"))
                .cloned(),
            catchup: catchup(&attrs, parent),
        },
        headers: BTreeMap::new(),
    })
}

fn parse_m3u_at(
    content: &str,
    source: &str,
    base: Option<&Url>,
) -> Result<ParsedPlaylist, IrisError> {
    let mut lines = content.lines().map(str::trim);
    let header = lines
        .next()
        .and_then(|line| tag(line, "#EXTM3U"))
        .ok_or_else(|| IrisError::invalid_input("Missing EXTM3U header"))?;
    let attrs = attributes(header);
    let default_catchup = catchup(&attrs, &Catchup::default());
    let epg_urls = ["x-tvg-url", "url-tvg", "tvg-url"]
        .iter()
        .find_map(|key| attrs.get(*key))
        .into_iter()
        .flat_map(|value| value.split(','))
        .filter_map(|value| uri(value.trim(), base, true))
        .collect();
    let mut builder = PlaylistBuilder::default();
    let mut pending: Option<Entry> = None;
    for line in lines.filter(|line| !line.is_empty()) {
        if line
            .get(..7)
            .is_some_and(|prefix| prefix.eq_ignore_ascii_case("#EXT-X-"))
        {
            return Err(IrisError::invalid_input(
                "HLS manifest requires direct playback",
            ));
        }
        if let Some(info) = tag(line, "#EXTINF:") {
            pending = parse_extinf(info, &default_catchup, base);
        } else if let Some(entry) = pending.as_mut() {
            if let Some(value) = tag(line, "#EXTGRP:") {
                if entry.group.is_empty() {
                    entry.group = value.trim().into();
                }
            } else if let Some(option) = tag(line, "#EXTVLCOPT:") {
                add_header(&mut entry.headers, option);
            } else if !line.starts_with('#') {
                let mut entry = pending.take().unwrap();
                if entry.group.is_empty() {
                    entry.group = DEFAULT_M3U_GROUP.into();
                }
                if let Some(url) = uri(line, base, false) {
                    builder.add(entry, source, url);
                }
            }
        }
    }
    builder.finish(epg_urls)
}

fn add_header(headers: &mut BTreeMap<String, String>, option: &str) {
    if let Some((name, value)) = option.split_once('=') {
        let key = match name.trim().to_ascii_lowercase().as_str() {
            "http-user-agent" => "User-Agent",
            "http-referrer" | "http-referer" => "Referer",
            _ => return,
        };
        let value = value.trim();
        if !value.is_empty() && !value.chars().any(char::is_control) {
            headers.insert(key.into(), value.into());
        }
    }
}

fn uri(value: &str, base: Option<&Url>, http_only: bool) -> Option<String> {
    if value.is_empty() || value.chars().any(|c| c.is_control() || c.is_whitespace()) {
        return None;
    }
    let (url, absolute) = match Url::parse(value) {
        Ok(url) => (url, true),
        Err(url::ParseError::RelativeUrlWithoutBase) => (base?.join(value).ok()?, false),
        Err(_) => return None,
    };
    let scheme = url.scheme();
    if url.host().is_none()
        || !url.username().is_empty()
        || url.password().is_some()
        || !(matches!(scheme, "http" | "https")
            || !http_only && matches!(scheme, "rtsp" | "rtmp" | "udp" | "rtp"))
    {
        return None;
    }
    Some(if absolute { value.into() } else { url.into() })
}

pub fn parse_tvbox_txt(content: &str, source_id: &str) -> Result<ParsedPlaylist, IrisError> {
    parse_txt_at(
        content.trim().trim_start_matches('\u{feff}').trim_start(),
        source_id,
        None,
    )
}

fn parse_txt_at(
    content: &str,
    source: &str,
    base: Option<&Url>,
) -> Result<ParsedPlaylist, IrisError> {
    if content.starts_with(['<', '{', '[']) {
        return Err(IrisError::invalid_input("Unrecognized IPTV directory"));
    }
    let mut group = DEFAULT_GROUP.to_owned();
    let mut builder = PlaylistBuilder::default();
    for (name, value) in content.lines().filter_map(|line| line.split_once(',')) {
        let (name, value) = (name.trim(), value.trim());
        if name.is_empty() || name.starts_with('#') {
            continue;
        }
        if value.eq_ignore_ascii_case("#genre#") {
            group = name.into();
            continue;
        }
        if group.contains("更新时间") {
            continue;
        }
        for url in txt_urls(value, base) {
            builder.add(
                Entry {
                    group: group.clone(),
                    name: name.into(),
                    tvg_id: None,
                    logo: None,
                    metadata: ChannelMetadata::default(),
                    headers: BTreeMap::new(),
                },
                source,
                url,
            );
        }
    }
    builder.finish(Vec::new())
}

fn txt_urls<'a>(value: &'a str, base: Option<&'a Url>) -> impl Iterator<Item = String> + 'a {
    let separators = value.match_indices('#').filter_map(|(index, _)| {
        let after = &value[index + 1..];
        Url::parse(after.split('#').next()?).ok().map(|_| index)
    });
    separators.chain(std::iter::once(value.len()))
        .scan(0, move |start, end| {
            let candidate = &value[*start..end];
            *start = end + 1;
            Some(candidate)
        })
        .filter_map(move |candidate| uri(candidate.trim(), base, false))
}
