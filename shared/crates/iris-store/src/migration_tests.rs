use super::*;
use iris_model::CatalogProvider;

use crate::IrisStore;

#[test]
fn idempotent_migrations_and_wal_reopen() {
    let directory = tempfile::tempdir().unwrap();
    let path = directory.path().join("fixture.db");
    let first = IrisStore::open(&path).unwrap();
    first.set_setting("fixture", "persistent").unwrap();
    let second = IrisStore::open(&path).unwrap();
    assert_eq!(
        second.get_setting("fixture").unwrap().as_deref(),
        Some("persistent")
    );
    let conn = second.connection.lock();
    let journal: String = conn
        .query_row("PRAGMA journal_mode", [], |row| row.get(0))
        .unwrap();
    assert_eq!(journal, "wal");
    let timeout: i64 = conn
        .query_row("PRAGMA busy_timeout", [], |row| row.get(0))
        .unwrap();
    assert_eq!(timeout, 5_000);
    let foreign_keys: bool = conn
        .query_row("PRAGMA foreign_keys", [], |row| row.get(0))
        .unwrap();
    assert!(foreign_keys);
    let versions: Vec<i64> = conn
        .prepare("SELECT version FROM schema_migrations ORDER BY version")
        .unwrap()
        .query_map([], |row| row.get(0))
        .unwrap()
        .collect::<rusqlite::Result<_>>()
        .unwrap();
    assert_eq!(versions, [1, 2, 3, 4, 5, 6]);
}

