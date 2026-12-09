CREATE TABLE access_permission (
    permission_id CHAR(36) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    source_system VARCHAR(64) NOT NULL,
    source_subject_ref VARCHAR(128) NOT NULL,
    permission_ref VARCHAR(128) NOT NULL,
    scope_ref VARCHAR(128) NOT NULL,
    source_revision BIGINT NOT NULL,
    valid_from TIMESTAMP(6) NOT NULL,
    valid_until TIMESTAMP(6) NOT NULL,
    status VARCHAR(16) NOT NULL,
    content_digest CHAR(64) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (permission_id),
    CONSTRAINT uq_access_permission_source UNIQUE (tenant_id, source_system, source_subject_ref, permission_ref),
    CONSTRAINT chk_access_permission_revision CHECK (source_revision >= 1),
    CONSTRAINT chk_access_permission_time_window CHECK (valid_until > valid_from)
);

CREATE INDEX idx_access_permission_scope_status
    ON access_permission (tenant_id, scope_ref, status, valid_from, valid_until);
