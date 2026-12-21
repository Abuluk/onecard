CREATE TABLE access_door_asset (
    tenant_id VARCHAR(64) NOT NULL,
    door_id VARCHAR(128) NOT NULL,
    device_id VARCHAR(128) NULL,
    door_type VARCHAR(32) NOT NULL,
    security_zone VARCHAR(128) NOT NULL,
    asset_status VARCHAR(32) NOT NULL,
    lock_type VARCHAR(32) NULL,
    fire_interface VARCHAR(32) NULL,
    anti_passback BOOLEAN NULL,
    interlock_enabled BOOLEAN NULL,
    high_security BOOLEAN NULL,
    national_crypto_credential_required BOOLEAN NULL,
    ups_backup_seconds BIGINT NULL,
    ups_backup_test_passed BOOLEAN NULL,
    approval_evidence_reference VARCHAR(256) NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, door_id),
    CONSTRAINT chk_access_door_type CHECK (door_type IN (
        'EGRESS_ROUTE', 'DINING_CONSUMPTION', 'KITCHEN', 'STORAGE', 'HIGH_SECURITY')),
    CONSTRAINT chk_access_door_asset_status CHECK (asset_status IN ('DRAFT', 'APPROVED', 'PENDING_HARDWARE_SELECTION')),
    CONSTRAINT chk_access_door_lock_type CHECK (lock_type IS NULL OR lock_type IN (
        'POWER_FAILS_OPEN', 'POWER_FAILS_SECURE')),
    CONSTRAINT chk_access_door_fire_interface CHECK (fire_interface IS NULL OR fire_interface IN (
        'DRY_CONTACT', 'FIRE_SIGNAL_INPUT', 'NONE')),
    CONSTRAINT chk_access_door_ups_backup CHECK (ups_backup_seconds IS NULL OR ups_backup_seconds > 0)
);

CREATE INDEX idx_access_door_asset_device ON access_door_asset (tenant_id, device_id);
CREATE INDEX idx_access_door_asset_policy ON access_door_asset (tenant_id, door_type, security_zone);

CREATE TABLE access_door_policy_scope (
    tenant_id VARCHAR(64) NOT NULL,
    door_type VARCHAR(32) NOT NULL,
    security_zone VARCHAR(128) NOT NULL,
    current_version BIGINT NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, door_type, security_zone),
    CONSTRAINT chk_access_door_policy_scope_version CHECK (current_version >= 0)
);

CREATE TABLE access_door_policy (
    tenant_id VARCHAR(64) NOT NULL,
    door_type VARCHAR(32) NOT NULL,
    security_zone VARCHAR(128) NOT NULL,
    policy_version BIGINT NOT NULL,
    policy_status VARCHAR(16) NOT NULL,
    fire_action VARCHAR(48) NULL,
    power_loss_behavior VARCHAR(32) NULL,
    fire_review_approved BOOLEAN NULL,
    fire_approval_reference VARCHAR(256) NULL,
    network_mode VARCHAR(16) NULL,
    offline_cache_capacity INT NULL,
    offline_cache_ttl_seconds BIGINT NULL,
    revocation_sla_seconds BIGINT NULL,
    maximum_offline_window_seconds BIGINT NULL,
    expected_offline_events INT NULL,
    offline_consumption_cap DECIMAL(19, 2) NULL,
    approved_offline_consumption_ceiling DECIMAL(19, 2) NULL,
    consumption_cap_evidence_reference VARCHAR(256) NULL,
    recovery_order_json VARCHAR(1024) NULL,
    recovery_order_approved BOOLEAN NULL,
    permission_snapshot_ttl_seconds BIGINT NULL,
    credential_snapshot_ttl_seconds BIGINT NULL,
    consumption_snapshot_ttl_seconds BIGINT NULL,
    peak_people INT NULL,
    capacity_factor DECIMAL(3, 2) NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, door_type, security_zone, policy_version),
    CONSTRAINT fk_access_door_policy_scope FOREIGN KEY (tenant_id, door_type, security_zone)
        REFERENCES access_door_policy_scope (tenant_id, door_type, security_zone),
    CONSTRAINT chk_access_door_policy_version CHECK (policy_version >= 1),
    CONSTRAINT chk_access_door_policy_status CHECK (policy_status IN ('DRAFT', 'PUBLISHED', 'REVOKED')),
    CONSTRAINT chk_access_door_policy_fire_action CHECK (fire_action IS NULL OR fire_action IN (
        'RELEASE', 'RELEASE_AND_ALERT', 'ALLOW_PASSAGE_FREEZE_DEBIT', 'PENDING_APPROVAL')),
    CONSTRAINT chk_access_door_policy_power_loss CHECK (power_loss_behavior IS NULL OR power_loss_behavior IN (
        'FAIL_OPEN', 'FAIL_SECURE_WITH_UPS', 'PENDING_APPROVAL')),
    CONSTRAINT chk_access_door_policy_network_mode CHECK (
        network_mode IS NULL OR network_mode IN ('ONLINE_ONLY', 'LOCAL_CACHE')),
    CONSTRAINT chk_access_door_policy_cache_capacity CHECK (
        offline_cache_capacity IS NULL OR offline_cache_capacity >= 0),
    CONSTRAINT chk_access_door_policy_cache_ttl CHECK (
        offline_cache_ttl_seconds IS NULL OR offline_cache_ttl_seconds >= 0),
    CONSTRAINT chk_access_door_policy_revocation CHECK (
        revocation_sla_seconds IS NULL OR revocation_sla_seconds > 0),
    CONSTRAINT chk_access_door_policy_offline_window CHECK (
        maximum_offline_window_seconds IS NULL OR maximum_offline_window_seconds > 0),
    CONSTRAINT chk_access_door_policy_expected_events CHECK (
        expected_offline_events IS NULL OR expected_offline_events >= 0),
    CONSTRAINT chk_access_door_policy_offline_consumption CHECK (
        (offline_consumption_cap IS NULL AND approved_offline_consumption_ceiling IS NULL)
        OR (offline_consumption_cap >= 0 AND approved_offline_consumption_ceiling > 0
            AND offline_consumption_cap <= approved_offline_consumption_ceiling)),
    CONSTRAINT chk_access_door_policy_snapshot_ttls CHECK (
        (permission_snapshot_ttl_seconds IS NULL OR permission_snapshot_ttl_seconds > 0)
        AND (credential_snapshot_ttl_seconds IS NULL OR credential_snapshot_ttl_seconds > 0)
        AND (consumption_snapshot_ttl_seconds IS NULL OR consumption_snapshot_ttl_seconds > 0)),
    CONSTRAINT chk_access_door_policy_capacity_plan CHECK (
        (peak_people IS NULL OR peak_people > 0)
        AND (capacity_factor IS NULL OR (capacity_factor >= 1.20 AND capacity_factor <= 1.50))),
    CONSTRAINT chk_access_door_policy_published_complete CHECK (
        policy_status <> 'PUBLISHED'
        OR (fire_action IS NOT NULL AND power_loss_behavior IS NOT NULL AND fire_review_approved = TRUE
            AND network_mode IS NOT NULL AND revocation_sla_seconds IS NOT NULL
            AND permission_snapshot_ttl_seconds IS NOT NULL AND credential_snapshot_ttl_seconds IS NOT NULL
            AND consumption_snapshot_ttl_seconds IS NOT NULL AND peak_people IS NOT NULL
            AND capacity_factor IS NOT NULL AND fire_approval_reference IS NOT NULL
            AND recovery_order_approved = TRUE
            AND (network_mode <> 'LOCAL_CACHE' OR (offline_cache_capacity > 0
                AND offline_cache_ttl_seconds > 0 AND maximum_offline_window_seconds > 0
                AND expected_offline_events > 0 AND recovery_order_json IS NOT NULL))
            AND (door_type <> 'DINING_CONSUMPTION' OR network_mode <> 'LOCAL_CACHE'
                OR (offline_consumption_cap > 0 AND approved_offline_consumption_ceiling > 0
                    AND consumption_cap_evidence_reference IS NOT NULL)))
));

