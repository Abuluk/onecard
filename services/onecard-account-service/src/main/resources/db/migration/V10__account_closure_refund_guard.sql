CREATE TABLE account_closure_refund_guard (
    operation_id VARCHAR(128) NOT NULL PRIMARY KEY,
    account_id CHAR(36) NOT NULL,
    payment_id CHAR(36) NOT NULL,
    original_operation_id VARCHAR(128) NOT NULL,
    amount DECIMAL(19, 2) NOT NULL,
    state VARCHAR(16) NOT NULL,
    failure_code VARCHAR(64),
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_closure_refund_guard_account FOREIGN KEY (account_id) REFERENCES account_record(account_id),
    CONSTRAINT chk_closure_refund_guard_state CHECK (state IN ('HELD', 'COMPLETED', 'RELEASED', 'REJECTED')),
    CONSTRAINT chk_closure_refund_guard_amount CHECK (amount > 0)
);
CREATE INDEX idx_closure_refund_guard_account ON account_closure_refund_guard (account_id, state);
