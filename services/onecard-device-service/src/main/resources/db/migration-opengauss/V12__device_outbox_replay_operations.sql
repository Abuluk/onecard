CREATE TABLE device_outbox_replay_operation (
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    event_id CHAR(36) NOT NULL,
    actor_client_id VARCHAR(128) NOT NULL,
    previous_attempts INT NOT NULL,
    replayed_at TIMESTAMP(6) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, terminal_id, idempotency_key),
    CONSTRAINT fk_device_outbox_replay_registry FOREIGN KEY (tenant_id, terminal_id)
        REFERENCES device_registry (tenant_id, terminal_id),
    CONSTRAINT fk_device_outbox_replay_event FOREIGN KEY (event_id)
        REFERENCES device_outbox (event_id),
    CONSTRAINT chk_device_outbox_replay_attempts CHECK (previous_attempts >= 0)
);

CREATE INDEX idx_device_outbox_replay_event
    ON device_outbox_replay_operation (event_id);
