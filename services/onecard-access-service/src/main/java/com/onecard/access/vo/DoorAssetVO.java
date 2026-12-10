package com.onecard.access.vo;

import com.onecard.access.entity.DoorAsset;
import com.onecard.access.dto.DoorAssetStatus;
import com.onecard.access.dto.DoorFireInterface;
import com.onecard.access.dto.DoorLockType;
import com.onecard.access.entity.DoorType;

public record DoorAssetVO(
        String tenantId,
        String doorId,
        String deviceId,
        DoorType doorType,
        String securityZone,
        DoorAssetStatus status,
        DoorLockType lockType,
        DoorFireInterface fireInterface,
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

    public static DoorAssetVO from(DoorAsset asset) {
        return new DoorAssetVO(asset.tenantId(), asset.doorId(), asset.deviceId(), asset.doorType(),
                asset.securityZone(), DoorAssetStatus.valueOf(asset.status().name()),
                asset.lockType() == null ? null : DoorLockType.valueOf(asset.lockType().name()),
                asset.fireInterface() == null ? null : DoorFireInterface.valueOf(asset.fireInterface().name()),
                asset.antiPassback(),
                asset.interlock(), asset.highSecurity(), asset.nationalCryptoCredentialRequired(),
                asset.upsBackupSeconds(), asset.upsBackupTestPassed(), asset.approvalEvidenceReference(),
                asset.controllerModel(), asset.firmwareVersion(), asset.protocol(), asset.commMethod(),
                asset.readerProtocol(), asset.localCapacity(), asset.offlineEventCapacity(),
                asset.offlineCacheTtlSeconds());
    }
}
