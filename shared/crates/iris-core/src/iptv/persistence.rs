use super::*;

impl IptvPersistence for IptvStore {
    fn list_sources(&self) -> Result<Vec<SavedSource>, IrisError> {
        self.list_source_configs()?
            .into_iter()
            .filter_map(|config| self.read_saved_source(config).transpose())
            .collect()
    }

    fn list_source_configs(&self) -> Result<Vec<IptvSourceConfig>, IrisError> {
        self.store.list_iptv_sources()
    }

    fn load_snapshot(&self, source_id: &str) -> Result<Option<IptvCatalogSnapshot>, IrisError> {
        match self
            .list_source_configs()?
            .into_iter()
            .find(|config| config.source_id == source_id)
        {
            Some(config) => self.read_saved_source(config),
            None => Ok(None),
        }
    }

    fn load_epg_cache(
        &self,
        source_id: &str,
        epg_url: &str,
        now_ms: i64,
    ) -> Result<Option<EpgCacheEntry>, IrisError> {
        let key = epg_cache_key(source_id, epg_url);
        let (entry, wrap): (_, fn(PersistedEpgCache) -> EpgCacheEntry) =
            match self.store.get_catalog_cache(&key, now_ms)? {
                CatalogCacheLookup::Fresh(entry) => (entry, EpgCacheEntry::Fresh),
                CatalogCacheLookup::Stale(entry) => (entry, EpgCacheEntry::Stale),
                CatalogCacheLookup::Expired | CatalogCacheLookup::Miss => return Ok(None),
            };
        Ok(serde_json::from_str(&entry.payload_json).ok().map(wrap))
    }

    fn save_epg_cache(&self, source_id: &str, epg_url: &str, cache: &PersistedEpgCache) -> Result<(), IrisError> {
        let json = serde_json::to_string(cache).map_err(|_| crate::internal_error())?;
        // A background refresh may complete after its source was removed.
        let _guard = self.epg_writes.lock();
        if !self
            .list_source_configs()?
            .iter()
            .any(|config| config.source_id == source_id)
        {
            return Ok(());
        }
        self.store.put_catalog_cache(
            &epg_cache_key(source_id, epg_url),
            &json,
            cache.fetched_at_ms,
            EPG_SOFT_TTL_MS,
            EPG_HARD_TTL_MS,
        )
    }

    fn save_source(&self, source: &SavedSource) -> Result<(), IrisError> {
        let snapshot = &source.snapshot;
        let config = &source.config;
        if !self.store.import_iptv_source(config, snapshot)? {
            self.store
                .replace_iptv_source_snapshot(snapshot, config.updated_at_ms)?;
        }
        self.store.set_setting(
            &metadata_key(&source.config.source_id),
            &crate::encode(&source.metadata)?.to_string(),
        )
    }

    fn last_channel(&self) -> Result<Option<SavedChannel>, IrisError> {
        let Some(record) = self.store.get_iptv_last_channel()? else {
            return Ok(None);
        };
        let channel = self
            .store
            .load_iptv_snapshot(&record.key.source_id)?
            .and_then(|snapshot| snapshot.channels.into_iter().find(|channel| channel.key == record.key));
        Ok(Some(SavedChannel {
            tvg_id: channel.as_ref().and_then(|channel| channel.epg_channel_id.clone()),
            name: channel.map(|channel| channel.name).unwrap_or_default(),
            record,
        }))
    }

    fn save_last_channel(&self, channel: &SavedChannel) -> Result<(), IrisError> {
        if self.store.commit_iptv_last_channel(&channel.record)? {
            return Ok(());
        }
        Err(IrisError::new(
            ErrorCode::Cancelled,
            "IPTV channel selection was superseded",
        ))
    }

    fn set_epg_offset(&self, id: &str, hours: i32) -> Result<(), IrisError> {
        self.store.set_iptv_epg_offset(id, hours).map(|_| ())
    }

    fn list_channel_mappings(&self, id: &str) -> Result<Vec<iris_model::IptvChannelMapping>, IrisError> {
        self.store.list_iptv_channel_mappings(id)
    }

    fn set_channel_mapping(&self, id: &str, channel: &str, epg: &str) -> Result<(), IrisError> {
        self.store
            .set_iptv_channel_mapping(id, channel, epg, self.clock.now_ms())
    }

    fn delete_channel_mapping(&self, id: &str, channel: &str) -> Result<bool, IrisError> {
        self.store.delete_iptv_channel_mapping(id, channel)
    }
}
