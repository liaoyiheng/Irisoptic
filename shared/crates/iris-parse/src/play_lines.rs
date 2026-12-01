use std::collections::HashMap;

use iris_model::{EpisodeItem, PlayLine};

/// Parses TVBox / MacCMS `vod_play_from` and `vod_play_url` strings into normalized `PlayLine`s.
///
/// - Groups are split by `$$$` and paired by position.
/// - Within each group, episodes are split by `#`.
/// - Episode name and token are split on the first `$`. When `$` is missing, the entire segment
///   becomes the token and the episode name falls back to its 1-based sequence number.
pub fn parse_play_lines(play_from: &str, play_url: &str) -> Vec<PlayLine> {
    if play_url.trim().is_empty() {
        return Vec::new();
    }

    let from_groups: Vec<&str> = if play_from.trim().is_empty() {
        Vec::new()
    } else {
        play_from.split("$$$").collect()
    };
    let url_groups: Vec<&str> = play_url.split("$$$").collect();

    let mut seen_keys: HashMap<String, usize> = HashMap::new();
    let mut lines = Vec::new();

    for (idx, raw_url_group) in url_groups.iter().enumerate() {
        let base_name = from_groups
            .get(idx)
            .map(|s| s.trim())
            .filter(|s| !s.is_empty())
            .map(ToOwned::to_owned)
            .unwrap_or_else(|| format!("线路{}", idx + 1));

        let count = seen_keys.entry(base_name.clone()).or_insert(0);
        *count += 1;
        let line_key = if *count == 1 {
            base_name.clone()
        } else {
            format!("{base_name}#{count}")
        };

        let mut episodes = Vec::new();
        for segment in raw_url_group.split('#') {
            let trimmed = segment.trim();
            if trimmed.is_empty() {
                continue;
            }
            let seq = episodes.len() + 1;
            let (ep_name, token) = match trimmed.split_once('$') {
                Some((left, right)) => {
                    let token = right.trim();
                    if token.is_empty() {
                        continue;
                    }
                    let name = left.trim();
                    let final_name = if name.is_empty() {
                        seq.to_string()
                    } else {
                        name.to_string()
                    };
                    (final_name, token.to_string())
                }
                None => (seq.to_string(), trimmed.to_string()),
            };

            episodes.push(EpisodeItem {
                key: format!("{line_key}#{seq}"),
                name: ep_name,
                token,
            });
        }

        if !episodes.is_empty() {
            lines.push(PlayLine {
                key: line_key,
                name: base_name,
                episodes,
            });
        }
    }

    lines
}

/// Normalizes an episode name for cross-line matching by stripping all whitespace and converting
/// full-width digits and ASCII letters to half-width lowercase.
pub fn normalize_episode_name(name: &str) -> String {
    let mut out = String::with_capacity(name.len());
    for ch in name.chars() {
        if ch.is_whitespace() {
            continue;
        }
        let normalized = match ch {
            '\u{FF10}'..='\u{FF19}' => char::from_u32(ch as u32 - 0xFF10 + '0' as u32).unwrap_or(ch),
            '\u{FF21}'..='\u{FF3A}' => char::from_u32(ch as u32 - 0xFF21 + 'a' as u32).unwrap_or(ch),
            '\u{FF41}'..='\u{FF5A}' => char::from_u32(ch as u32 - 0xFF41 + 'a' as u32).unwrap_or(ch),
            'A'..='Z' => ch.to_ascii_lowercase(),
            other => other,
        };
        out.push(normalized);
    }
    out
}

/// Finds an episode in `target_line` whose normalized name matches `current_episode_name`.
/// Returns `None` if no match exists (never aligns blindly by index).
pub fn match_episode_across_lines<'a>(
    target_line: &'a PlayLine,
    current_episode_name: &str,
) -> Option<&'a EpisodeItem> {
    let target_norm = normalize_episode_name(current_episode_name);
    if target_norm.is_empty() {
        return None;
    }
    target_line
        .episodes
        .iter()
        .find(|ep| normalize_episode_name(&ep.name) == target_norm)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_play_lines_and_matches_by_name_not_index() {
        let lines = parse_play_lines(
            "A$$$B",
            "第1集$a01#第2集$a02$$$第2集$b02#第3集$b03",
        );

        assert_eq!(lines.len(), 2);
        assert_eq!(lines[0].key, "A");
        assert_eq!(lines[0].episodes.len(), 2);
        assert_eq!(lines[1].key, "B");
        assert_eq!(lines[1].episodes.len(), 2);

        // Switching from A's "第2集" (index 1) to B must match "第2集" -> b02 (index 0), not b03!
        let matched = match_episode_across_lines(&lines[1], " 第２集 ").expect("match ep 2");
        assert_eq!(matched.token, "b02");

        // Switching from A's "第1集" to B must return None (B has no 第1集).
        assert!(match_episode_across_lines(&lines[1], "第1集").is_none());
    }

    #[test]
    fn handles_missing_dollar_and_preserves_extra_dollars_in_token() {
        let lines = parse_play_lines(
            "Line1",
            "https://cdn.example.invalid/v1.m3u8#正片$https://cdn.example.invalid/play?a=1$2",
        );

        assert_eq!(lines.len(), 1);
        assert_eq!(lines[0].episodes.len(), 2);
        assert_eq!(lines[0].episodes[0].name, "1");
        assert_eq!(
            lines[0].episodes[0].token,
            "https://cdn.example.invalid/v1.m3u8"
        );
        assert_eq!(lines[0].episodes[1].name, "正片");
        assert_eq!(
            lines[0].episodes[1].token,
            "https://cdn.example.invalid/play?a=1$2"
        );
    }
}
