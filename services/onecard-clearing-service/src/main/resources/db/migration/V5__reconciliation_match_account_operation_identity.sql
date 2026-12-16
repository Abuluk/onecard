ALTER TABLE reconciliation_match ADD COLUMN account_operation_id VARCHAR(128);

CREATE INDEX idx_reconciliation_match_account_operation
    ON reconciliation_match (account_operation_id, match_status);
