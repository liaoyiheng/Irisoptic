use std::collections::VecDeque;

use futures_util::{Stream, StreamExt};
use iris_model::{
    CancellationToken, ErrorCode, IrisError, LiveDanmakuItem, LivePlatform, LiveRoomKey,
};
use parking_lot::Mutex;
use quick_xml::{Reader, events::Event};

pub(crate) const QUEUE_LIMIT: usize = 128;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum DanmakuMode {
    Scrolling,
    Bottom,
    Top,
}

#[derive(Debug, Clone, PartialEq)]
pub struct TimedDanmaku {
    pub at_ms: u64,
    pub mode: DanmakuMode,
    pub item: LiveDanmakuItem,
}

pub fn parse_danmaku_xml(xml: &str) -> Result<Vec<TimedDanmaku>, IrisError> {
    let mut reader = Reader::from_str(xml);
    let mut items = Vec::new();
    loop {
        match reader.read_event().map_err(xml_error)? {
            Event::Start(node) if node.name().as_ref() == b"d" => {
                let attributes = node
                    .try_get_attribute("p")
                    .map_err(xml_error)?
                    .and_then(|attribute| attribute.unescape_value().ok());
                let body = read_item_text(&mut reader)?;
                if let Some(item) = attributes
                    .as_deref()
                    .and_then(|value| parse_item(value, body))
                {
                    items.push(item);
                }
            }
            Event::Eof => break,
            _ => (),
        }
    }
    items.sort_by_key(|item| item.at_ms);
    Ok(items)
}

fn read_item_text(reader: &mut Reader<&[u8]>) -> Result<String, IrisError> {
    let mut value = String::new();
    loop {
        match reader.read_event().map_err(xml_error)? {
            Event::Text(text) => value.push_str(&text.unescape().map_err(xml_error)?),
            Event::CData(text) => value.push_str(std::str::from_utf8(&text).map_err(xml_error)?),
            Event::Start(node) => {
                reader.read_to_end(node.name()).map_err(xml_error)?;
            }
            Event::End(node) if node.name().as_ref() == b"d" => return Ok(value),
            Event::Eof => return Err(xml_error("missing danmaku end tag")),
            _ => (),
        }
    }
}

fn xml_error(error: impl std::fmt::Display) -> IrisError {
    IrisError::new(ErrorCode::Protocol, format!("Invalid danmaku XML: {error}"))
}

fn parse_item(attributes: &str, body: String) -> Option<TimedDanmaku> {
    let text = body.trim();
    if text.is_empty() {
        return None;
    }
    let mut fields = attributes.split(',');
    let ms = fields.next()?.parse::<f64>().ok()? * 1000.0;
    if !ms.is_finite() || ms < 0.0 || ms >= u64::MAX as f64 {
        return None;
    }
    let mode = match fields.next()? {
        "1" => DanmakuMode::Scrolling,
        "4" => DanmakuMode::Bottom,
        "5" => DanmakuMode::Top,
        _ => return None,
    };
    let color_rgb = fields
        .nth(1)?
        .parse::<u32>()
        .ok()
        .filter(|color| *color <= 0xff_ffff);
    let received_at_ms = fields.next()?.parse::<i64>().ok()?.checked_mul(1000)?;
    let sender = fields
        .nth(1)
        .filter(|sender| !sender.is_empty())
        .map(str::to_owned);
    Some(TimedDanmaku {
        at_ms: ms.round() as u64,
        mode,
        item: LiveDanmakuItem {
            text: text.into(),
            sender,
            color_rgb,
            received_at_ms,
            super_chat: None,
        },
    })
}

#[derive(Clone)]
pub struct DanmakuSession {
    pub room: LiveRoomKey,
    pub room_generation: u64,
    pub cancel: CancellationToken,
}

#[derive(Default)]
struct State {
    generation: u64,
    active: Option<DanmakuSession>,
    blocked: Vec<String>,
    pending: VecDeque<LiveDanmakuItem>,
}

#[derive(Default)]
pub struct LiveDanmakuManager {
    state: Mutex<State>,
}

impl LiveDanmakuManager {
    pub fn enter_room(&self, room: LiveRoomKey) -> DanmakuSession {
        let mut state = self.state.lock();
        state.stop();
        let session = DanmakuSession {
            room,
            room_generation: state.generation,
            cancel: CancellationToken::new(),
        };
        state.active = Some(session.clone());
        session
    }

    pub fn leave_room(&self) {
        self.state.lock().stop();
    }

    pub(crate) fn leave_platform(&self, platform: LivePlatform) {
        let mut state = self.state.lock();
        if state
            .active
            .as_ref()
            .is_some_and(|session| session.room.platform == platform)
        {
            state.stop();
        }
    }

    pub fn set_blocked_words(&self, words: impl IntoIterator<Item = String>) {
        let mut state = self.state.lock();
        state.blocked = words
            .into_iter()
            .map(|word| word.trim().to_lowercase())
            .filter(|word| !word.is_empty())
            .collect();
        let State {
            pending, blocked, ..
        } = &mut *state;
        pending.retain(|item| !is_blocked(blocked, &item.text));
    }

    pub fn accept(&self, session: &DanmakuSession, item: LiveDanmakuItem) -> bool {
        let mut state = self.state.lock();
        if !state.is_current(session)
            || item.text.trim().is_empty()
            || is_blocked(&state.blocked, &item.text)
        {
            return false;
        }
        if state.pending.len() == QUEUE_LIMIT {
            state.pending.pop_front();
        }
        state.pending.push_back(item);
        true
    }

    pub fn drain(&self, session: &DanmakuSession) -> Vec<LiveDanmakuItem> {
        let mut state = self.state.lock();
        if !state.is_current(session) {
            return Vec::new();
        }
        state.pending.drain(..).collect()
    }

    pub async fn run_stream<S>(&self, session: &DanmakuSession, stream: S) -> Result<(), IrisError>
    where
        S: Stream<Item = Result<LiveDanmakuItem, IrisError>>,
    {
        futures_util::pin_mut!(stream);
        loop {
            tokio::select! {
                biased;
                _ = session.cancel.cancelled() => return Ok(()),
                item = stream.next() => match item {
                    Some(Ok(item)) => { self.accept(session, item); }
                    Some(Err(error)) if self.state.lock().is_current(session) => return Err(error),
                    Some(Err(_)) | None => return Ok(()),
                }
            }
        }
    }
}

impl State {
    fn stop(&mut self) {
        self.generation += 1;
        if let Some(session) = self.active.take() {
            session.cancel.cancel();
        }
        self.pending.clear();
    }

    fn is_current(&self, session: &DanmakuSession) -> bool {
        self.active.as_ref().is_some_and(|current| {
            current.room_generation == session.room_generation
                && current.room == session.room
                && !current.cancel.is_cancelled()
                && !session.cancel.is_cancelled()
        })
    }
}

fn is_blocked(words: &[String], text: &str) -> bool {
    !words.is_empty() && {
        let text = text.trim().to_lowercase();
        words.iter().any(|word| text.contains(word))
    }
}
