ALTER TABLE transaction_debit ADD COLUMN recovery_after TIMESTAMP(6);
CREATE INDEX idx_transaction_debit_recovery ON transaction_debit (state, recovery_after, update_time, operation_id);
