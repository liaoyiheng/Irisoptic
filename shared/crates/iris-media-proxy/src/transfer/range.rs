use std::fmt;

use axum::{
    body::Body,
    http::{Response, StatusCode, header},
};

#[derive(Clone, Copy)]
pub(super) enum RequestedRange {
    From { start: u64, end: Option<u64> },
    Suffix(u64),
}

impl RequestedRange {
    pub(super) fn parse(range: &str) -> Option<Self> {
        let (start, end) = range.strip_prefix("bytes=")?.split_once('-')?;
        if start.is_empty() {
            return Some(Self::Suffix(number(end)?));
        }
        Some(Self::From {
            start: number(start)?,
            end: if end.is_empty() {
                None
            } else {
                Some(number(end)?)
            },
        })
    }

    pub(super) fn resolve(self, total: u64) -> Option<ContentRange> {
        let last = total.checked_sub(1)?;
        let (start, end) = match self {
            Self::From { start, end } => (start, end.unwrap_or(last).min(last)),
            Self::Suffix(count) if count > 0 => (total.saturating_sub(count), last),
            _ => return None,
        };
        (start <= end).then_some(ContentRange { start, end, total })
    }
}

fn number(value: &str) -> Option<u64> {
    if !value.bytes().all(|byte| byte.is_ascii_digit()) {
        return None;
    }
    value.parse().ok()
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(super) struct ContentRange {
    pub start: u64,
    pub end: u64,
    pub total: u64,
}

impl ContentRange {
    pub(super) fn len(self) -> u64 {
        self.end - self.start + 1
    }

    pub(super) fn parse(value: &str) -> Option<Self> {
        let (bounds, total) = value.strip_prefix("bytes ")?.split_once('/')?;
        let (start, end) = bounds.split_once('-')?;
        let (start, end, total) = (number(start)?, number(end)?, number(total)?);
        (start <= end && end < total).then_some(Self { start, end, total })
    }
}

impl fmt::Display for ContentRange {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "bytes {}-{}/{}", self.start, self.end, self.total)
    }
}

pub(super) fn range_not_satisfiable(total: Option<u64>) -> Response<Body> {
    let mut response = Response::builder().status(StatusCode::RANGE_NOT_SATISFIABLE);
    if let Some(total) = total {
        response = response.header(header::CONTENT_RANGE, format!("bytes */{total}"));
    }
    response.body(Body::empty()).expect("valid range response")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn resolves_http_byte_ranges() {
        let resolve = |request| RequestedRange::parse(request).and_then(|range| range.resolve(10));
        assert_eq!(resolve("bytes=-3"), ContentRange::parse("bytes 7-9/10"));
        assert_eq!(resolve("bytes=9-"), ContentRange::parse("bytes 9-9/10"));
        assert_eq!(resolve("bytes=9-20"), ContentRange::parse("bytes 9-9/10"));
        for invalid in [
            "bytes=-0",
            "bytes=10-",
            "bytes=2-1",
            "bytes=1-2,3-4",
            "bytes=+1-",
        ] {
            assert!(resolve(invalid).is_none());
        }
    }
}
