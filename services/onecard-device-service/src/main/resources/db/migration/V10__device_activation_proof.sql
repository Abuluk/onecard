CREATE TABLE device_activation_proof (
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    message_id CHAR(36) NOT NULL,
    local_seq_no BIGINT NOT NULL,
    body_digest CHAR(64) NOT NULL,
    verified_at TIMESTAMP(6) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, terminal_id, message_id),
    CONSTRAINT uq_device_activation_proof_sequence UNIQUE (tenant_id, terminal_id, local_seq_no),
    CONSTRAINT fk_device_activation_proof_registry FOREIGN KEY (tenant_id, terminal_id)
        REFERENCES device_registry (tenant_id, terminal_id),
    CONSTRAINT chk_device_activation_proof_sequence_positive CHECK (local_seq_no >= 1)
);
