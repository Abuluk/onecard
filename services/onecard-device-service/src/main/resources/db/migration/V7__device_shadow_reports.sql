CREATE TABLE device_shadow_report (
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    message_id CHAR(36) NOT NULL,
    local_seq_no BIGINT NOT NULL,
    reported_version BIGINT NOT NULL,
    reported_state_json LONGVARCHAR NOT NULL,
    reported_digest CHAR(64) NOT NULL,
    receipt_status VARCHAR(16) NOT NULL,
    received_at TIMESTAMP(6) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, terminal_id, message_id),
    CONSTRAINT uq_device_shadow_report_sequence UNIQUE (tenant_id, terminal_id, local_seq_no),
    CONSTRAINT fk_device_shadow_report_registry FOREIGN KEY (tenant_id, terminal_id)
        REFERENCES device_registry (tenant_id, terminal_id),
    CONSTRAINT chk_device_shadow_report_sequence_positive CHECK (local_seq_no >= 1),
    CONSTRAINT chk_device_shadow_report_version_positive CHECK (reported_version >= 1),
    CONSTRAINT chk_device_shadow_report_receipt CHECK (
        receipt_status = 'ACCEPTED' OR receipt_status = 'DUPLICATE' OR receipt_status = 'STALE'
    )
);

CREATE INDEX idx_device_shadow_report_version
    ON device_shadow_report (tenant_id, terminal_id, reported_version);
