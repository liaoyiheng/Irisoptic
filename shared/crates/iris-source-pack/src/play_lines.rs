use iris_model::{EpisodeItem, PlayLine};
use sha2::{Digest, Sha256};
use std::collections::{HashMap, HashSet};

/// Episode keys follow the token and original source flag through reordering.
pub fn parse_play_lines(play_from: &str, play_url: &str) -> Vec<PlayLine> {
    if play_url.trim().is_empty() {
        return Vec::new();
    }
    let from_groups: Vec<_> = if play_from.is_empty() {
        Vec::new()
    } else {
        play_from.split("$$$").collect()
    };
    let original_flags: HashSet<_> = from_groups.iter().copied().collect();
    let mut lines = Vec::<PlayLine>::new();
    let mut line_indexes = HashMap::new();
    let mut seen = HashSet::new();
    for (index, group) in play_url.split("$$$").enumerate() {
        let flag = from_groups.get(index).copied().unwrap_or("");
        let name = flag.trim();
        let key = if name.is_empty() && line_indexes.contains_key(flag) {
            let mut key = format!("线路{}", index + 1);
            while original_flags.contains(key.as_str()) || line_indexes.contains_key(key.as_str()) {
                key.push('$');
            }
            key
        } else {
            flag.to_owned()
        };
        for (episode_index, entry) in group.split('#').enumerate() {
            let (title, token) = entry.split_once('$').unwrap_or_else(|| ("", entry.trim()));
            if token.trim().is_empty() {
                continue;
            }
            let line_index = *line_indexes.entry(key.clone()).or_insert_with(|| {
                let line_index = lines.len();
                lines.push(PlayLine {
                    key: key.clone(),
                    name: if name.is_empty() {
                        format!("线路{}", index + 1)
                    } else {
                        name.into()
                    },
                    episodes: Vec::new(),
                    pan_auth: None,
                });
                line_index
            });
            if !seen.insert((line_index, token)) {
                continue;
            }
            let title = title.trim();
            lines[line_index].episodes.push(EpisodeItem {
                key: episode_key(flag, token),
                name: if title.is_empty() {
                    (episode_index + 1).to_string()
                } else {
                    title.into()
                },
                token: token.into(),
                season_number: None,
                episode_number: None,
            });
        }
    }
    lines
}

fn episode_key(flag: &str, token: &str) -> String {
    let mut hash = Sha256::new();
    hash.update((flag.len() as u64).to_be_bytes());
    hash.update(flag.as_bytes());
    hash.update(token.as_bytes());
    hex::encode(hash.finalize())
}

#[cfg(test)]
mod tests {
    use super::parse_play_lines;

    #[test]
    fn unnamed_line_keeps_empty_play_flag() {
        let lines = parse_play_lines("", "第1集$first# $opaque$tail#跳过$");
        assert_eq!(lines.len(), 1);
        assert_eq!(lines[0].key, "");
        assert_eq!(lines[0].name, "线路1");
        assert_eq!(lines[0].episodes.len(), 2);
        assert_eq!(lines[0].episodes[1].name, "2");
        assert_eq!(lines[0].episodes[1].token, "opaque$tail");
        assert!(parse_play_lines("线路", " \t").is_empty());
    }

    #[test]
    fn walks_all_groups_and_distinguishes_unnamed_lines() {
        let lines = parse_play_lines("$$$ 主线 $$$$$$线路3", "a$a$$$b$b$$$c$c$$$d$d$$$e$e");
        let keys: Vec<_> = lines.iter().map(|line| line.key.as_str()).collect();
        assert_eq!(keys, ["", " 主线 ", "线路3$", "线路3", "线路5"]);
        assert_eq!(lines[2].name, "线路3");
        assert_eq!(lines[4].name, "线路5");
    }

    #[test]
    fn accepts_a_bare_url_as_an_episode() {
        let lines = parse_play_lines("", "  https://example.com/a?b=1  ");
        assert_eq!(lines[0].episodes[0].name, "1");
        assert_eq!(lines[0].episodes[0].token, "https://example.com/a?b=1");
    }

    #[test]
    fn merges_named_groups_and_preserves_keys_through_reordering() {
        let lines = parse_play_lines("主线$$$备用$$$主线", "一$a#二$b$$$一$c$$$重复$b#三$d");
        let reordered = parse_play_lines("备用$$$主线", "一$c$$$二$b#三$d#一$a");
        assert_eq!(lines.len(), 2);
        assert_eq!(lines[0].episodes.len(), 3);
        assert_eq!(reordered[1].episodes[0].key, lines[0].episodes[1].key);
        assert_eq!(reordered[1].episodes[1].key, lines[0].episodes[2].key);
    }
}
