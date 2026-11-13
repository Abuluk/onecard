CREATE TABLE account_record (
    account_id CHAR(36) NOT NULL PRIMARY KEY,
    subject_source VARCHAR(64) NOT NULL,
    subject_ref VARCHAR(128) NOT NULL,
    currency CHAR(3) NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT chk_account_currency CHECK (currency = 'CNY'),
    CONSTRAINT chk_account_status CHECK (status = 'ACTIVE' OR status = 'FROZEN' OR status = 'CLOSED')
);

CREATE INDEX idx_account_subject ON account_record (subject_source, subject_ref);

CREATE TABLE card_record (
    card_id CHAR(36) NOT NULL PRIMARY KEY,
    issuer VARCHAR(64) NOT NULL,
    token_hash CHAR(64) NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_card_issuer_token UNIQUE (issuer, token_hash),
    CONSTRAINT chk_card_status CHECK (
        status = 'ACTIVE' OR status = 'LOST' OR status = 'FROZEN' OR status = 'CANCELLED'
    )
);

CREATE TABLE account_card (
    card_id CHAR(36) NOT NULL PRIMARY KEY,
    account_id CHAR(36) NOT NULL,
    linked_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_account_card_card FOREIGN KEY (card_id) REFERENCES card_record (card_id),
    CONSTRAINT fk_account_card_account FOREIGN KEY (account_id) REFERENCES account_record (account_id)
);

CREATE INDEX idx_account_card_account ON account_card (account_id);

CREATE TABLE account_balance (
    account_id CHAR(36) NOT NULL PRIMARY KEY,
    book_balance DECIMAL(19, 2) NOT NULL DEFAULT 0.00,
    available_balance DECIMAL(19, 2) NOT NULL DEFAULT 0.00,
    reserved_balance DECIMAL(19, 2) NOT NULL DEFAULT 0.00,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_account_balance_account FOREIGN KEY (account_id) REFERENCES account_record (account_id),
    CONSTRAINT chk_account_balance_nonnegative CHECK (
        book_balance >= 0 AND available_balance >= 0 AND reserved_balance >= 0
    ),
    CONSTRAINT chk_account_balance_sum CHECK (book_balance = available_balance + reserved_balance)
);

CREATE TABLE ledger_account (
    ledger_account_id CHAR(36) NOT NULL PRIMARY KEY,
    account_type VARCHAR(32) NOT NULL,
    account_id CHAR(36),
    control_key VARCHAR(64),
    currency CHAR(3) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_ledger_account_owner UNIQUE (account_id, account_type),
    CONSTRAINT uq_ledger_control_key UNIQUE (control_key),
    CONSTRAINT fk_ledger_account_owner FOREIGN KEY (account_id) REFERENCES account_record (account_id),
    CONSTRAINT chk_ledger_account_owner CHECK (
        ((account_type = 'CUSTOMER_AVAILABLE' OR account_type = 'CUSTOMER_RESERVED')
            AND account_id IS NOT NULL AND control_key IS NULL)
        OR ((account_type = 'TOP_UP_CLEARING' OR account_type = 'MERCHANT_SETTLEMENT'
            OR account_type = 'REFUND_SUSPENSE')
            AND account_id IS NULL AND control_key IS NOT NULL)
    ),
    CONSTRAINT chk_ledger_currency CHECK (currency = 'CNY')
);

INSERT INTO ledger_account (ledger_account_id, account_type, control_key, currency)
VALUES ('10000000-0000-4000-8000-000000000001', 'TOP_UP_CLEARING', 'TOP_UP_CLEARING', 'CNY');
INSERT INTO ledger_account (ledger_account_id, account_type, control_key, currency)
VALUES ('10000000-0000-4000-8000-000000000002', 'MERCHANT_SETTLEMENT', 'MERCHANT_SETTLEMENT', 'CNY');
INSERT INTO ledger_account (ledger_account_id, account_type, control_key, currency)
VALUES ('10000000-0000-4000-8000-000000000003', 'REFUND_SUSPENSE', 'REFUND_SUSPENSE', 'CNY');

CREATE TABLE account_operation (
    operation_id VARCHAR(128) NOT NULL PRIMARY KEY,
    operation_type VARCHAR(32) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    account_id CHAR(36),
    original_operation_id VARCHAR(128),
    source_type VARCHAR(64),
    source_ref VARCHAR(128),
    amount DECIMAL(19, 2),
    status VARCHAR(16) NOT NULL,
    result_payload TEXT NOT NULL,
    journal_id CHAR(36),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_account_source_ref UNIQUE (source_type, source_ref),
    CONSTRAINT fk_account_operation_account FOREIGN KEY (account_id) REFERENCES account_record (account_id)
);

CREATE INDEX idx_account_operation_account ON account_operation (account_id, created_at);
CREATE INDEX idx_account_operation_original ON account_operation (original_operation_id);

