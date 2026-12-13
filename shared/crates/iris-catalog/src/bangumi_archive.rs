use std::collections::{BTreeMap, BTreeSet};
use std::io::BufRead;

use iris_model::{CatalogKey, CatalogKind, CatalogProvider, ErrorCode, IrisError};
use serde::Deserialize;
use serde_json::Value;

use crate::{
    http,
    title_index::{IndexedTitle, TitleChanges},
};

pub type ArchiveTitles = BTreeMap<CatalogKey, IndexedTitle>;

#[derive(Deserialize)]
struct ArchiveSubject {
    id: u64,
    #[serde(rename = "type")]
    subject_type: u8,
    nsfw: Option<bool>,
    name: Option<String>,
    name_cn: Option<String>,
    date: Option<String>,
    infobox: Option<Value>,
}

/// Streams the JSON Lines input and retains only the public animated title projection.
pub fn read_titles(reader: impl BufRead) -> Result<ArchiveTitles, IrisError> {
    let mut titles = BTreeMap::new();
    for (index, line) in reader.lines().enumerate() {
        let line = line.map_err(|error| {
            IrisError::new(
                ErrorCode::Storage,
                format!("Cannot read archive line {}: {error}", index + 1),
            )
        })?;
        let line = line.trim();
        if line.is_empty() {
            continue;
        }
        let raw: ArchiveSubject = serde_json::from_str(line).map_err(|_| invalid_line(index))?;
        if raw.subject_type != 2 || raw.nsfw != Some(false) {
            continue;
        }
        let key = CatalogKey::new(
            CatalogProvider::Bangumi,
            CatalogKind::Subject,
            raw.id.to_string(),
        )
        .map_err(|_| invalid_line(index))?;
        let title = IndexedTitle {
            key: key.clone(),
            title_cn: nonempty(raw.name_cn),
            original_title: nonempty(raw.name),
            year: raw.date.as_deref().and_then(http::year),
            aliases: raw.infobox.as_ref().map_or_else(Vec::new, aliases),
        };
        if title.title_cn.is_none() && title.original_title.is_none() {
            return Err(invalid_line(index));
        }
        if titles.insert(key, title).is_some() {
            return Err(invalid_line(index));
        }
    }
    Ok(titles)
}

pub fn diff(previous: &ArchiveTitles, current: &ArchiveTitles) -> TitleChanges {
    TitleChanges {
        upsert: current
            .iter()
            .filter(|(key, value)| previous.get(*key) != Some(*value))
            .map(|(_, item)| item.clone())
            .collect(),
        delete: previous
            .keys()
            .filter(|key| !current.contains_key(*key))
            .cloned()
            .collect(),
    }
}

fn invalid_line(index: usize) -> IrisError {
    IrisError::new(
        ErrorCode::Protocol,
        format!("Invalid Bangumi archive line {}", index + 1),
    )
}

fn nonempty(value: Option<String>) -> Option<String> {
    value.filter(|value| !value.trim().is_empty())
}

fn alias_key(key: &str) -> bool {
    matches!(
        key.trim(),
        "别名"
            | "別名"
            | "英文名"
            | "英文名称"
            | "英文名稱"
            | "简体中文名"
            | "繁體中文名"
            | "罗马字"
            | "羅馬字"
            | "罗马音"
            | "羅馬音"
            | "日文名"
            | "假名"
    )
}

fn aliases(infobox: &Value) -> Vec<String> {
    let mut aliases = BTreeSet::new();
    if let Some(wiki) = infobox.as_str() {
        let mut block = false;
        for line in wiki.lines().map(str::trim) {
            if let Some((key, value)) = line.strip_prefix('|').and_then(|line| line.split_once('='))
            {
                let value = value.trim();
                block = alias_key(key) && value.starts_with('{');
                if alias_key(key) && !block {
                    insert_alias(&mut aliases, value);
                }
            } else if block {
                if line.starts_with('}') {
                    block = false;
                    continue;
                }
                if let Some(value) = line.strip_prefix('[').and_then(|row| row.strip_suffix(']')) {
                    insert_alias(&mut aliases, wiki_value(value));
                }
            }
        }
    }
    if let Some(fields) = infobox.as_array() {
        for field in fields.iter().filter(|field| {
            field
                .get("key")
                .and_then(Value::as_str)
                .is_some_and(alias_key)
        }) {
            if let Some(value) = field.get("value").and_then(Value::as_str) {
                insert_alias(&mut aliases, value);
            }
            if let Some(values) = field.get("value").and_then(Value::as_array) {
                for value in values.iter().filter_map(|value| {
                    value
                        .as_str()
                        .or_else(|| value.get("v").and_then(Value::as_str))
                }) {
                    insert_alias(&mut aliases, value);
                }
            }
        }
    }
    aliases.into_iter().collect()
}

fn wiki_value(row: &str) -> &str {
    let mut escaped = false;
    for (index, ch) in row.char_indices() {
        match (escaped, ch) {
            (false, '|') => return &row[index + 1..],
            (false, '\\') => escaped = true,
            _ => escaped = false,
        }
    }
    row
}

fn insert_alias(aliases: &mut BTreeSet<String>, value: &str) {
    let value = value.trim();
    if !value.is_empty() {
        aliases.insert(
            value
                .replace("\\|", "|")
                .replace("\\[", "[")
                .replace("\\]", "]"),
        );
    }
}
