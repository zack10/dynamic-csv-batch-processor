ALTER TABLE staged_command ADD COLUMN drop_empty_removed BIGINT NOT NULL DEFAULT 0;
ALTER TABLE staged_command ADD COLUMN distinct_removed BIGINT NOT NULL DEFAULT 0;
