CREATE INDEX idx_device_outbox_status_created
    ON device_outbox (delivery_status, create_time);
