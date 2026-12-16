CREATE INDEX idx_payment_reconciliation_payment
    ON payment_intent (channel_id, platform_status, payment_id);

CREATE INDEX idx_payment_reconciliation_attempt
    ON payment_channel_attempt (payment_id, request_type, status, response_time);
