CREATE TABLE device_consumption_dlq_replay_operation (
    idempotency_key VARCHAR(128) NOT NULL PRIMARY KEY,
    message_id CHAR(36) NOT NULL,
    broker_message_id VARCHAR(128) NOT NULL,
    source_topic VARCHAR(128) NOT NULL,
    payload_digest CHAR(64) NOT NULL,
    actor_client_id VARCHAR(128) NOT NULL,
    trace_id VARCHAR(128),
    replay_status VARCHAR(16) NOT NULL,
    attempt INT NOT NULL DEFAULT 1,
    lease_until TIMESTAMP(6),
    completed_at TIMESTAMP(6),
    failure_type VARCHAR(64),
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT chk_device_consumption_dlq_replay_status CHECK (
        replay_status IN ('IN_PROGRESS', 'REPLAYED', 'DUPLICATE', 'FAILED')
    ),
    CONSTRAINT chk_device_consumption_dlq_replay_attempt CHECK (attempt >= 1)
);

CREATE INDEX idx_device_consumption_dlq_message ON device_consumption_dlq_replay_operation
    (message_id, create_time);
