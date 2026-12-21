CREATE TABLE device_access_capability_group_lock (
    tenant_id VARCHAR(64) NOT NULL,
    master_slave_group_id VARCHAR(128) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, master_slave_group_id)
);
