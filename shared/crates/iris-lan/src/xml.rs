use quick_xml::{Reader, events::Event};

#[derive(Default)]
pub(crate) struct Element {
    pub name: String,
    pub text: String,
    pub children: Vec<Element>,
}

impl Element {
    pub fn child(&self, name: &str) -> Option<&Self> {
        self.children.iter().find(|child| child.name == name)
    }

    pub fn value(&self, name: &str) -> Option<&str> {
        self.child(name).map(|child| child.text.trim())
    }
}

pub(crate) fn parse(xml: &str) -> Option<Element> {
    let mut reader = Reader::from_str(xml);
    let mut stack = vec![Element::default()];
    loop {
        match reader.read_event().ok()? {
            Event::Start(event) => {
                if stack.len() >= 32 {
                    return None;
                }
                stack.push(Element {
                    name: std::str::from_utf8(event.local_name().as_ref())
                        .ok()?
                        .into(),
                    ..Element::default()
                });
            }
            Event::End(_) => {
                let element = stack.pop()?;
                stack.last_mut()?.children.push(element);
            }
            Event::Empty(event) => stack.last_mut()?.children.push(Element {
                name: std::str::from_utf8(event.local_name().as_ref())
                    .ok()?
                    .into(),
                ..Element::default()
            }),
            Event::Text(text) => stack.last_mut()?.text.push_str(&text.unescape().ok()?),
            Event::CData(text) => stack
                .last_mut()?
                .text
                .push_str(std::str::from_utf8(text.as_ref()).ok()?),
            Event::DocType(_) => return None,
            Event::Eof => break,
            _ => {}
        }
    }
    let mut document = stack.pop()?;
    if !stack.is_empty() || document.children.len() != 1 || !document.text.trim().is_empty() {
        return None;
    }
    document.children.pop()
}

pub(crate) fn fields_xml(fields: &[(&str, &str)]) -> String {
    fields
        .iter()
        .map(|(key, value)| format!("<{key}>{}</{key}>", quick_xml::escape::escape(*value)))
        .collect()
}

pub(crate) fn envelope(content: &str) -> String {
    format!(
        r#"<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body>{content}</s:Body></s:Envelope>"#
    )
}

pub(crate) fn rel_time(position_ms: u64) -> String {
    let seconds = position_ms / 1000;
    format!(
        "{:02}:{:02}:{:02}",
        seconds / 3600,
        seconds / 60 % 60,
        seconds % 60
    )
}

pub(crate) fn parse_rel_time(time: &str) -> Option<u64> {
    let (hours, rest) = time.split_once(':')?;
    let (minutes, seconds) = rest.split_once(':')?;
    let (seconds, millis) = match seconds.split_once('.') {
        Some((seconds, fraction)) if (1..=3).contains(&fraction.len()) => (
            seconds,
            fraction.parse::<u64>().ok()? * 10u64.pow(3 - fraction.len() as u32),
        ),
        Some(_) => return None,
        None => (seconds, 0),
    };
    let hours: u64 = hours.parse().ok()?;
    let minutes: u64 = minutes.parse().ok()?;
    let seconds: u64 = seconds.parse().ok()?;
    if minutes > 59 || seconds > 59 {
        return None;
    }
    hours
        .checked_mul(3600)?
        .checked_add(minutes * 60 + seconds)?
        .checked_mul(1000)?
        .checked_add(millis)
}
