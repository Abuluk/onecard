ALTER TABLE access_security_audit_event ADD COLUMN credential_ref VARCHAR(128) NULL;
ALTER TABLE access_security_audit_event ADD COLUMN used_at TIMESTAMP(6) NULL;

CREATE INDEX idx_access_security_audit_credential_time
    ON access_security_audit_event (tenant_id, credential_ref, occurred_at);
