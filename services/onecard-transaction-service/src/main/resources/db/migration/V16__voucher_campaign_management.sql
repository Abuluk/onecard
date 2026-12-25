CREATE TABLE voucher_campaign (
    campaign_id VARCHAR(64) NOT NULL PRIMARY KEY,
    operation_id CHAR(36) NOT NULL,
    name VARCHAR(128) NOT NULL,
    voucher_type VARCHAR(32) NOT NULL,
    value_amount DECIMAL(19, 2) NOT NULL,
    threshold_amount DECIMAL(19, 2),
    audience VARCHAR(128) NOT NULL,
    scene VARCHAR(256) NOT NULL,
    claimed_count INT NOT NULL DEFAULT 0,
    quota INT NOT NULL,
    redeemed_count INT NOT NULL DEFAULT 0,
    expires_on DATE NOT NULL,
    approval_department VARCHAR(128),
    status VARCHAR(16) NOT NULL,
    created_by VARCHAR(128) NOT NULL,
    updated_by VARCHAR(128) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_voucher_campaign_operation UNIQUE (operation_id),
    CONSTRAINT chk_voucher_campaign_type CHECK (voucher_type IN ('满减券', '次卡券', '储值券')),
    CONSTRAINT chk_voucher_campaign_amount CHECK (value_amount > 0 AND (threshold_amount IS NULL OR threshold_amount >= 0)),
    CONSTRAINT chk_voucher_campaign_counts CHECK (claimed_count >= 0 AND quota > 0 AND redeemed_count >= 0),
    CONSTRAINT chk_voucher_campaign_status CHECK (status IN ('ACTIVE', 'PENDING', 'DRAFT', 'PAUSED'))
);

CREATE INDEX idx_voucher_campaign_create_time ON voucher_campaign (create_time, campaign_id);
CREATE INDEX idx_voucher_campaign_status ON voucher_campaign (status, create_time);

CREATE TABLE voucher_approval_request (
    approval_id VARCHAR(64) NOT NULL PRIMARY KEY,
    campaign_id VARCHAR(64) NOT NULL,
    department VARCHAR(128) NOT NULL,
    applicant VARCHAR(128) NOT NULL,
    request_type VARCHAR(256) NOT NULL,
    quantity INT NOT NULL,
    budget_amount DECIMAL(19, 2) NOT NULL,
    status VARCHAR(16) NOT NULL,
    decision_operation_id CHAR(36),
    decided_by VARCHAR(128),
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_voucher_approval_campaign UNIQUE (campaign_id),
    CONSTRAINT uq_voucher_approval_decision_operation UNIQUE (decision_operation_id),
    CONSTRAINT fk_voucher_approval_campaign FOREIGN KEY (campaign_id) REFERENCES voucher_campaign (campaign_id),
    CONSTRAINT chk_voucher_approval_status CHECK (status IN ('PENDING', 'APPROVED', 'RETURNED'))
);

CREATE INDEX idx_voucher_approval_status ON voucher_approval_request (status, create_time);
