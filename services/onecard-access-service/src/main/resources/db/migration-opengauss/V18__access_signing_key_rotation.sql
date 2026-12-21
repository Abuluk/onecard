CREATE TABLE access_signing_key_rotation_scope (
    tenant_id VARCHAR(64) NOT NULL,
    active_rotation_id CHAR(36) NULL,
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id)
);

CREATE TABLE access_signing_key_rotation (
    rotation_id CHAR(36) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    previous_key_id VARCHAR(128) NOT NULL,
    replacement_key_id VARCHAR(128) NOT NULL,
    replacement_public_key_x509_base64 VARCHAR(256) NOT NULL,
    rotation_status VARCHAR(24) NOT NULL,
    created_by VARCHAR(128) NOT NULL,
    timeout_at TIMESTAMP(6) NOT NULL,
    retire_at TIMESTAMP(6) NULL,
    failure_code VARCHAR(64) NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (rotation_id),
    CONSTRAINT uq_access_signing_key_rotation_idempotency UNIQUE (tenant_id, idempotency_key),
    CONSTRAINT uq_access_signing_key_rotation_replacement UNIQUE (tenant_id, replacement_key_id),
    CONSTRAINT chk_access_signing_key_rotation_status CHECK (rotation_status IN (
        'PREPARING', 'PROMOTING', 'RETIRING', 'ABORTING', 'COMPLETED', 'ABORTED'))
);

CREATE INDEX idx_access_signing_key_rotation_status
    ON access_signing_key_rotation (rotation_status, update_time);

CREATE TABLE access_signing_key_rotation_target (
    tenant_id VARCHAR(64) NOT NULL,
    rotation_id CHAR(36) NOT NULL,
    device_id VARCHAR(128) NOT NULL,
    target_status VARCHAR(24) NOT NULL,
    command_id CHAR(36) NULL,
    delivery_attempts INT NOT NULL DEFAULT 0,
    last_error_code VARCHAR(64) NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, rotation_id, device_id),
    CONSTRAINT fk_access_signing_key_rotation_target_rotation FOREIGN KEY (rotation_id)
        REFERENCES access_signing_key_rotation (rotation_id),
    CONSTRAINT chk_access_signing_key_rotation_target_status CHECK (target_status IN (
        'PREPARE_PENDING', 'PREPARE_SUBMITTED', 'PREPARED',
        'PROMOTE_PENDING', 'PROMOTE_SUBMITTED', 'PROMOTED',
        'RETIRE_PENDING', 'RETIRE_SUBMITTED', 'RETIRED',
        'CANCEL_PENDING', 'CANCEL_SUBMITTED', 'CANCELLED')),
    CONSTRAINT chk_access_signing_key_rotation_attempts CHECK (delivery_attempts >= 0)
);

CREATE INDEX idx_access_signing_key_rotation_target_commands
    ON access_signing_key_rotation_target (tenant_id, command_id);
