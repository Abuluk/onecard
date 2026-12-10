CREATE TABLE access_snapshot_delivery_audit_head (
    tenant_id VARCHAR(64) NOT NULL,
    door_id VARCHAR(128) NOT NULL,
    last_sequence BIGINT NOT NULL,
    last_event_hash CHAR(64) NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, door_id),
    CONSTRAINT chk_access_snapshot_delivery_audit_head_sequence CHECK (last_sequence >= 0)
);

CREATE TABLE access_snapshot_delivery_audit (
    event_id CHAR(36) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    door_id VARCHAR(128) NOT NULL,
    delivery_id CHAR(36) NOT NULL,
    event_sequence BIGINT NOT NULL,
    event_source VARCHAR(64) NOT NULL,
    actor_ref VARCHAR(128) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    occurred_at TIMESTAMP(6) NOT NULL,
    event_payload_json LONGTEXT NOT NULL,
    payload_hash CHAR(64) NOT NULL,
    previous_hash CHAR(64) NULL,
    event_hash CHAR(64) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (event_id),
    CONSTRAINT uq_access_snapshot_delivery_audit_sequence UNIQUE (tenant_id, door_id, event_sequence),
    CONSTRAINT fk_access_snapshot_delivery_audit_delivery FOREIGN KEY (delivery_id)
        REFERENCES access_snapshot_delivery (delivery_id),
    CONSTRAINT chk_access_snapshot_delivery_audit_event_sequence CHECK (event_sequence >= 1)
);

CREATE INDEX idx_access_snapshot_delivery_audit_delivery
    ON access_snapshot_delivery_audit (tenant_id, delivery_id, occurred_at);
CREATE INDEX idx_access_snapshot_delivery_audit_category
    ON access_snapshot_delivery_audit (tenant_id, event_type, occurred_at);
