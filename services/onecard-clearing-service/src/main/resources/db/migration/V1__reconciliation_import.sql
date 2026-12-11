CREATE TABLE reconciliation_import (
    import_id CHAR(36) NOT NULL PRIMARY KEY,
    channel_id VARCHAR(64) NOT NULL,
    batch_id VARCHAR(128) NOT NULL,
    object_ref VARCHAR(256) NOT NULL,
    object_sha256 CHAR(64) NOT NULL,
    row_count INTEGER NOT NULL,
    status VARCHAR(32) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL,
    update_time TIMESTAMP(6) NOT NULL,
    CONSTRAINT uk_clearing_import_batch UNIQUE (channel_id, batch_id),
    CONSTRAINT uk_clearing_import_object UNIQUE (channel_id, object_sha256)
);
