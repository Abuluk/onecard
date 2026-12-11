CREATE TABLE access_consumption_snapshot_scope (
    tenant_id VARCHAR(64) NOT NULL,
    scope_ref VARCHAR(128) NOT NULL,
    current_version BIGINT NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, scope_ref),
    CONSTRAINT chk_access_consumption_snapshot_scope_version CHECK (current_version >= 0)
);

CREATE TABLE access_consumption_snapshot (
    snapshot_id CHAR(36) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    scope_ref VARCHAR(128) NOT NULL,
    version BIGINT NOT NULL,
    issued_at TIMESTAMP(6) NOT NULL,
    expires_at TIMESTAMP(6) NOT NULL,
    content_digest CHAR(64) NOT NULL,
    key_id VARCHAR(128) NOT NULL,
    signature_algorithm VARCHAR(64) NOT NULL,
    payload_json LONGTEXT NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (snapshot_id),
    CONSTRAINT uq_access_consumption_snapshot_version UNIQUE (tenant_id, scope_ref, version),
    CONSTRAINT chk_access_consumption_snapshot_version CHECK (version >= 1),
    CONSTRAINT chk_access_consumption_snapshot_time CHECK (expires_at > issued_at)
);

CREATE INDEX idx_access_consumption_snapshot_latest
    ON access_consumption_snapshot (tenant_id, scope_ref, version);
