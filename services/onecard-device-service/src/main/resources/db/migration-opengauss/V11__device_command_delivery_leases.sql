ALTER TABLE device_command ADD delivery_attempts INT NOT NULL DEFAULT 0;
ALTER TABLE device_command ADD next_delivery_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6);
ALTER TABLE device_command ADD delivery_lease_until TIMESTAMP(6);

CREATE TABLE device_command_delivery (
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    command_id CHAR(36) NOT NULL,
    attempt_number INT NOT NULL,
    delivery_status VARCHAR(24) NOT NULL,
    lease_until TIMESTAMP(6) NOT NULL,
    response_digest CHAR(64),
    failure_type VARCHAR(64),
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, terminal_id, command_id, attempt_number),
    CONSTRAINT fk_device_command_delivery_command FOREIGN KEY (tenant_id, terminal_id, command_id)
        REFERENCES device_command (tenant_id, terminal_id, command_id),
    CONSTRAINT chk_device_command_delivery_attempt CHECK (attempt_number >= 1),
    CONSTRAINT chk_device_command_delivery_status CHECK (
        delivery_status = 'AWAITING_ACK' OR delivery_status = 'RETRY_WAIT'
        OR delivery_status = 'ACKNOWLEDGED' OR delivery_status = 'DEAD_LETTERED'
        OR delivery_status = 'EXPIRED' OR delivery_status = 'CANCELLED'
    )
);

CREATE INDEX idx_device_command_due_delivery
    ON device_command (tenant_id, terminal_id, status, next_delivery_at, command_version);
CREATE INDEX idx_device_command_delivery_lease
    ON device_command (status, delivery_lease_until);
