CREATE TABLE access_snapshot_refresh_scope (
    tenant_id VARCHAR(64) NOT NULL,
    scope_ref VARCHAR(128) NOT NULL,
    requested_revision BIGINT NOT NULL,
    processed_revision BIGINT NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, scope_ref),
    CONSTRAINT chk_access_snapshot_refresh_revision CHECK (
        requested_revision >= 1 AND processed_revision >= 0 AND processed_revision <= requested_revision)
);

CREATE INDEX idx_access_snapshot_refresh_pending
    ON access_snapshot_refresh_scope (tenant_id, processed_revision, requested_revision);
