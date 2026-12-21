CREATE TABLE device_access_capability (
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    controller_model VARCHAR(128) NULL,
    firmware_version VARCHAR(128) NULL,
    protocol VARCHAR(64) NULL,
    comm_method VARCHAR(64) NULL,
    reader_protocol VARCHAR(64) NULL,
    local_capacity INT NULL,
    offline_event_capacity INT NULL,
    max_offline_cache_ttl_seconds BIGINT NULL,
    supported_power_loss_modes VARCHAR(256) NULL,
    supported_fire_interfaces VARCHAR(256) NULL,
    master_slave_group_id VARCHAR(128) NULL,
    controller_link_protection VARCHAR(128) NULL,
    osdp_secure_channel_cipher VARCHAR(32) NULL,
    capability_evidence_reference VARCHAR(256) NULL,
    verification_profile_reference VARCHAR(128) NULL,
    osdp_secure_channel_supported BOOLEAN NOT NULL,
    osdp_secure_channel_enforced BOOLEAN NOT NULL,
    controller_link_protection_verified BOOLEAN NOT NULL,
    firmware_attested BOOLEAN NOT NULL,
    firmware_consistent_across_master_slave BOOLEAN NOT NULL,
    device_white_listed BOOLEAN NOT NULL,
    national_crypto_credential_chain_verified BOOLEAN NOT NULL,
    verified BOOLEAN NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, terminal_id),
    CONSTRAINT fk_device_access_capability_registry FOREIGN KEY (tenant_id, terminal_id)
        REFERENCES device_registry (tenant_id, terminal_id),
    CONSTRAINT chk_device_access_capability_capacity CHECK (
        (local_capacity IS NULL OR local_capacity >= 0)
        AND (offline_event_capacity IS NULL OR offline_event_capacity >= 0)
        AND (max_offline_cache_ttl_seconds IS NULL OR max_offline_cache_ttl_seconds >= 0)),
    CONSTRAINT chk_device_access_capability_verified_evidence CHECK (
        verified = FALSE OR (controller_model IS NOT NULL AND firmware_version IS NOT NULL
            AND protocol IS NOT NULL AND comm_method IS NOT NULL AND reader_protocol = 'OSDP'
            AND local_capacity > 0 AND offline_event_capacity >= 0 AND max_offline_cache_ttl_seconds >= 0
            AND supported_power_loss_modes IS NOT NULL AND supported_fire_interfaces IS NOT NULL
            AND controller_link_protection IS NOT NULL AND osdp_secure_channel_cipher = 'AES-128'
            AND capability_evidence_reference IS NOT NULL AND verification_profile_reference IS NOT NULL
            AND osdp_secure_channel_supported = TRUE AND osdp_secure_channel_enforced = TRUE
            AND controller_link_protection_verified = TRUE AND firmware_attested = TRUE
            AND (master_slave_group_id IS NULL OR firmware_consistent_across_master_slave = TRUE)
            AND device_white_listed = TRUE))
);
