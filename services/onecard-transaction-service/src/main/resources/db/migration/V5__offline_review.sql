CREATE TABLE offline_transaction (
    operation_id VARCHAR(128) NOT NULL PRIMARY KEY,
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(64) NOT NULL,
    local_sequence BIGINT NOT NULL,
    reservation_id CHAR(36) NOT NULL,
    account_id CHAR(36) NOT NULL,
    card_id CHAR(36) NOT NULL,
    amount DECIMAL(19, 2) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    token_version BIGINT NOT NULL,
    occurred_at VARCHAR(40) NOT NULL,
    state VARCHAR(20) NOT NULL,
    risk_reason VARCHAR(128),
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uk_offline_terminal_sequence UNIQUE (tenant_id, terminal_id, local_sequence)
);
