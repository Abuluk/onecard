ALTER TABLE notification_delivery
    ADD COLUMN last_attempt_at TIMESTAMP(6);

ALTER TABLE notification_delivery
    ADD COLUMN last_failure_code VARCHAR(64);

ALTER TABLE notification_delivery
    ADD COLUMN last_failure_detail VARCHAR(256);

CREATE INDEX idx_notification_delivery_event_status
    ON notification_delivery (event_id, delivery_status, update_time);

CREATE UNIQUE INDEX uk_notification_dead_letter_delivery
    ON notification_dead_letter (notification_id);

CREATE INDEX idx_notification_replay_delivery
    ON notification_replay_operation (notification_id, create_time);
