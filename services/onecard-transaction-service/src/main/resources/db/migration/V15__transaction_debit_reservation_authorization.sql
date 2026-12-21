ALTER TABLE transaction_debit ADD COLUMN reservation_id CHAR(36);
ALTER TABLE transaction_debit ADD COLUMN device_id VARCHAR(128);
ALTER TABLE transaction_debit ADD COLUMN token_version BIGINT;
