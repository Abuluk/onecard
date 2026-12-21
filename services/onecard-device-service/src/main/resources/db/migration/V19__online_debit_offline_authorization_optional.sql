ALTER TABLE device_online_debit_intent MODIFY COLUMN reservation_id CHAR(36) NULL;
ALTER TABLE device_online_debit_intent MODIFY COLUMN token_version BIGINT NULL;
