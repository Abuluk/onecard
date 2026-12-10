CREATE TABLE access_audit_retention_policy (
    policy_id VARCHAR(64) NOT NULL,
    policy_version BIGINT NOT NULL,
    online_retention_days INT NOT NULL,
    archive_retention_days INT NOT NULL,
    archive_mode VARCHAR(32) NOT NULL,
    event_categories_json LONGTEXT NOT NULL,
    evidence_reference VARCHAR(256) NOT NULL,
    effective_at TIMESTAMP(6) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (policy_id, policy_version),
    CONSTRAINT chk_access_audit_retention_version CHECK (policy_version >= 1),
    CONSTRAINT chk_access_audit_retention_period CHECK (
        online_retention_days > 0 AND archive_retention_days >= 0),
    CONSTRAINT chk_access_audit_retention_mode CHECK (archive_mode IN ('WORM_OBJECT_LOCK', 'APPEND_ONLY_TABLE'))
);

CREATE INDEX idx_access_audit_retention_effective
    ON access_audit_retention_policy (effective_at, policy_id);
