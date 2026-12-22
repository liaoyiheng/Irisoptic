use iris_model::{
    CatalogFavoriteRecord, CatalogKey, CatalogProvider, Clock, IrisError, MediaKey,
    SourceFavoriteRecord, WatchHistoryCursor,
};
use iris_store::IrisStore;
use serde_json::{Value, json};

use crate::{IrisCore, encode, field, unknown_method};

fn setting_records(store: &IrisStore, key: &str) -> Result<Vec<Value>, IrisError> {
    let Some(raw) = store.get_setting(key)? else { return Ok(Vec::new()); };
    serde_json::from_str(&raw).map_err(|_| IrisError::new(iris_model::ErrorCode::Storage, "Saved library collection is invalid"))
}

fn upsert_setting_record(store: &IrisStore, key: &str, record: Value, identity: &[&str]) -> Result<(), IrisError> {
    store.update_setting_records(key, |records| {
        records.retain(|old| !identity.iter().all(|field| old.get(*field) == record.get(*field)));
        records.insert(0, record);
        true
    })?;
    Ok(())
}

fn remove_setting_record(store: &IrisStore, key: &str, identity: &[(&str, &Value)]) -> Result<bool, IrisError> {
    store.update_setting_records(key, |records| {
        let before = records.len();
        records.retain(|old| !identity.iter().all(|(field, value)| old.get(*field) == Some(*value)));
        records.len() != before
    })
}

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
            "library.followed_anchors" => Ok(json!({"items":setting_records(&self.store, "library.followed_anchors")?})),
            "library.follow_anchor" => {
                let platform = field::<String>(params, "platform")?;
                if !matches!(platform.as_str(), "bilibili" | "huya" | "douyu") { return Err(IrisError::invalid_input("Unknown live platform")); }
                let room_id = field::<String>(params, "roomId")?;
                if room_id.trim().is_empty() { return Err(IrisError::invalid_input("roomId is required")); }
                let record = json!({"platform":platform,"roomId":room_id,"anchorName":field::<String>(params,"anchorName")?,"avatar":field::<Option<String>>(params,"avatar")?,"title":field::<Option<String>>(params,"title")?});
                upsert_setting_record(&self.store, "library.followed_anchors", record, &["platform", "roomId"])?;
                self.library_changed("followed_anchors");
                Ok(json!({"followed":true}))
            }
            "library.unfollow_anchor" => {
                let platform = field::<String>(params, "platform")?;
                let room_id = field::<String>(params, "roomId")?;
                let removed = remove_setting_record(&self.store, "library.followed_anchors", &[("platform", &json!(platform)), ("roomId", &json!(room_id))])?;
                if removed { self.library_changed("followed_anchors"); }
                Ok(json!({"unfollowed":removed}))
            }
            "library.favorite_channels" => Ok(json!({"items":setting_records(&self.store, "library.favorite_channels")?})),
            "library.favorite_channel" => {
                let channel_id = field::<String>(params, "channelId")?;
                if channel_id.trim().is_empty() { return Err(IrisError::invalid_input("channelId is required")); }
                let record = json!({"channelId":channel_id,"name":field::<String>(params,"name")?,"group":field::<Option<String>>(params,"group")?,"logo":field::<Option<String>>(params,"logo")?,"url":field::<Option<String>>(params,"url")?});
                upsert_setting_record(&self.store, "library.favorite_channels", record, &["channelId"])?;
                self.library_changed("favorite_channels");
                Ok(json!({"favorited":true}))
            }
            "library.unfavorite_channel" => {
                let channel_id = field::<String>(params, "channelId")?;
                let removed = remove_setting_record(&self.store, "library.favorite_channels", &[("channelId", &json!(channel_id))])?;
                if removed { self.library_changed("favorite_channels"); }
                Ok(json!({"unfavorited":removed}))
            }
            "library.search_history" => Ok(json!({"items":self.store.list_search_history(limit.min(30))?})),
            "library.add_search_history" => {
                let keyword = field::<String>(params, "keyword")?;
                self.store.record_search(&keyword, self.clock.now_ms())?;
                Ok(json!({"saved":true}))
            }
            "library.remove_search_history" => {
                let keyword = field::<String>(params, "keyword")?;
                Ok(json!({"deleted":self.store.remove_search_history(&keyword)?}))
            }
            "library.clear_search_history" => {
                self.store.clear_search_history()?;
                Ok(json!({"cleared":true}))
            }
            _ => Err(unknown_method()),
        }
    }

    pub(crate) fn restore_backup(&self, params: &Value) -> Result<Value, IrisError> {
        let raw_payload = field::<Value>(params, "payload")?;
        let (payload_json, payload) = match raw_payload {
            Value::String(raw) => {
                let parsed: Value = serde_json::from_str(&raw)
                    .map_err(|_| IrisError::invalid_input("Invalid local backup"))?;
                (raw, parsed)
            }
            value => (value.to_string(), value),
        };
        let settings_written = payload.get("settings").and_then(Value::as_object).map_or(0, |settings| {
            ["glassTransparency", "catalogPreferences", "liveDanmakuBlocklist", "bangumiConfig", "followedAnchors", "favoriteChannels"]
                .iter().filter(|key| settings.contains_key(**key)).count()
        });
        let report = self.store.restore_local_backup_json(&payload_json, field(params, "overwriteExisting")?)?;
        let config = crate::load_setting(&self.store, "bangumi.config")?;
        if config != self.bangumi.config() {
            self.bangumi.set_config(config)?;
        }
        for (written, collection) in [
            (report.catalog_favorites_written, "catalog_favorites"),
            (report.source_favorites_written, "source_favorites"),
            (report.watch_history_written, "watch_history"),
        ] {
            if written != 0 {
                self.library_changed(collection);
            }
        }
        self.library_changed("followed_anchors");
        self.library_changed("favorite_channels");
        let mut result = encode(report)?;
        result["settingsWritten"] = json!(settings_written);
        Ok(result)
    }
}
