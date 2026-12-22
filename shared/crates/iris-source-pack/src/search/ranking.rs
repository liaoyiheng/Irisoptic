use iris_model::{SearchOutcome, SiteSearchStatus};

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
    let query: Vec<_> = query.chars().filter(|ch| !ch.is_whitespace()).collect();
    if query.len() < 3 {
        return 4;
    }
    // Require ordered matches in a compact span. Long titles containing all
    // the right characters far apart are still unrelated.
    let mut matched = 0;
    let mut start = 0;
    for (index, ch) in title.chars().filter(|ch| !ch.is_whitespace()).enumerate() {
        if ch == query[0] && (matched == 0 || index - start > matched) {
            start = index;
            matched = 0;
        }
        if ch != query[matched] {
            continue;
        }
        matched += 1;
        if matched * 5 >= query.len() * 4 && matched * 4 >= (index - start + 1) * 3 {
            return 3;
        }
        if matched == query.len() {
            matched = 0;
        }
    }
    4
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
