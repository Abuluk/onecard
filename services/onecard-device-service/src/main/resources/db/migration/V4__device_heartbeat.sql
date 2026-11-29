CREATE TABLE device_heartbeat (
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    message_id CHAR(36) NOT NULL,
    local_seq_no BIGINT NOT NULL,
    payload_digest CHAR(64) NOT NULL,
    schema_version INT NOT NULL,
    protocol_version VARCHAR(32) NOT NULL,
    firmware_version VARCHAR(64) NOT NULL,
    issued_at TIMESTAMP(6) NOT NULL,
    received_at TIMESTAMP(6) NOT NULL,
    receipt_status VARCHAR(16) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, terminal_id, message_id),
    CONSTRAINT uq_device_heartbeat_sequence UNIQUE (tenant_id, terminal_id, local_seq_no),
    CONSTRAINT fk_device_heartbeat_registry FOREIGN KEY (tenant_id, terminal_id)
        REFERENCES device_registry (tenant_id, terminal_id),
    CONSTRAINT chk_device_heartbeat_sequence_positive CHECK (local_seq_no >= 1),
    CONSTRAINT chk_device_heartbeat_receipt CHECK (
        receipt_status = 'ACCEPTED' OR receipt_status = 'STALE'
    )
);

CREATE INDEX idx_device_heartbeat_received ON device_heartbeat (tenant_id, terminal_id, received_at);

CREATE TABLE device_connection_state (
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    last_message_id CHAR(36) NOT NULL,
    last_local_seq_no BIGINT NOT NULL,
    protocol_version VARCHAR(32) NOT NULL,
    firmware_version VARCHAR(64) NOT NULL,
    last_heartbeat_at TIMESTAMP(6) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, terminal_id),
    CONSTRAINT fk_device_connection_registry FOREIGN KEY (tenant_id, terminal_id)
        REFERENCES device_registry (tenant_id, terminal_id),
    CONSTRAINT chk_device_connection_sequence_positive CHECK (last_local_seq_no >= 1)
);
