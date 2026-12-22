package com.onecard.access.entity;

public record DoorAsset(
        String tenantId,
        String doorId,
        String deviceId,
        DoorType doorType,
        String securityZone,
        AssetStatus status,
        LockType lockType,
        FireInterface fireInterface,
        Boolean antiPassback,
        Boolean interlock,
        Boolean highSecurity,
        Boolean nationalCryptoCredentialRequired,
        Long upsBackupSeconds,
        Boolean upsBackupTestPassed,
        String approvalEvidenceReference,
        String controllerModel,
        String firmwareVersion,
        String protocol,
        String commMethod,
        String readerProtocol,
        Integer localCapacity,
        Integer offlineEventCapacity,
        Long offlineCacheTtlSeconds) {

    public DoorAsset(String tenantId, String doorId, String deviceId, DoorType doorType, String securityZone,
            AssetStatus status, LockType lockType, FireInterface fireInterface, Boolean antiPassback,
            Boolean interlock, Boolean highSecurity, Boolean nationalCryptoCredentialRequired,
            Long upsBackupSeconds, Boolean upsBackupTestPassed, String approvalEvidenceReference) {
        this(tenantId, doorId, deviceId, doorType, securityZone, status, lockType, fireInterface, antiPassback,
                interlock, highSecurity, nationalCryptoCredentialRequired, upsBackupSeconds, upsBackupTestPassed,
                approvalEvidenceReference, null, null, null, null, null, null, null, null);
    }

    public boolean hasCompleteInventory() {
        return hasText(tenantId) && hasText(doorId) && hasText(deviceId) && doorType != null
                && hasText(securityZone) && status != null && lockType != null && fireInterface != null
                && antiPassback != null && interlock != null && highSecurity != null
                && nationalCryptoCredentialRequired != null && hasText(controllerModel)
                && hasText(firmwareVersion) && hasText(protocol) && hasText(commMethod)
                && hasText(readerProtocol) && localCapacity != null && localCapacity > 0
                && offlineEventCapacity != null && offlineEventCapacity >= 0
                && offlineCacheTtlSeconds != null && offlineCacheTtlSeconds >= 0;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public enum AssetStatus {
        DRAFT,
        APPROVED,
        PENDING_HARDWARE_SELECTION,
        RETIRED
    }

    public enum LockType {
        POWER_FAILS_OPEN,
        POWER_FAILS_SECURE
    }

    public enum FireInterface {
        DRY_CONTACT,
        FIRE_SIGNAL_INPUT,
        NONE
    }
}
