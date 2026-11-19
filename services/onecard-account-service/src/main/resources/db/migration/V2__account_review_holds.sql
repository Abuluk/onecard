CREATE TABLE account_review_hold (
    operation_id VARCHAR(128) NOT NULL PRIMARY KEY,
    reservation_id CHAR(36) NOT NULL,
    source_ref VARCHAR(128) NOT NULL,
    amount DECIMAL(19, 2) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uk_account_review_source UNIQUE (source_ref),
    CONSTRAINT fk_account_review_operation FOREIGN KEY (operation_id) REFERENCES account_operation (operation_id),
    CONSTRAINT fk_account_review_reservation FOREIGN KEY (reservation_id) REFERENCES account_reservation (reservation_id),
    CONSTRAINT chk_account_review_amount CHECK (amount > 0)
);
CREATE INDEX idx_account_review_reservation ON account_review_hold (reservation_id);
