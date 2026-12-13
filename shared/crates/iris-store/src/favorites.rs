use iris_model::{
    CatalogFavoriteCursor, CatalogFavoriteRecord, CatalogKey, CatalogKind, CatalogProvider,
    IrisError, MediaKey, SourceFavoriteRecord,
};
use rusqlite::{Connection, Row, params};

use crate::{IrisStore, StoreResult, decode_column, storage_error};

impl IrisStore {
    pub fn set_catalog_favorite(
        &self,
        key: &CatalogKey,
        desired: bool,
        snapshot: Option<&CatalogFavoriteRecord>,
    ) -> StoreResult<bool> {
        key.validate_favorite()?;
        if !desired {
            self.remove_catalog_favorite(key)?;
            return Ok(false);
        }
        let record = snapshot
            .filter(|record| record.key == *key)
            .ok_or_else(|| {
                IrisError::invalid_input("Catalog favorite snapshot must match the requested key")
            })?;
        self.write(|tx| write_catalog_favorite(tx, record, false))?;
        Ok(true)
    }

    pub fn upsert_catalog_favorite(&self, record: &CatalogFavoriteRecord) -> StoreResult<()> {
        self.set_catalog_favorite(&record.key, true, Some(record))
            .map(|_| ())
    }

    pub fn remove_catalog_favorite(&self, key: &CatalogKey) -> StoreResult<bool> {
        key.validate_favorite()?;
        self.write(|tx| {
            tx.execute(
                "DELETE FROM catalog_favorites WHERE (provider, kind, provider_id) = (?1, ?2, ?3)",
                params![key.provider.as_str(), key.kind.as_str(), key.id],
            )
            .map(|count| count != 0)
        })
    }

    pub fn is_catalog_favorite(&self, key: &CatalogKey) -> StoreResult<bool> {
        key.validate_favorite()?;
        self.connection.lock().query_row("SELECT EXISTS(SELECT 1 FROM catalog_favorites WHERE (provider, kind, provider_id) = (?1, ?2, ?3))",
            params![key.provider.as_str(), key.kind.as_str(), key.id], |row| row.get(0)).map_err(storage_error)
    }

