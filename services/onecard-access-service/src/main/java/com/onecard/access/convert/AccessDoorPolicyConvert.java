package com.onecard.access.convert;

import com.onecard.access.dto.DoorAssetDTO;
import com.onecard.access.dto.DoorPolicyDTO;
import com.onecard.access.entity.DoorAsset;
import com.onecard.access.entity.DoorPolicy;
import com.onecard.access.vo.DoorAssetVO;
import com.onecard.access.vo.DoorPolicyVO;

public final class AccessDoorPolicyConvert {

    private AccessDoorPolicyConvert() {
    }

    public static DoorAsset toAsset(String tenantId, String doorId, String securityZone, DoorAssetDTO request) {
        return new DoorAsset(tenantId, doorId, request.deviceId(), request.doorType(), securityZone,
                DoorAsset.AssetStatus.valueOf(request.status().name()),
                request.lockType() == null ? null : DoorAsset.LockType.valueOf(request.lockType().name()),
                request.fireInterface() == null ? null : DoorAsset.FireInterface.valueOf(request.fireInterface().name()),
                request.antiPassback(),
                request.interlock(), request.highSecurity(), request.nationalCryptoCredentialRequired(),
                request.upsBackupSeconds(), request.upsBackupTestPassed(), request.approvalEvidenceReference(),
                request.controllerModel(), request.firmwareVersion(), request.protocol(), request.commMethod(),
                request.readerProtocol(), request.localCapacity(), request.offlineEventCapacity(),
                request.offlineCacheTtlSeconds());
    }

    public static DoorPolicy toPolicy(String tenantId, DoorPolicyDTO request) {
        DoorPolicy.FireReview fireReview = null;
        if (request.fireAction() != null || request.powerLossBehavior() != null
                || request.fireReviewApproved() != null || request.fireEvidenceReference() != null) {
            fireReview = new DoorPolicy.FireReview(enumValue(request.fireAction(), DoorPolicy.FireAction.class),
                    enumValue(request.powerLossBehavior(), DoorPolicy.PowerLossBehavior.class),
                    Boolean.TRUE.equals(request.fireReviewApproved()), request.fireEvidenceReference());
        }
        DoorPolicy.OfflineSettings offlineSettings = null;
        if (hasOfflineSettings(request)) {
            offlineSettings = new DoorPolicy.OfflineSettings(
                    enumValue(request.networkMode(), DoorPolicy.NetworkMode.class), request.cacheCapacity(),
                    request.cacheTtlSeconds(), request.revocationSlaSeconds(), request.maximumOfflineWindowSeconds(),
                    request.expectedOfflineEvents(), request.offlineConsumptionCap(),
                    request.approvedOfflineConsumptionCeiling(),
                    request.recoveryOrder() == null ? null : request.recoveryOrder().stream()
                            .map(step -> DoorPolicy.RecoveryStep.valueOf(step.name())).toList(),
                    Boolean.TRUE.equals(request.recoveryOrderApproved()), request.consumptionCapEvidenceReference());
        }
        DoorPolicy.SnapshotTtls snapshotTtls = null;
        if (request.permissionSnapshotTtlSeconds() != null || request.credentialSnapshotTtlSeconds() != null
                || request.consumptionSnapshotTtlSeconds() != null) {
            snapshotTtls = new DoorPolicy.SnapshotTtls(request.permissionSnapshotTtlSeconds(),
                    request.credentialSnapshotTtlSeconds(), request.consumptionSnapshotTtlSeconds());
        }
        DoorPolicy.CapacityPlan capacityPlan = null;
        if (request.peakPeople() != null || request.capacityFactor() != null) {
            capacityPlan = new DoorPolicy.CapacityPlan(request.peakPeople(), request.capacityFactor());
        }
        return new DoorPolicy(tenantId, request.doorType(), request.securityZone(), 0,
                DoorPolicy.PolicyStatus.DRAFT, fireReview, offlineSettings, snapshotTtls, capacityPlan);
    }

    public static DoorAssetVO toAssetVO(DoorAsset asset) {
        return DoorAssetVO.from(asset);
    }

    public static DoorPolicyVO toPolicyVO(DoorPolicy policy) {
        return DoorPolicyVO.from(policy);
    }

    private static boolean hasOfflineSettings(DoorPolicyDTO request) {
        return request.networkMode() != null || request.cacheCapacity() != null || request.cacheTtlSeconds() != null
                || request.revocationSlaSeconds() != null || request.maximumOfflineWindowSeconds() != null
                || request.expectedOfflineEvents() != null || request.offlineConsumptionCap() != null
                || request.approvedOfflineConsumptionCeiling() != null
                || request.consumptionCapEvidenceReference() != null || request.recoveryOrder() != null
                || request.recoveryOrderApproved() != null;
    }

    private static <T extends Enum<T>> T enumValue(Enum<?> value, Class<T> enumType) {
        return value == null ? null : Enum.valueOf(enumType, value.name());
    }
}
