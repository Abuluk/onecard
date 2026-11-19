CREATE TABLE risk_rule_version (
    version_id BIGINT NOT NULL PRIMARY KEY,
    previous_version_id BIGINT,
    account_single DECIMAL(19, 2) NOT NULL,
    account_daily DECIMAL(19, 2) NOT NULL,
    account_count BIGINT NOT NULL,
    card_single DECIMAL(19, 2) NOT NULL,
    card_daily DECIMAL(19, 2) NOT NULL,
    card_count BIGINT NOT NULL,
    actor_id VARCHAR(128) NOT NULL,
    change_reason VARCHAR(256) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT chk_risk_limits_nonnegative CHECK (
        account_single >= 0 AND account_daily >= 0 AND account_count >= 0
        AND card_single >= 0 AND card_daily >= 0 AND card_count >= 0
    )
);

CREATE TABLE risk_rule_head (
    head_id SMALLINT NOT NULL PRIMARY KEY,
    version_id BIGINT,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT chk_risk_rule_head_singleton CHECK (head_id = 1),
    CONSTRAINT fk_risk_rule_head_version FOREIGN KEY (version_id) REFERENCES risk_rule_version (version_id)
);

INSERT INTO risk_rule_head (head_id, version_id) VALUES (1, NULL);

CREATE TABLE risk_blacklist (
    entry_id CHAR(36) NOT NULL PRIMARY KEY,
    subject_type VARCHAR(16) NOT NULL,
    subject_id CHAR(36) NOT NULL,
    active_from TIMESTAMP(6) NOT NULL,
    active_until TIMESTAMP(6),
    revoked_at TIMESTAMP(6),
    actor_id VARCHAR(128) NOT NULL,
    reason VARCHAR(256) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT chk_risk_blacklist_subject CHECK (subject_type = 'ACCOUNT' OR subject_type = 'CARD'),
    CONSTRAINT chk_risk_blacklist_window CHECK (active_until IS NULL OR active_until > active_from)
);

CREATE INDEX idx_risk_blacklist_subject ON risk_blacklist (subject_type, subject_id, active_from, active_until, revoked_at);

CREATE TABLE risk_usage_window (
    subject_type VARCHAR(16) NOT NULL,
    subject_id CHAR(36) NOT NULL,
    window_date DATE NOT NULL,
    posted_amount DECIMAL(19, 2) NOT NULL DEFAULT 0.00,
    posted_count BIGINT NOT NULL DEFAULT 0,
    reserved_amount DECIMAL(19, 2) NOT NULL DEFAULT 0.00,
    reserved_count BIGINT NOT NULL DEFAULT 0,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (subject_type, subject_id, window_date),
    CONSTRAINT chk_risk_usage_subject CHECK (subject_type = 'ACCOUNT' OR subject_type = 'CARD'),
    CONSTRAINT chk_risk_usage_nonnegative CHECK (
        posted_amount >= 0 AND posted_count >= 0 AND reserved_amount >= 0 AND reserved_count >= 0
    )
);

CREATE TABLE risk_decision (
    operation_id VARCHAR(128) NOT NULL PRIMARY KEY,
    request_hash CHAR(64) NOT NULL,
    account_id CHAR(36) NOT NULL,
    card_id CHAR(36) NOT NULL,
    amount DECIMAL(19, 2) NOT NULL,
    mode VARCHAR(16) NOT NULL,
    decision VARCHAR(16) NOT NULL,
    reason VARCHAR(64) NOT NULL,
    rule_version BIGINT,
    transaction_time TIMESTAMP(6) NOT NULL,
    usage_reserved BOOLEAN NOT NULL DEFAULT FALSE,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_risk_decision_rule FOREIGN KEY (rule_version) REFERENCES risk_rule_version (version_id),
    CONSTRAINT chk_risk_decision_mode CHECK (mode = 'ONLINE' OR mode = 'OFFLINE_REPLAY'),
    CONSTRAINT chk_risk_decision_value CHECK (
        decision = 'PASS' OR decision = 'REJECT' OR decision = 'NEED_REVIEW' OR decision = 'UNAVAILABLE'
    )
);

CREATE INDEX idx_risk_decision_account_time ON risk_decision (account_id, transaction_time);

CREATE TABLE risk_audit (
    audit_id CHAR(36) NOT NULL PRIMARY KEY,
    operation_id VARCHAR(128),
    actor_id VARCHAR(128) NOT NULL,
    action VARCHAR(64) NOT NULL,
    entity_type VARCHAR(32) NOT NULL,
    entity_id VARCHAR(128) NOT NULL,
    rule_version BIGINT,
    reason VARCHAR(256) NOT NULL,
    outcome VARCHAR(32) NOT NULL,
    trace_id CHAR(32),
    occurred_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_risk_audit_rule FOREIGN KEY (rule_version) REFERENCES risk_rule_version (version_id)
);

CREATE INDEX idx_risk_audit_entity ON risk_audit (entity_type, entity_id, occurred_at);
CREATE INDEX idx_risk_audit_operation ON risk_audit (operation_id);
