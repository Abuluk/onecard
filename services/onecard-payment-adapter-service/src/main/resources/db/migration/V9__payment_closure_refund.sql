ALTER TABLE payment_refund ADD COLUMN closure_refund BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE payment_refund_registration_lock (
    lock_id INTEGER NOT NULL PRIMARY KEY,
    create_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
);
INSERT INTO payment_refund_registration_lock (lock_id) VALUES (1);
