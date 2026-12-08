CREATE TABLE device_online_debit_intent (
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    message_id CHAR(36) NOT NULL,
    local_seq_no BIGINT NOT NULL,
    payload_digest CHAR(64) NOT NULL,
    operation_id VARCHAR(128) NOT NULL,
    reservation_id CHAR(36) NOT NULL,
    token_version BIGINT NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, terminal_id, message_id),
    CONSTRAINT uq_device_online_debit_sequence UNIQUE (tenant_id, terminal_id, local_seq_no),
    CONSTRAINT uq_device_online_debit_operation UNIQUE (operation_id),
    CONSTRAINT fk_device_online_debit_registry FOREIGN KEY (tenant_id, terminal_id)
        REFERENCES device_registry (tenant_id, terminal_id),
    CONSTRAINT chk_device_online_debit_sequence_positive CHECK (local_seq_no >= 1),
    CONSTRAINT chk_device_online_debit_token_version CHECK (token_version >= 1)
);
