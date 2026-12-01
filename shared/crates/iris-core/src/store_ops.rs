use iris_model::{FavoriteRecord, IrisError, MediaKey, WatchHistoryRecord};

use crate::IrisCore;

impl IrisCore {
    pub fn upsert_favorite(&self, fav: &FavoriteRecord) -> Result<(), IrisError> {
        self.store.upsert_favorite(fav)
    }

    pub fn remove_favorite(&self, key: &MediaKey) -> Result<(), IrisError> {
        self.store.remove_favorite(key)
    }

    pub fn is_favorite(&self, key: &MediaKey) -> Result<bool, IrisError> {
        self.store.is_favorite(key)
    }

    pub fn list_favorites(&self, limit: u32) -> Result<Vec<FavoriteRecord>, IrisError> {
        self.store.list_favorites(limit)
    }

    pub fn clear_favorites(&self) -> Result<(), IrisError> {
        self.store.clear_favorites()
    }

    pub fn save_watch_history(&self, rec: &WatchHistoryRecord) -> Result<(), IrisError> {
        self.store.upsert_watch_history(rec)
    }

    pub fn get_watch_history(
        &self,
        key: &MediaKey,
    ) -> Result<Option<WatchHistoryRecord>, IrisError> {
        self.store.get_watch_history(key)
    }

    pub fn list_watch_history(&self, limit: u32) -> Result<Vec<WatchHistoryRecord>, IrisError> {
        self.store.list_watch_history(limit)
    }

    pub fn remove_watch_history(&self, key: &MediaKey) -> Result<(), IrisError> {
        self.store.remove_watch_history(key)
    }

    pub fn clear_watch_history(&self) -> Result<(), IrisError> {
        self.store.clear_watch_history()
    }

    pub fn list_search_history(&self, limit: u32) -> Result<Vec<String>, IrisError> {
        self.store.list_search_history(limit)
    }

    pub fn clear_search_history(&self) -> Result<(), IrisError> {
        self.store.clear_search_history()
    }

    pub fn get_setting(&self, key: &str) -> Result<Option<String>, IrisError> {
        self.store.get_setting(key)
    }

    pub fn set_setting(&self, key: &str, value: &str) -> Result<(), IrisError> {
        self.store.set_setting(key, value)
    }
}
