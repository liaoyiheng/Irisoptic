ALTER TABLE watch_history ADD COLUMN file_id TEXT;
ALTER TABLE watch_history ADD COLUMN file_name TEXT;
ALTER TABLE watch_history ADD COLUMN season_number INTEGER;
ALTER TABLE watch_history ADD COLUMN episode_number INTEGER;
ALTER TABLE watch_history ADD COLUMN catalog_provider TEXT;
ALTER TABLE watch_history ADD COLUMN catalog_kind TEXT;
ALTER TABLE watch_history ADD COLUMN catalog_id TEXT;
