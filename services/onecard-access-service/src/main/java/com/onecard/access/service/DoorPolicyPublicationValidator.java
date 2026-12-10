package com.onecard.access.service;

import com.onecard.access.entity.DoorAsset;
import com.onecard.access.entity.DoorPolicy;
import com.onecard.access.entity.DoorType;
import com.onecard.device.api.dto.ControllerAccessCapabilityVO;
import com.onecard.device.api.dto.ControllerFireInterface;
import com.onecard.device.api.dto.ControllerPowerLossMode;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Validates an explicit door policy before it can be published to a controller. */
@Component
public final class DoorPolicyPublicationValidator {

    private static final BigDecimal MINIMUM_CAPACITY_FACTOR = new BigDecimal("1.2");
    private static final BigDecimal MAXIMUM_CAPACITY_FACTOR = new BigDecimal("1.5");

    public static Optional<DoorPolicy> findExactPolicy(Collection<DoorPolicy> policies, String tenantId,
            DoorType doorType, String securityZone) {
        if (policies == null || tenantId == null || doorType == null || securityZone == null) {
            return Optional.empty();
        }
        List<DoorPolicy> matches = policies.stream()
                .filter(Objects::nonNull)
                .filter(policy -> tenantId.equals(policy.tenantId()) && doorType == policy.doorType()
                        && securityZone.equals(policy.securityZone())
                        && policy.status() == DoorPolicy.PolicyStatus.PUBLISHED)
                .toList();
        long highestVersion = matches.stream().mapToLong(DoorPolicy::policyVersion).max().orElse(0);
        List<DoorPolicy> latestVersions = matches.stream()
                .filter(policy -> policy.policyVersion() == highestVersion)
                .toList();
        return latestVersions.size() == 1 ? Optional.of(latestVersions.getFirst()) : Optional.empty();
    }

    public List<Violation> validateForPublication(DoorAsset asset, DoorPolicy policy,
            ControllerAccessCapabilityVO capability) {
        List<Violation> violations = new ArrayList<>();
        if (!hasCompleteAsset(asset)) {
            violations.add(Violation.ASSET_INCOMPLETE);
            return List.copyOf(violations);
        }
        if (policy == null) {
            violations.add(Violation.POLICY_NOT_CONFIGURED);
            return List.copyOf(violations);
        }

        validatePolicyScope(asset, policy, violations);
        validateFirePolicy(asset, policy, violations);
        validatePowerLossPolicy(asset, policy, violations);
        validateOfflinePolicy(asset, policy, capability, violations);
        validateSnapshotTtls(policy, violations);
        validateCapacity(asset, policy, capability, violations);
        validateControllerCapability(asset, capability, violations);
        return List.copyOf(violations);
    }

    private static boolean hasCompleteAsset(DoorAsset asset) {
        return asset != null && asset.hasCompleteInventory();
    }

    private static void validatePolicyScope(DoorAsset asset, DoorPolicy policy, List<Violation> violations) {
        if (!asset.tenantId().equals(policy.tenantId()) || asset.doorType() != policy.doorType()
                || !asset.securityZone().equals(policy.securityZone())) {
            violations.add(Violation.POLICY_SCOPE_MISMATCH);
        }
        if (policy.policyVersion() < 1 || policy.status() == null) {
            violations.add(Violation.POLICY_REVISION_INVALID);
        }
        if (policy.fireReview() == null || policy.offlineSettings() == null || policy.snapshotTtls() == null
                || policy.capacityPlan() == null) {
            violations.add(Violation.POLICY_CONFIGURATION_INCOMPLETE);
        }
    }