    pub fn list_catalog_favorites(
        &self,
        provider: CatalogProvider,
        cursor: Option<&CatalogFavoriteCursor>,
        limit: u32,
    ) -> StoreResult<Vec<CatalogFavoriteRecord>> {
        if let Some(cursor) = cursor {
            cursor.key.validate_favorite()?;
            if cursor.key.provider != provider {
                return Err(IrisError::invalid_input(
                    "Catalog cursor belongs to another provider",
                ));
            }
        }
        let connection = self.connection.lock();
        let mut statement = connection.prepare_cached("SELECT provider, kind, provider_id, title, poster_url, added_at_ms FROM catalog_favorites
            WHERE provider = ?1 AND (?2 IS NULL OR added_at_ms < ?2 OR (added_at_ms = ?2 AND (kind, provider_id) > (?3, ?4)))
            ORDER BY added_at_ms DESC, kind, provider_id LIMIT ?5").map_err(storage_error)?;
        statement
            .query_map(
                params![
                    provider.as_str(),
                    cursor.map(|c| c.added_at_ms),
                    cursor.map(|c| c.key.kind.as_str()),
                    cursor.map(|c| c.key.id.as_str()),
                    limit
                ],
                catalog_favorite_from_row,
            )
            .map_err(storage_error)?
            .collect::<rusqlite::Result<_>>()
            .map_err(storage_error)
    }

    pub fn set_source_favorite(
        &self,
        key: &MediaKey,
        desired: bool,
        snapshot: Option<&SourceFavoriteRecord>,
    ) -> StoreResult<bool> {
        if !desired {
            self.remove_source_favorite(key)?;
            return Ok(false);
        }
        let record = snapshot
            .filter(|record| record.media_key == *key)
            .ok_or_else(|| {
                IrisError::invalid_input("Source favorite snapshot must match the requested key")
            })?;
        self.write(|tx| write_source_favorite(tx, record, false))?;
        Ok(true)
    }

    pub fn upsert_source_favorite(&self, record: &SourceFavoriteRecord) -> StoreResult<()> {
        self.set_source_favorite(&record.media_key, true, Some(record))
            .map(|_| ())
    }

    pub fn remove_source_favorite(&self, key: &MediaKey) -> StoreResult<bool> {
        self.write(|tx| {
            tx.execute(
                "DELETE FROM favorites WHERE (config_id, site_key, item_id) = (?1, ?2, ?3)",
                params![key.config_id, key.site_key, key.item_id],
            )
            .map(|count| count != 0)
        })
    }

    pub fn is_source_favorite(&self, key: &MediaKey) -> StoreResult<bool> {
        self.connection.lock().query_row("SELECT EXISTS(SELECT 1 FROM favorites WHERE (config_id, site_key, item_id) = (?1, ?2, ?3))",
            params![key.config_id, key.site_key, key.item_id], |row| row.get(0)).map_err(storage_error)
    }

    pub fn list_source_favorites(&self, limit: u32) -> StoreResult<Vec<SourceFavoriteRecord>> {
        let connection = self.connection.lock();
        let mut statement = connection.prepare_cached("SELECT config_id, site_key, item_id, title, poster_url, remarks, site_name, pack_name, added_at_ms
            FROM favorites ORDER BY added_at_ms DESC, config_id, site_key, item_id LIMIT ?1").map_err(storage_error)?;
        statement
            .query_map([limit], source_favorite_from_row)
            .map_err(storage_error)?
            .collect::<rusqlite::Result<_>>()
            .map_err(storage_error)
    }
}

pub(crate) fn source_favorite_from_row(row: &Row<'_>) -> rusqlite::Result<SourceFavoriteRecord> {
    Ok(SourceFavoriteRecord {
        media_key: MediaKey {
            config_id: row.get(0)?,
            site_key: row.get(1)?,
            item_id: row.get(2)?,
        },
        title: row.get(3)?,
        poster_url: row.get(4)?,
        remarks: row.get(5)?,
        site_name: row.get(6)?,
        pack_name: row.get(7)?,
        added_at_ms: row.get(8)?,
    })
}

pub(crate) fn catalog_favorite_from_row(row: &Row<'_>) -> rusqlite::Result<CatalogFavoriteRecord> {
    Ok(CatalogFavoriteRecord {
        key: CatalogKey {
            provider: decode_column(row, 0)?,
            kind: decode_column(row, 1)?,
            id: row.get(2)?,
        },
        title: row.get(3)?,
        poster_url: row.get(4)?,
        added_at_ms: row.get(5)?,
    })
}

pub(crate) fn write_catalog_favorite(
    conn: &Connection,
    record: &CatalogFavoriteRecord,
    newest_only: bool,
) -> rusqlite::Result<usize> {
    conn.execute(
        "INSERT INTO catalog_favorites(provider, kind, provider_id, title, poster_url, added_at_ms)
        VALUES (?1, ?2, ?3, ?4, ?5, ?6) ON CONFLICT(provider, kind, provider_id) DO UPDATE SET
        title = excluded.title, poster_url = excluded.poster_url,
        added_at_ms = CASE WHEN ?7 THEN excluded.added_at_ms ELSE catalog_favorites.added_at_ms END
        WHERE NOT ?7 OR excluded.added_at_ms > catalog_favorites.added_at_ms",
        params![
            record.key.provider.as_str(),
            record.key.kind.as_str(),
            record.key.id,
            record.title,
            record.poster_url,
            record.added_at_ms,
            newest_only
        ],
    )
}

pub(crate) fn write_source_favorite(
    conn: &Connection,
    record: &SourceFavoriteRecord,
    newest_only: bool,
) -> rusqlite::Result<usize> {
    let key = &record.media_key;
    conn.execute("INSERT INTO favorites(config_id, site_key, item_id, title, poster_url, remarks, site_name, pack_name, added_at_ms)
        VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9) ON CONFLICT(config_id, site_key, item_id) DO UPDATE SET
        title = excluded.title, poster_url = excluded.poster_url, remarks = excluded.remarks, site_name = excluded.site_name, pack_name = excluded.pack_name,
        added_at_ms = CASE WHEN ?10 THEN excluded.added_at_ms ELSE favorites.added_at_ms END
        WHERE NOT ?10 OR excluded.added_at_ms > favorites.added_at_ms",
        params![key.config_id, key.site_key, key.item_id, record.title, record.poster_url, record.remarks, record.site_name, record.pack_name, record.added_at_ms, newest_only])
}

pub(crate) fn decode_legacy_catalog_key(key: &MediaKey) -> Option<CatalogKey> {
    let (provider, kind, id) = match (key.config_id.as_str(), key.site_key.as_str()) {
        ("builtin-tmdb", "tmdb") => {
            let (kind, id) = key.item_id.split_once(':')?;
            (CatalogProvider::Tmdb, kind.parse().ok()?, id)
        }
        ("builtin-bangumi", "bangumi") => (
            CatalogProvider::Bangumi,
            CatalogKind::Subject,
            key.item_id.as_str(),
        ),
        _ => return None,
    };
    // Both legacy adapters emitted integer IDs, with TMDB restricted to its int32 API range.
    let valid_range = match provider {
        CatalogProvider::Tmdb => id.parse::<i32>().is_ok(),
        CatalogProvider::Bangumi => id.parse::<i64>().is_ok(),
    };
    if !valid_range {
        return None;
    }
    let decoded = CatalogKey::new(provider, kind, id).ok()?;
    decoded.validate_favorite().ok()?;
    Some(decoded)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn catalog_and_source_favorites_isolation() {
        let store = IrisStore::open_in_memory().unwrap();
        let media_key = MediaKey {
            config_id: "pack:x".into(),
            site_key: "tmdb".into(),
            item_id: "42".into(),
        };
        store
            .upsert_source_favorite(&SourceFavoriteRecord {
                media_key: media_key.clone(),
                title: "Fixture".into(),
                poster_url: None,
                remarks: None,
                site_name: None,
                pack_name: None,
                added_at_ms: 1,
            })
            .unwrap();
        for (provider, kind) in [
            (CatalogProvider::Tmdb, CatalogKind::Movie),
            (CatalogProvider::Tmdb, CatalogKind::Tv),
            (CatalogProvider::Bangumi, CatalogKind::Subject),
        ] {
            let key = CatalogKey::new(provider, kind, "42").unwrap();
            let mut record = CatalogFavoriteRecord {
                key,
                title: "Fixture".into(),
                poster_url: None,
                added_at_ms: 3,
            };
            store.upsert_catalog_favorite(&record).unwrap();
            record.added_at_ms = 7;
            record.title = "Updated".into();
            store.upsert_catalog_favorite(&record).unwrap();
        }
        let page = store
            .list_catalog_favorites(CatalogProvider::Tmdb, None, 1)
            .unwrap();
        let first = &page[0];
        assert_eq!(first.added_at_ms, 3);
        assert_eq!(first.title, "Updated");
        let cursor = CatalogFavoriteCursor {
            added_at_ms: first.added_at_ms,
            key: first.key.clone(),
        };
        assert_eq!(
            store
                .list_catalog_favorites(CatalogProvider::Tmdb, Some(&cursor), 10)
                .unwrap()[0]
                .key
                .kind,
            CatalogKind::Tv
        );
        assert!(store.remove_catalog_favorite(&first.key).unwrap());
        assert!(store.is_source_favorite(&media_key).unwrap());
        assert_eq!(
            store
                .list_catalog_favorites(CatalogProvider::Bangumi, None, 10)
                .unwrap()
                .len(),
            1
        );
    }
}
