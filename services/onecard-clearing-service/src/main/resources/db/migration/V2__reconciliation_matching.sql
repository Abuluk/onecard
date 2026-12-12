ALTER TABLE reconciliation_import ADD COLUMN matched_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE reconciliation_import ADD COLUMN difference_count INTEGER NOT NULL DEFAULT 0;

CREATE TABLE reconciliation_match (
    match_id CHAR(36) NOT NULL PRIMARY KEY,
    import_id CHAR(36) NOT NULL,
    record_index INTEGER NOT NULL,
    source_row_number INTEGER,
    business_type VARCHAR(32) NOT NULL,
    merchant_order_no VARCHAR(128),
    provider_trade_no VARCHAR(128),
    refund_request_no VARCHAR(128),
    provider_amount DECIMAL(19, 2),
    service_fee DECIMAL(19, 2),
    match_status VARCHAR(32) NOT NULL,
    difference_code VARCHAR(64),
    payment_id CHAR(36),
    refund_id CHAR(36),
    create_time TIMESTAMP(6) NOT NULL,
    CONSTRAINT fk_reconciliation_match_import FOREIGN KEY (import_id) REFERENCES reconciliation_import (import_id),
    CONSTRAINT uk_reconciliation_match_record UNIQUE (import_id, record_index)
);

CREATE INDEX idx_reconciliation_match_difference ON reconciliation_match (import_id, match_status, record_index);