    private static void validateFirePolicy(DoorAsset asset, DoorPolicy policy, List<Violation> violations) {
        DoorPolicy.FireReview fireReview = policy.fireReview();
        if (fireReview == null) return;
        if (!fireReview.approved() || !hasText(fireReview.evidenceReference())) {
            violations.add(Violation.FIRE_POLICY_APPROVAL_MISSING);
        }
        if (fireReview.fireAction() == null || fireReview.fireAction() == DoorPolicy.FireAction.PENDING_APPROVAL) {
            violations.add(Violation.FIRE_ACTION_PENDING);
            return;
        }
        if (asset.doorType() == DoorType.EGRESS_ROUTE && fireReview.fireAction() != DoorPolicy.FireAction.RELEASE) {
            violations.add(Violation.EGRESS_FIRE_ACTION_MUST_RELEASE);
        }
        if (asset.doorType() == DoorType.DINING_CONSUMPTION
                && fireReview.fireAction() != DoorPolicy.FireAction.ALLOW_PASSAGE_FREEZE_DEBIT) {
            violations.add(Violation.DINING_FIRE_ACTION_MUST_FREEZE_CONSUMPTION);
        }
        if ((Boolean.TRUE.equals(asset.highSecurity()) || asset.doorType() == DoorType.HIGH_SECURITY)
                && fireReview.fireAction() != DoorPolicy.FireAction.RELEASE_AND_ALERT) {
            violations.add(Violation.HIGH_SECURITY_FIRE_ACTION_MUST_RELEASE_AND_ALERT);
        }
        if (requiresFireRelease(fireReview.fireAction())) {
            if (asset.fireInterface() == DoorAsset.FireInterface.NONE) {
                violations.add(Violation.FIRE_INTERFACE_REQUIRED);
            }
            if (asset.doorType() == DoorType.HIGH_SECURITY && fireReview.fireAction() == DoorPolicy.FireAction.RELEASE_AND_ALERT
                    && !hasText(fireReview.evidenceReference())) {
                violations.add(Violation.HIGH_SECURITY_FIRE_RELEASE_EVIDENCE_REQUIRED);
            }
        }
    }

    private static void validatePowerLossPolicy(DoorAsset asset, DoorPolicy policy, List<Violation> violations) {
        DoorPolicy.FireReview fireReview = policy.fireReview();
        if (fireReview == null) return;
        DoorPolicy.PowerLossBehavior behavior = fireReview.powerLossBehavior();
        if (behavior == null || behavior == DoorPolicy.PowerLossBehavior.PENDING_APPROVAL) {
            violations.add(Violation.POWER_LOSS_BEHAVIOR_PENDING);
            return;
        }
        if (asset.doorType() == DoorType.EGRESS_ROUTE && behavior != DoorPolicy.PowerLossBehavior.FAIL_OPEN) {
            violations.add(Violation.EGRESS_POWER_LOSS_MUST_FAIL_OPEN);
        }
        if ((Boolean.TRUE.equals(asset.highSecurity()) || asset.doorType() == DoorType.HIGH_SECURITY)
                && behavior != DoorPolicy.PowerLossBehavior.FAIL_OPEN
                && behavior != DoorPolicy.PowerLossBehavior.FAIL_SECURE_WITH_UPS) {
            violations.add(Violation.HIGH_SECURITY_POWER_LOSS_UNSUPPORTED);
        }
        if (behavior == DoorPolicy.PowerLossBehavior.FAIL_OPEN
                && asset.lockType() != DoorAsset.LockType.POWER_FAILS_OPEN) {
            violations.add(Violation.POWER_LOSS_BEHAVIOR_MISMATCH);
        }
        if (behavior == DoorPolicy.PowerLossBehavior.FAIL_SECURE_WITH_UPS) {
            if (asset.lockType() != DoorAsset.LockType.POWER_FAILS_SECURE) {
                violations.add(Violation.POWER_LOSS_BEHAVIOR_MISMATCH);
            }
            if (asset.upsBackupSeconds() == null || asset.upsBackupSeconds() <= 0
                    || !Boolean.TRUE.equals(asset.upsBackupTestPassed())) {
                violations.add(Violation.UPS_BACKUP_EVIDENCE_REQUIRED);
            }
            if (fireReview.fireAction() != DoorPolicy.FireAction.RELEASE_AND_ALERT
                    && fireReview.fireAction() != DoorPolicy.FireAction.RELEASE) {
                violations.add(Violation.FIRE_RELEASE_MUST_OVERRIDE_SECURE_POWER_LOSS);
            }
        }
    }

