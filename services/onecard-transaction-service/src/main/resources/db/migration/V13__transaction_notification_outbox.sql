CREATE TABLE transaction_notification_outbox (
    event_id VARCHAR(128) NOT NULL PRIMARY KEY,
    aggregate_id VARCHAR(128) NOT NULL,
    aggregate_version BIGINT NOT NULL,
    event_json TEXT NOT NULL,
    delivery_status VARCHAR(32) NOT NULL,
    attempts INT NOT NULL,
    next_attempt_at TIMESTAMP(6) NOT NULL,
    lease_until TIMESTAMP(6),
    last_error VARCHAR(128),
    create_time TIMESTAMP(6) NOT NULL,
    update_time TIMESTAMP(6) NOT NULL,
    CONSTRAINT uk_transaction_notification_version UNIQUE (aggregate_id, aggregate_version)
);

CREATE INDEX idx_transaction_notification_outbox_work
    ON transaction_notification_outbox (delivery_status, next_attempt_at, lease_until, update_time);
