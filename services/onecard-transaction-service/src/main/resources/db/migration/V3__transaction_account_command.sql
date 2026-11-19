ALTER TABLE transaction_debit ADD COLUMN account_protocol VARCHAR(16) NOT NULL DEFAULT 'LEGACY';
ALTER TABLE transaction_debit ADD COLUMN account_reason VARCHAR(128);
