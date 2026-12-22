ALTER TABLE access_door_asset DROP CONSTRAINT chk_access_door_asset_status;

ALTER TABLE access_door_asset ADD CONSTRAINT chk_access_door_asset_status CHECK (
    asset_status IN ('DRAFT', 'APPROVED', 'PENDING_HARDWARE_SELECTION', 'RETIRED'));
