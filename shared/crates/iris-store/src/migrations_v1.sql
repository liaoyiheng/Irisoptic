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
CREATE INDEX IF NOT EXISTS idx_favorites_added_at ON favorites (added_at_ms DESC);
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
CREATE INDEX IF NOT EXISTS idx_watch_history_updated_at ON watch_history (updated_at_ms DESC);
CREATE TABLE IF NOT EXISTS search_history (
    keyword TEXT PRIMARY KEY,
    updated_at_ms INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_search_history_updated_at ON search_history (updated_at_ms DESC);
CREATE TABLE IF NOT EXISTS app_settings (
    key TEXT PRIMARY KEY,
    value TEXT NOT NULL
);
