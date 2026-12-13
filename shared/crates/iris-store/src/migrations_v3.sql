CREATE TABLE catalog_favorites (
    provider TEXT NOT NULL,
    kind TEXT NOT NULL,
    provider_id TEXT NOT NULL,
    title TEXT NOT NULL,
    poster_url TEXT,
    added_at_ms INTEGER NOT NULL,
    PRIMARY KEY (provider, kind, provider_id),
    CHECK ((provider = 'tmdb' AND kind IN ('movie','tv')) OR
           (provider = 'bangumi' AND kind = 'subject')),
    CHECK (provider_id GLOB '[1-9]*' AND provider_id NOT GLOB '*[^0-9]*')
);
CREATE INDEX idx_catalog_favorites_list ON catalog_favorites(provider, added_at_ms DESC, kind, provider_id);
CREATE TABLE vod_pack_identity (
    config_id TEXT NOT NULL PRIMARY KEY,
    pack_id TEXT NOT NULL,
    subscription_fingerprint BLOB NOT NULL,
    pack_name TEXT NOT NULL,
    UNIQUE (pack_id, subscription_fingerprint)
);
ALTER TABLE favorites ADD COLUMN site_name TEXT;
ALTER TABLE favorites ADD COLUMN pack_name TEXT;
ALTER TABLE watch_history ADD COLUMN site_name TEXT;
ALTER TABLE watch_history ADD COLUMN pack_name TEXT;
ALTER TABLE watch_history ADD COLUMN line_name TEXT NOT NULL DEFAULT '';
UPDATE watch_history SET line_name = line_key;
ALTER TABLE watch_history ADD COLUMN history_scope TEXT NOT NULL DEFAULT 'drama'
    CHECK (history_scope IN ('drama','anime'));
ALTER TABLE watch_history ADD COLUMN thumb_ref TEXT;
ALTER TABLE watch_history ADD COLUMN thumb_position_ms INTEGER;
ALTER TABLE watch_history ADD COLUMN checkpoint_id TEXT;
CREATE INDEX idx_watch_history_cursor ON watch_history(updated_at_ms DESC, config_id, site_key, item_id);
CREATE INDEX idx_watch_history_scope_cursor ON watch_history(history_scope, updated_at_ms DESC, config_id, site_key, item_id);
CREATE TABLE vod_history_writer (
    config_id TEXT NOT NULL,
    site_key TEXT NOT NULL,
    item_id TEXT NOT NULL,
    load_token TEXT NOT NULL,
    last_seq INTEGER NOT NULL DEFAULT -1,
    started INTEGER NOT NULL DEFAULT 0 CHECK (started IN (0,1)),
    target_json TEXT NOT NULL,
    PRIMARY KEY (config_id, site_key, item_id)
);
