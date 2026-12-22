use super::{IptvService, SavedChannel, unknown_source};
use iris_model::{IptvChannel, IptvChannelKey, IptvChannelLine, IptvLastChannelRecord, IrisError};

#[derive(Clone)]
pub struct PlaybackAttempt {
    pub request_id: u64,
    pub key: IptvChannelKey,
    pub line: IptvChannelLine,
    snapshot_revision: u64,
    tvg_id: Option<String>,
    name: String,
}

pub enum RestoreChannel {
    NoRecord,
    NeedsSelection,
    Found {
        key: IptvChannelKey,
        line_id: String,
    },
}

impl IptvService {
    pub fn begin_playback(
        &self,
        key: &IptvChannelKey,
        line_id: Option<&str>,
    ) -> Result<PlaybackAttempt, IrisError> {
        self.ensure_snapshot_loaded(&key.source_id)?;
        let mut state = self.state.lock();
        let saved = state
            .sources
            .get(&key.source_id)
            .ok_or_else(unknown_source)?;
        let channel = saved
            .snapshot
            .channels
            .iter()
            .find(|channel| &channel.key == key)
            .ok_or_else(|| IrisError::invalid_input("Unknown IPTV channel"))?;
        let line = choose_line(channel, line_id)
            .ok_or_else(|| IrisError::invalid_input("Unknown IPTV line"))?
            .clone();
        let attempt = PlaybackAttempt {
            request_id: state.seq + 1,
            key: key.clone(),
            line,
            snapshot_revision: saved.snapshot.revision,
            tvg_id: channel.epg_channel_id.clone(),
            name: channel.name.clone(),
        };
        state.seq = attempt.request_id;
        state.active = Some(attempt.clone());
        Ok(attempt)
    }

    pub fn fail_playback(&self, request_id: u64) {
        let mut state = self.state.lock();
        if state
            .active
            .as_ref()
            .is_some_and(|attempt| attempt.request_id == request_id)
        {
            state.active = None;
        }
    }

    pub fn confirm_first_frame(&self, request_id: u64) -> Result<bool, IrisError> {
        let mut state = self.state.lock();
        let Some(attempt) = state
            .active
            .as_ref()
            .filter(|attempt| attempt.request_id == request_id)
        else {
            return Ok(false);
        };
        if state.confirmed_request == Some(request_id) {
            return Ok(false);
        }
        let saved = SavedChannel {
            record: IptvLastChannelRecord {
                key: attempt.key.clone(),
                line_id: attempt.line.line_id.clone(),
                snapshot_revision: attempt.snapshot_revision,
                confirmed_at_ms: self.clock.now_ms(),
            },
            tvg_id: attempt.tvg_id.clone(),
            name: attempt.name.clone(),
        };
        self.persistence.save_last_channel(&saved)?;
        state.last = Some(saved);
        state.confirmed_request = Some(request_id);
        Ok(true)
    }

    pub fn restore_channel(&self) -> RestoreChannel {
        let Some(last) = self.state.lock().last.clone() else {
            return RestoreChannel::NoRecord;
        };
        if self.ensure_snapshot_loaded(&last.record.key.source_id).is_err() {
            return RestoreChannel::NeedsSelection;
        }
        let state = self.state.lock();
        let Some(source) = state.sources.get(&last.record.key.source_id) else {
            return RestoreChannel::NeedsSelection;
        };
        let channels = &source.snapshot.channels;
        if let Some(id) = &last.tvg_id {
            if let Some(channel) = unique(
                channels
                    .iter()
                    .filter(|channel| channel.epg_channel_id.as_ref() == Some(id)),
            ) {
                return restore(channel, &last.record.line_id);
            }
        }
        unique(channels.iter().filter(|channel| {
            channel.key.group_name == last.record.key.group_name
                && channel.name == last.name
                && channel
                    .lines
                    .iter()
                    .any(|line| line.line_id == last.record.line_id)
        }))
        .map_or(RestoreChannel::NeedsSelection, |channel| {
            restore(channel, &last.record.line_id)
        })
    }

    pub fn adjacent_channel(&self, key: &IptvChannelKey, forward: bool) -> Option<IptvChannelKey> {
        self.ensure_snapshot_loaded(&key.source_id).ok()?;
        let state = self.state.lock();
        let channels = &state.sources.get(&key.source_id)?.snapshot.channels;
        let index = channels.iter().position(|channel| &channel.key == key)?;
        let step = if forward { 1 } else { channels.len() - 1 };
        Some(channels[(index + step) % channels.len()].key.clone())
    }

    pub fn channels_by_number(&self, source_id: &str, number: &str) -> Vec<IptvChannelKey> {
        if number.is_empty()
            || !number
                .bytes()
                .all(|byte| byte.is_ascii_digit() || byte == b'.' || byte == b'-')
        {
            return Vec::new();
        }
        if self.ensure_snapshot_loaded(source_id).is_err() {
            return Vec::new();
        }
        let state = self.state.lock();
        let Some(saved) = state.sources.get(source_id) else {
            return Vec::new();
        };
        let numeric = number.parse::<u32>().ok();
        saved
            .snapshot
            .channels
            .iter()
            .filter(|channel| {
                let legacy = saved
                    .metadata
                    .get(&channel.key.channel_id)
                    .and_then(|metadata| metadata.number.as_deref());
                legacy == Some(number)
                    || numeric.is_some_and(|requested| {
                        channel.number.or_else(|| legacy?.parse().ok()) == Some(requested)
                    })
            })
            .map(|channel| channel.key.clone())
            .collect()
    }

    pub fn next_line(&self, key: &IptvChannelKey, line_id: &str) -> Option<IptvChannelLine> {
        self.ensure_snapshot_loaded(&key.source_id).ok()?;
        let state = self.state.lock();
        let channel = state
            .sources
            .get(&key.source_id)?
            .snapshot
            .channels
            .iter()
            .find(|channel| &channel.key == key)?;
        let current = channel
            .lines
            .iter()
            .position(|line| line.line_id == line_id)?;
        (channel.lines.len() > 1)
            .then(|| channel.lines[(current + 1) % channel.lines.len()].clone())
    }
}

fn choose_line<'a>(channel: &'a IptvChannel, line: Option<&str>) -> Option<&'a IptvChannelLine> {
    match line {
        Some(id) => channel.lines.iter().find(|line| line.line_id == id),
        None => channel.lines.first(),
    }
}

fn restore(channel: &IptvChannel, line_id: &str) -> RestoreChannel {
    choose_line(channel, Some(line_id))
        .or_else(|| choose_line(channel, None))
        .map_or(RestoreChannel::NeedsSelection, |line| {
            RestoreChannel::Found {
                key: channel.key.clone(),
                line_id: line.line_id.clone(),
            }
        })
}

fn unique<T>(mut iter: impl Iterator<Item = T>) -> Option<T> {
    let item = iter.next()?;
    iter.next().is_none().then_some(item)
}
