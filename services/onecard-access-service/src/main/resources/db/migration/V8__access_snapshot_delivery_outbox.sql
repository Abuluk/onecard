CREATE TABLE access_snapshot_delivery (
    delivery_id CHAR(36) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    door_id VARCHAR(128) NOT NULL,
    device_id VARCHAR(128) NOT NULL,
    scope_ref VARCHAR(128) NOT NULL,
    snapshot_id CHAR(36) NOT NULL,
    snapshot_version BIGINT NOT NULL,
    snapshot_digest CHAR(64) NOT NULL,
    signed_snapshot_json LONGTEXT NOT NULL,
    expires_at TIMESTAMP(6) NOT NULL,
    delivery_status VARCHAR(24) NOT NULL,
    device_command_id CHAR(36) NULL,
    device_command_version BIGINT NULL,
    delivery_attempts INT NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP(6) NOT NULL,
    last_error_code VARCHAR(64) NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (delivery_id),
    CONSTRAINT uq_access_snapshot_delivery_idempotency UNIQUE (tenant_id, idempotency_key),
    CONSTRAINT uq_access_snapshot_delivery_target UNIQUE (tenant_id, snapshot_id, device_id),
    CONSTRAINT fk_access_snapshot_delivery_snapshot FOREIGN KEY (snapshot_id)
        REFERENCES access_policy_snapshot (snapshot_id),
    CONSTRAINT chk_access_snapshot_delivery_version CHECK (snapshot_version >= 1),
    CONSTRAINT chk_access_snapshot_delivery_attempts CHECK (delivery_attempts >= 0),
    CONSTRAINT chk_access_snapshot_delivery_status CHECK (delivery_status IN (
        'PENDING', 'DISPATCHING', 'SUBMITTED', 'APPLIED', 'REJECTED', 'FAILED'))
);

CREATE INDEX idx_access_snapshot_delivery_retry
    ON access_snapshot_delivery (delivery_status, next_attempt_at);
CREATE INDEX idx_access_snapshot_delivery_command
    ON access_snapshot_delivery (tenant_id, device_command_id);

CREATE TABLE access_snapshot_delivery_idempotency (
    tenant_id VARCHAR(64) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    delivery_id CHAR(36) NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, idempotency_key),
    CONSTRAINT uq_access_snapshot_delivery_idempotency_delivery UNIQUE (delivery_id),
    CONSTRAINT fk_access_snapshot_delivery_idempotency_delivery FOREIGN KEY (delivery_id)
        REFERENCES access_snapshot_delivery (delivery_id)
);
