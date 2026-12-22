mod backup;
mod catalog_cache;
mod favorites;
mod history;
mod iptv_store;
mod live_store;
mod migrations;
mod pan_store;
mod settings;

pub use IrisStore as Store;
pub use catalog_cache::{CatalogCacheEntry, CatalogCacheLookup};
pub use settings::SiteOverride;

use std::path::Path;
use std::time::Duration;

use iris_model::{ErrorCode, IrisError};
use parking_lot::Mutex;
use rusqlite::{Connection, Row, Transaction, TransactionBehavior};
use serde::{Serialize, de::DeserializeOwned};

pub struct IrisStore {
    connection: Mutex<Connection>,
}

type StoreResult<T> = Result<T, IrisError>;

impl IrisStore {
    pub fn open(path: impl AsRef<Path>) -> StoreResult<Self> {
        Self::initialize(Connection::open(path).map_err(storage_error)?, true)
    }

    pub fn open_in_memory() -> StoreResult<Self> {
        Self::initialize(Connection::open_in_memory().map_err(storage_error)?, false)
    }

    fn initialize(mut connection: Connection, file_database: bool) -> StoreResult<Self> {
        connection
            .busy_timeout(Duration::from_millis(5_000))
            .map_err(storage_error)?;
        connection
            .pragma_update(None, "foreign_keys", true)
            .map_err(storage_error)?;
        if file_database {
            let mode: String = connection
                .query_row("PRAGMA journal_mode = WAL", [], |row| row.get(0))
                .map_err(storage_error)?;
            if !mode.eq_ignore_ascii_case("wal") {
                return Err(IrisError::new(
                    ErrorCode::Storage,
                    "Could not enable SQLite WAL",
                ));
            }
        }
        migrations::run_migrations(&mut connection).map_err(storage_error)?;
        Ok(Self {
            connection: Mutex::new(connection),
        })
    }

    fn write<T>(
        &self,
        write: impl FnOnce(&Transaction<'_>) -> rusqlite::Result<T>,
    ) -> StoreResult<T> {
        let mut connection = self.connection.lock();
        let tx = connection
            .transaction_with_behavior(TransactionBehavior::Immediate)
            .map_err(storage_error)?;
        let result = write(&tx).map_err(storage_error)?;
        tx.commit().map_err(storage_error)?;
        Ok(result)
    }
}

fn storage_error(error: rusqlite::Error) -> IrisError {
    use rusqlite::ErrorCode as SqliteCode;
    let retryable = error
        .sqlite_error_code()
        .is_some_and(|code| matches!(code, SqliteCode::DatabaseBusy | SqliteCode::DatabaseLocked));
    IrisError::new(
        ErrorCode::Storage,
        if retryable {
            "SQLite database is busy"
        } else {
            "SQLite operation failed"
        },
    )
    .retryable(retryable)
}

fn decode_column<T>(row: &Row<'_>, column: usize) -> rusqlite::Result<T>
where
    T: std::str::FromStr<Err = IrisError>,
{
    row.get::<_, String>(column)?.parse().map_err(|error| {
        rusqlite::Error::FromSqlConversionFailure(
            column,
            rusqlite::types::Type::Text,
            Box::new(error),
        )
    })
}

fn encode_json(value: &impl Serialize) -> rusqlite::Result<String> {
    serde_json::to_string(value)
        .map_err(|error| rusqlite::Error::ToSqlConversionFailure(Box::new(error)))
}

fn decode_json<T: DeserializeOwned>(column: usize, value: &str) -> rusqlite::Result<T> {
    serde_json::from_str(value).map_err(|error| {
        rusqlite::Error::FromSqlConversionFailure(
            column,
            rusqlite::types::Type::Text,
            Box::new(error),
        )
    })
}
