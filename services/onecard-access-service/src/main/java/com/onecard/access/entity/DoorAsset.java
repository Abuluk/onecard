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
        String approvalEvidenceReference) {

    public enum AssetStatus {
        DRAFT,
        APPROVED,
        PENDING_HARDWARE_SELECTION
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
