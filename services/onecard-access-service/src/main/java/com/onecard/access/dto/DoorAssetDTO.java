package com.onecard.access.dto;

import com.onecard.access.entity.DoorType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record DoorAssetDTO(
        @Size(max = 128) String deviceId,
        @NotNull DoorType doorType,
        @NotNull DoorAssetStatus status,
        DoorLockType lockType,
        DoorFireInterface fireInterface,
        Boolean antiPassback,
        Boolean interlock,
        Boolean highSecurity,
        Boolean nationalCryptoCredentialRequired,
        @Positive Long upsBackupSeconds,
        Boolean upsBackupTestPassed,
        @Size(max = 256) String approvalEvidenceReference) {
}
