CREATE TABLE payment_intent (
    payment_id CHAR(36) NOT NULL PRIMARY KEY,
    operation_id VARCHAR(128) NOT NULL,
    account_id CHAR(36) NOT NULL,
    amount DECIMAL(19, 2) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    channel_id VARCHAR(64) NOT NULL,
    merchant_order_no VARCHAR(128) NOT NULL,
    channel_order_no VARCHAR(128),
    platform_status VARCHAR(32) NOT NULL,
    channel_status VARCHAR(32) NOT NULL,
    account_status VARCHAR(32) NOT NULL,
    refund_status VARCHAR(32) NOT NULL,
    clearing_status VARCHAR(32) NOT NULL,
    account_journal_id CHAR(36),
    failure_code VARCHAR(64),
    request_digest CHAR(64) NOT NULL,
    expires_at TIMESTAMP(6) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL,
    update_time TIMESTAMP(6) NOT NULL,
    CONSTRAINT uk_payment_intent_operation UNIQUE (operation_id),
    CONSTRAINT uk_payment_intent_merchant_order UNIQUE (channel_id, merchant_order_no)
);

CREATE INDEX idx_payment_intent_recovery ON payment_intent (platform_status, update_time, payment_id);

CREATE TABLE payment_channel_attempt (
    attempt_id CHAR(36) NOT NULL PRIMARY KEY,
    payment_id CHAR(36) NOT NULL,
    request_type VARCHAR(32) NOT NULL,
    request_no VARCHAR(128) NOT NULL,
    request_time TIMESTAMP(6) NOT NULL,
    response_time TIMESTAMP(6),
    status VARCHAR(32) NOT NULL,
    provider_code VARCHAR(64),
    response_digest CHAR(64),
    retry_reason VARCHAR(256),
    CONSTRAINT fk_payment_attempt_intent FOREIGN KEY (payment_id) REFERENCES payment_intent (payment_id)
);

CREATE INDEX idx_payment_attempt_payment ON payment_channel_attempt (payment_id, request_time);

CREATE TABLE payment_refund (
    refund_id CHAR(36) NOT NULL PRIMARY KEY,
    payment_id CHAR(36) NOT NULL,
    refund_request_no VARCHAR(128) NOT NULL,
    amount DECIMAL(19, 2) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    refund_status VARCHAR(32) NOT NULL,
    account_status VARCHAR(32) NOT NULL,
    channel_refund_no VARCHAR(128),
    failure_code VARCHAR(64),
    reason VARCHAR(256) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL,
    update_time TIMESTAMP(6) NOT NULL,
    CONSTRAINT fk_payment_refund_intent FOREIGN KEY (payment_id) REFERENCES payment_intent (payment_id),
    CONSTRAINT uk_payment_refund_request UNIQUE (payment_id, refund_request_no)
);

CREATE INDEX idx_payment_refund_payment ON payment_refund (payment_id, update_time);

CREATE TABLE payment_callback_event (
    callback_id CHAR(36) NOT NULL PRIMARY KEY,
    channel_id VARCHAR(64) NOT NULL,
    event_id VARCHAR(128) NOT NULL,
    event_type VARCHAR(16) NOT NULL,
    channel_order_no VARCHAR(128) NOT NULL,
    payment_id CHAR(36),
    refund_id CHAR(36),
    amount DECIMAL(19, 2) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    outcome VARCHAR(32) NOT NULL,
    payload_digest CHAR(64) NOT NULL,
    callback_nonce VARCHAR(128) NOT NULL,
    signature_status VARCHAR(32) NOT NULL,
    processing_status VARCHAR(32) NOT NULL,
    received_time TIMESTAMP(6) NOT NULL,
    update_time TIMESTAMP(6) NOT NULL,
    CONSTRAINT uk_payment_callback_event UNIQUE (channel_id, event_id),
    CONSTRAINT uk_payment_callback_nonce UNIQUE (channel_id, callback_nonce)
);

CREATE INDEX idx_payment_callback_order ON payment_callback_event (channel_id, channel_order_no, received_time);

CREATE TABLE reconciliation_import (
    import_id CHAR(36) NOT NULL PRIMARY KEY,
    channel_id VARCHAR(64) NOT NULL,
    batch_id VARCHAR(128) NOT NULL,
    object_ref VARCHAR(256) NOT NULL,
    object_sha256 CHAR(64) NOT NULL,
    row_count INTEGER NOT NULL,
    status VARCHAR(32) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL,
    CONSTRAINT uk_reconciliation_import_batch UNIQUE (channel_id, batch_id),
    CONSTRAINT uk_reconciliation_import_object UNIQUE (channel_id, object_sha256)
);
