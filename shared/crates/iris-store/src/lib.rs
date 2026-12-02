mod configs;
mod media;
mod migrations;

#[cfg(test)]
mod tests;

use std::path::Path;
use std::sync::{Mutex, MutexGuard};

use iris_model::IrisError;
use rusqlite::Connection;
use serde::{Deserialize, Serialize};

/// Per-site override flags persisted for a specific configuration.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SiteOverride {
    pub config_id: String,
    pub site_key: String,
    pub enabled: bool,
    pub searchable: Option<bool>,
    pub quick_search: Option<bool>,
}

/// Thread-safe SQLite persistence store shared across Android and Windows clients.
#[derive(Debug)]
pub struct IrisStore {
    conn: Mutex<Connection>,
}

impl IrisStore {
    /// Opens a file-backed SQLite database in WAL mode with foreign keys enabled
    /// and executes idempotent schema migrations.
    pub fn open(path: impl AsRef<Path>) -> Result<Self, IrisError> {
        let path = path.as_ref();
        if let Some(parent) = path.parent()
            && !parent.as_os_str().is_empty()
        {
            std::fs::create_dir_all(parent).map_err(|err| {
                IrisError::Storage(format!("create parent directory failed: {err}"))
            })?;
        }

        let mut conn = Connection::open(path).map_err(map_db_err)?;
        configure_connection(&conn, true)?;
        migrations::run_migrations(&mut conn)?;

        Ok(Self {
            conn: Mutex::new(conn),
        })
    }

    /// Opens an in-memory SQLite database with foreign keys enabled and schema migrated.
    pub fn open_in_memory() -> Result<Self, IrisError> {
        let mut conn = Connection::open_in_memory().map_err(map_db_err)?;
        configure_connection(&conn, false)?;
        migrations::run_migrations(&mut conn)?;

        Ok(Self {
            conn: Mutex::new(conn),
        })
    }

    pub(crate) fn lock_conn(&self) -> Result<MutexGuard<'_, Connection>, IrisError> {
        self.conn
            .lock()
            .map_err(|err| IrisError::Storage(format!("database mutex poisoned: {err}")))
    }
}

fn configure_connection(conn: &Connection, enable_wal: bool) -> Result<(), IrisError> {
    conn.pragma_update(None, "foreign_keys", "ON")
        .map_err(map_db_err)?;
    conn.pragma_update(None, "busy_timeout", 5000_i64)
        .map_err(map_db_err)?;
    conn.pragma_update(None, "synchronous", "NORMAL")
        .map_err(map_db_err)?;
    conn.pragma_update(None, "cache_size", -16384_i64)
        .map_err(map_db_err)?;
    conn.pragma_update(None, "temp_store", "MEMORY")
        .map_err(map_db_err)?;
    if enable_wal {
        let mode: String = conn
            .pragma_update_and_check(None, "journal_mode", "WAL", |row| row.get(0))
            .map_err(map_db_err)?;
        if !mode.eq_ignore_ascii_case("wal") {
            tracing::warn!(journal_mode = %mode, "sqlite did not enter WAL mode");
        }
    }
    Ok(())
}

pub(crate) fn map_db_err(err: rusqlite::Error) -> IrisError {
    IrisError::Storage(err.to_string())
}

pub(crate) fn bool_to_i64(value: bool) -> i64 {
    if value { 1 } else { 0 }
}

pub(crate) fn i64_to_bool(value: i64) -> bool {
    value != 0
}