    private static void validateOfflinePolicy(DoorAsset asset, DoorPolicy policy,
            ControllerAccessCapabilityVO capability, List<Violation> violations) {
        DoorPolicy.OfflineSettings offline = policy.offlineSettings();
        if (offline == null) return;
        if (offline.networkMode() == null) {
            violations.add(Violation.NETWORK_MODE_REQUIRED);
            return;
        }
        if (!positive(offline.revocationSlaSeconds())) {
            violations.add(Violation.REVOCATION_TARGET_REQUIRED);
        }
        boolean highSecurity = Boolean.TRUE.equals(asset.highSecurity()) || asset.doorType() == DoorType.HIGH_SECURITY;
        if (highSecurity && positive(offline.revocationSlaSeconds()) && offline.revocationSlaSeconds() > 10) {
            violations.add(Violation.HIGH_SECURITY_REVOCATION_TARGET_EXCEEDS_TEN_SECONDS);
        }
        if (!highSecurity && positive(offline.revocationSlaSeconds()) && offline.revocationSlaSeconds() > 60) {
            violations.add(Violation.ACCESS_REVOCATION_TARGET_EXCEEDS_SIXTY_SECONDS);
        }
        if (asset.doorType() == DoorType.DINING_CONSUMPTION && !highSecurity
                && positive(offline.revocationSlaSeconds()) && offline.revocationSlaSeconds() > 60) {
            violations.add(Violation.CONSUMPTION_REVOCATION_TARGET_EXCEEDS_SIXTY_SECONDS);
        }
        if (offline.networkMode() == DoorPolicy.NetworkMode.ONLINE_ONLY) {
            if (hasPositive(offline.cacheCapacity()) || hasPositive(offline.cacheTtlSeconds())) {
                violations.add(Violation.ONLINE_ONLY_POLICY_HAS_OFFLINE_CACHE);
            }
            if (hasPositive(offline.expectedOfflineEvents()) || hasPositive(offline.maximumOfflineWindowSeconds())) {
                violations.add(Violation.ONLINE_ONLY_POLICY_HAS_OFFLINE_EVENTS);
            }
            return;
        }
        if (!positive(offline.cacheCapacity()) || !positive(offline.cacheTtlSeconds())
                || !positive(offline.maximumOfflineWindowSeconds()) || !positive(offline.expectedOfflineEvents())) {
            violations.add(Violation.LOCAL_CACHE_CONFIGURATION_REQUIRED);
        }
        if (positive(offline.cacheTtlSeconds()) && positive(offline.revocationSlaSeconds())
                && offline.cacheTtlSeconds() > offline.revocationSlaSeconds()) {
            violations.add(Violation.OFFLINE_CACHE_EXCEEDS_REVOCATION_TARGET);
        }
        if (positive(offline.cacheTtlSeconds()) && asset.offlineCacheTtlSeconds() != null
                && offline.cacheTtlSeconds() > asset.offlineCacheTtlSeconds()) {
            violations.add(Violation.OFFLINE_CACHE_EXCEEDS_ASSET_LIMIT);
        }
        if (positive(offline.cacheTtlSeconds()) && positive(offline.maximumOfflineWindowSeconds())
                && offline.cacheTtlSeconds() > offline.maximumOfflineWindowSeconds()) {
            violations.add(Violation.OFFLINE_CACHE_EXCEEDS_MAXIMUM_WINDOW);
        }
        if (offline.recoveryOrder() == null || !hasCompleteRecoveryOrder(offline.recoveryOrder())
                || !offline.recoveryOrderApproved()) {
            violations.add(Violation.RECOVERY_ORDER_NOT_APPROVED);
        }
        if (capability != null && capability.maxOfflineCacheTtlSeconds() != null
                && positive(offline.cacheTtlSeconds())
                && offline.cacheTtlSeconds() > capability.maxOfflineCacheTtlSeconds()) {
            violations.add(Violation.OFFLINE_CACHE_EXCEEDS_CONTROLLER_LIMIT);
        }
        if (capability != null && capability.localCapacity() != null && positive(offline.cacheCapacity())
                && offline.cacheCapacity() > capability.localCapacity()) {
            violations.add(Violation.LOCAL_CACHE_EXCEEDS_CONTROLLER_CAPACITY);
        }
        if (capability != null && capability.offlineEventCapacity() != null
                && positive(offline.expectedOfflineEvents())
                && offline.expectedOfflineEvents() > capability.offlineEventCapacity()) {
            violations.add(Violation.OFFLINE_EVENT_CAPACITY_INSUFFICIENT);
        }
        if (asset.doorType() == DoorType.DINING_CONSUMPTION) {
            if (offline.offlineConsumptionCap() == null || offline.offlineConsumptionCap().signum() <= 0
                    || offline.approvedOfflineConsumptionCeiling() == null
                    || offline.approvedOfflineConsumptionCeiling().signum() <= 0
                    || !hasText(offline.consumptionCapEvidenceReference())) {
                violations.add(Violation.OFFLINE_CONSUMPTION_CAP_REQUIRED);
            } else if (offline.offlineConsumptionCap()
                    .compareTo(offline.approvedOfflineConsumptionCeiling()) > 0) {
                violations.add(Violation.OFFLINE_CONSUMPTION_CAP_EXCEEDS_APPROVED_CEILING);
            }
        } else if (hasPositive(offline.offlineConsumptionCap())
                || hasPositive(offline.approvedOfflineConsumptionCeiling())) {
            violations.add(Violation.NON_CONSUMPTION_POLICY_HAS_OFFLINE_QUOTA);
        }
    }

