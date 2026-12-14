CREATE TABLE notification_event_inbox (
    event_id VARCHAR(128) NOT NULL,
    schema_version INT NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id VARCHAR(128) NOT NULL,
    aggregate_version BIGINT NOT NULL,
    occurred_at TIMESTAMP(6) NOT NULL,
    trace_id VARCHAR(128),
    recipient_ref VARCHAR(128) NOT NULL,
    template_code VARCHAR(128) NOT NULL,
    channels VARCHAR(128) NOT NULL,
    payload_json TEXT NOT NULL,
    payload_digest CHAR(64) NOT NULL,
    processing_status VARCHAR(32) NOT NULL,
    conflict_reason VARCHAR(256),
    received_at TIMESTAMP(6) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL,
    update_time TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (event_id)
);

CREATE INDEX idx_notification_event_aggregate
    ON notification_event_inbox (tenant_id, aggregate_type, aggregate_id, aggregate_version);

CREATE TABLE notification_aggregate_checkpoint (
    tenant_id VARCHAR(64) NOT NULL,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id VARCHAR(128) NOT NULL,
    latest_version BIGINT NOT NULL,
    latest_event_id VARCHAR(128),
    create_time TIMESTAMP(6) NOT NULL,
    update_time TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (tenant_id, aggregate_type, aggregate_id)
);

CREATE TABLE notification_template (
    template_id VARCHAR(36) NOT NULL,
    template_code VARCHAR(128) NOT NULL,
    template_version INT NOT NULL,
    channel VARCHAR(32) NOT NULL,
    locale VARCHAR(32) NOT NULL,
    template_status VARCHAR(32) NOT NULL,
    body TEXT NOT NULL,
    variables_json TEXT NOT NULL,
    actor_ref VARCHAR(128),
    published_at TIMESTAMP(6),
    create_time TIMESTAMP(6) NOT NULL,
    update_time TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (template_id),
    CONSTRAINT uk_notification_template_version UNIQUE (template_code, template_version, channel, locale)
);

CREATE TABLE notification_preference (
    tenant_id VARCHAR(64) NOT NULL,
    recipient_ref VARCHAR(128) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    channel VARCHAR(32) NOT NULL,
    enabled BOOLEAN NOT NULL,
    actor_ref VARCHAR(128),
    create_time TIMESTAMP(6) NOT NULL,
    update_time TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (tenant_id, recipient_ref, event_type, channel)
);

CREATE TABLE notification_delivery (
    notification_id VARCHAR(36) NOT NULL,
    event_id VARCHAR(128) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    recipient_ref VARCHAR(128) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    template_code VARCHAR(128) NOT NULL,
    template_version INT NOT NULL,
    channel VARCHAR(32) NOT NULL,
    delivery_status VARCHAR(32) NOT NULL,
    provider_profile VARCHAR(64),
    attempt_count INT NOT NULL,
    next_attempt_at TIMESTAMP(6),
    lease_until TIMESTAMP(6),
    expires_at TIMESTAMP(6),
    provider_outcome VARCHAR(64),
    failure_code VARCHAR(64),
    create_time TIMESTAMP(6) NOT NULL,
    update_time TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (notification_id),
    CONSTRAINT uk_notification_delivery_event_channel UNIQUE (event_id, channel),
    CONSTRAINT fk_notification_delivery_event FOREIGN KEY (event_id)
        REFERENCES notification_event_inbox (event_id)
);

CREATE INDEX idx_notification_delivery_work
    ON notification_delivery (delivery_status, next_attempt_at, lease_until);

CREATE TABLE notification_provider_attempt (
    attempt_id VARCHAR(36) NOT NULL,
    notification_id VARCHAR(36) NOT NULL,
    attempt_no INT NOT NULL,
    provider_profile VARCHAR(64) NOT NULL,
    request_digest CHAR(64),
    provider_outcome VARCHAR(64),
    failure_code VARCHAR(64),
    response_digest CHAR(64),
    started_at TIMESTAMP(6) NOT NULL,
    completed_at TIMESTAMP(6),
    create_time TIMESTAMP(6) NOT NULL,
    update_time TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (attempt_id),
    CONSTRAINT uk_notification_provider_attempt UNIQUE (notification_id, attempt_no),
    CONSTRAINT fk_notification_provider_delivery FOREIGN KEY (notification_id)
        REFERENCES notification_delivery (notification_id)
);

CREATE TABLE notification_dead_letter (
    dead_letter_id VARCHAR(36) NOT NULL,
    notification_id VARCHAR(36) NOT NULL,
    event_id VARCHAR(128) NOT NULL,
    reason_code VARCHAR(64) NOT NULL,
    reason_detail VARCHAR(512),
    review_status VARCHAR(32) NOT NULL,
    reviewed_by VARCHAR(128),
    reviewed_at TIMESTAMP(6),
    create_time TIMESTAMP(6) NOT NULL,
    update_time TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (dead_letter_id),
    CONSTRAINT fk_notification_dead_letter_delivery FOREIGN KEY (notification_id)
        REFERENCES notification_delivery (notification_id)
);

CREATE TABLE notification_replay_operation (
    replay_id VARCHAR(36) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    notification_id VARCHAR(36) NOT NULL,
    actor_ref VARCHAR(128) NOT NULL,
    request_digest CHAR(64) NOT NULL,
    replay_status VARCHAR(32) NOT NULL,
    result_code VARCHAR(64),
    create_time TIMESTAMP(6) NOT NULL,
    update_time TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (replay_id),
    CONSTRAINT uk_notification_replay_key UNIQUE (idempotency_key),
    CONSTRAINT fk_notification_replay_delivery FOREIGN KEY (notification_id)
        REFERENCES notification_delivery (notification_id)
);

CREATE TABLE notification_event_rejection (
    rocketmq_message_id VARCHAR(128) NOT NULL,
    body_digest CHAR(64) NOT NULL,
    reason_code VARCHAR(64) NOT NULL,
    review_status VARCHAR(32) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL,
    update_time TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (rocketmq_message_id)
);
