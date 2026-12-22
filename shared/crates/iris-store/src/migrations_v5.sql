CREATE TABLE IF NOT EXISTS iptv_channel_mappings (
    source_id TEXT NOT NULL REFERENCES iptv_sources(source_id) ON DELETE CASCADE,
    channel_id TEXT NOT NULL,
    epg_channel_id TEXT NOT NULL,
    updated_at_ms INTEGER NOT NULL,
    PRIMARY KEY (source_id, channel_id)
);
