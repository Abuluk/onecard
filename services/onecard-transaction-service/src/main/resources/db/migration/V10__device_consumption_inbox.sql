CREATE TABLE device_consumption_inbox (
    message_id CHAR(36) NOT NULL PRIMARY KEY,
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    local_seq_no BIGINT NOT NULL,
    payload_digest CHAR(64) NOT NULL,
    operation_id VARCHAR(128) NOT NULL,
    processing_status VARCHAR(16) NOT NULL DEFAULT 'RECEIVED',
    attempts INT NOT NULL DEFAULT 0,
    last_error VARCHAR(512),
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_device_consumption_operation UNIQUE (operation_id),
    CONSTRAINT chk_device_consumption_status CHECK (
        processing_status = 'RECEIVED' OR processing_status = 'PROCESSED'
    )
);

CREATE INDEX idx_device_consumption_status ON device_consumption_inbox (processing_status, update_time);
