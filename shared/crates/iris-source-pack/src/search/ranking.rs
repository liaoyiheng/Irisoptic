use iris_model::{SearchOutcome, SiteSearchStatus};
use std::collections::HashSet;

use super::{SearchState, SiteSnapshot};

pub(super) fn site_bucket(site: &SiteSnapshot) -> u8 {
    if site.items.iter().any(|item| item.title_tier < 4) {
        return 0;
    }
    if !site.items.is_empty() {
        return 1;
    }
    match site.status {
        None => 2,
        Some(SiteSearchStatus::Empty | SiteSearchStatus::Ready) => 3,
        Some(SiteSearchStatus::Failed { .. } | SiteSearchStatus::TimedOut) => 4,
        Some(SiteSearchStatus::Cancelled) => 5,
    }
}

pub(super) fn summarize(state: &SearchState, cancelled: bool) -> SearchOutcome {
    if cancelled {
        return SearchOutcome::Cancelled;
    }
    let has_hits = state.sites.iter().any(|site| !site.view.items.is_empty());
    let failed = state
        .sites
        .iter()
        .filter(|site| {
            matches!(
                site.view.status,
                Some(
                    SiteSearchStatus::Failed { .. }
                        | SiteSearchStatus::TimedOut
                        | SiteSearchStatus::Cancelled
                )
            )
        })
        .count();
    match (has_hits, failed) {
        (true, 0) => SearchOutcome::Ready,
        (false, 0) => SearchOutcome::Empty,
        (false, count) if count == state.sites.len() => SearchOutcome::Failed,
        _ => SearchOutcome::Partial,
    }
}

pub fn title_tier(query: &str, title: &str) -> u8 {
    let query = normalize(query);
    let title = normalize(title);
    if query.is_empty() || title.is_empty() {
        return 4;
    }
    if title == query {
        return 0;
    }
    if title.starts_with(&query) {
        return 1;
    }
    let mut words = query.split_whitespace();
    let first = words.next().unwrap_or_default();
    let multiple = words.clone().next().is_some();
    if title.contains(&query)
        || (multiple && title.contains(first) && words.all(|word| title.contains(word)))
    {
        return 2;
    }
    let query_chars: HashSet<_> = query.chars().filter(|ch| !ch.is_whitespace()).collect();
    let title_chars: HashSet<_> = title.chars().collect();
    let hits = query_chars.intersection(&title_chars).count();
    if hits >= 2 && hits * 5 >= query_chars.len() * 3 {
        3
    } else {
        4
    }
}

fn normalize(raw: &str) -> String {
    let normalized: String = raw
        .chars()
        .map(|ch| match ch {
            '\u{ff01}'..='\u{ff5e}' => char::from_u32(ch as u32 - 0xfee0).unwrap_or(ch),
            _ => ch,
        })
        .flat_map(char::to_lowercase)
        .collect();
    let title = normalized.trim();
    let title = title
        .strip_suffix(')')
        .and_then(|value| value.rsplit_once('('))
        .filter(|(_, suffix)| suffix.len() == 4 && suffix.bytes().all(|byte| byte.is_ascii_digit()))
        .map_or(title, |(title, _)| title);
    title
        .split(|ch: char| !ch.is_alphanumeric())
        .filter(|word| !word.is_empty())
        .collect::<Vec<_>>()
        .join(" ")
}
