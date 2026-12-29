CREATE TABLE IF NOT EXISTS consumption_discount_status (
    operation_id VARCHAR(80) NOT NULL PRIMARY KEY,
    rule_id CHAR(36) NOT NULL,
    enabled BOOLEAN NOT NULL,
    actor_id VARCHAR(128) NOT NULL,
    create_time TIMESTAMP(6) NOT NULL,
    update_time TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_discount_status_time UNIQUE (rule_id, create_time, enabled),
    CONSTRAINT fk_discount_status_rule FOREIGN KEY (rule_id) REFERENCES consumption_discount_rule (rule_id)
);

INSERT INTO consumption_discount_status (operation_id, rule_id, enabled, actor_id, create_time)
SELECT CONCAT('publish:', r.rule_id), r.rule_id, TRUE, r.created_by, r.created_at
FROM consumption_discount_rule r
WHERE NOT EXISTS (SELECT 1 FROM consumption_discount_status s WHERE s.operation_id = CONCAT('publish:', r.rule_id));

INSERT INTO consumption_discount_status (operation_id, rule_id, enabled, actor_id, create_time)
SELECT CONCAT('retire:', r.rule_id), r.rule_id, FALSE, COALESCE(r.retired_by, r.created_by), r.retired_at
FROM consumption_discount_rule r
WHERE r.retired_at IS NOT NULL
AND NOT EXISTS (SELECT 1 FROM consumption_discount_status s WHERE s.operation_id = CONCAT('retire:', r.rule_id));
