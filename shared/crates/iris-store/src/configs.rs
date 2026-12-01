use iris_model::{ConfigCandidate, ConfigDocumentKind, ConfigRecord, IrisError};
use rusqlite::{OptionalExtension, Row, params};

use crate::{IrisStore, SiteOverride, bool_to_i64, i64_to_bool, map_db_err};

impl IrisStore {
    /// Inserts or updates a configuration record alongside its parsed candidate payload.
    /// If `record.active` is `true`, all other configurations are deactivated within the same transaction.
    pub fn upsert_config(
        &self,
        record: &ConfigRecord,
        candidate: &ConfigCandidate,
    ) -> Result<(), IrisError> {
        if record.id.trim().is_empty() {
            return Err(IrisError::InvalidInput("config id cannot be empty".into()));
        }

        let raw_candidate_json = serde_json::to_string(candidate)
            .map_err(|err| IrisError::Storage(format!("serialize config candidate: {err}")))?;
        let kind_str = config_kind_to_str(record.kind);

        let mut conn = self.lock_conn()?;
        let tx = conn.transaction().map_err(map_db_err)?;

        if record.active {
            tx.execute(
                "UPDATE configs SET active = 0 WHERE id != ?1",
                params![record.id],
            )
            .map_err(map_db_err)?;
        }

        tx.execute(
            "INSERT INTO configs (
                id, name, source_url, kind, active, raw_candidate_json, updated_at_ms, last_error
            ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)
            ON CONFLICT(id) DO UPDATE SET
                name = excluded.name,
                source_url = excluded.source_url,
                kind = excluded.kind,
                active = excluded.active,
                raw_candidate_json = excluded.raw_candidate_json,
                updated_at_ms = excluded.updated_at_ms,
                last_error = excluded.last_error",
            params![
                record.id,
                record.name,
                record.source_url,
                kind_str,
                bool_to_i64(record.active),
                raw_candidate_json,
                record.updated_at_ms,
                record.last_error,
            ],
        )
        .map_err(map_db_err)?;

