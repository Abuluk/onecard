CREATE TABLE device_event_inbox (
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    message_id CHAR(36) NOT NULL,
    local_seq_no BIGINT NOT NULL,
    event_type VARCHAR(24) NOT NULL,
    schema_version INT NOT NULL,
    payload_digest CHAR(64) NOT NULL,
    event_digest CHAR(64) NOT NULL,
    payload_json LONGVARCHAR NOT NULL,
    issued_at TIMESTAMP(6) NOT NULL,
    occurred_at TIMESTAMP(6) NOT NULL,
    accepted_at TIMESTAMP(6) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, terminal_id, message_id),
    CONSTRAINT uq_device_event_inbox_sequence UNIQUE (tenant_id, terminal_id, local_seq_no),
    CONSTRAINT chk_device_event_inbox_type CHECK (event_type = 'ACCESS' OR event_type = 'VERIFICATION'),
    CONSTRAINT chk_device_event_inbox_schema CHECK (schema_version = 1),
    CONSTRAINT chk_device_event_inbox_sequence CHECK (local_seq_no >= 1)
);

CREATE INDEX idx_device_event_inbox_accepted
    ON device_event_inbox (event_type, accepted_at);