CREATE INDEX idx_access_door_policy_publication
    ON access_door_policy (tenant_id, door_type, security_zone, policy_status, policy_version);

CREATE TABLE access_door_policy_idempotency (
    tenant_id VARCHAR(64) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    door_type VARCHAR(32) NOT NULL,
    security_zone VARCHAR(128) NOT NULL,
    policy_version BIGINT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, idempotency_key),
    CONSTRAINT chk_access_door_policy_idempotency_version CHECK (policy_version IS NULL OR policy_version >= 1)
);

CREATE TABLE access_door_policy_audit_head (
    tenant_id VARCHAR(64) NOT NULL,
    door_type VARCHAR(32) NOT NULL,
    security_zone VARCHAR(128) NOT NULL,
    current_sequence BIGINT NOT NULL,
    current_hash CHAR(64) NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, door_type, security_zone),
    CONSTRAINT chk_access_door_policy_audit_sequence CHECK (current_sequence >= 0)
);

CREATE TABLE access_door_policy_audit_event (
    event_id CHAR(36) NOT NULL,
    tenant_id VARCHAR(64) NOT NULL,
    door_type VARCHAR(32) NOT NULL,
    security_zone VARCHAR(128) NOT NULL,
    event_sequence BIGINT NOT NULL,
    policy_version BIGINT NOT NULL,
    event_type VARCHAR(48) NOT NULL,
    actor_id VARCHAR(128) NOT NULL,
    occurred_at TIMESTAMP(6) NOT NULL,
    payload_hash CHAR(64) NOT NULL,
    previous_hash CHAR(64) NULL,
    event_hash CHAR(64) NOT NULL,
    event_payload VARCHAR(8192) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (event_id),
    CONSTRAINT uq_access_door_policy_audit_sequence UNIQUE (
        tenant_id, door_type, security_zone, event_sequence),
    CONSTRAINT chk_access_door_policy_audit_version CHECK (policy_version >= 0),
    CONSTRAINT chk_access_door_policy_audit_event_type CHECK (event_type IN (
        'DOOR_ASSET_REGISTERED', 'DOOR_ASSET_UPDATED', 'POLICY_CREATED', 'POLICY_PUBLISHED', 'POLICY_REVOKED'))
);

CREATE INDEX idx_access_door_policy_audit_lookup
    ON access_door_policy_audit_event (tenant_id, event_type, occurred_at);

CREATE TABLE access_door_policy_audit_delivery (
    event_id CHAR(36) NOT NULL,
    delivered_at TIMESTAMP(6) NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (event_id),
    CONSTRAINT fk_access_door_policy_audit_delivery FOREIGN KEY (event_id)
        REFERENCES access_door_policy_audit_event (event_id)
);
