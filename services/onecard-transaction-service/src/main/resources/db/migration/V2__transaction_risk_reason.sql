ALTER TABLE transaction_debit ADD COLUMN risk_reason VARCHAR(128);
CREATE INDEX idx_transaction_debit_pending ON transaction_debit (state, operation_id);
