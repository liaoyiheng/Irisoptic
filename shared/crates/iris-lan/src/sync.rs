use std::collections::{BTreeMap, btree_map::Entry};

use iris_model::{
    HttpRequest, IrisError, MediaKey, SyncFavorite, SyncHistoryItem, SyncMergeReport, SyncMode,
    SyncSnapshot,
};
use parking_lot::Mutex;

pub const SCHEMA_VERSION: u32 = 1;

/// Implementations merge an entire validated snapshot in one transaction.
pub trait SyncStore: Send + Sync {
    fn export(&self, now_ms: i64) -> Result<SyncSnapshot, IrisError>;
    fn merge(&self, snapshot: SyncSnapshot) -> Result<SyncMergeReport, IrisError>;
}

#[derive(Default)]
pub struct MemorySyncStore {
    records: Mutex<Records>,
}

#[derive(Default)]
struct Records {
    favorites: BTreeMap<MediaKey, SyncFavorite>,
    history: BTreeMap<MediaKey, SyncHistoryItem>,
}

impl SyncStore for MemorySyncStore {
    fn export(&self, now_ms: i64) -> Result<SyncSnapshot, IrisError> {
        let records = self.records.lock();
        Ok(SyncSnapshot {
            schema_version: SCHEMA_VERSION,
            exported_at_ms: now_ms,
            favorites: records.favorites.values().cloned().collect(),
            history: records.history.values().cloned().collect(),
        })
    }

    fn merge(&self, snapshot: SyncSnapshot) -> Result<SyncMergeReport, IrisError> {
        let snapshot = sanitize(snapshot)?;
        let mut records = self.records.lock();
        let mut report = SyncMergeReport {
            mode: SyncMode::Upload,
            ..SyncMergeReport::default()
        };
        for favorite in snapshot.favorites {
            match merge(
                &mut records.favorites,
                favorite.media_key.clone(),
                favorite,
                |item| item.added_at_ms,
            ) {
                Merge::Added => report.favorites_added += 1,
                Merge::Updated => report.favorites_updated += 1,
                Merge::Skipped => report.favorites_skipped += 1,
            }
        }
        for history in snapshot.history {
            match merge(
                &mut records.history,
                history.media_key.clone(),
                history,
                |item| item.updated_at_ms,
            ) {
                Merge::Added => report.history_added += 1,
                Merge::Updated => report.history_updated += 1,
                Merge::Skipped => report.history_skipped += 1,
            }
        }
        Ok(report)
    }
}

enum Merge {
    Added,
    Updated,
    Skipped,
}

fn merge<T>(
    records: &mut BTreeMap<MediaKey, T>,
    key: MediaKey,
    item: T,
    time: impl Fn(&T) -> i64,
) -> Merge {
    match records.entry(key) {
        Entry::Vacant(entry) => {
            entry.insert(item);
            Merge::Added
        }
        Entry::Occupied(mut entry) if time(&item) > time(entry.get()) => {
            entry.insert(item);
            Merge::Updated
        }
        _ => Merge::Skipped,
    }
}

pub(crate) fn sanitize(mut snapshot: SyncSnapshot) -> Result<SyncSnapshot, IrisError> {
    if snapshot.schema_version != SCHEMA_VERSION {
        return Err(IrisError::invalid_input("Unsupported LAN sync schema"));
    }
    for entry in &mut snapshot.favorites {
        validate_key(&entry.media_key)?;
        entry.poster_url = public_image(entry.poster_url.as_deref());
    }
    for entry in &mut snapshot.history {
        validate_key(&entry.media_key)?;
        entry.poster_url = public_image(entry.poster_url.as_deref());
    }
    Ok(snapshot)
}

fn validate_key(key: &MediaKey) -> Result<(), IrisError> {
    if [&key.config_id, &key.site_key, &key.item_id]
        .into_iter()
        .any(|component| component.is_empty() || component.chars().any(char::is_control))
    {
        return Err(IrisError::invalid_input("Invalid LAN sync media key"));
    }
    Ok(())
}

fn public_image(url: Option<&str>) -> Option<String> {
    let mut url = HttpRequest::get(url?).resolved_url().ok()?;
    url.set_query(None);
    Some(url.into())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn merges_by_key_and_time_and_exports_redacted_urls() {
        let store = MemorySyncStore::default();
        let snapshot = |timestamp| SyncSnapshot {
            schema_version: SCHEMA_VERSION,
            exported_at_ms: timestamp,
            favorites: vec![SyncFavorite {
                media_key: MediaKey {
                    config_id: "pack".into(),
                    site_key: "site".into(),
                    item_id: "item".into(),
                },
                title: "Title".into(),
                poster_url: Some("https://example.test/image?token=secret#secret".into()),
                remarks: None,
                added_at_ms: timestamp,
            }],
            history: vec![],
        };
        assert_eq!(store.merge(snapshot(2)).unwrap().favorites_added, 1);
        assert_eq!(store.merge(snapshot(1)).unwrap().favorites_skipped, 1);
        assert_eq!(store.merge(snapshot(3)).unwrap().favorites_updated, 1);
        let exported = store.export(4).unwrap();
        assert_eq!(exported.favorites[0].added_at_ms, 3);
        assert_eq!(
            exported.favorites[0].poster_url.as_deref(),
            Some("https://example.test/image")
        );
    }
}
