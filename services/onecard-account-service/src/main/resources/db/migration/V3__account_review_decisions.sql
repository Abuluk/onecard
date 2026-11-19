ALTER TABLE account_review_hold ADD COLUMN review_status VARCHAR(24) NOT NULL DEFAULT 'PENDING';
ALTER TABLE account_review_hold ADD COLUMN resolution_operation_id VARCHAR(128);
CREATE UNIQUE INDEX uk_account_review_resolution ON account_review_hold (resolution_operation_id);
