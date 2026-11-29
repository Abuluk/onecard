CREATE TABLE device_command_sequence (
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    next_command_version BIGINT NOT NULL DEFAULT 1,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, terminal_id),
    CONSTRAINT fk_device_command_sequence_registry FOREIGN KEY (tenant_id, terminal_id)
        REFERENCES device_registry (tenant_id, terminal_id),
    CONSTRAINT chk_device_command_sequence_positive CHECK (next_command_version >= 1)
);

CREATE TABLE device_command (
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    command_id CHAR(36) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    command_type VARCHAR(64) NOT NULL,
    command_version BIGINT NOT NULL,
    expected_shadow_version BIGINT,
    expires_at TIMESTAMP(6) NOT NULL,
    payload_digest CHAR(64) NOT NULL,
    payload_json LONGVARCHAR NOT NULL,
    status VARCHAR(24) NOT NULL,
    created_by VARCHAR(128) NOT NULL,
    request_digest CHAR(64) NOT NULL,
    acknowledgement_result VARCHAR(16),
    acknowledgement_digest CHAR(64),
    acknowledgement_payload_json LONGVARCHAR,
    device_reported_at TIMESTAMP(6),
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, terminal_id, command_id),
    CONSTRAINT uq_device_command_version UNIQUE (tenant_id, terminal_id, command_version),
    CONSTRAINT uq_device_command_idempotency UNIQUE (tenant_id, terminal_id, idempotency_key),
    CONSTRAINT fk_device_command_registry FOREIGN KEY (tenant_id, terminal_id)
        REFERENCES device_registry (tenant_id, terminal_id),
    CONSTRAINT chk_device_command_version_positive CHECK (command_version >= 1),
    CONSTRAINT chk_device_command_shadow_version CHECK (expected_shadow_version IS NULL OR expected_shadow_version >= 0),
    CONSTRAINT chk_device_command_status CHECK (
        status = 'PENDING' OR status = 'DISPATCHING' OR status = 'DELIVERED' OR status = 'AWAITING_ACK'
        OR status = 'ACKNOWLEDGED' OR status = 'RETRY_WAIT' OR status = 'CANCELLED' OR status = 'EXPIRED'
        OR status = 'FAILED' OR status = 'DEAD_LETTERED'
    ),
    CONSTRAINT chk_device_command_ack_result CHECK (
        acknowledgement_result IS NULL OR acknowledgement_result = 'APPLIED' OR acknowledgement_result = 'REJECTED'
        OR acknowledgement_result = 'UNSUPPORTED' OR acknowledgement_result = 'EXPIRED'
    )
);

CREATE INDEX idx_device_command_delivery ON device_command (tenant_id, terminal_id, status, command_version);
