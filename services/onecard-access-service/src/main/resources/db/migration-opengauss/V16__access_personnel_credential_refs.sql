CREATE TABLE access_personnel_credential_ref (
    tenant_id VARCHAR(64) NOT NULL,
    source_system VARCHAR(64) NOT NULL,
    person_id VARCHAR(128) NOT NULL,
    scope_ref VARCHAR(128) NOT NULL,
    credential_ref VARCHAR(128) NOT NULL,
    valid_from TIMESTAMP(6) NOT NULL,
    valid_until TIMESTAMP(6) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, source_system, person_id, scope_ref),
    CONSTRAINT chk_access_personnel_credential_ref_time CHECK (valid_until > valid_from)
);

CREATE INDEX idx_access_personnel_credential_scope
    ON access_personnel_credential_ref (tenant_id, scope_ref, person_id);
