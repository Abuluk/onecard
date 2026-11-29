CREATE TABLE device_registry (
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    device_type VARCHAR(24) NOT NULL,
    protocol VARCHAR(32) NOT NULL,
    certificate_fingerprint CHAR(64) NOT NULL,
    certificate_serial_number VARCHAR(128) NOT NULL,
    certificate_not_after TIMESTAMP(6) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'REGISTERED',
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, terminal_id),
    CONSTRAINT uq_device_registry_certificate_fingerprint UNIQUE (certificate_fingerprint),
    CONSTRAINT chk_device_registry_type CHECK (
        device_type = 'CONSUMPTION' OR device_type = 'ACCESS' OR device_type = 'VERIFICATION'
    ),
    CONSTRAINT chk_device_registry_protocol CHECK (protocol = 'HTTP_JSON' OR protocol = 'VENDOR_GATEWAY'),
    CONSTRAINT chk_device_registry_status CHECK (
        status = 'REGISTERED' OR status = 'ACTIVE' OR status = 'SUSPENDED' OR status = 'REVOKED'
    )
);

CREATE INDEX idx_device_registry_tenant_status ON device_registry (tenant_id, status, terminal_id);

CREATE TABLE device_certificate (
    certificate_fingerprint CHAR(64) NOT NULL PRIMARY KEY,
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    certificate_serial_number VARCHAR(128) NOT NULL,
    certificate_not_after TIMESTAMP(6) NOT NULL,
    lifecycle_status VARCHAR(16) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_device_certificate_registry FOREIGN KEY (tenant_id, terminal_id)
        REFERENCES device_registry (tenant_id, terminal_id),
    CONSTRAINT chk_device_certificate_status CHECK (
        lifecycle_status = 'CURRENT' OR lifecycle_status = 'REPLACED' OR lifecycle_status = 'REVOKED'
    )
);

CREATE INDEX idx_device_certificate_registry ON device_certificate (tenant_id, terminal_id, lifecycle_status);

CREATE TABLE device_audit_event (
    audit_event_id CHAR(36) NOT NULL PRIMARY KEY,
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    actor_client_id VARCHAR(128) NOT NULL,
    action VARCHAR(48) NOT NULL,
    outcome VARCHAR(24) NOT NULL,
    trace_id CHAR(32),
    details VARCHAR(512) NOT NULL DEFAULT '{}',
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_device_audit_registry FOREIGN KEY (tenant_id, terminal_id)
        REFERENCES device_registry (tenant_id, terminal_id)
);

CREATE INDEX idx_device_audit_registry ON device_audit_event (tenant_id, terminal_id, create_time);

CREATE TABLE device_management_operation (
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    action VARCHAR(32) NOT NULL,
    request_digest CHAR(64) NOT NULL,
    result_status VARCHAR(16) NOT NULL,
    result_certificate_fingerprint CHAR(64) NOT NULL,
    result_update_time TIMESTAMP(6) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, terminal_id, idempotency_key),
    CONSTRAINT fk_device_operation_registry FOREIGN KEY (tenant_id, terminal_id)
        REFERENCES device_registry (tenant_id, terminal_id),
    CONSTRAINT chk_device_operation_status CHECK (
        result_status = 'REGISTERED' OR result_status = 'ACTIVE' OR result_status = 'SUSPENDED'
        OR result_status = 'REVOKED'
    )
);

CREATE TABLE device_event_sequence (
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    next_expected_local_seq_no BIGINT NOT NULL DEFAULT 1,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, terminal_id),
    CONSTRAINT fk_device_event_sequence_registry FOREIGN KEY (tenant_id, terminal_id)
        REFERENCES device_registry (tenant_id, terminal_id),
    CONSTRAINT chk_device_event_sequence_positive CHECK (next_expected_local_seq_no >= 1)
);

CREATE TABLE device_inbox (
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    message_id CHAR(36) NOT NULL,
    local_seq_no BIGINT NOT NULL,
    schema_version INT NOT NULL,
    payload_digest CHAR(64) NOT NULL,
    event_type VARCHAR(24) NOT NULL,
    issued_at TIMESTAMP(6) NOT NULL,
    occurred_at TIMESTAMP(6) NOT NULL,
    payload_json LONGVARCHAR NOT NULL,
    receipt_status VARCHAR(16) NOT NULL,
    received_at TIMESTAMP(6) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, terminal_id, message_id),
    CONSTRAINT uq_device_inbox_sequence UNIQUE (tenant_id, terminal_id, local_seq_no),
    CONSTRAINT fk_device_inbox_registry FOREIGN KEY (tenant_id, terminal_id)
        REFERENCES device_registry (tenant_id, terminal_id),
    CONSTRAINT chk_device_inbox_event_type CHECK (
        event_type = 'CONSUMPTION' OR event_type = 'ACCESS' OR event_type = 'VERIFICATION'
    ),
    CONSTRAINT chk_device_inbox_receipt_status CHECK (receipt_status = 'RECEIVED')
);

CREATE INDEX idx_device_inbox_received ON device_inbox (tenant_id, terminal_id, received_at);

CREATE TABLE device_nonce (
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    nonce VARCHAR(128) NOT NULL,
    expires_at TIMESTAMP(6) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, terminal_id, nonce),
    CONSTRAINT fk_device_nonce_registry FOREIGN KEY (tenant_id, terminal_id)
        REFERENCES device_registry (tenant_id, terminal_id)
);

CREATE INDEX idx_device_nonce_expiry ON device_nonce (tenant_id, terminal_id, expires_at);
