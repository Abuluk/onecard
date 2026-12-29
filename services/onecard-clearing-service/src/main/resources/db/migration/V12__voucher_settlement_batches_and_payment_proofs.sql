CREATE TABLE voucher_settlement_batch (
    batch_id CHAR(36) NOT NULL PRIMARY KEY,
    operation_id VARCHAR(128) NOT NULL,
    business_day DATE NOT NULL,
    revision INTEGER NOT NULL,
    supersedes_batch_id CHAR(36),
    snapshot_at TIMESTAMP(6) NOT NULL,
    source_count INTEGER NOT NULL,
    source_sha256 CHAR(64) NOT NULL,
    total_purchase_amount DECIMAL(19, 2) NOT NULL,
    total_voucher_amount DECIMAL(19, 2) NOT NULL,
    total_account_amount DECIMAL(19, 2) NOT NULL,
    status VARCHAR(32) NOT NULL,
    created_by VARCHAR(256) NOT NULL,
    recheck_reason VARCHAR(512),
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_voucher_settlement_operation UNIQUE (operation_id),
    CONSTRAINT uq_voucher_settlement_revision UNIQUE (business_day, revision),
    CONSTRAINT uq_voucher_settlement_successor UNIQUE (supersedes_batch_id),
    CONSTRAINT fk_voucher_settlement_supersedes FOREIGN KEY (supersedes_batch_id)
        REFERENCES voucher_settlement_batch (batch_id),
    CONSTRAINT chk_voucher_settlement_revision CHECK (revision >= 0 AND source_count >= 0),
    CONSTRAINT chk_voucher_settlement_amount CHECK (
        total_purchase_amount >= 0 AND total_voucher_amount >= 0 AND total_account_amount >= 0
        AND total_purchase_amount = total_voucher_amount + total_account_amount
    ),
    CONSTRAINT chk_voucher_settlement_status CHECK (
        status = 'READY' OR status = 'PARTIALLY_PAID' OR status = 'PAID' OR status = 'OVERPAID'
        OR status = 'MAPPING_REQUIRED'
    )
);

CREATE INDEX idx_voucher_settlement_business_day
    ON voucher_settlement_batch (business_day, revision, create_time);

CREATE TABLE voucher_settlement_item (
    item_id CHAR(36) NOT NULL PRIMARY KEY,
    origin_item_id CHAR(36) NOT NULL,
    batch_id CHAR(36) NOT NULL,
    merchant_id VARCHAR(64) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    window_name VARCHAR(128) NOT NULL,
    redemption_count INTEGER NOT NULL,
    purchase_amount DECIMAL(19, 2) NOT NULL,
    voucher_amount DECIMAL(19, 2) NOT NULL,
    account_amount DECIMAL(19, 2) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_voucher_settlement_item_terminal UNIQUE (batch_id, tenant_id, terminal_id),
    CONSTRAINT fk_voucher_settlement_item_batch FOREIGN KEY (batch_id)
        REFERENCES voucher_settlement_batch (batch_id),
    CONSTRAINT fk_voucher_settlement_item_merchant FOREIGN KEY (merchant_id)
        REFERENCES clearing_merchant (merchant_id),
    CONSTRAINT chk_voucher_settlement_item_counts CHECK (redemption_count >= 0),
    CONSTRAINT chk_voucher_settlement_item_amount CHECK (
        purchase_amount >= 0 AND voucher_amount >= 0 AND account_amount >= 0
        AND purchase_amount = voucher_amount + account_amount
    )
);

CREATE INDEX idx_voucher_settlement_item_origin ON voucher_settlement_item (origin_item_id, batch_id);

CREATE TABLE voucher_settlement_payment (
    payment_id CHAR(36) NOT NULL PRIMARY KEY,
    operation_id VARCHAR(128) NOT NULL,
    batch_id CHAR(36) NOT NULL,
    origin_item_id CHAR(36) NOT NULL,
    amount DECIMAL(19, 2) NOT NULL,
    payment_reference VARCHAR(128) NOT NULL,
    paid_by VARCHAR(256) NOT NULL,
    paid_at TIMESTAMP(6) NOT NULL,
    comment VARCHAR(512) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_voucher_settlement_payment_operation UNIQUE (operation_id),
    CONSTRAINT fk_voucher_settlement_payment_batch FOREIGN KEY (batch_id)
        REFERENCES voucher_settlement_batch (batch_id),
    CONSTRAINT fk_voucher_settlement_payment_origin FOREIGN KEY (origin_item_id)
        REFERENCES voucher_settlement_item (item_id),
    CONSTRAINT chk_voucher_settlement_payment_amount CHECK (amount > 0)
);

CREATE INDEX idx_voucher_settlement_payment_origin
    ON voucher_settlement_payment (origin_item_id, paid_at, payment_id);
