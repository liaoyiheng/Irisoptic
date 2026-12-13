CREATE TABLE IF NOT EXISTS live_history (
    platform TEXT NOT NULL CHECK (platform IN ('bilibili', 'huya', 'douyu')),
    room_id TEXT NOT NULL,
    anchor_name TEXT NOT NULL,
    title TEXT NOT NULL,
    cover_url TEXT,
    watched_at_ms INTEGER NOT NULL,
    PRIMARY KEY (platform, room_id)
);
CREATE INDEX IF NOT EXISTS idx_live_history_watched_at ON live_history (watched_at_ms DESC, platform, room_id);
CREATE TABLE IF NOT EXISTS iptv_sources (
    source_id TEXT NOT NULL PRIMARY KEY,
    name TEXT NOT NULL,
    playlist_url TEXT NOT NULL,
    epg_url TEXT,
    enabled INTEGER NOT NULL CHECK (enabled IN (0, 1)),
    updated_at_ms INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS iptv_source_snapshots (
    source_id TEXT NOT NULL PRIMARY KEY REFERENCES iptv_sources(source_id) ON DELETE CASCADE,
    revision INTEGER NOT NULL CHECK (revision >= 0),
    snapshot_json TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS iptv_last_channel (
    source_id TEXT NOT NULL PRIMARY KEY REFERENCES iptv_sources(source_id) ON DELETE CASCADE,
    group_name TEXT NOT NULL,
    channel_id TEXT NOT NULL,
    line_id TEXT NOT NULL,
    snapshot_revision INTEGER NOT NULL,
    confirmed_at_ms INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS pan_temp_copies (
    pan_id TEXT NOT NULL CHECK (pan_id IN ('quark','uc','aliyun','baidu','115','189','123','139','xunlei')),
    account_ref TEXT NOT NULL,
    remote_file_id TEXT NOT NULL,
    request_id TEXT NOT NULL,
    share_file_id TEXT NOT NULL,
    remote_dir_id TEXT NOT NULL,
    state TEXT NOT NULL CHECK (state IN ('pending','ready','finished','deleting')),
    ownership_confirmed INTEGER NOT NULL CHECK (ownership_confirmed IN (0, 1)),
    active_leases INTEGER NOT NULL CHECK (active_leases BETWEEN 0 AND 4294967295),
    updated_at_ms INTEGER NOT NULL,
    PRIMARY KEY (pan_id, account_ref, remote_file_id)
);
CREATE TABLE IF NOT EXISTS pan_temp_copy_leases (
    lease_id TEXT NOT NULL PRIMARY KEY,
    pan_id TEXT NOT NULL,
    account_ref TEXT NOT NULL,
    remote_file_id TEXT NOT NULL,
    FOREIGN KEY (pan_id, account_ref, remote_file_id)
        REFERENCES pan_temp_copies(pan_id, account_ref, remote_file_id) ON DELETE CASCADE
);
