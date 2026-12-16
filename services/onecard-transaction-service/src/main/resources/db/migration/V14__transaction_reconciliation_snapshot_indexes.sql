CREATE INDEX idx_transaction_debit_created_operation
    ON transaction_debit (create_time, operation_id);

CREATE INDEX idx_transaction_credit_created_operation
    ON transaction_credit (create_time, operation_id);

CREATE INDEX idx_offline_transaction_created_operation
    ON offline_transaction (create_time, operation_id);
