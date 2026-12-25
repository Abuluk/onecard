CREATE TABLE account_self_service_request (
    request_id CHAR(36) NOT NULL PRIMARY KEY,
    account_id CHAR(36) NOT NULL,
    operation_id CHAR(36) NOT NULL,
    request_type VARCHAR(32) NOT NULL,
    detail VARCHAR(256) NOT NULL,
    status VARCHAR(32) NOT NULL,
    pickup_location VARCHAR(128),
    pickup_date DATE,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_account_self_service_operation UNIQUE (account_id, operation_id),
    CONSTRAINT fk_account_self_service_request_account FOREIGN KEY (account_id) REFERENCES account_record (account_id),
    CONSTRAINT chk_account_self_service_type CHECK (
        request_type IN ('CARD_ACTIVATION', 'CARD_CORRECTION', 'SPENDING_LIMIT', 'TRADE_PASSWORD_CHANGE', 'CARD_PICKUP')
    ),
    CONSTRAINT chk_account_self_service_pickup CHECK (
        (request_type = 'CARD_PICKUP' AND pickup_location IS NOT NULL AND pickup_date IS NOT NULL)
        OR (request_type <> 'CARD_PICKUP' AND pickup_location IS NULL AND pickup_date IS NULL)
    )
);

CREATE INDEX idx_account_self_service_account_time
    ON account_self_service_request (account_id, create_time, request_id);
