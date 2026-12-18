CREATE TABLE payment_admin_audit (
    audit_id CHAR(36) NOT NULL PRIMARY KEY,
    operation_id VARCHAR(128),
    actor VARCHAR(128) NOT NULL,
    action VARCHAR(64) NOT NULL,
    entity_type VARCHAR(32) NOT NULL,
    entity_id VARCHAR(128) NOT NULL,
    reason VARCHAR(256),
    outcome VARCHAR(32) NOT NULL,
    trace_id CHAR(32),
    occurred_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
);

CREATE INDEX idx_payment_admin_audit_occurred ON payment_admin_audit (occurred_at, audit_id);
CREATE INDEX idx_payment_admin_audit_entity ON payment_admin_audit (entity_type, entity_id, occurred_at);
