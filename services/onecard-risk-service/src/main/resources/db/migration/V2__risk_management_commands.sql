CREATE TABLE risk_management_command (
    operation_id VARCHAR(128) NOT NULL PRIMARY KEY,
    operation_type VARCHAR(32) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    result_payload TEXT NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
);
