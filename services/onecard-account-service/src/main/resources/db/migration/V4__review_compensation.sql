ALTER TABLE account_review_hold ADD COLUMN compensation_operation_id VARCHAR(128);
ALTER TABLE account_review_hold ADD COLUMN compensation_evidence_ref VARCHAR(128);
ALTER TABLE account_review_hold ADD COLUMN compensation_evidence_sha256 CHAR(64);
CREATE UNIQUE INDEX uk_review_compensation ON account_review_hold (compensation_operation_id);
