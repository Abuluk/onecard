CREATE INDEX idx_device_outbox_priority_delivery
    ON device_outbox (delivery_status, event_type, next_attempt_at, event_id);
