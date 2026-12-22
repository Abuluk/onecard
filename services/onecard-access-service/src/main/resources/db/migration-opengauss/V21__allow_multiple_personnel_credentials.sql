ALTER TABLE access_personnel_credential_ref DROP CONSTRAINT access_personnel_credential_ref_pkey;

ALTER TABLE access_personnel_credential_ref ADD CONSTRAINT pk_access_personnel_credential_ref
    PRIMARY KEY (tenant_id, source_system, person_id, scope_ref, credential_ref);
