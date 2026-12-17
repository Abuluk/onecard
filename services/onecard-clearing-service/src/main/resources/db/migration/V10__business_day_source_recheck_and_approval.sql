ALTER TABLE reconciliation_import DROP INDEX uk_clearing_import_object;
ALTER TABLE reconciliation_import ADD COLUMN business_day DATE;
ALTER TABLE reconciliation_import ADD COLUMN supersedes_import_id CHAR(36);
ALTER TABLE reconciliation_import ADD COLUMN recheck_reason VARCHAR(512);
ALTER TABLE reconciliation_import ADD COLUMN import_revision INTEGER NOT NULL DEFAULT 0;

ALTER TABLE reconciliation_import
    ADD CONSTRAINT fk_clearing_import_recheck
        FOREIGN KEY (supersedes_import_id) REFERENCES reconciliation_import (import_id);

ALTER TABLE reconciliation_import
    ADD CONSTRAINT uk_clearing_import_recheck UNIQUE (supersedes_import_id);

ALTER TABLE reconciliation_import
    ADD CONSTRAINT uk_clearing_import_business_day_revision
        UNIQUE (channel_id, business_day, object_sha256, import_revision);

CREATE INDEX idx_clearing_import_business_day
    ON reconciliation_import (business_day, channel_id, create_time);

CREATE TABLE reconciliation_difference_review (
    review_id CHAR(36) NOT NULL PRIMARY KEY,
    import_id CHAR(36) NOT NULL,
    difference_id CHAR(36) NOT NULL,
    record_type VARCHAR(32) NOT NULL,
    review_round INTEGER NOT NULL,
    disposition VARCHAR(32) NOT NULL,
    review_status VARCHAR(32) NOT NULL,
    reviewer_subject VARCHAR(256) NOT NULL,
    reviewer_comment VARCHAR(2000) NOT NULL,
    approver_subject VARCHAR(256),
    approver_comment VARCHAR(2000),
    create_time TIMESTAMP(6) NOT NULL,
    update_time TIMESTAMP(6) NOT NULL,
    CONSTRAINT fk_clearing_difference_review_import FOREIGN KEY (import_id)
        REFERENCES reconciliation_import (import_id),
    CONSTRAINT uk_clearing_difference_review_round UNIQUE
        (import_id, difference_id, record_type, review_round)
);

CREATE INDEX idx_clearing_difference_review_status
    ON reconciliation_difference_review (import_id, review_status, difference_id);