    private static void validateSnapshotTtls(DoorPolicy policy, List<Violation> violations) {
        DoorPolicy.SnapshotTtls ttls = policy.snapshotTtls();
        DoorPolicy.OfflineSettings offline = policy.offlineSettings();
        if (ttls == null || !positive(ttls.permissionSeconds()) || !positive(ttls.credentialSeconds())
                || !positive(ttls.consumptionSeconds())) {
            violations.add(Violation.SNAPSHOT_TTLS_REQUIRED);
            return;
        }
        if (offline != null && offline.networkMode() == DoorPolicy.NetworkMode.LOCAL_CACHE
                && positive(offline.maximumOfflineWindowSeconds())
                && (ttls.permissionSeconds() > offline.maximumOfflineWindowSeconds()
                        || ttls.credentialSeconds() > offline.maximumOfflineWindowSeconds())) {
            violations.add(Violation.SNAPSHOT_EXCEEDS_OFFLINE_WINDOW);
        }
        if (offline != null && offline.networkMode() == DoorPolicy.NetworkMode.LOCAL_CACHE
                && positive(offline.maximumOfflineWindowSeconds())
                && ttls.consumptionSeconds() > offline.maximumOfflineWindowSeconds()) {
            violations.add(Violation.CONSUMPTION_SNAPSHOT_EXCEEDS_OFFLINE_WINDOW);
        }
    }

    private static void validateCapacity(DoorAsset asset, DoorPolicy policy,
            ControllerAccessCapabilityVO capability, List<Violation> violations) {
        DoorPolicy.CapacityPlan capacityPlan = policy.capacityPlan();
        if (capacityPlan == null || !positive(capacityPlan.peakPeople()) || capacityPlan.capacityFactor() == null) {
            violations.add(Violation.CAPACITY_PLAN_REQUIRED);
            return;
        }
        if (capacityPlan.capacityFactor().compareTo(MINIMUM_CAPACITY_FACTOR) < 0
                || capacityPlan.capacityFactor().compareTo(MAXIMUM_CAPACITY_FACTOR) > 0) {
            violations.add(Violation.CAPACITY_FACTOR_OUT_OF_RANGE);
            return;
        }
        if (capability != null && capability.localCapacity() != null) {
            int requiredCapacity = BigDecimal.valueOf(capacityPlan.peakPeople())
                    .multiply(capacityPlan.capacityFactor())
                    .setScale(0, RoundingMode.CEILING)
                    .intValueExact();
            if (capability.localCapacity() < requiredCapacity) {
                violations.add(Violation.CONTROLLER_USER_CAPACITY_INSUFFICIENT);
            }
        }
    }

