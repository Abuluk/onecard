ALTER TABLE reconciliation_source_difference
    RENAME COLUMN transaction_journal_id TO source_journal_id;

ALTER TABLE reconciliation_source_difference
    RENAME COLUMN transaction_amount TO source_amount;