#[test]
fn v3_upgrade_preserves_38_history_rows_settings_and_cache() {
    let directory = tempfile::tempdir().unwrap();
    let path = directory.path().join("v3.db");
    let conn = Connection::open(&path).unwrap();
    conn.execute_batch(
        "CREATE TABLE schema_migrations(version INTEGER PRIMARY KEY, applied_at_ms INTEGER NOT NULL);
         INSERT INTO schema_migrations VALUES (1, 1), (2, 2), (3, 3);",
    )
    .unwrap();
    for sql in [V1, V2, V3] {
        conn.execute_batch(sql).unwrap();
    }
    conn.execute(
        "INSERT INTO app_settings(key, value) VALUES ('fixture', 'persistent')",
        [],
    )
    .unwrap();
    for i in 1..=38 {
        conn.execute("INSERT INTO watch_history (config_id,site_key,item_id,title,line_key,episode_key,episode_name,position_ms,duration_ms,updated_at_ms,site_name,pack_name)
            VALUES ('pack','site',?1,'Title','line','ep','Episode',?1,999,?1,'Site','Pack')", [i]).unwrap();
    }
    drop(conn);

    let store = IrisStore::open(&path).unwrap();
    let rows = store.list_watch_history_keyset(None, 50).unwrap();
    assert_eq!(rows.len(), 38);
    for (row, i) in rows.iter().zip((1..=38).rev()) {
        assert_eq!(row.media_key.item_id, i.to_string());
        assert_eq!(row.position_ms, i);
        assert_eq!(row.site_name.as_deref(), Some("Site"));
        assert_eq!(row.pack_name.as_deref(), Some("Pack"));
        assert!(row.file_id.is_none() && row.file_name.is_none());
        assert!(row.season_number.is_none() && row.episode_number.is_none());
        assert!(row.catalog_key.is_none());
    }
    store.put_catalog_cache("key", "{}", 10, 5, 10).unwrap();
    drop(store);

    let reopened = IrisStore::open(&path).unwrap();
    assert_eq!(
        reopened.get_setting("fixture").unwrap().as_deref(),
        Some("persistent")
    );
    assert!(matches!(
        reopened.get_catalog_cache("key", 11).unwrap(),
        crate::CatalogCacheLookup::Fresh(_)
    ));
    let conn = reopened.connection.lock();
    conn.execute_batch(V4).unwrap();
    let count: i64 = conn
        .query_row(
            "SELECT count(*) FROM catalog_cache INDEXED BY idx_catalog_cache_saved_at",
            [],
            |row| row.get(0),
        )
        .unwrap();
    assert_eq!(count, 1);
}

#[test]
fn v1_to_v2_to_v3_migration_and_rollback_safety() {
    let directory = tempfile::tempdir().unwrap();
    for version in [1, 2] {
        let path = directory.path().join(format!("fixture-v{version}.db"));
        let conn = Connection::open(&path).unwrap();
        seed_legacy(&conn, version);
        assert!(IrisStore::open(&path).is_err());
        assert_rolled_back(&conn);
        conn.execute_batch("DROP TRIGGER fail_registration")
            .unwrap();
        drop(conn);
        let store = IrisStore::open(&path).unwrap();
        verify_migrated(&store, version);
        drop(store);
        verify_migrated(&IrisStore::open(&path).unwrap(), version);
    }
}

fn seed_legacy(conn: &Connection, version: i64) {
    conn.execute_batch("CREATE TABLE schema_migrations(version INTEGER PRIMARY KEY, applied_at_ms INTEGER NOT NULL);
        INSERT INTO schema_migrations VALUES (1, 1);").unwrap();
    conn.execute_batch(V1).unwrap();
    if version == 2 {
        conn.execute_batch("INSERT INTO schema_migrations VALUES (2, 2);
            CREATE TABLE live_watch_history(id TEXT PRIMARY KEY, platform TEXT NOT NULL, room_id TEXT NOT NULL,
                anchor_name TEXT NOT NULL, title TEXT NOT NULL, cover_url TEXT NOT NULL, watched_at_ms INTEGER NOT NULL);
            INSERT INTO live_watch_history VALUES ('x','huya','42','Anchor','Room','',5), ('y','huya','42','Anchor','Recent','',6);").unwrap();
    }
    conn.execute_batch("INSERT INTO favorites VALUES
        ('builtin-tmdb','tmdb','movie:42','Movie',NULL,NULL,11),
        ('builtin-tmdb','tmdb','tv:42','TV',NULL,NULL,12),
        ('builtin-bangumi','bangumi','42','Anime',NULL,NULL,13),
        ('builtin-tmdb','tmdb','movie:042','Unknown format',NULL,NULL,14),
        ('unrelated','tmdb','movie:42','Unrelated',NULL,NULL,15),
        ('source-pack','zz','42','Legacy',NULL,NULL,16);
        INSERT INTO site_overrides VALUES ('source-pack','zz',1,1,NULL);
        INSERT INTO configs VALUES ('source-pack','Legacy','https://example.invalid/source','legacy',1,'{}',1,NULL);
        CREATE TRIGGER fail_registration BEFORE INSERT ON schema_migrations WHEN new.version = 3
            BEGIN SELECT RAISE(ABORT, 'deliberate interruption after backfill'); END;").unwrap();
    for id in 0..120 {
        let config_id = if id == 119 {
            "other-config"
        } else {
            "source-pack"
        };
        conn.execute("INSERT INTO watch_history VALUES (?1,'zz',?2,'Fixture',NULL,'main','ep1','First',5,50,3)",
            params![config_id, (id % 119).to_string()]).unwrap();
    }
}

fn assert_rolled_back(conn: &Connection) {
    let version: i64 = conn
        .query_row("SELECT MAX(version) FROM schema_migrations", [], |row| {
            row.get(0)
        })
        .unwrap();
    assert_eq!(version, 2);
    let exists: bool = conn
        .query_row(
            "SELECT EXISTS(SELECT 1 FROM sqlite_schema WHERE name = 'catalog_favorites')",
            [],
            |row| row.get(0),
        )
        .unwrap();
    assert!(!exists);
    let source_rows: i64 = conn
        .query_row("SELECT COUNT(*) FROM favorites", [], |row| row.get(0))
        .unwrap();
    assert_eq!(source_rows, 6);
    let history_rows: i64 = conn
        .query_row("SELECT COUNT(*) FROM watch_history", [], |row| row.get(0))
        .unwrap();
    assert_eq!(history_rows, 120);
}

fn verify_migrated(store: &IrisStore, previous_version: i64) {
    assert_eq!(
        store
            .list_catalog_favorites(CatalogProvider::Tmdb, None, 10)
            .unwrap()
            .len(),
        2
    );
    assert_eq!(
        store
            .list_catalog_favorites(CatalogProvider::Bangumi, None, 10)
            .unwrap()[0]
            .added_at_ms,
        13
    );
    assert_eq!(store.list_source_favorites(10).unwrap().len(), 3);
    assert_eq!(store.list_site_overrides("source-pack").unwrap().len(), 1);
    assert!(
        store
            .get_vod_pack_identity("source-pack")
            .unwrap()
            .is_none()
    );
    let history = store.list_watch_history_keyset(None, 200).unwrap();
    assert_eq!(history.len(), 120);
    assert!(
        history
            .iter()
            .all(|row| row.line_name == "main" && row.position_ms == 5)
    );
    assert_eq!(
        history
            .iter()
            .filter(|row| row.media_key.item_id == "0")
            .count(),
        2
    );
    if previous_version == 2 {
        let live = store.list_live_history(10).unwrap();
        assert_eq!(live.len(), 1);
        assert_eq!(live[0].title, "Recent");
    }
    let conn = store.connection.lock();
    let integrity: String = conn
        .query_row("PRAGMA integrity_check", [], |row| row.get(0))
        .unwrap();
    assert_eq!(integrity, "ok");
    assert!(
        !conn
            .prepare("PRAGMA foreign_key_check")
            .unwrap()
            .query([])
            .unwrap()
            .next()
            .unwrap()
            .is_some()
    );
}

#[test]
fn v5_preserves_existing_sources_and_replays_safely() {
    let mut conn = Connection::open_in_memory().unwrap();
    conn.execute_batch(V1).unwrap();
    conn.execute_batch(V2).unwrap();
    conn.execute_batch("CREATE TABLE schema_migrations(version INTEGER PRIMARY KEY, applied_at_ms INTEGER NOT NULL);
        INSERT INTO schema_migrations VALUES (4, 1);
        INSERT INTO iptv_sources VALUES ('a','Name','url',NULL,1,123);").unwrap();
    run_migrations(&mut conn).unwrap();
    let read =
        |conn: &Connection| {
            conn.query_row(
        "SELECT epg_offset_hours FROM iptv_sources WHERE source_id='a' AND updated_at_ms=123",
        [], |row| row.get::<_,i32>(0)).unwrap()
        };
    assert_eq!(read(&conn), 0);
    conn.execute_batch("UPDATE iptv_sources SET epg_offset_hours = 2;").unwrap();
    run_migrations(&mut conn).unwrap();
    assert_eq!(read(&conn), 2);
}
