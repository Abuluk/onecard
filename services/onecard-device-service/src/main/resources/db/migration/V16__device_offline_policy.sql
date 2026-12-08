CREATE TABLE device_offline_policy (
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    card_id CHAR(36) NOT NULL,
    account_id CHAR(36) NOT NULL,
    reservation_id CHAR(36) NOT NULL,
    policy_version BIGINT NOT NULL,
    max_transaction_amount DECIMAL(19, 2) NOT NULL,
    freeze_entries_json VARCHAR(65535) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, terminal_id, card_id),
    CONSTRAINT uq_device_offline_policy_reservation UNIQUE (reservation_id),
    CONSTRAINT fk_device_offline_policy_registry FOREIGN KEY (tenant_id, terminal_id)
        REFERENCES device_registry (tenant_id, terminal_id),
    CONSTRAINT chk_device_offline_policy_version CHECK (policy_version >= 1),
    CONSTRAINT chk_device_offline_policy_maximum CHECK (max_transaction_amount > 0)
);
