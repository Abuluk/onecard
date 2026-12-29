CREATE TABLE subsidy_batch (
    batch_id CHAR(36) NOT NULL PRIMARY KEY,
    operation_id VARCHAR(128) NOT NULL,
    name VARCHAR(128) NOT NULL,
    department VARCHAR(128) NOT NULL,
    scope_type VARCHAR(32) NOT NULL,
    scope_value VARCHAR(64) NOT NULL,
    amount_per_recipient DECIMAL(19, 2) NOT NULL,
    recipient_count INTEGER NOT NULL,
    total_amount DECIMAL(19, 2) NOT NULL,
    status VARCHAR(32) NOT NULL,
    created_by VARCHAR(256) NOT NULL,
    reason VARCHAR(256) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_subsidy_batch_operation UNIQUE (operation_id),
    CONSTRAINT chk_subsidy_scope_type CHECK (scope_type IN ('SUBJECT_SOURCE', 'ACCOUNT_IDS')),
    CONSTRAINT chk_subsidy_batch_amount CHECK (amount_per_recipient > 0 AND total_amount > 0),
    CONSTRAINT chk_subsidy_batch_recipients CHECK (recipient_count > 0),
    CONSTRAINT chk_subsidy_batch_status CHECK (
        status IN ('PENDING_APPROVAL', 'APPROVED', 'REJECTED', 'PARTIALLY_ISSUED', 'ISSUED')
    )
);

CREATE INDEX idx_subsidy_batch_status_time ON subsidy_batch (status, create_time, batch_id);

CREATE TABLE subsidy_recipient (
    batch_id CHAR(36) NOT NULL,
    account_id CHAR(36) NOT NULL,
    amount DECIMAL(19, 2) NOT NULL,
    status VARCHAR(16) NOT NULL,
    operation_id VARCHAR(128) NOT NULL,
    journal_id CHAR(36),
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (batch_id, account_id),
    CONSTRAINT uq_subsidy_recipient_operation UNIQUE (operation_id),
    CONSTRAINT fk_subsidy_recipient_batch FOREIGN KEY (batch_id) REFERENCES subsidy_batch (batch_id),
    CONSTRAINT fk_subsidy_recipient_account FOREIGN KEY (account_id) REFERENCES account_record (account_id),
    CONSTRAINT fk_subsidy_recipient_journal FOREIGN KEY (journal_id) REFERENCES account_journal (journal_id),
    CONSTRAINT chk_subsidy_recipient_amount CHECK (amount > 0),
    CONSTRAINT chk_subsidy_recipient_status CHECK (status IN ('PENDING', 'ISSUED'))
);

CREATE INDEX idx_subsidy_recipient_status ON subsidy_recipient (batch_id, status, account_id);

CREATE TABLE subsidy_approval (
    approval_id CHAR(36) NOT NULL PRIMARY KEY,
    batch_id CHAR(36) NOT NULL,
    operation_id VARCHAR(128) NOT NULL,
    approver_subject VARCHAR(256) NOT NULL,
    decision VARCHAR(16) NOT NULL,
    comment VARCHAR(2000) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_subsidy_approval_operation UNIQUE (operation_id),
    CONSTRAINT uq_subsidy_approval_subject UNIQUE (batch_id, approver_subject),
    CONSTRAINT fk_subsidy_approval_batch FOREIGN KEY (batch_id) REFERENCES subsidy_batch (batch_id),
    CONSTRAINT chk_subsidy_approval_decision CHECK (decision IN ('APPROVE', 'REJECT'))
);

CREATE INDEX idx_subsidy_approval_batch_time ON subsidy_approval (batch_id, create_time, approval_id);
