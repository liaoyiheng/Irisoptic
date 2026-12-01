use std::time::{SystemTime, UNIX_EPOCH};

use iris_model::IrisError;
use rusqlite::{Connection, params};

use crate::map_db_err;

struct Migration {
    version: i64,
    sql: &'static str,
}

const MIGRATIONS: &[Migration] = &[Migration {
    version: 1,
    sql: r#"
CREATE TABLE IF NOT EXISTS configs (
    id TEXT PRIMARY KEY,
    name TEXT NOT NULL,
    source_url TEXT NOT NULL,
    kind TEXT NOT NULL,
    active INTEGER NOT NULL DEFAULT 0,
    raw_candidate_json TEXT NOT NULL,
    updated_at_ms INTEGER NOT NULL,
    last_error TEXT
);

CREATE TABLE IF NOT EXISTS site_overrides (
    config_id TEXT NOT NULL,
    site_key TEXT NOT NULL,
    enabled INTEGER NOT NULL,
    searchable INTEGER,
    quick_search INTEGER,
    PRIMARY KEY (config_id, site_key)
);

CREATE TABLE IF NOT EXISTS favorites (
    config_id TEXT NOT NULL,
    site_key TEXT NOT NULL,
    item_id TEXT NOT NULL,
    title TEXT NOT NULL,
    poster_url TEXT,
    remarks TEXT,
    added_at_ms INTEGER NOT NULL,
    PRIMARY KEY (config_id, site_key, item_id)
);

CREATE INDEX IF NOT EXISTS idx_favorites_added_at
    ON favorites (added_at_ms DESC);

CREATE TABLE IF NOT EXISTS watch_history (
    config_id TEXT NOT NULL,
    site_key TEXT NOT NULL,
    item_id TEXT NOT NULL,
    title TEXT NOT NULL,
    poster_url TEXT,
    line_key TEXT NOT NULL,
    episode_key TEXT NOT NULL,
    episode_name TEXT NOT NULL,
    position_ms INTEGER NOT NULL,
    duration_ms INTEGER,
    updated_at_ms INTEGER NOT NULL,
    PRIMARY KEY (config_id, site_key, item_id)
);

CREATE INDEX IF NOT EXISTS idx_watch_history_updated_at
    ON watch_history (updated_at_ms DESC);

CREATE TABLE IF NOT EXISTS search_history (
    keyword TEXT PRIMARY KEY,
    updated_at_ms INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_search_history_updated_at
    ON search_history (updated_at_ms DESC);

CREATE TABLE IF NOT EXISTS app_settings (
    key TEXT PRIMARY KEY,
    value TEXT NOT NULL
);
"#,
}];

pub(crate) fn run_migrations(conn: &mut Connection) -> Result<(), IrisError> {
    conn.execute_batch(
        "CREATE TABLE IF NOT EXISTS schema_migrations (
            version INTEGER PRIMARY KEY,
            applied_at_ms INTEGER NOT NULL
        );",
    )
    .map_err(map_db_err)?;

    for migration in MIGRATIONS {
        let already_applied: bool = conn
            .query_row(
                "SELECT EXISTS(SELECT 1 FROM schema_migrations WHERE version = ?1)",
                params![migration.version],
                |row| row.get::<_, i64>(0),
            )
            .map_err(map_db_err)?
            != 0;

        if already_applied {
            continue;
        }

        let tx = conn.transaction().map_err(map_db_err)?;
        tx.execute_batch(migration.sql).map_err(map_db_err)?;
        tx.execute(
            "INSERT INTO schema_migrations (version, applied_at_ms) VALUES (?1, ?2)",
            params![migration.version, now_epoch_ms()],
        )
        .map_err(map_db_err)?;
        tx.commit().map_err(map_db_err)?;
    }

    Ok(())
}

fn now_epoch_ms() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| i64::try_from(d.as_millis()).unwrap_or(i64::MAX))
        .unwrap_or(0)
}
