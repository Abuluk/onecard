CREATE TABLE clearing_merchant (
    merchant_id VARCHAR(64) NOT NULL PRIMARY KEY,
    name VARCHAR(128) NOT NULL,
    category VARCHAR(64) NOT NULL,
    area VARCHAR(128) NOT NULL,
    status VARCHAR(16) NOT NULL,
    create_operation_id VARCHAR(128) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_clearing_merchant_create_operation UNIQUE (create_operation_id),
    CONSTRAINT chk_clearing_merchant_status CHECK (status = 'ACTIVE' OR status = 'PAUSED')
);

CREATE INDEX idx_clearing_merchant_status_name ON clearing_merchant (status, name, merchant_id);

CREATE TABLE clearing_merchant_terminal (
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    merchant_id VARCHAR(64) NOT NULL,
    window_name VARCHAR(128) NOT NULL,
    status VARCHAR(16) NOT NULL,
    update_operation_id VARCHAR(128) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, terminal_id),
    CONSTRAINT uq_clearing_merchant_terminal_operation UNIQUE (update_operation_id),
    CONSTRAINT fk_clearing_merchant_terminal_merchant FOREIGN KEY (merchant_id)
        REFERENCES clearing_merchant (merchant_id),
    CONSTRAINT chk_clearing_merchant_terminal_status CHECK (status = 'ACTIVE' OR status = 'PAUSED')
);

CREATE INDEX idx_clearing_merchant_terminal_merchant
    ON clearing_merchant_terminal (merchant_id, status, tenant_id, terminal_id);

CREATE TABLE clearing_admin_audit (
    audit_id CHAR(36) NOT NULL PRIMARY KEY,
    operation_id VARCHAR(128) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    actor_subject VARCHAR(256) NOT NULL,
    action VARCHAR(64) NOT NULL,
    entity_type VARCHAR(32) NOT NULL,
    entity_id VARCHAR(128) NOT NULL,
    reason VARCHAR(512) NOT NULL,
    outcome VARCHAR(16) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_clearing_admin_audit_operation UNIQUE (operation_id),
    CONSTRAINT chk_clearing_admin_audit_outcome CHECK (outcome = 'SUCCESS' OR outcome = 'REJECTED')
);

CREATE INDEX idx_clearing_admin_audit_entity_time
    ON clearing_admin_audit (entity_type, entity_id, create_time);
