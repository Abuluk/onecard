ALTER TABLE device_event_sequence
    ADD COLUMN cursor_version SMALLINT NOT NULL DEFAULT 0;

CREATE TABLE device_message_sequence (
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    local_seq_no BIGINT NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, terminal_id, local_seq_no),
    CONSTRAINT fk_device_message_sequence_registry FOREIGN KEY (tenant_id, terminal_id)
        REFERENCES device_registry (tenant_id, terminal_id),
    CONSTRAINT chk_device_message_sequence_positive CHECK (local_seq_no >= 1)
);

INSERT INTO device_message_sequence (tenant_id, terminal_id, local_seq_no, create_time, update_time)
SELECT tenant_id, terminal_id, local_seq_no, MIN(create_time), MAX(update_time)
FROM (
    SELECT tenant_id, terminal_id, local_seq_no, create_time, update_time FROM device_inbox
    UNION ALL
    SELECT tenant_id, terminal_id, local_seq_no, create_time, update_time FROM device_heartbeat
    UNION ALL
    SELECT tenant_id, terminal_id, local_seq_no, create_time, update_time FROM device_shadow_report
) recorded_sequences
GROUP BY tenant_id, terminal_id, local_seq_no;

CREATE TABLE device_message_identity (
    tenant_id VARCHAR(64) NOT NULL,
    terminal_id VARCHAR(128) NOT NULL,
    message_id CHAR(36) NOT NULL,
    local_seq_no BIGINT NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, terminal_id, message_id),
    CONSTRAINT fk_device_message_identity_registry FOREIGN KEY (tenant_id, terminal_id)
        REFERENCES device_registry (tenant_id, terminal_id),
    CONSTRAINT chk_device_message_identity_sequence_positive CHECK (local_seq_no >= 1)
);

INSERT INTO device_message_identity (tenant_id, terminal_id, message_id, local_seq_no, create_time, update_time)
SELECT tenant_id, terminal_id, message_id, MIN(local_seq_no), MIN(create_time), MAX(update_time)
FROM (
    SELECT tenant_id, terminal_id, message_id, local_seq_no, create_time, update_time FROM device_inbox
    UNION ALL
    SELECT tenant_id, terminal_id, message_id, local_seq_no, create_time, update_time FROM device_heartbeat
    UNION ALL
    SELECT tenant_id, terminal_id, message_id, local_seq_no, create_time, update_time FROM device_shadow_report
) recorded_messages
GROUP BY tenant_id, terminal_id, message_id;
