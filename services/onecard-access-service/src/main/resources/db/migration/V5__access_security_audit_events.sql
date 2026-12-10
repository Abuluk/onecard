CREATE TABLE access_security_audit_event (
    tenant_id VARCHAR(64) NOT NULL,
    event_id CHAR(36) NOT NULL,
    source_id VARCHAR(128) NOT NULL,
    actor_id VARCHAR(128) NOT NULL,
    event_type VARCHAR(32) NOT NULL,
    outcome VARCHAR(16) NOT NULL,
    door_id VARCHAR(128) NULL,
    scope_ref VARCHAR(128) NULL,
    subject_ref VARCHAR(128) NULL,
    snapshot_version BIGINT NULL,
    reason_code VARCHAR(64) NULL,
    occurred_at TIMESTAMP(6) NOT NULL,
    received_at TIMESTAMP(6) NOT NULL,
    payload_hash CHAR(64) NOT NULL,
    event_hash CHAR(64) NOT NULL,
    PRIMARY KEY (tenant_id, event_id),
    CONSTRAINT chk_access_security_audit_event_type CHECK (event_type IN (
        'REVOCATION', 'FIRE_RELEASE', 'SNAPSHOT_EXPIRY', 'CONSUMPTION_FREEZE', 'PASSAGE_DECISION', 'KEY_ROTATION')),
    CONSTRAINT chk_access_security_audit_outcome CHECK (outcome IN (
        'ACCEPTED', 'REJECTED', 'APPLIED', 'FAILED', 'UNKNOWN')),
    CONSTRAINT chk_access_security_audit_scope CHECK (door_id IS NOT NULL OR scope_ref IS NOT NULL),
    CONSTRAINT chk_access_security_audit_snapshot_version CHECK (
        snapshot_version IS NULL OR snapshot_version > 0)
);

CREATE INDEX idx_access_security_audit_type_time
    ON access_security_audit_event (tenant_id, event_type, occurred_at, event_id);

CREATE INDEX idx_access_security_audit_door_time
    ON access_security_audit_event (tenant_id, door_id, occurred_at);

CREATE INDEX idx_access_security_audit_scope_time
    ON access_security_audit_event (tenant_id, scope_ref, occurred_at);

CREATE INDEX idx_access_security_audit_subject_time
    ON access_security_audit_event (tenant_id, subject_ref, occurred_at);
