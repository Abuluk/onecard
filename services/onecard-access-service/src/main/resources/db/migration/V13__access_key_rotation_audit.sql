ALTER TABLE access_security_audit_event DROP CONSTRAINT chk_access_security_audit_event_type;

ALTER TABLE access_security_audit_event ADD CONSTRAINT chk_access_security_audit_event_type CHECK (event_type IN (
    'REVOCATION', 'FIRE_RELEASE', 'SNAPSHOT_EXPIRY', 'CONSUMPTION_FREEZE', 'PASSAGE_DECISION', 'KEY_ROTATION'));
