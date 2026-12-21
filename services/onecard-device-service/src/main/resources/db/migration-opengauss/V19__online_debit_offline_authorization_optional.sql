ALTER TABLE device_online_debit_intent ALTER COLUMN reservation_id DROP NOT NULL;
ALTER TABLE device_online_debit_intent ALTER COLUMN token_version DROP NOT NULL;
