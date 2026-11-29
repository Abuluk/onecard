CREATE TABLE device_outbox (
    event_id CHAR(36) NOT NULL PRIMARY KEY,
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    message_id CHAR(36) NOT NULL,
    local_seq_no BIGINT NOT NULL,
    event_type VARCHAR(24) NOT NULL,
    schema_version INT NOT NULL,
    payload_json LONGVARCHAR NOT NULL,
    occurred_at TIMESTAMP(6) NOT NULL,
    delivery_status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    attempts INT NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    claimed_until TIMESTAMP(6),
    published_at TIMESTAMP(6),
    last_error VARCHAR(512),
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_device_outbox_message UNIQUE (tenant_id, terminal_id, message_id),
    CONSTRAINT fk_device_outbox_registry FOREIGN KEY (tenant_id, terminal_id)
        REFERENCES device_registry (tenant_id, terminal_id),
    CONSTRAINT chk_device_outbox_status CHECK (
        delivery_status = 'PENDING' OR delivery_status = 'PUBLISHED' OR delivery_status = 'MANUAL_REVIEW'
    ),
    CONSTRAINT chk_device_outbox_attempts CHECK (attempts >= 0)
);

CREATE INDEX idx_device_outbox_delivery ON device_outbox (delivery_status, next_attempt_at, event_id);
