CREATE INDEX idx_payment_intent_account_history
    ON payment_intent (account_id, create_time, payment_id);
