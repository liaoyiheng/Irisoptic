CREATE TABLE IF NOT EXISTS catalog_cache (
    cache_key TEXT PRIMARY KEY,
    payload_json TEXT NOT NULL,
    saved_at_ms INTEGER NOT NULL,
    soft_ttl_ms INTEGER NOT NULL,
    hard_ttl_ms INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_catalog_cache_saved_at
    ON catalog_cache(saved_at_ms ASC);
