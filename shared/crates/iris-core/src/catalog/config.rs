use super::*;

impl IrisCore {
    pub(crate) fn sync_tmdb_preferences(&self) -> Result<(), IrisError> {
        let flights = swr::lock_flights();
        let effective =
            effective_tmdb_config(&self.store, load_setting(&self.store, "tmdb.config")?)?;
        if effective != self.tmdb.config() {
            flights.invalidate(self)?;
            self.tmdb.set_config(effective)?;
        }
        Ok(())
    }

    pub(super) fn save_tmdb_config(&self, params: &Value) -> Result<Value, IrisError> {
        let flights = swr::lock_flights();

        let config: TmdbConfig = merge_config(
            load_setting(&self.store, "tmdb.config")?,
            params,
            &[
                "apiBase",
                "imageBase",
                "language",
                "region",
                "watchRegion",
                "certification",
                "includeAdult",
            ],
        )?;
        let config = TmdbClient::new(self.http.clone(), self.secrets.clone(), config)?.config();
        let effective = effective_tmdb_config(&self.store, config.clone())?;
        flights.invalidate(self)?;
        self.write_credentials(
            params,
            "tmdb",
            &[
                ("apiKey", "api_key"),
                ("readAccessToken", "read_access_token"),
            ],
        )?;
        self.store
            .set_setting("tmdb.config", &encode(config)?.to_string())?;
        self.tmdb.set_config(effective)?;
        Ok(json!({"configured":self.tmdb_configured()?}))
    }

    pub(super) fn clear_tmdb_credentials(&self) -> Result<Value, IrisError> {
        let flights = swr::lock_flights();
        flights.invalidate(self)?;

        self.write_credentials(
            &json!({"apiKey":null,"readAccessToken":null}),
            "tmdb",
            &[
                ("apiKey", "api_key"),
                ("readAccessToken", "read_access_token"),
            ],
        )?;

        Ok(json!({"configured":false}))
    }

    pub(super) fn set_catalog_preferences(&self, params: &Value) -> Result<Value, IrisError> {
        let value = crate::normalize_setting("catalogPreferences", params.to_string())?;
        let flights = swr::lock_flights();
        flights.invalidate(self)?;
        self.store.set_setting("catalogPreferences", &value)?;
        let effective =
            effective_tmdb_config(&self.store, load_setting(&self.store, "tmdb.config")?)?;
        self.tmdb.set_config(effective)?;
        Ok(json!({"saved":true}))
    }
}
