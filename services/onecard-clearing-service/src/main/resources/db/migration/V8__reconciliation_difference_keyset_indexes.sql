CREATE INDEX idx_reconciliation_source_difference_page
    ON reconciliation_source_difference (import_id, difference_id);

CREATE INDEX idx_reconciliation_match_difference_page
    ON reconciliation_match (import_id, match_id);
