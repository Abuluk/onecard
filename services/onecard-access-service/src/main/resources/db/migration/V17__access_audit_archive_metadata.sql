CREATE TABLE access_audit_archive (
    archive_id CHAR(36) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    requested_by VARCHAR(128) NOT NULL,
    range_start TIMESTAMP(6) NOT NULL,
    range_end TIMESTAMP(6) NOT NULL,
    record_count INT NOT NULL,
    content_digest CHAR(64) NOT NULL,
    object_key VARCHAR(512) NOT NULL,
    object_version_id VARCHAR(256) NOT NULL,
    retain_until TIMESTAMP(6) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (archive_id),
    CONSTRAINT uq_access_audit_archive_range UNIQUE (tenant_id, range_start, range_end),
    CONSTRAINT chk_access_audit_archive_range CHECK (range_end > range_start),
    CONSTRAINT chk_access_audit_archive_count CHECK (record_count > 0)
);

CREATE INDEX idx_access_audit_archive_retention
    ON access_audit_archive (tenant_id, retain_until, archive_id);
