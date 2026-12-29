CREATE TABLE IF NOT EXISTS consumption_discount_lock (
    lock_id INTEGER NOT NULL PRIMARY KEY
);
INSERT INTO consumption_discount_lock (lock_id)
SELECT 1 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM consumption_discount_lock WHERE lock_id = 1);

CREATE TABLE IF NOT EXISTS consumption_discount_rule (
    rule_id CHAR(36) NOT NULL PRIMARY KEY,
    rule_name VARCHAR(100) NOT NULL,
    pay_percent DECIMAL(5, 2) NOT NULL,
    exclusive_rule BOOLEAN NOT NULL,
    starts_at TIMESTAMP(6) NOT NULL,
    ends_at TIMESTAMP(6),
    created_at TIMESTAMP(6) NOT NULL,
    created_by VARCHAR(128) NOT NULL,
    retired_at TIMESTAMP(6),
    retired_by VARCHAR(128),
    CONSTRAINT chk_discount_rate CHECK (pay_percent > 0 AND pay_percent < 100),
    CONSTRAINT chk_discount_interval CHECK (ends_at IS NULL OR ends_at > starts_at)
);

CREATE TABLE IF NOT EXISTS consumption_discount_quote (
    operation_id VARCHAR(128) NOT NULL PRIMARY KEY,
    original_amount DECIMAL(19, 2) NOT NULL,
    discounted_amount DECIMAL(19, 2) NOT NULL,
    rule_id CHAR(36),
    CONSTRAINT fk_consumption_discount_rule FOREIGN KEY (rule_id) REFERENCES consumption_discount_rule (rule_id)
);