    private static void validateControllerCapability(DoorAsset asset, ControllerAccessCapabilityVO capability,
            List<Violation> violations) {
        if (capability == null) {
            violations.add(Violation.CONTROLLER_CAPABILITY_UNVERIFIED);
            return;
        }
        if (!asset.tenantId().equals(capability.tenantId()) || !asset.deviceId().equals(capability.deviceId())) {
            violations.add(Violation.CONTROLLER_IDENTITY_MISMATCH);
        }
        if (!Objects.equals(asset.controllerModel(), capability.controllerModel())
                || !Objects.equals(asset.firmwareVersion(), capability.firmwareVersion())
                || !Objects.equals(asset.protocol(), capability.protocol())
                || !Objects.equals(asset.commMethod(), capability.commMethod())
                || !Objects.equals(asset.readerProtocol(), capability.readerProtocol())
                || !Objects.equals(asset.localCapacity(), capability.localCapacity())
                || !Objects.equals(asset.offlineEventCapacity(), capability.offlineEventCapacity())
                || (capability.maxOfflineCacheTtlSeconds() != null
                        && capability.maxOfflineCacheTtlSeconds() < asset.offlineCacheTtlSeconds())) {
            violations.add(Violation.CONTROLLER_ASSET_MISMATCH);
        }
        if (asset.status() != DoorAsset.AssetStatus.APPROVED
                || !hasText(asset.approvalEvidenceReference())) {
            violations.add(Violation.DOOR_ASSET_APPROVAL_REQUIRED);
        }
        if (!capability.verified()) {
            violations.add(Violation.CONTROLLER_CAPABILITY_UNVERIFIED);
        }
        if (!capability.isVerifiedCapabilityComplete()) {
            violations.add(Violation.CONTROLLER_EVIDENCE_INCOMPLETE);
        }
        if (!capability.osdpSecureChannelSupported() || !capability.osdpSecureChannelEnforced()) {
            violations.add(Violation.OSDP_SECURE_CHANNEL_NOT_ENFORCED);
        }
        if (!capability.controllerLinkProtectionVerified()) {
            violations.add(Violation.CONTROLLER_LINK_ENCRYPTION_UNVERIFIED);
        }
        if (!capability.firmwareAttested()) {
            violations.add(Violation.FIRMWARE_NOT_ATTESTED);
        }
        if (hasText(capability.masterSlaveGroupId()) && !capability.firmwareConsistentAcrossMasterSlave()) {
            violations.add(Violation.MASTER_SLAVE_FIRMWARE_INCONSISTENT);
        }
        if (!capability.deviceWhiteListed()) {
            violations.add(Violation.DEVICE_NOT_WHITELISTED);
        }
        if (Boolean.TRUE.equals(asset.nationalCryptoCredentialRequired())
                && !capability.nationalCryptoCredentialChainVerified()) {
            violations.add(Violation.NATIONAL_CRYPTO_CREDENTIAL_CHAIN_UNVERIFIED);
        }
        if (capability.supportedPowerLossModes() == null
                || !capability.supportedPowerLossModes().contains(toDevicePowerLossMode(asset.lockType()))) {
            violations.add(Violation.LOCK_MODE_UNSUPPORTED);
        }
        if (asset.fireInterface() != null && (capability.supportedFireInterfaces() == null
                || !capability.supportedFireInterfaces().contains(toDeviceFireInterface(asset.fireInterface())))) {
            violations.add(Violation.FIRE_INTERFACE_UNSUPPORTED);
        }
    }

    private static ControllerPowerLossMode toDevicePowerLossMode(DoorAsset.LockType lockType) {
        if (lockType == null) return null;
        return switch (lockType) {
            case POWER_FAILS_OPEN -> ControllerPowerLossMode.POWER_FAILS_OPEN;
            case POWER_FAILS_SECURE -> ControllerPowerLossMode.POWER_FAILS_SECURE;
        };
    }

    private static ControllerFireInterface toDeviceFireInterface(DoorAsset.FireInterface fireInterface) {
        if (fireInterface == null) return null;
        return switch (fireInterface) {
            case DRY_CONTACT -> ControllerFireInterface.DRY_CONTACT;
            case FIRE_SIGNAL_INPUT -> ControllerFireInterface.FIRE_SIGNAL_INPUT;
            case NONE -> ControllerFireInterface.NONE;
        };
    }

    private static boolean requiresFireRelease(DoorPolicy.FireAction action) {
        return action == DoorPolicy.FireAction.RELEASE || action == DoorPolicy.FireAction.RELEASE_AND_ALERT
                || action == DoorPolicy.FireAction.ALLOW_PASSAGE_FREEZE_DEBIT;
    }

    private static boolean hasCompleteRecoveryOrder(List<DoorPolicy.RecoveryStep> recoveryOrder) {
        return recoveryOrder.size() == 5
                && recoveryOrder.getFirst() == DoorPolicy.RecoveryStep.SYNCHRONIZE_CLOCK
                && recoveryOrder.getLast() == DoorPolicy.RecoveryStep.UPLOAD_EVENTS
                && recoveryOrder.contains(DoorPolicy.RecoveryStep.APPLY_ACCESS_SNAPSHOT)
                && recoveryOrder.contains(DoorPolicy.RecoveryStep.APPLY_CREDENTIAL_SNAPSHOT)
                && recoveryOrder.contains(DoorPolicy.RecoveryStep.APPLY_CONSUMPTION_SNAPSHOT)
                && recoveryOrder.indexOf(DoorPolicy.RecoveryStep.APPLY_ACCESS_SNAPSHOT)
                        < recoveryOrder.indexOf(DoorPolicy.RecoveryStep.UPLOAD_EVENTS)
                && recoveryOrder.indexOf(DoorPolicy.RecoveryStep.APPLY_CREDENTIAL_SNAPSHOT)
                        < recoveryOrder.indexOf(DoorPolicy.RecoveryStep.UPLOAD_EVENTS)
                && recoveryOrder.indexOf(DoorPolicy.RecoveryStep.APPLY_CONSUMPTION_SNAPSHOT)
                        < recoveryOrder.indexOf(DoorPolicy.RecoveryStep.UPLOAD_EVENTS);
    }

