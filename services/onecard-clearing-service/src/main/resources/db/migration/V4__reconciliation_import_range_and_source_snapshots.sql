ALTER TABLE reconciliation_import ADD COLUMN range_from TIMESTAMP(6);
ALTER TABLE reconciliation_import ADD COLUMN range_to TIMESTAMP(6);

CREATE TABLE reconciliation_source_snapshot (
    snapshot_id CHAR(36) NOT NULL PRIMARY KEY,
    import_id CHAR(36) NOT NULL,
    source_name VARCHAR(32) NOT NULL,
    snapshot_at TIMESTAMP(6) NOT NULL,
    complete_through TIMESTAMP(6) NOT NULL,
    is_complete BOOLEAN NOT NULL,
    record_count INTEGER NOT NULL,
    content_sha256 CHAR(64) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL,
    CONSTRAINT fk_reconciliation_source_snapshot_import FOREIGN KEY (import_id)
        REFERENCES reconciliation_import (import_id),
    CONSTRAINT uk_reconciliation_source_snapshot UNIQUE (import_id, source_name)
);

CREATE INDEX idx_reconciliation_source_snapshot_source_time
    ON reconciliation_source_snapshot (source_name, snapshot_at, import_id);
