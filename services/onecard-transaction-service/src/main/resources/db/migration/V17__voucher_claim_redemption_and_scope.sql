ALTER TABLE voucher_campaign ADD COLUMN scope_type VARCHAR(32) NOT NULL DEFAULT 'ALL';
ALTER TABLE voucher_campaign ADD COLUMN scope_value VARCHAR(64);

ALTER TABLE voucher_campaign
    ADD CONSTRAINT chk_voucher_campaign_scope CHECK (scope_type = 'ALL' OR scope_type = 'SUBJECT_SOURCE'
        OR scope_type = 'ACCOUNT_IDS');

CREATE TABLE voucher_campaign_account (
    campaign_id VARCHAR(64) NOT NULL,
    account_id CHAR(36) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (campaign_id, account_id),
    CONSTRAINT fk_voucher_campaign_account_campaign FOREIGN KEY (campaign_id)
        REFERENCES voucher_campaign (campaign_id)
);

CREATE INDEX idx_voucher_campaign_account_account ON voucher_campaign_account (account_id, campaign_id);

CREATE TABLE voucher_claim (
    claim_id CHAR(36) NOT NULL PRIMARY KEY,
    campaign_id VARCHAR(64) NOT NULL,
    account_id CHAR(36) NOT NULL,
    claim_operation_id VARCHAR(128) NOT NULL,
    remaining_amount DECIMAL(19, 2) NOT NULL DEFAULT 0.00,
    remaining_uses INTEGER NOT NULL DEFAULT 0,
    status VARCHAR(16) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_voucher_claim_operation UNIQUE (claim_operation_id),
    CONSTRAINT uq_voucher_claim_campaign_account UNIQUE (campaign_id, account_id),
    CONSTRAINT fk_voucher_claim_campaign FOREIGN KEY (campaign_id) REFERENCES voucher_campaign (campaign_id),
    CONSTRAINT chk_voucher_claim_amount CHECK (remaining_amount >= 0),
    CONSTRAINT chk_voucher_claim_uses CHECK (remaining_uses >= 0),
    CONSTRAINT chk_voucher_claim_status CHECK (status = 'ACTIVE' OR status = 'EXHAUSTED')
);

CREATE INDEX idx_voucher_claim_account_status ON voucher_claim (account_id, status, create_time);

CREATE TABLE voucher_redemption (
    redemption_id CHAR(36) NOT NULL PRIMARY KEY,
    operation_id VARCHAR(128) NOT NULL,
    claim_id CHAR(36) NOT NULL,
    campaign_id VARCHAR(64) NOT NULL,
    account_id CHAR(36) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    device_occurred_at TIMESTAMP(6) NOT NULL,
    purchase_amount DECIMAL(19, 2) NOT NULL,
    voucher_amount DECIMAL(19, 2) NOT NULL,
    account_amount DECIMAL(19, 2) NOT NULL,
    currency CHAR(3) NOT NULL,
    status VARCHAR(16) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    redeemed_at TIMESTAMP(6),
    CONSTRAINT uq_voucher_redemption_operation UNIQUE (operation_id),
    CONSTRAINT fk_voucher_redemption_claim FOREIGN KEY (claim_id) REFERENCES voucher_claim (claim_id),
    CONSTRAINT fk_voucher_redemption_campaign FOREIGN KEY (campaign_id) REFERENCES voucher_campaign (campaign_id),
    CONSTRAINT chk_voucher_redemption_amount CHECK (
        purchase_amount > 0 AND voucher_amount > 0 AND account_amount >= 0
        AND purchase_amount = voucher_amount + account_amount
    ),
    CONSTRAINT chk_voucher_redemption_currency CHECK (currency = 'CNY'),
    CONSTRAINT chk_voucher_redemption_status CHECK (status = 'PROCESSING' OR status = 'REDEEMED'
        OR status = 'RELEASED')
);

CREATE INDEX idx_voucher_redemption_settlement
    ON voucher_redemption (status, redeemed_at, redemption_id);
CREATE INDEX idx_voucher_redemption_merchant_terminal
    ON voucher_redemption (tenant_id, terminal_id, redeemed_at);
CREATE INDEX idx_voucher_redemption_business_day
    ON voucher_redemption (status, device_occurred_at, redemption_id);