CREATE TABLE account_journal (
    journal_id CHAR(36) NOT NULL PRIMARY KEY,
    operation_id VARCHAR(128) NOT NULL,
    account_id CHAR(36) NOT NULL,
    operation_type VARCHAR(32) NOT NULL,
    original_operation_id VARCHAR(128),
    amount DECIMAL(19, 2) NOT NULL,
    currency CHAR(3) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_account_journal_operation UNIQUE (operation_id),
    CONSTRAINT fk_account_journal_operation FOREIGN KEY (operation_id) REFERENCES account_operation (operation_id),
    CONSTRAINT fk_account_journal_account FOREIGN KEY (account_id) REFERENCES account_record (account_id),
    CONSTRAINT chk_account_journal_amount CHECK (amount > 0),
    CONSTRAINT chk_account_journal_currency CHECK (currency = 'CNY')
);

CREATE TABLE account_journal_line (
    journal_id CHAR(36) NOT NULL,
    line_no SMALLINT NOT NULL,
    ledger_account_id CHAR(36) NOT NULL,
    debit_amount DECIMAL(19, 2) NOT NULL DEFAULT 0.00,
    credit_amount DECIMAL(19, 2) NOT NULL DEFAULT 0.00,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (journal_id, line_no),
    CONSTRAINT fk_account_journal_line_journal FOREIGN KEY (journal_id) REFERENCES account_journal (journal_id),
    CONSTRAINT fk_account_journal_line_ledger FOREIGN KEY (ledger_account_id) REFERENCES ledger_account (ledger_account_id),
    CONSTRAINT chk_account_journal_line_side CHECK (
        (debit_amount > 0 AND credit_amount = 0) OR (credit_amount > 0 AND debit_amount = 0)
    )
);

CREATE INDEX idx_account_journal_line_ledger ON account_journal_line (ledger_account_id, journal_id);

CREATE TABLE account_reservation (
    reservation_id CHAR(36) NOT NULL PRIMARY KEY,
    operation_id VARCHAR(128) NOT NULL,
    account_id CHAR(36) NOT NULL,
    card_id CHAR(36) NOT NULL,
    device_id VARCHAR(128) NOT NULL,
    currency CHAR(3) NOT NULL,
    total_amount DECIMAL(19, 2) NOT NULL,
    settled_amount DECIMAL(19, 2) NOT NULL DEFAULT 0.00,
    released_amount DECIMAL(19, 2) NOT NULL DEFAULT 0.00,
    remaining_amount DECIMAL(19, 2) NOT NULL,
    token_version BIGINT NOT NULL,
    expires_at TIMESTAMP(6) NOT NULL,
    status VARCHAR(24) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_account_reservation_operation UNIQUE (operation_id),
    CONSTRAINT fk_account_reservation_operation FOREIGN KEY (operation_id) REFERENCES account_operation (operation_id),
    CONSTRAINT fk_account_reservation_account FOREIGN KEY (account_id) REFERENCES account_record (account_id),
    CONSTRAINT fk_account_reservation_card FOREIGN KEY (card_id) REFERENCES card_record (card_id),
    CONSTRAINT chk_account_reservation_amount CHECK (
        total_amount > 0 AND settled_amount >= 0 AND released_amount >= 0 AND remaining_amount >= 0
        AND total_amount = settled_amount + released_amount + remaining_amount
    ),
    CONSTRAINT chk_account_reservation_status CHECK (
        status = 'ACTIVE' OR status = 'NEED_REVIEW' OR status = 'SETTLED'
        OR status = 'RELEASED' OR status = 'PARTIALLY_CLOSED'
    ),
    CONSTRAINT chk_account_reservation_currency CHECK (currency = 'CNY')
);

CREATE INDEX idx_account_reservation_account ON account_reservation (account_id, status);
CREATE INDEX idx_account_reservation_card_device ON account_reservation (card_id, device_id, status);

CREATE TABLE account_audit (
    audit_id CHAR(36) NOT NULL PRIMARY KEY,
    operation_id VARCHAR(128),
    actor_service VARCHAR(128) NOT NULL,
    action VARCHAR(64) NOT NULL,
    entity_type VARCHAR(32) NOT NULL,
    entity_id CHAR(36) NOT NULL,
    reason VARCHAR(256),
    outcome VARCHAR(16) NOT NULL,
    trace_id CHAR(32),
    occurred_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
);

CREATE INDEX idx_account_audit_entity ON account_audit (entity_type, entity_id, occurred_at);
CREATE INDEX idx_account_audit_operation ON account_audit (operation_id);

CREATE TABLE account_outbox (
    event_id CHAR(36) NOT NULL PRIMARY KEY,
    operation_id VARCHAR(128) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    schema_version SMALLINT NOT NULL,
    aggregate_type VARCHAR(32) NOT NULL,
    aggregate_id CHAR(36) NOT NULL,
    payload TEXT NOT NULL,
    occurred_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    delivery_status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    attempts INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    published_at TIMESTAMP(6),
    last_error VARCHAR(512),
    CONSTRAINT uq_account_outbox_operation_event UNIQUE (operation_id, event_type),
    CONSTRAINT fk_account_outbox_operation FOREIGN KEY (operation_id) REFERENCES account_operation (operation_id),
    CONSTRAINT chk_account_outbox_status CHECK (
        delivery_status = 'PENDING' OR delivery_status = 'PUBLISHED' OR delivery_status = 'MANUAL_REVIEW'
    )
);

CREATE INDEX idx_account_outbox_delivery ON account_outbox (delivery_status, next_attempt_at);
