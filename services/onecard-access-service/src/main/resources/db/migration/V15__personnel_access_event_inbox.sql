CREATE TABLE access_personnel_event_cursor (
    tenant_id VARCHAR(64) NOT NULL,
    source_system VARCHAR(64) NOT NULL,
    person_id VARCHAR(128) NOT NULL,
    last_revision BIGINT NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, source_system, person_id),
    CONSTRAINT chk_access_personnel_cursor_revision CHECK (last_revision >= 0)
);

CREATE TABLE access_personnel_event_inbox (
    tenant_id VARCHAR(64) NOT NULL,
    event_id CHAR(36) NOT NULL,
    source_system VARCHAR(64) NOT NULL,
    person_id VARCHAR(128) NOT NULL,
    source_revision BIGINT NOT NULL,
    payload_digest CHAR(64) NOT NULL,
    accepted_at TIMESTAMP(6) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, event_id),
    CONSTRAINT uq_access_personnel_event_revision UNIQUE (
        tenant_id, source_system, person_id, source_revision),
    CONSTRAINT chk_access_personnel_event_revision CHECK (source_revision >= 1)
);

CREATE INDEX idx_access_personnel_event_subject
    ON access_personnel_event_inbox (tenant_id, source_system, person_id, source_revision);
