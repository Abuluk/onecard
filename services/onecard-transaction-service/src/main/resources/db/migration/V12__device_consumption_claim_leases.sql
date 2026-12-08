ALTER TABLE device_consumption_inbox
    ADD COLUMN processing_mode VARCHAR(8) NOT NULL DEFAULT 'ONLINE';

ALTER TABLE device_consumption_inbox
    ADD COLUMN processing_lease_until TIMESTAMP(6) NULL;
