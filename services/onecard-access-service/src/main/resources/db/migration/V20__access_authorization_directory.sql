CREATE TABLE access_personnel (
    tenant_id VARCHAR(64) NOT NULL,
    person_id VARCHAR(128) NOT NULL,
    source_system VARCHAR(64) NOT NULL,
    display_name VARCHAR(128) NOT NULL,
    department_code VARCHAR(64) NULL,
    personnel_type VARCHAR(32) NOT NULL,
    employment_status VARCHAR(24) NOT NULL,
    person_status VARCHAR(16) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, person_id),
    CONSTRAINT chk_access_personnel_status CHECK (person_status IN ('ACTIVE', 'INACTIVE', 'RETIRED')),
    CONSTRAINT chk_access_personnel_employment CHECK (employment_status IN ('ACTIVE', 'INACTIVE', 'ON_LEAVE', 'RETIRED'))
);

CREATE INDEX idx_access_personnel_search ON access_personnel (tenant_id, person_status, display_name, person_id);

CREATE TABLE access_personnel_card (
    card_id CHAR(36) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    person_id VARCHAR(128) NOT NULL,
    source_system VARCHAR(64) NOT NULL,
    credential_ref VARCHAR(128) NOT NULL,
    masked_number VARCHAR(32) NOT NULL,
    issuer VARCHAR(64) NOT NULL,
    card_status VARCHAR(16) NOT NULL,
    valid_from TIMESTAMP(6) NOT NULL,
    valid_until TIMESTAMP(6) NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (card_id),
    CONSTRAINT uq_access_personnel_card_credential UNIQUE (tenant_id, credential_ref),
    CONSTRAINT fk_access_personnel_card_person FOREIGN KEY (tenant_id, person_id)
        REFERENCES access_personnel (tenant_id, person_id),
    CONSTRAINT chk_access_personnel_card_status CHECK (card_status IN ('ACTIVE', 'LOST', 'RETIRED')),
    CONSTRAINT chk_access_personnel_card_validity CHECK (valid_until IS NULL OR valid_until > valid_from)
);

CREATE INDEX idx_access_personnel_card_person ON access_personnel_card (tenant_id, person_id, card_status);

CREATE TABLE access_door_group (
    group_id CHAR(36) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    group_name VARCHAR(128) NOT NULL,
    building VARCHAR(128) NOT NULL,
    policy_ref VARCHAR(128) NOT NULL,
    access_hours VARCHAR(64) NOT NULL,
    group_status VARCHAR(16) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (group_id),
    CONSTRAINT uq_access_door_group_name UNIQUE (tenant_id, group_name),
    CONSTRAINT chk_access_door_group_status CHECK (group_status IN ('ACTIVE', 'INACTIVE', 'RETIRED'))
);

CREATE INDEX idx_access_door_group_search ON access_door_group (tenant_id, group_status, group_name);

CREATE TABLE access_door_group_door (
    tenant_id VARCHAR(64) NOT NULL,
    group_id CHAR(36) NOT NULL,
    door_id VARCHAR(128) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, group_id, door_id),
    CONSTRAINT fk_access_door_group_door_group FOREIGN KEY (group_id) REFERENCES access_door_group (group_id),
    CONSTRAINT fk_access_door_group_door_door FOREIGN KEY (tenant_id, door_id)
        REFERENCES access_door_asset (tenant_id, door_id)
);

CREATE TABLE access_door_group_member (
    tenant_id VARCHAR(64) NOT NULL,
    group_id CHAR(36) NOT NULL,
    person_id VARCHAR(128) NOT NULL,
    source_system VARCHAR(64) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, group_id, person_id),
    CONSTRAINT fk_access_door_group_member_group FOREIGN KEY (group_id) REFERENCES access_door_group (group_id),
    CONSTRAINT fk_access_door_group_member_person FOREIGN KEY (tenant_id, person_id)
        REFERENCES access_personnel (tenant_id, person_id)
);

CREATE INDEX idx_access_door_group_member_person ON access_door_group_member (tenant_id, person_id);
