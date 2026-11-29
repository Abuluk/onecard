CREATE TABLE device_shadow (
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    desired_version BIGINT NOT NULL,
    desired_state_json LONGVARCHAR NOT NULL,
    desired_digest CHAR(64) NOT NULL,
    desired_updated_at TIMESTAMP(6) NOT NULL,
    reported_version BIGINT NOT NULL,
    reported_state_json LONGVARCHAR NOT NULL,
    reported_digest CHAR(64) NOT NULL,
    reported_updated_at TIMESTAMP(6),
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, terminal_id),
    CONSTRAINT fk_device_shadow_registry FOREIGN KEY (tenant_id, terminal_id)
        REFERENCES device_registry (tenant_id, terminal_id),
    CONSTRAINT chk_device_shadow_versions CHECK (desired_version >= 0 AND reported_version >= 0)
);

CREATE TABLE device_shadow_operation (
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    request_digest CHAR(64) NOT NULL,
    result_version BIGINT NOT NULL,
    result_state_json LONGVARCHAR NOT NULL,
    result_digest CHAR(64) NOT NULL,
    result_updated_at TIMESTAMP(6) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, terminal_id, idempotency_key),
    CONSTRAINT fk_device_shadow_operation_registry FOREIGN KEY (tenant_id, terminal_id)
        REFERENCES device_registry (tenant_id, terminal_id),
    CONSTRAINT chk_device_shadow_operation_version CHECK (result_version >= 1)
);
