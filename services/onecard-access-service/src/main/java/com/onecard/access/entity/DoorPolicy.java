package com.onecard.access.entity;

import java.math.BigDecimal;
import java.util.List;

public record DoorPolicy(
        String tenantId,
        DoorType doorType,
        String securityZone,
        long policyVersion,
        PolicyStatus status,
        FireReview fireReview,
        OfflineSettings offlineSettings,
        SnapshotTtls snapshotTtls,
        CapacityPlan capacityPlan) {

    public DoorPolicy {
        if (offlineSettings != null && offlineSettings.recoveryOrder() != null) {
            offlineSettings = new OfflineSettings(offlineSettings.networkMode(), offlineSettings.cacheCapacity(),
                    offlineSettings.cacheTtlSeconds(), offlineSettings.revocationSlaSeconds(),
                    offlineSettings.maximumOfflineWindowSeconds(),
                    offlineSettings.expectedOfflineEvents(), offlineSettings.offlineConsumptionCap(),
                    offlineSettings.approvedOfflineConsumptionCeiling(), offlineSettings.recoveryOrder(),
                    offlineSettings.recoveryOrderApproved(), offlineSettings.consumptionCapEvidenceReference());
        }
    }

    public record FireReview(
            FireAction fireAction,
            PowerLossBehavior powerLossBehavior,
            boolean approved,
            String evidenceReference) {
    }

    public record OfflineSettings(
            NetworkMode networkMode,
            Integer cacheCapacity,
            Long cacheTtlSeconds,
            Long revocationSlaSeconds,
            Long maximumOfflineWindowSeconds,
            Integer expectedOfflineEvents,
            BigDecimal offlineConsumptionCap,
            BigDecimal approvedOfflineConsumptionCeiling,
            List<RecoveryStep> recoveryOrder,
            boolean recoveryOrderApproved,
            String consumptionCapEvidenceReference) {

        public OfflineSettings {
            if (recoveryOrder != null) {
                recoveryOrder = List.copyOf(recoveryOrder);
            }
        }
    }

    public record SnapshotTtls(
            Long permissionSeconds,
            Long credentialSeconds,
            Long consumptionSeconds) {
    }

    public record CapacityPlan(Integer peakPeople, BigDecimal capacityFactor) {
    }

    public enum FireAction {
        RELEASE,
        RELEASE_AND_ALERT,
        ALLOW_PASSAGE_FREEZE_DEBIT,
        PENDING_APPROVAL
    }

    public enum PowerLossBehavior {
        FAIL_OPEN,
        FAIL_SECURE_WITH_UPS,
        PENDING_APPROVAL
    }

    public enum NetworkMode {
        ONLINE_ONLY,
        LOCAL_CACHE
    }

    public enum PolicyStatus {
        DRAFT,
        PUBLISHED,
        REVOKED
    }

    public enum RecoveryStep {
        SYNCHRONIZE_CLOCK,
        APPLY_ACCESS_SNAPSHOT,
        APPLY_CREDENTIAL_SNAPSHOT,
        APPLY_CONSUMPTION_SNAPSHOT,
        UPLOAD_EVENTS
    }
}