    private static boolean positive(Long value) {
        return value != null && value > 0;
    }

    private static boolean positive(Integer value) {
        return value != null && value > 0;
    }

    private static boolean hasPositive(Long value) {
        return value != null && value > 0;
    }

    private static boolean hasPositive(Integer value) {
        return value != null && value > 0;
    }

    private static boolean hasPositive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public enum Violation {
        ASSET_INCOMPLETE,
        DOOR_ASSET_APPROVAL_REQUIRED,
        POLICY_NOT_CONFIGURED,
        POLICY_REVISION_INVALID,
        POLICY_SCOPE_MISMATCH,
        POLICY_CONFIGURATION_INCOMPLETE,
        FIRE_POLICY_APPROVAL_MISSING,
        FIRE_ACTION_PENDING,
        EGRESS_FIRE_ACTION_MUST_RELEASE,
        DINING_FIRE_ACTION_MUST_FREEZE_CONSUMPTION,
        HIGH_SECURITY_FIRE_ACTION_MUST_RELEASE_AND_ALERT,
        FIRE_INTERFACE_REQUIRED,
        HIGH_SECURITY_FIRE_RELEASE_EVIDENCE_REQUIRED,
        POWER_LOSS_BEHAVIOR_PENDING,
        EGRESS_POWER_LOSS_MUST_FAIL_OPEN,
        HIGH_SECURITY_POWER_LOSS_UNSUPPORTED,
        POWER_LOSS_BEHAVIOR_MISMATCH,
        UPS_BACKUP_EVIDENCE_REQUIRED,
        FIRE_RELEASE_MUST_OVERRIDE_SECURE_POWER_LOSS,
        NETWORK_MODE_REQUIRED,
        REVOCATION_TARGET_REQUIRED,
        HIGH_SECURITY_REVOCATION_TARGET_EXCEEDS_TEN_SECONDS,
        ACCESS_REVOCATION_TARGET_EXCEEDS_SIXTY_SECONDS,
        CONSUMPTION_REVOCATION_TARGET_EXCEEDS_SIXTY_SECONDS,
        ONLINE_ONLY_POLICY_HAS_OFFLINE_CACHE,
        ONLINE_ONLY_POLICY_HAS_OFFLINE_EVENTS,
        LOCAL_CACHE_CONFIGURATION_REQUIRED,
        OFFLINE_CACHE_EXCEEDS_REVOCATION_TARGET,
        OFFLINE_CACHE_EXCEEDS_MAXIMUM_WINDOW,
        RECOVERY_ORDER_NOT_APPROVED,
        OFFLINE_CONSUMPTION_CAP_REQUIRED,
        OFFLINE_CONSUMPTION_CAP_EXCEEDS_APPROVED_CEILING,
        NON_CONSUMPTION_POLICY_HAS_OFFLINE_QUOTA,
        SNAPSHOT_TTLS_REQUIRED,
        SNAPSHOT_EXCEEDS_OFFLINE_WINDOW,
        CONSUMPTION_SNAPSHOT_EXCEEDS_OFFLINE_WINDOW,
        CAPACITY_PLAN_REQUIRED,
        CAPACITY_FACTOR_OUT_OF_RANGE,
        CONTROLLER_USER_CAPACITY_INSUFFICIENT,
        CONTROLLER_CAPABILITY_UNVERIFIED,
        CONTROLLER_IDENTITY_MISMATCH,
        OSDP_SECURE_CHANNEL_NOT_ENFORCED,
        CONTROLLER_LINK_ENCRYPTION_UNVERIFIED,
        FIRMWARE_NOT_ATTESTED,
        MASTER_SLAVE_FIRMWARE_INCONSISTENT,
        DEVICE_NOT_WHITELISTED,
        NATIONAL_CRYPTO_CREDENTIAL_CHAIN_UNVERIFIED,
        LOCK_MODE_UNSUPPORTED,
        FIRE_INTERFACE_UNSUPPORTED,
        OFFLINE_CACHE_EXCEEDS_CONTROLLER_LIMIT,
        OFFLINE_CACHE_EXCEEDS_ASSET_LIMIT,
        LOCAL_CACHE_EXCEEDS_CONTROLLER_CAPACITY,
        CONTROLLER_EVIDENCE_INCOMPLETE,
        CONTROLLER_ASSET_MISMATCH,
        OFFLINE_EVENT_CAPACITY_INSUFFICIENT
    }
}
