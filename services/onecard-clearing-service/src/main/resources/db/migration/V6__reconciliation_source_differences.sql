CREATE TABLE reconciliation_source_difference (
    difference_id CHAR(36) NOT NULL PRIMARY KEY,
    import_id CHAR(36) NOT NULL,
    difference_code VARCHAR(64) NOT NULL,
    operation_id VARCHAR(128) NOT NULL,
    record_type VARCHAR(32) NOT NULL,
    account_id CHAR(36) NOT NULL,
    transaction_journal_id CHAR(36),
    account_journal_id CHAR(36),
    transaction_amount DECIMAL(19, 2),
    account_amount DECIMAL(19, 2),
    currency CHAR(3) NOT NULL,
    tenant_id VARCHAR(64),
    terminal_id VARCHAR(64),
    local_sequence BIGINT,
    message_id CHAR(36),
    create_time TIMESTAMP(6) NOT NULL,
    CONSTRAINT fk_reconciliation_source_difference_import FOREIGN KEY (import_id)
        REFERENCES reconciliation_import (import_id),
    CONSTRAINT uk_reconciliation_source_difference_identity UNIQUE
        (import_id, difference_code, operation_id, record_type)
);

CREATE INDEX idx_reconciliation_source_difference_query
    ON reconciliation_source_difference (import_id, difference_code, operation_id);
