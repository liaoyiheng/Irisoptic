use iris_model::{
    CatalogFavoriteRecord, CatalogKey, CatalogProvider, Clock, IrisError, MediaKey,
    SourceFavoriteRecord, WatchHistoryCursor,
};
use serde_json::{Value, json};

use crate::{IrisCore, encode, field, unknown_method};

impl IrisCore {
    pub fn remove_watch_history(&self, key: &MediaKey) -> Result<(), IrisError> {
        if self.store.remove_watch_history(key)? {
            self.library_changed("watch_history");
        }
        Ok(())
    }

    pub fn clear_watch_history(&self) -> Result<(), IrisError> {
        if self.store.clear_watch_history()? != 0 {
            self.library_changed("watch_history");
        }
        Ok(())
    }

    pub(crate) fn library_changed(&self, collection: &str) {
        self.emit(json!({"kind":"library_changed","collection":collection}));
    }

    pub(crate) fn library(&self, method: &str, params: &Value) -> Result<Value, IrisError> {
        let limit = field::<Option<u32>>(params, "limit")?
            .unwrap_or(50)
            .clamp(1, 500);
        match method {
            "library.set_catalog_favorite" => {
                let key: CatalogKey = field(params, "key")?;
                let desired = field(params, "desired")?;
                let snapshot = if desired {
                    Some(CatalogFavoriteRecord {
                        key: key.clone(),
                        title: field(params, "title")?,
                        poster_url: field(params, "posterUrl")?,
                        added_at_ms: self.clock.now_ms(),
                    })
                } else {
                    None
                };
                let favorited =
                    self.store
                        .set_catalog_favorite(&key, desired, snapshot.as_ref())?;
                self.library_changed("catalog_favorites");
                Ok(json!({"favorited":favorited}))
            }
            "library.list_catalog_favorites" => {
                let provider: Option<CatalogProvider> = field(params, "provider")?;
                let mut items = match provider {
                    Some(provider) => self.store.list_catalog_favorites(provider, None, limit)?,
                    None => {
                        let mut items = self.store.list_catalog_favorites(
                            CatalogProvider::Tmdb,
                            None,
                            limit,
                        )?;
                        items.extend(self.store.list_catalog_favorites(
                            CatalogProvider::Bangumi,
                            None,
                            limit,
                        )?);
                        items
                    }
                };
                items.sort_by(|left, right| {
                    right
                        .added_at_ms
                        .cmp(&left.added_at_ms)
                        .then(left.key.cmp(&right.key))
                });
                items.truncate(limit as usize);
                Ok(json!({"items":items}))
            }
            "library.set_source_favorite" => {
                let key: MediaKey = field(params, "mediaKey")?;
                let desired = field(params, "desired")?;
                let snapshot = if desired {
                    Some(SourceFavoriteRecord {
                        media_key: key.clone(),
                        title: field(params, "title")?,
                        poster_url: field(params, "posterUrl")?,
                        remarks: field(params, "remarks")?,
                        site_name: field(params, "siteName")?,
                        pack_name: field(params, "packName")?,
                        added_at_ms: self.clock.now_ms(),
                    })
                } else {
                    None
                };
                let favorited = self
                    .store
                    .set_source_favorite(&key, desired, snapshot.as_ref())?;
                self.library_changed("source_favorites");
                Ok(json!({"favorited":favorited}))
            }
            "library.list_source_favorites" => {
                Ok(json!({"items":self.store.list_source_favorites(limit)?}))
            }
            "library.continue_watching" => Ok(
                json!({"items":self.store.list_continue_watching(field(params,"scope")?, limit)?}),
            ),
            "library.watch_history" => {
                let cursor = match (
                    field(params, "cursorUpdatedAtMs")?,
                    field(params, "cursorKey")?,
                ) {
                    (Some(updated_at_ms), Some(media_key)) => Some(WatchHistoryCursor {
                        updated_at_ms,
                        media_key,
                    }),
                    (None, None) => None,
                    _ => return Err(IrisError::invalid_input("Incomplete watch history cursor")),
                };
                let mut items = self
                    .store
                    .list_watch_history_keyset(cursor.as_ref(), limit + 1)?;
                let has_more = items.len() > limit as usize;
                items.truncate(limit as usize);
                Ok(json!({"items":items,"hasMore":has_more}))
            }
            "library.remove_watch_history" => {
                self.remove_watch_history(&field(params, "mediaKey")?)?;
                Ok(json!({"deleted":true}))
            }
            "library.clear_watch_history" => {
                self.clear_watch_history()?;
                Ok(json!({"cleared":true}))
            }
            "library.search_history" => Ok(json!({"items":self.store.list_search_history(limit)?})),
            "library.add_search_history" => {
                self.store
                    .record_search(&field::<String>(params, "keyword")?, self.clock.now_ms())?;
                Ok(json!({"saved":true}))
            }
            "library.clear_search_history" => {
                self.store.clear_search_history()?;
                Ok(json!({"cleared":true}))
            }
            _ => Err(unknown_method()),
        }
    }

    pub(crate) fn restore_backup(&self, params: &Value) -> Result<Value, IrisError> {
        let report = self.store.restore_local_backup(
            field(params, "payload")?,
            field(params, "overwriteExisting")?,
        )?;
        for (written, collection) in [
            (report.catalog_favorites_written, "catalog_favorites"),
            (report.source_favorites_written, "source_favorites"),
            (report.watch_history_written, "watch_history"),
        ] {
            if written != 0 {
                self.library_changed(collection);
            }
        }
        encode(report)
    }
}
