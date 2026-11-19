ALTER TABLE offline_transaction ADD COLUMN recovery_after TIMESTAMP(6);
CREATE INDEX idx_offline_transaction_recovery ON offline_transaction (state, recovery_after, update_time, operation_id);
