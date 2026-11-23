CREATE TABLE payment_credit (
    operation_id VARCHAR(128) NOT NULL PRIMARY KEY,
    account_id CHAR(36) NOT NULL,
    amount DECIMAL(19, 2) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    source_type VARCHAR(64) NOT NULL,
    source_ref VARCHAR(128) NOT NULL,
    state VARCHAR(40) NOT NULL,
    account_journal_id CHAR(36),
    transaction_state VARCHAR(40),
    create_time TIMESTAMP(6) NOT NULL,
    update_time TIMESTAMP(6) NOT NULL,
    recovery_after TIMESTAMP(6) NOT NULL,
    CONSTRAINT uk_payment_credit_source UNIQUE (source_type, source_ref)
);

CREATE INDEX idx_payment_credit_recovery ON payment_credit (state, recovery_after, update_time, operation_id);
