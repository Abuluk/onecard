CREATE TABLE transaction_credit (
    operation_id VARCHAR(128) NOT NULL PRIMARY KEY,
    account_id CHAR(36) NOT NULL,
    amount DECIMAL(19, 2) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    source_type VARCHAR(64) NOT NULL,
    source_ref VARCHAR(128) NOT NULL,
    state VARCHAR(40) NOT NULL,
    journal_id CHAR(36),
    account_reason VARCHAR(128),
    create_time TIMESTAMP(6) NOT NULL,
    update_time TIMESTAMP(6) NOT NULL,
    CONSTRAINT uk_transaction_credit_source UNIQUE (source_type, source_ref)
);
