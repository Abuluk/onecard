CREATE TABLE offline_compensation_result (
    event_id VARCHAR(128) NOT NULL PRIMARY KEY,
    review_operation_id VARCHAR(128) NOT NULL,
    offline_operation_id VARCHAR(128) NOT NULL,
    reservation_id CHAR(36) NOT NULL,
    amount DECIMAL(19, 2) NOT NULL,
    decision VARCHAR(24) NOT NULL,
    journal_id CHAR(36) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uk_offline_comp_operation UNIQUE (review_operation_id),
    CONSTRAINT uk_offline_comp_original UNIQUE (offline_operation_id),
    CONSTRAINT fk_offline_comp_original FOREIGN KEY (offline_operation_id) REFERENCES offline_transaction (operation_id)
);
