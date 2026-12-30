ALTER TABLE account_self_service_request ADD COLUMN result_note VARCHAR(256);
ALTER TABLE account_self_service_request ADD COLUMN fulfilled_card_id CHAR(36);

CREATE TABLE account_self_service_action (
    operation_id CHAR(36) NOT NULL PRIMARY KEY,
    request_id CHAR(36) NOT NULL,
    action VARCHAR(32) NOT NULL,
    actor VARCHAR(128) NOT NULL,
    note VARCHAR(256) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_self_service_action_request FOREIGN KEY (request_id)
        REFERENCES account_self_service_request (request_id)
);

CREATE INDEX idx_self_service_status_time
    ON account_self_service_request (status, create_time, request_id);
