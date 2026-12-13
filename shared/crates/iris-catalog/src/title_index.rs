use std::collections::{BTreeMap, HashSet};
use std::path::Path;

use iris_model::{CatalogKey, CatalogKind, CatalogProvider, ErrorCode, IrisError, TitleSuggestion};
use parking_lot::Mutex;
use rusqlite::{Connection, OptionalExtension, Transaction, TransactionBehavior, params};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};

use crate::{normalize::normalize, pinyin};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum SearchMode {
    Tmdb,
    Bangumi,
    Sources,
}

impl SearchMode {
    fn providers(self) -> &'static [CatalogProvider] {
        match self {
            Self::Tmdb => &[CatalogProvider::Tmdb],
            Self::Bangumi => &[CatalogProvider::Bangumi],
            Self::Sources => &[CatalogProvider::Bangumi, CatalogProvider::Tmdb],
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct IndexedTitle {
    pub key: CatalogKey,
    pub title_cn: Option<String>,
    pub original_title: Option<String>,
    pub year: Option<u16>,
    pub aliases: Vec<String>,
}

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct TitleChanges {
    pub upsert: Vec<IndexedTitle>,
    pub delete: Vec<CatalogKey>,
}

pub const SCHEMA_VERSION: u32 = 1;
pub const NORMALIZER_VERSION: u32 = 1;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TitleSnapshot {
    pub schema_version: u32,
    pub normalizer_version: u32,
    pub provider: CatalogProvider,
    pub from: Option<String>,
    pub to: String,
    pub changes: TitleChanges,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TitleSuggestions {
    pub raw_query: String,
    pub items: Vec<TitleSuggestion>,
}

pub struct TitleIndex {
    connection: Mutex<Connection>,
}

const SCHEMA: &str = "
    PRAGMA foreign_keys = ON;
    CREATE TABLE IF NOT EXISTS title_works (
        provider TEXT NOT NULL, kind TEXT NOT NULL, provider_id TEXT NOT NULL,
        title_cn TEXT, original_title TEXT, year INTEGER,
        PRIMARY KEY(provider, kind, provider_id)
    ) WITHOUT ROWID;
    CREATE TABLE IF NOT EXISTS title_terms (
        provider TEXT NOT NULL, kind TEXT NOT NULL, provider_id TEXT NOT NULL,
        form TEXT NOT NULL, normalized TEXT COLLATE BINARY NOT NULL, original TEXT NOT NULL,
        PRIMARY KEY(provider, kind, provider_id, form, normalized),
        FOREIGN KEY(provider, kind, provider_id) REFERENCES title_works ON DELETE CASCADE
    ) WITHOUT ROWID;
    CREATE INDEX IF NOT EXISTS title_terms_prefix ON title_terms(provider, form, normalized COLLATE BINARY, kind, provider_id);
    CREATE TABLE IF NOT EXISTS title_versions (
        provider TEXT PRIMARY KEY, source_version TEXT NOT NULL
    ) WITHOUT ROWID;";

impl TitleIndex {
    pub fn open(path: impl AsRef<Path>) -> Result<Self, IrisError> {
        Self::new(Connection::open(path).map_err(storage)?)
    }

    pub fn in_memory() -> Result<Self, IrisError> {
        Self::new(Connection::open_in_memory().map_err(storage)?)
    }

    fn new(connection: Connection) -> Result<Self, IrisError> {
        connection.execute_batch(SCHEMA).map_err(storage)?;
        Ok(Self {
            connection: Mutex::new(connection),
        })
    }

    pub fn version(&self, provider: CatalogProvider) -> Result<Option<String>, IrisError> {
        read_version(&self.connection.lock(), provider)
    }

    pub fn apply_changes(
        &self,
        provider: CatalogProvider,
        changes: &TitleChanges,
    ) -> Result<(), IrisError> {
        validate_changes(provider, changes)?;
        let mut connection = self.connection.lock();
        let tx = connection
            .transaction_with_behavior(TransactionBehavior::Immediate)
            .map_err(storage)?;
        update(&tx, changes)?;
        if !changes.upsert.is_empty() || !changes.delete.is_empty() {
            tx.execute(
                "DELETE FROM title_versions WHERE provider=?1",
                [provider.as_str()],
            )
            .map_err(storage)?;
        }
        tx.commit().map_err(storage)
    }

    /// Applies a checksum-verified full snapshot (`from = None`) or a delta.
    /// The host supplies the trusted digest of the serialized snapshot.
    pub fn apply_snapshot(
        &self,
        bytes: &[u8],
        expected_sha256: &[u8; 32],
    ) -> Result<(), IrisError> {
        let checksum: [u8; 32] = Sha256::digest(bytes).into();
        if &checksum != expected_sha256 {
            return Err(verification("Title snapshot checksum mismatch"));
        }
        let snapshot: TitleSnapshot =
            serde_json::from_slice(bytes).map_err(|_| verification("Invalid title snapshot"))?;
        if snapshot.schema_version != SCHEMA_VERSION
            || snapshot.normalizer_version != NORMALIZER_VERSION
            || snapshot.to.trim().is_empty()
        {
            return Err(verification("Unsupported title snapshot version"));
        }
        validate_changes(snapshot.provider, &snapshot.changes)?;
        let mut connection = self.connection.lock();
        let tx = connection
            .transaction_with_behavior(TransactionBehavior::Immediate)
            .map_err(storage)?;
        let current = read_version(&tx, snapshot.provider)?;
        if let Some(from) = &snapshot.from {
            if current.as_ref() != Some(from) || from == &snapshot.to {
                return Err(verification(
                    "Title snapshot version does not advance from the active version",
                ));
            }
        } else {
            tx.execute(
                "DELETE FROM title_works WHERE provider=?1",
                [snapshot.provider.as_str()],
            )
            .map_err(storage)?;
        }
        update(&tx, &snapshot.changes)?;
        tx.execute("INSERT INTO title_versions VALUES(?1,?2) ON CONFLICT(provider) DO UPDATE SET source_version=excluded.source_version",
            params![snapshot.provider.as_str(), snapshot.to]).map_err(storage)?;
        tx.commit().map_err(storage)
    }

    pub fn suggest(
        &self,
        mode: SearchMode,
        prefix: &str,
        limit: usize,
    ) -> Result<TitleSuggestions, IrisError> {
        let mut result = TitleSuggestions {
            raw_query: prefix.to_owned(),
            items: Vec::new(),
        };
        let prefix = normalize(prefix);
        if prefix.is_empty() || limit == 0 {
            return Ok(result);
        }
        let upper = next_prefix(&prefix);
        let mut seen = HashSet::new();
        let mut connection = self.connection.lock();
        let tx = connection.transaction().map_err(storage)?;
        for (form, operator) in [
            ("title", "="),
            ("title", ">"),
            ("alias", ">="),
            ("pinyin", ">="),
            ("initials", ">="),
        ] {
            for &provider in mode.providers() {
                let matches = scan(
                    &tx,
                    provider,
                    form,
                    operator,
                    &prefix,
                    upper.as_deref(),
                    limit.saturating_add(seen.len()),
                )?;
                for item in matches {
                    if seen.insert(item.key.clone()) {
                        result.items.push(item);
                    }
                    if result.items.len() >= limit {
                        return Ok(result);
                    }
                }
            }
        }
        Ok(result)
    }
}

fn read_version(
    connection: &Connection,
    provider: CatalogProvider,
) -> Result<Option<String>, IrisError> {
    connection
        .query_row(
            "SELECT source_version FROM title_versions WHERE provider=?1",
            [provider.as_str()],
            |row| row.get(0),
        )
        .optional()
        .map_err(storage)
}

fn validate_changes(provider: CatalogProvider, changes: &TitleChanges) -> Result<(), IrisError> {
    let mut keys = HashSet::new();
    for key in changes
        .upsert
        .iter()
        .map(|item| &item.key)
        .chain(&changes.delete)
    {
        key.validate_favorite()?;
        if key.provider != provider || !keys.insert(key) {
            return Err(IrisError::invalid_input(
                "Title update has a mixed provider or duplicate key",
            ));
        }
    }
    Ok(())
}

fn update(tx: &Transaction<'_>, changes: &TitleChanges) -> Result<(), IrisError> {
    let mut delete = tx
        .prepare_cached("DELETE FROM title_works WHERE provider=?1 AND kind=?2 AND provider_id=?3")
        .map_err(storage)?;
    let mut insert = tx
        .prepare_cached("INSERT INTO title_works VALUES(?1,?2,?3,?4,?5,?6)")
        .map_err(storage)?;
    let mut insert_term = tx
        .prepare_cached("INSERT INTO title_terms VALUES(?1,?2,?3,?4,?5,?6)")
        .map_err(storage)?;
    for key in changes
        .delete
        .iter()
        .chain(changes.upsert.iter().map(|row| &row.key))
    {
        delete
            .execute(params![key.provider.as_str(), key.kind.as_str(), key.id])
            .map_err(storage)?;
    }
    for row in &changes.upsert {
        let (localized, original) = display_titles(row);
        let terms = terms(localized, original, &row.aliases);
        let provider = row.key.provider.as_str();
        let kind = row.key.kind.as_str();
        insert
            .execute(params![
                provider, kind, row.key.id, localized, original, row.year
            ])
            .map_err(storage)?;
        for ((form, normalized), original) in terms {
            insert_term
                .execute(params![
                    provider, kind, row.key.id, form, normalized, original
                ])
                .map_err(storage)?;
        }
    }
    Ok(())
}

fn display_titles(row: &IndexedTitle) -> (Option<&str>, Option<&str>) {
    let nonempty = |text: &&str| !text.trim().is_empty();
    (
        row.title_cn.as_deref().filter(nonempty),
        row.original_title.as_deref().filter(nonempty),
    )
}

fn terms<'a>(
    localized: Option<&'a str>,
    original: Option<&'a str>,
    aliases: &'a [String],
) -> BTreeMap<(&'static str, String), &'a str> {
    let primary = localized.or(original);
    let alias = original.filter(|value| Some(*value) != primary);
    let mut forms = BTreeMap::new();
    for (form, original) in primary.into_iter().map(|s| ("title", s)).chain(
        alias
            .into_iter()
            .chain(aliases.iter().map(String::as_str))
            .map(|s| ("alias", s)),
    ) {
        let normalized = normalize(original);
        if normalized.is_empty() {
            continue;
        }
        if let Some((full, initials)) = pinyin::readings(&normalized) {
            forms.entry(("pinyin", full)).or_insert(original);
            forms.entry(("initials", initials)).or_insert(original);
        }
        forms.entry((form, normalized)).or_insert(original);
    }
    forms
}

fn scan(
    tx: &Transaction<'_>,
    provider: CatalogProvider,
    form: &str,
    operator: &str,
    lower: &str,
    upper: Option<&str>,
    limit: usize,
) -> Result<Vec<TitleSuggestion>, IrisError> {
    let upper_bound = if upper.is_some() && operator != "=" {
        " AND t.normalized < ?4"
    } else {
        ""
    };
    let sql = format!("SELECT t.kind,t.provider_id,coalesce(w.title_cn,w.original_title),w.original_title,w.year,min(t.original)
        FROM title_terms t JOIN title_works w USING(provider,kind,provider_id)
        WHERE t.provider=?1 AND t.form=?2 AND t.normalized {operator} ?3{upper_bound}
            AND coalesce(w.title_cn,w.original_title) IS NOT NULL
        GROUP BY t.kind,t.provider_id ORDER BY t.kind,t.provider_id LIMIT ?5");
    let mut stmt = tx.prepare_cached(&sql).map_err(storage)?;
    let rows = stmt
        .query_map(
            params![
                provider.as_str(),
                form,
                lower,
                upper,
                i64::try_from(limit).unwrap_or(i64::MAX)
            ],
            |row| {
                Ok((
                    row.get::<_, String>(0)?,
                    row.get::<_, String>(1)?,
                    row.get(2)?,
                    row.get(3)?,
                    row.get(4)?,
                    row.get(5)?,
                ))
            },
        )
        .map_err(storage)?;
    rows.map(|row| {
        let (kind, id, title, original_title, year, matched_title) = row.map_err(storage)?;
        let key = CatalogKey::new(provider, kind.parse::<CatalogKind>()?, id)?;
        Ok(TitleSuggestion {
            key,
            title,
            original_title,
            year,
            matched_title,
        })
    })
    .collect()
}

fn next_prefix(prefix: &str) -> Option<String> {
    for (index, ch) in prefix.char_indices().rev() {
        let code = if ch == '\u{d7ff}' {
            0xe000
        } else {
            ch as u32 + 1
        };
        if let Some(next) = char::from_u32(code) {
            let mut upper = prefix[..index].to_owned();
            upper.push(next);
            return Some(upper);
        }
    }
    None
}

fn storage(error: rusqlite::Error) -> IrisError {
    IrisError::new(ErrorCode::Storage, format!("Title index database: {error}"))
}
fn verification(message: &str) -> IrisError {
    IrisError::new(ErrorCode::PackVerificationFailed, message)
}
