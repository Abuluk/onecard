package com.onecard.access.vo;

import com.onecard.access.entity.DoorPolicy;
import com.onecard.access.entity.DoorType;
import java.math.BigDecimal;
import java.util.List;

public record DoorPolicyVO(
        String tenantId,
        DoorType doorType,
        String securityZone,
        long policyVersion,
        String status,
        FireReviewVO fireReview,
        OfflineSettingsVO offlineSettings,
        SnapshotTtlsVO snapshotTtls,
        CapacityPlanVO capacityPlan) {

    public static DoorPolicyVO from(DoorPolicy policy) {
        FireReviewVO fireReview = policy.fireReview() == null ? null :
                new FireReviewVO(value(policy.fireReview().fireAction()), value(policy.fireReview().powerLossBehavior()),
                        policy.fireReview().approved(), policy.fireReview().evidenceReference());
        OfflineSettingsVO offline = policy.offlineSettings() == null ? null :
                new OfflineSettingsVO(value(policy.offlineSettings().networkMode()),
                        policy.offlineSettings().cacheCapacity(), policy.offlineSettings().cacheTtlSeconds(),
                        policy.offlineSettings().revocationSlaSeconds(),
                        policy.offlineSettings().maximumOfflineWindowSeconds(),
                        policy.offlineSettings().expectedOfflineEvents(), policy.offlineSettings().offlineConsumptionCap(),
                        policy.offlineSettings().approvedOfflineConsumptionCeiling(),
                        policy.offlineSettings().recoveryOrder() == null ? null
                                : policy.offlineSettings().recoveryOrder().stream().map(Enum::name).toList(),
                        policy.offlineSettings().recoveryOrderApproved(),
                        policy.offlineSettings().consumptionCapEvidenceReference());
        SnapshotTtlsVO snapshotTtls = policy.snapshotTtls() == null ? null :
                new SnapshotTtlsVO(policy.snapshotTtls().permissionSeconds(),
                        policy.snapshotTtls().credentialSeconds(), policy.snapshotTtls().consumptionSeconds());
        CapacityPlanVO capacityPlan = policy.capacityPlan() == null ? null :
                new CapacityPlanVO(policy.capacityPlan().peakPeople(), policy.capacityPlan().capacityFactor());
        return new DoorPolicyVO(policy.tenantId(), policy.doorType(), policy.securityZone(), policy.policyVersion(),
                value(policy.status()), fireReview, offline, snapshotTtls, capacityPlan);
    }

    private static String value(Enum<?> value) {
        return value == null ? null : value.name();
    }

    public record FireReviewVO(String fireAction, String powerLossBehavior, boolean approved,
            String evidenceReference) {
    }

    public record OfflineSettingsVO(String networkMode, Integer cacheCapacity, Long cacheTtlSeconds,
            Long revocationSlaSeconds, Long maximumOfflineWindowSeconds, Integer expectedOfflineEvents,
            BigDecimal offlineConsumptionCap, BigDecimal approvedOfflineConsumptionCeiling,
            List<String> recoveryOrder, boolean recoveryOrderApproved, String consumptionCapEvidenceReference) {
    }

    public record SnapshotTtlsVO(Long permissionSeconds, Long credentialSeconds, Long consumptionSeconds) {
    }

    public record CapacityPlanVO(Integer peakPeople, BigDecimal capacityFactor) {
    }
}