        tx.commit().map_err(map_db_err)?;
        Ok(())
    }

    /// Lists all stored configuration records, with the active config first and newest updates next.
    pub fn list_configs(&self) -> Result<Vec<ConfigRecord>, IrisError> {
        let conn = self.lock_conn()?;
        let mut stmt = conn
            .prepare(
                "SELECT id, name, source_url, kind, active, updated_at_ms, last_error
                 FROM configs
                 ORDER BY active DESC, updated_at_ms DESC, id ASC",
            )
            .map_err(map_db_err)?;

        let rows = stmt
            .query_map([], row_to_config_record)
            .map_err(map_db_err)?;

        let mut records = Vec::new();
        for row in rows {
            records.push(row.map_err(map_db_err)?);
        }
        Ok(records)
    }

    /// Returns the currently active configuration record and its deserialized candidate, if any.
    pub fn get_active_config(&self) -> Result<Option<(ConfigRecord, ConfigCandidate)>, IrisError> {
        let conn = self.lock_conn()?;
        let mut stmt = conn
            .prepare(
                "SELECT id, name, source_url, kind, active, updated_at_ms, last_error, raw_candidate_json
                 FROM configs
                 WHERE active = 1
                 ORDER BY updated_at_ms DESC
                 LIMIT 1",
            )
            .map_err(map_db_err)?;

        let row = stmt
            .query_row([], |row| {
                let record = row_to_config_record(row)?;
                let raw_json: String = row.get(7)?;
                Ok((record, raw_json))
            })
            .optional()
            .map_err(map_db_err)?;

        match row {
            Some((record, raw_json)) => {
                let candidate: ConfigCandidate =
                    serde_json::from_str(&raw_json).map_err(|err| {
                        IrisError::Storage(format!("deserialize config candidate: {err}"))
                    })?;
                Ok(Some((record, candidate)))
            }
            None => Ok(None),
        }
    }

    /// Atomically marks `config_id` as the sole active configuration.
    pub fn set_active_config(&self, config_id: &str) -> Result<(), IrisError> {
        if config_id.trim().is_empty() {
            return Err(IrisError::InvalidInput("config id cannot be empty".into()));
        }

        let mut conn = self.lock_conn()?;
        let tx = conn.transaction().map_err(map_db_err)?;

        tx.execute("UPDATE configs SET active = 0", [])
            .map_err(map_db_err)?;
        let changed = tx
            .execute(
                "UPDATE configs SET active = 1 WHERE id = ?1",
                params![config_id],
            )
            .map_err(map_db_err)?;

        if changed == 0 {
            return Err(IrisError::InvalidInput(format!(
                "config not found: {config_id}"
            )));
        }

        tx.commit().map_err(map_db_err)?;
        Ok(())
    }

    /// Deletes a configuration and its associated site overrides in a single transaction.
    pub fn delete_config(&self, config_id: &str) -> Result<(), IrisError> {
        let mut conn = self.lock_conn()?;
        let tx = conn.transaction().map_err(map_db_err)?;

        tx.execute(
            "DELETE FROM site_overrides WHERE config_id = ?1",
            params![config_id],
        )
        .map_err(map_db_err)?;
        tx.execute("DELETE FROM configs WHERE id = ?1", params![config_id])
            .map_err(map_db_err)?;

        tx.commit().map_err(map_db_err)?;
        Ok(())
    }

    /// Sets the enabled flag for a site within a configuration, preserving other override columns.
    pub fn set_site_enabled(
        &self,
        config_id: &str,
        site_key: &str,
        enabled: bool,
    ) -> Result<(), IrisError> {
        if config_id.trim().is_empty() || site_key.trim().is_empty() {
            return Err(IrisError::InvalidInput(
                "config_id and site_key cannot be empty".into(),
            ));
        }

        let conn = self.lock_conn()?;
        conn.execute(
            "INSERT INTO site_overrides (config_id, site_key, enabled)
             VALUES (?1, ?2, ?3)
             ON CONFLICT(config_id, site_key) DO UPDATE SET
                 enabled = excluded.enabled",
            params![config_id, site_key, bool_to_i64(enabled)],
        )
        .map_err(map_db_err)?;
        Ok(())
    }

    /// Lists all persisted site overrides for the given configuration.
    pub fn get_site_overrides(&self, config_id: &str) -> Result<Vec<SiteOverride>, IrisError> {
        let conn = self.lock_conn()?;
        let mut stmt = conn
            .prepare(
                "SELECT config_id, site_key, enabled, searchable, quick_search
                 FROM site_overrides
                 WHERE config_id = ?1
                 ORDER BY site_key ASC",
            )
            .map_err(map_db_err)?;

        let rows = stmt
            .query_map(params![config_id], |row| {
                let enabled: i64 = row.get(2)?;
                let searchable: Option<i64> = row.get(3)?;
                let quick_search: Option<i64> = row.get(4)?;
                Ok(SiteOverride {
                    config_id: row.get(0)?,
                    site_key: row.get(1)?,
                    enabled: i64_to_bool(enabled),
                    searchable: searchable.map(i64_to_bool),
                    quick_search: quick_search.map(i64_to_bool),
                })
            })
            .map_err(map_db_err)?;

        let mut overrides = Vec::new();
        for row in rows {
            overrides.push(row.map_err(map_db_err)?);
        }
        Ok(overrides)
    }
}

fn row_to_config_record(row: &Row<'_>) -> rusqlite::Result<ConfigRecord> {
    let kind_str: String = row.get(3)?;
    let kind = config_kind_from_str(&kind_str).ok_or_else(|| {
        rusqlite::Error::FromSqlConversionFailure(
            3,
            rusqlite::types::Type::Text,
            format!("unknown config kind: {kind_str}").into(),
        )
    })?;
    let active: i64 = row.get(4)?;

    Ok(ConfigRecord {
        id: row.get(0)?,
        name: row.get(1)?,
        source_url: row.get(2)?,
        kind,
        active: i64_to_bool(active),
        updated_at_ms: row.get(5)?,
        last_error: row.get(6)?,
    })
}

fn config_kind_to_str(kind: ConfigDocumentKind) -> &'static str {
    match kind {
        ConfigDocumentKind::SubscriptionIndex => "subscription_index",
        ConfigDocumentKind::TvboxConfig => "tvbox_config",
        ConfigDocumentKind::IptvM3u => "iptv_m3u",
        ConfigDocumentKind::TvboxTxt => "tvbox_txt",
        ConfigDocumentKind::Unsupported => "unsupported",
    }
}

fn config_kind_from_str(value: &str) -> Option<ConfigDocumentKind> {
    match value {
        "subscription_index" => Some(ConfigDocumentKind::SubscriptionIndex),
        "tvbox_config" => Some(ConfigDocumentKind::TvboxConfig),
        "iptv_m3u" => Some(ConfigDocumentKind::IptvM3u),
        "tvbox_txt" => Some(ConfigDocumentKind::TvboxTxt),
        "unsupported" => Some(ConfigDocumentKind::Unsupported),
        _ => None,
    }
}
