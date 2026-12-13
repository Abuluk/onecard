ALTER TABLE reconciliation_import
    ADD COLUMN rule_version VARCHAR(64) NOT NULL DEFAULT 'alipay-reconciliation-v1';
