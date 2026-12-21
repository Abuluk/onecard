ALTER TABLE access_door_asset ADD COLUMN controller_model VARCHAR(128) NULL;
ALTER TABLE access_door_asset ADD COLUMN firmware_version VARCHAR(128) NULL;
ALTER TABLE access_door_asset ADD COLUMN protocol VARCHAR(64) NULL;
ALTER TABLE access_door_asset ADD COLUMN comm_method VARCHAR(64) NULL;
ALTER TABLE access_door_asset ADD COLUMN reader_protocol VARCHAR(64) NULL;
ALTER TABLE access_door_asset ADD COLUMN local_capacity INT NULL;
ALTER TABLE access_door_asset ADD COLUMN offline_event_capacity INT NULL;
ALTER TABLE access_door_asset ADD COLUMN offline_cache_ttl_seconds BIGINT NULL;
