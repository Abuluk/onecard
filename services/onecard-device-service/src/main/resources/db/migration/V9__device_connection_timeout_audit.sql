ALTER TABLE device_connection_state
    ADD COLUMN offline_audited_for TIMESTAMP(6);

CREATE INDEX idx_device_connection_heartbeat
    ON device_connection_state (last_heartbeat_at, tenant_id, terminal_id);
