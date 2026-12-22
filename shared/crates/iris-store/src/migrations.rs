use iris_model::{Clock, SystemClock};
use rusqlite::{Connection, Transaction, TransactionBehavior, params};

use crate::favorites::{decode_legacy_catalog_key, write_catalog_favorite};

const V1: &str = include_str!("migrations_v1.sql");
const V2: &str = include_str!("migrations_v2.sql");
const V3: &str = include_str!("migrations_v3.sql");
const V4: &str = include_str!("migrations_v4.sql");
const V5: &str = include_str!("migrations_v5.sql");
const V6: &str = include_str!("migrations_v6.sql");
const LATEST_VERSION: i64 = 6;

pub(crate) fn run_migrations(conn: &mut Connection) -> rusqlite::Result<()> {
    for (version, sql) in [(1, V1), (2, V2), (3, V3), (4, V4), (5, V5), (6, V6)] {
        let tx = conn.transaction_with_behavior(TransactionBehavior::Immediate)?;
        tx.execute_batch(
            "CREATE TABLE IF NOT EXISTS schema_migrations (
            version INTEGER PRIMARY KEY, applied_at_ms INTEGER NOT NULL
        )",
        )?;
        let latest: i64 = tx.query_row(
            "SELECT COALESCE(MAX(version), 0) FROM schema_migrations",
            [],
            |row| row.get(0),
        )?;
        if latest > LATEST_VERSION {
            return Err(rusqlite::Error::InvalidQuery);
        }
        if latest >= version {
            tx.commit()?;
            continue;
        }
        if version == 3 {
            // Databases shipped by the earlier V2 writer can predate the new V2 tables.
            tx.execute_batch(V2)?;
            backfill_live_history(&tx)?;
        }
        if version == 5
            && !tx
                .prepare(
                    "SELECT 1 FROM pragma_table_info('iptv_sources') WHERE name='epg_offset_hours'",
                )?
                .exists([])?
        {
            tx.execute_batch(
                "ALTER TABLE iptv_sources ADD COLUMN epg_offset_hours INTEGER NOT NULL
                DEFAULT 0 CHECK(epg_offset_hours BETWEEN -12 AND 12)",
            )?;
        }
        tx.execute_batch(sql)?;
        if version == 3 {
            backfill_catalog_favorites(&tx)?;
        }
        tx.execute(
            "INSERT INTO schema_migrations VALUES (?1, ?2)",
            params![version, SystemClock::default().now_ms()],
        )?;
        tx.commit()?;
    }
    Ok(())
}

fn backfill_catalog_favorites(tx: &Transaction<'_>) -> rusqlite::Result<()> {
    let mut statement = tx.prepare(
        "SELECT config_id, site_key, item_id, title, poster_url, added_at_ms FROM favorites
        WHERE (config_id = 'builtin-tmdb' AND site_key = 'tmdb')
           OR (config_id = 'builtin-bangumi' AND site_key = 'bangumi')",
    )?;
    let rows = statement
        .query_map([], |row| {
            Ok((
                iris_model::MediaKey {
                    config_id: row.get(0)?,
                    site_key: row.get(1)?,
                    item_id: row.get(2)?,
                },
                row.get::<_, String>(3)?,
                row.get::<_, Option<String>>(4)?,
                row.get::<_, i64>(5)?,
            ))
        })?
        .collect::<rusqlite::Result<Vec<_>>>()?;
    for (media_key, title, poster_url, added_at_ms) in rows {
        let Some(key) = decode_legacy_catalog_key(&media_key) else {
            continue;
        };
        write_catalog_favorite(
            tx,
            &iris_model::CatalogFavoriteRecord {
                key,
                title,
                poster_url,
                added_at_ms,
            },
            true,
        )?;
        tx.execute(
            "DELETE FROM favorites WHERE (config_id, site_key, item_id) = (?1, ?2, ?3)",
            params![media_key.config_id, media_key.site_key, media_key.item_id],
        )?;
    }
    Ok(())
}

fn backfill_live_history(tx: &Transaction<'_>) -> rusqlite::Result<()> {
    let legacy_exists: bool = tx.query_row("SELECT EXISTS(SELECT 1 FROM sqlite_schema WHERE name='live_watch_history' AND type='table')", [], |row| row.get(0))?;
    if legacy_exists {
        tx.execute_batch("INSERT INTO live_history(platform, room_id, anchor_name, title, cover_url, watched_at_ms)
            SELECT platform, room_id, anchor_name, title, NULLIF(cover_url, ''), watched_at_ms
            FROM live_watch_history WHERE platform IN ('bilibili', 'huya', 'douyu') ORDER BY watched_at_ms DESC, id
            ON CONFLICT(platform, room_id) DO UPDATE SET anchor_name = excluded.anchor_name,
              title = excluded.title, cover_url = excluded.cover_url, watched_at_ms = excluded.watched_at_ms
            WHERE excluded.watched_at_ms > live_history.watched_at_ms")?;
    }
    Ok(())
}

#[cfg(test)]
#[path = "migration_tests.rs"]
mod tests;
