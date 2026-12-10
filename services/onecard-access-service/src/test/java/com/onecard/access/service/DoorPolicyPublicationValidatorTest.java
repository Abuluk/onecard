package com.onecard.access.service;

import com.onecard.access.entity.DoorAsset;
import com.onecard.access.entity.DoorPolicy;
import com.onecard.access.entity.DoorType;
import com.onecard.device.api.dto.ControllerAccessCapabilityVO;
import com.onecard.device.api.dto.ControllerFireInterface;
import com.onecard.device.api.dto.ControllerPowerLossMode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class DoorPolicyPublicationValidatorTest {

    private final DoorPolicyPublicationValidator validator = new DoorPolicyPublicationValidator();

    @Test
    void doesNotResolveAnUnconfiguredDoorTypeAndSecurityZoneToAGlobalPolicy() {
        DoorPolicy policy = policy(DoorType.EGRESS_ROUTE, "north-zone", approvedFireReview(
                DoorPolicy.FireAction.RELEASE, DoorPolicy.PowerLossBehavior.FAIL_OPEN), onlineOnly());

        var result = validator.findExactPolicy(List.of(policy), "school-a",
                DoorType.EGRESS_ROUTE, "south-zone");

        assertThat(result).isEmpty();
    }

    @Test
    void resolvesOnlyTheLatestPublishedPolicyForTheExactDoorTypeAndSecurityZone() {
        DoorPolicy previous = policy(DoorType.EGRESS_ROUTE, "north-zone", 1, DoorPolicy.PolicyStatus.PUBLISHED);
        DoorPolicy draft = policy(DoorType.EGRESS_ROUTE, "north-zone", 2, DoorPolicy.PolicyStatus.DRAFT);
        DoorPolicy current = policy(DoorType.EGRESS_ROUTE, "north-zone", 3, DoorPolicy.PolicyStatus.PUBLISHED);

        var resolved = validator.findExactPolicy(List.of(previous, draft, current), "school-a",
                DoorType.EGRESS_ROUTE, "north-zone");

        assertThat(resolved).contains(current);
    }

    @Test
    void failsClosedWhenTheLatestPublishedPolicyRevisionIsAmbiguous() {
        DoorPolicy first = policy(DoorType.EGRESS_ROUTE, "north-zone", 3, DoorPolicy.PolicyStatus.PUBLISHED);
        DoorPolicy second = policy(DoorType.EGRESS_ROUTE, "north-zone", 3, DoorPolicy.PolicyStatus.PUBLISHED);

        var resolved = validator.findExactPolicy(List.of(first, second), "school-a", DoorType.EGRESS_ROUTE,
                "north-zone");

        assertThat(resolved).isEmpty();
    }

    @Test
    void doesNotResolveDraftPoliciesForDeployment() {
        DoorPolicy draft = policy(DoorType.EGRESS_ROUTE, "north-zone", 3, DoorPolicy.PolicyStatus.DRAFT);

        var resolved = validator.findExactPolicy(List.of(draft), "school-a", DoorType.EGRESS_ROUTE,
                "north-zone");

        assertThat(resolved).isEmpty();
    }

    @Test
    void blocksAnEgressRouteThatDoesNotReleaseOnFire() {
        DoorAsset asset = asset(DoorType.EGRESS_ROUTE, "north-zone", DoorAsset.LockType.POWER_FAILS_OPEN,
                DoorAsset.FireInterface.DRY_CONTACT, false);
        DoorPolicy policy = policy(DoorType.EGRESS_ROUTE, "north-zone", approvedFireReview(
                DoorPolicy.FireAction.RELEASE_AND_ALERT, DoorPolicy.PowerLossBehavior.FAIL_OPEN), onlineOnly());

        var violations = validator.validateForPublication(asset, policy, verifiedCapability());

        assertThat(violations).contains(DoorPolicyPublicationValidator.Violation.EGRESS_FIRE_ACTION_MUST_RELEASE);
    }

    @Test
    void requiresDiningPassageToFreezeConsumptionWhenFireReleasesPassage() {
        DoorAsset asset = asset(DoorType.DINING_CONSUMPTION, "dining-zone", DoorAsset.LockType.POWER_FAILS_OPEN,
                DoorAsset.FireInterface.DRY_CONTACT, false);
        DoorPolicy policy = policy(DoorType.DINING_CONSUMPTION, "dining-zone", approvedFireReview(
                DoorPolicy.FireAction.RELEASE, DoorPolicy.PowerLossBehavior.FAIL_OPEN), onlineOnly());

        var violations = validator.validateForPublication(asset, policy, verifiedCapability());

        assertThat(violations)
                .contains(DoorPolicyPublicationValidator.Violation.DINING_FIRE_ACTION_MUST_FREEZE_CONSUMPTION);
    }

    @Test
    void requiresHighSecurityFireReleaseAlertAndTheTenSecondRevocationLimit() {
        DoorAsset asset = asset(DoorType.HIGH_SECURITY, "high-security-zone",
                DoorAsset.LockType.POWER_FAILS_SECURE, DoorAsset.FireInterface.FIRE_SIGNAL_INPUT, true);
        DoorPolicy policy = policy(DoorType.HIGH_SECURITY, "high-security-zone", approvedFireReview(
                DoorPolicy.FireAction.RELEASE_AND_ALERT, DoorPolicy.PowerLossBehavior.FAIL_SECURE_WITH_UPS),
                localCache(20, 20, 15, 180));

        var violations = validator.validateForPublication(asset, policy, verifiedCapability());

        assertThat(violations)
                .contains(DoorPolicyPublicationValidator.Violation.HIGH_SECURITY_REVOCATION_TARGET_EXCEEDS_TEN_SECONDS,
                        DoorPolicyPublicationValidator.Violation.OFFLINE_CACHE_EXCEEDS_REVOCATION_TARGET);
    }

    @Test
    void limitsOnlineAccessRevocationToSixtySeconds() {
        DoorAsset asset = asset(DoorType.STORAGE, "storage-zone", DoorAsset.LockType.POWER_FAILS_OPEN,
                DoorAsset.FireInterface.DRY_CONTACT, false);
        DoorPolicy policy = policy(DoorType.STORAGE, "storage-zone", approvedFireReview(
                DoorPolicy.FireAction.RELEASE, DoorPolicy.PowerLossBehavior.FAIL_OPEN), onlineOnly(61));

        var violations = validator.validateForPublication(asset, policy, verifiedCapability());

        assertThat(violations).contains(
                DoorPolicyPublicationValidator.Violation.ACCESS_REVOCATION_TARGET_EXCEEDS_SIXTY_SECONDS);
    }

    @Test
    void limitsCachedAccessRevocationTargetToSixtySecondsWhileOnline() {
        DoorAsset asset = asset(DoorType.STORAGE, "storage-zone", DoorAsset.LockType.POWER_FAILS_OPEN,
                DoorAsset.FireInterface.DRY_CONTACT, false);
        DoorPolicy policy = policy(DoorType.STORAGE, "storage-zone", approvedFireReview(
                DoorPolicy.FireAction.RELEASE, DoorPolicy.PowerLossBehavior.FAIL_OPEN), localCache(10, 30, 61, 90));

        var violations = validator.validateForPublication(asset, policy, verifiedCapability());

        assertThat(violations).contains(
                DoorPolicyPublicationValidator.Violation.ACCESS_REVOCATION_TARGET_EXCEEDS_SIXTY_SECONDS);
    }

    @Test
    void limitsOnlineDiningDebitRevocationToSixtySeconds() {
        DoorAsset asset = asset(DoorType.DINING_CONSUMPTION, "dining-zone", DoorAsset.LockType.POWER_FAILS_OPEN,
                DoorAsset.FireInterface.DRY_CONTACT, false);
        DoorPolicy policy = policy(DoorType.DINING_CONSUMPTION, "dining-zone", approvedFireReview(
                DoorPolicy.FireAction.ALLOW_PASSAGE_FREEZE_DEBIT, DoorPolicy.PowerLossBehavior.FAIL_OPEN),
                onlineOnly(61));

        var violations = validator.validateForPublication(asset, policy, verifiedCapability());

        assertThat(violations).contains(
                DoorPolicyPublicationValidator.Violation.CONSUMPTION_REVOCATION_TARGET_EXCEEDS_SIXTY_SECONDS);
    }

    @Test
    void allowsOnlineAccessAndConsumptionAtTheSixtySecondBoundary() {
        DoorAsset accessDoor = asset(DoorType.STORAGE, "storage-zone", DoorAsset.LockType.POWER_FAILS_OPEN,
                DoorAsset.FireInterface.DRY_CONTACT, false);
        DoorPolicy accessPolicy = policy(DoorType.STORAGE, "storage-zone", approvedFireReview(
                DoorPolicy.FireAction.RELEASE, DoorPolicy.PowerLossBehavior.FAIL_OPEN), onlineOnly(60));
        DoorAsset diningDoor = asset(DoorType.DINING_CONSUMPTION, "dining-zone",
                DoorAsset.LockType.POWER_FAILS_OPEN, DoorAsset.FireInterface.DRY_CONTACT, false);
        DoorPolicy diningPolicy = policy(DoorType.DINING_CONSUMPTION, "dining-zone", approvedFireReview(
                DoorPolicy.FireAction.ALLOW_PASSAGE_FREEZE_DEBIT, DoorPolicy.PowerLossBehavior.FAIL_OPEN),
                onlineOnly(60));

        assertThat(validator.validateForPublication(accessDoor, accessPolicy, verifiedCapability())).isEmpty();
        assertThat(validator.validateForPublication(diningDoor, diningPolicy, verifiedCapability())).isEmpty();
    }

    @Test
    void rejectsCacheTtlLongerThanTheRevocationTarget() {
        DoorAsset asset = asset(DoorType.STORAGE, "storage-zone", DoorAsset.LockType.POWER_FAILS_SECURE,
                DoorAsset.FireInterface.FIRE_SIGNAL_INPUT, false);
        DoorPolicy policy = policy(DoorType.STORAGE, "storage-zone", approvedFireReview(
                DoorPolicy.FireAction.RELEASE, DoorPolicy.PowerLossBehavior.FAIL_SECURE_WITH_UPS),
                localCache(20, 30, 20, 3600));

        var violations = validator.validateForPublication(asset, policy, verifiedCapability());

        assertThat(violations)
                .contains(DoorPolicyPublicationValidator.Violation.OFFLINE_CACHE_EXCEEDS_REVOCATION_TARGET);
    }

    @Test
    void rejectsCacheTtlLongerThanTheApprovedMaximumOfflineWindow() {
        DoorAsset asset = asset(DoorType.STORAGE, "storage-zone", DoorAsset.LockType.POWER_FAILS_SECURE,
                DoorAsset.FireInterface.FIRE_SIGNAL_INPUT, false);
        DoorPolicy policy = policy(DoorType.STORAGE, "storage-zone", approvedFireReview(
                DoorPolicy.FireAction.RELEASE, DoorPolicy.PowerLossBehavior.FAIL_SECURE_WITH_UPS),
                localCache(10, 120, 180, 60));

        var violations = validator.validateForPublication(asset, policy, verifiedCapability());

        assertThat(violations).contains(DoorPolicyPublicationValidator.Violation.OFFLINE_CACHE_EXCEEDS_MAXIMUM_WINDOW);
    }

    @Test
    void rejectsCacheTtlLongerThanTheVerifiedControllerCapability() {
        DoorAsset asset = asset(DoorType.STORAGE, "storage-zone", DoorAsset.LockType.POWER_FAILS_SECURE,
                DoorAsset.FireInterface.FIRE_SIGNAL_INPUT, false);
        DoorPolicy policy = policy(DoorType.STORAGE, "storage-zone", approvedFireReview(
                DoorPolicy.FireAction.RELEASE, DoorPolicy.PowerLossBehavior.FAIL_SECURE_WITH_UPS),
                localCache(20, 20, 60, 3600));

        var violations = validator.validateForPublication(asset, policy, capability(true, true, true, 5L));

        assertThat(violations)
                .contains(DoorPolicyPublicationValidator.Violation.OFFLINE_CACHE_EXCEEDS_CONTROLLER_LIMIT);
    }

    @Test
    void requiresExplicitCacheCapacityAndRecoveryOrderForLocalCache() {
        DoorAsset asset = asset(DoorType.STORAGE, "storage-zone", DoorAsset.LockType.POWER_FAILS_SECURE,
                DoorAsset.FireInterface.FIRE_SIGNAL_INPUT, false);
        DoorPolicy.OfflineSettings offlineSettings = new DoorPolicy.OfflineSettings(
                DoorPolicy.NetworkMode.LOCAL_CACHE, null, null, 60L, 3600L, 20, BigDecimal.ONE, BigDecimal.TEN,
                List.of(), false, null);
        DoorPolicy policy = policy(DoorType.STORAGE, "storage-zone", approvedFireReview(
                DoorPolicy.FireAction.RELEASE, DoorPolicy.PowerLossBehavior.FAIL_SECURE_WITH_UPS), offlineSettings);

        var violations = validator.validateForPublication(asset, policy, verifiedCapability());

        assertThat(violations).contains(DoorPolicyPublicationValidator.Violation.LOCAL_CACHE_CONFIGURATION_REQUIRED,
                DoorPolicyPublicationValidator.Violation.RECOVERY_ORDER_NOT_APPROVED);
    }

    @Test
    void allowsNonConsumptionLocalCacheWithoutAnInventedConsumptionQuota() {
        DoorAsset asset = new DoorAsset("school-a", "door-1", "controller-1", DoorType.STORAGE, "storage-zone",
                DoorAsset.AssetStatus.APPROVED, DoorAsset.LockType.POWER_FAILS_SECURE,
                DoorAsset.FireInterface.FIRE_SIGNAL_INPUT, true, false, false, false, 60L, true,
                "door-approval-evidence", "controller-model", "firmware-version", "HTTPS_JSON", "IP", "OSDP",
                150, 1000, 60L);
        DoorPolicy.OfflineSettings offlineSettings = new DoorPolicy.OfflineSettings(
                DoorPolicy.NetworkMode.LOCAL_CACHE, 10, 20L, 60L, 180L, 20, null, null,
                List.of(DoorPolicy.RecoveryStep.SYNCHRONIZE_CLOCK,
                        DoorPolicy.RecoveryStep.APPLY_ACCESS_SNAPSHOT,
                        DoorPolicy.RecoveryStep.APPLY_CREDENTIAL_SNAPSHOT,
                        DoorPolicy.RecoveryStep.APPLY_CONSUMPTION_SNAPSHOT,
                        DoorPolicy.RecoveryStep.UPLOAD_EVENTS), true, null);
        DoorPolicy policy = policy(DoorType.STORAGE, "storage-zone", approvedFireReview(
                DoorPolicy.FireAction.RELEASE, DoorPolicy.PowerLossBehavior.FAIL_SECURE_WITH_UPS), offlineSettings);

        var violations = validator.validateForPublication(asset, policy, verifiedCapability());

        assertThat(violations).isEmpty();
    }

    @Test
    void blocksLocalCacheTtlAboveTheDoorAssetLimit() {
        DoorAsset completeAsset = asset(DoorType.STORAGE, "storage-zone", DoorAsset.LockType.POWER_FAILS_OPEN,
                DoorAsset.FireInterface.DRY_CONTACT, false);
        DoorAsset assetWithShorterLimit = new DoorAsset(completeAsset.tenantId(), completeAsset.doorId(),
                completeAsset.deviceId(), completeAsset.doorType(), completeAsset.securityZone(),
                completeAsset.status(), completeAsset.lockType(), completeAsset.fireInterface(),
                completeAsset.antiPassback(), completeAsset.interlock(), completeAsset.highSecurity(),
                completeAsset.nationalCryptoCredentialRequired(), completeAsset.upsBackupSeconds(),
                completeAsset.upsBackupTestPassed(), completeAsset.approvalEvidenceReference(),
                completeAsset.controllerModel(), completeAsset.firmwareVersion(), completeAsset.protocol(),
                completeAsset.commMethod(), completeAsset.readerProtocol(), completeAsset.localCapacity(),
                completeAsset.offlineEventCapacity(), 10L);
        DoorPolicy.OfflineSettings offlineSettings = new DoorPolicy.OfflineSettings(
                DoorPolicy.NetworkMode.LOCAL_CACHE, 10, 20L, 60L, 180L, 20, null, null,
                List.of(DoorPolicy.RecoveryStep.SYNCHRONIZE_CLOCK,
                        DoorPolicy.RecoveryStep.APPLY_ACCESS_SNAPSHOT,
                        DoorPolicy.RecoveryStep.APPLY_CREDENTIAL_SNAPSHOT,
                        DoorPolicy.RecoveryStep.APPLY_CONSUMPTION_SNAPSHOT,
                        DoorPolicy.RecoveryStep.UPLOAD_EVENTS), true, null);
        DoorPolicy policy = policy(DoorType.STORAGE, "storage-zone", approvedFireReview(
                DoorPolicy.FireAction.RELEASE, DoorPolicy.PowerLossBehavior.FAIL_OPEN), offlineSettings);

        var violations = validator.validateForPublication(assetWithShorterLimit, policy, verifiedCapability());

        assertThat(violations).contains(DoorPolicyPublicationValidator.Violation.OFFLINE_CACHE_EXCEEDS_ASSET_LIMIT);
    }

    @Test
    void requiresSeparateSnapshotTtlsAndKeepsConsumptionQuotaInMoneyUnits() {
        DoorAsset asset = asset(DoorType.DINING_CONSUMPTION, "dining-zone", DoorAsset.LockType.POWER_FAILS_OPEN,
                DoorAsset.FireInterface.DRY_CONTACT, false);
        DoorPolicy policy = new DoorPolicy("school-a", DoorType.DINING_CONSUMPTION, "dining-zone", 1,
                DoorPolicy.PolicyStatus.DRAFT,
                approvedFireReview(DoorPolicy.FireAction.ALLOW_PASSAGE_FREEZE_DEBIT,
                        DoorPolicy.PowerLossBehavior.FAIL_OPEN),
                new DoorPolicy.OfflineSettings(DoorPolicy.NetworkMode.LOCAL_CACHE, 10, 20L, 60L, 30L, 20,
                        BigDecimal.valueOf(20), BigDecimal.TEN,
                        List.of(DoorPolicy.RecoveryStep.SYNCHRONIZE_CLOCK,
                                DoorPolicy.RecoveryStep.APPLY_ACCESS_SNAPSHOT,
                                DoorPolicy.RecoveryStep.APPLY_CREDENTIAL_SNAPSHOT,
                                DoorPolicy.RecoveryStep.APPLY_CONSUMPTION_SNAPSHOT,
                                DoorPolicy.RecoveryStep.UPLOAD_EVENTS), true, "consumption-cap-evidence"),
                new DoorPolicy.SnapshotTtls(60L, 60L, 3601L), capacityPlan());

        var violations = validator.validateForPublication(asset, policy, verifiedCapability());

        assertThat(violations).contains(DoorPolicyPublicationValidator.Violation.CONSUMPTION_SNAPSHOT_EXCEEDS_OFFLINE_WINDOW,
                DoorPolicyPublicationValidator.Violation.OFFLINE_CONSUMPTION_CAP_EXCEEDS_APPROVED_CEILING);
    }

    @Test
    void requiresControllerCapacityForTheDeclaredPlanningFactor() {
        DoorAsset asset = asset(DoorType.EGRESS_ROUTE, "north-zone", DoorAsset.LockType.POWER_FAILS_OPEN,
                DoorAsset.FireInterface.DRY_CONTACT, false);
        DoorPolicy.CapacityPlan capacityPlan = new DoorPolicy.CapacityPlan(100, new BigDecimal("1.5"));
        DoorPolicy policy = new DoorPolicy("school-a", DoorType.EGRESS_ROUTE, "north-zone", 1,
                DoorPolicy.PolicyStatus.DRAFT,
                approvedFireReview(DoorPolicy.FireAction.RELEASE, DoorPolicy.PowerLossBehavior.FAIL_OPEN), onlineOnly(),
                snapshotTtls(), capacityPlan);

        var violations = validator.validateForPublication(asset, policy, capability(true, true, false));

        assertThat(violations).contains(DoorPolicyPublicationValidator.Violation.CONTROLLER_USER_CAPACITY_INSUFFICIENT);
    }

    @Test
    void refusesPublicationWhenControllerCapabilitiesHaveNotBeenVerified() {
        DoorAsset asset = asset(DoorType.EGRESS_ROUTE, "north-zone", DoorAsset.LockType.POWER_FAILS_OPEN,
                DoorAsset.FireInterface.DRY_CONTACT, false);
        ControllerAccessCapabilityVO pending = capability(false, false, false);
        DoorPolicy policy = policy(DoorType.EGRESS_ROUTE, "north-zone", approvedFireReview(
                DoorPolicy.FireAction.RELEASE, DoorPolicy.PowerLossBehavior.FAIL_OPEN), onlineOnly());

        var violations = validator.validateForPublication(asset, policy, pending);

        assertThat(violations).contains(DoorPolicyPublicationValidator.Violation.CONTROLLER_CAPABILITY_UNVERIFIED,
                DoorPolicyPublicationValidator.Violation.OSDP_SECURE_CHANNEL_NOT_ENFORCED,
                DoorPolicyPublicationValidator.Violation.CONTROLLER_LINK_ENCRYPTION_UNVERIFIED,
                DoorPolicyPublicationValidator.Violation.FIRMWARE_NOT_ATTESTED,
                DoorPolicyPublicationValidator.Violation.DEVICE_NOT_WHITELISTED);
    }

    @Test
    void acceptsAnApprovedPolicyWhenEveryDeclaredCapabilityAndGateIsMet() {
        DoorAsset asset = asset(DoorType.HIGH_SECURITY, "high-security-zone",
                DoorAsset.LockType.POWER_FAILS_SECURE, DoorAsset.FireInterface.FIRE_SIGNAL_INPUT, true);
        DoorPolicy policy = policy(DoorType.HIGH_SECURITY, "high-security-zone", approvedFireReview(
                DoorPolicy.FireAction.RELEASE_AND_ALERT, DoorPolicy.PowerLossBehavior.FAIL_SECURE_WITH_UPS),
                localCache(10, 10, 10, 180));

        var violations = validator.validateForPublication(asset, policy, verifiedCapability());

        assertThat(violations).isEmpty();
    }

    private static DoorAsset asset(DoorType doorType, String securityZone, DoorAsset.LockType lockType,
            DoorAsset.FireInterface fireInterface, boolean highSecurity) {
        return new DoorAsset("school-a", "door-1", "controller-1", doorType, securityZone,
                DoorAsset.AssetStatus.APPROVED, lockType, fireInterface, true, false, highSecurity, false,
                highSecurity ? 60L : null, highSecurity, "door-approval-evidence", "controller-model",
                "firmware-version", "HTTPS_JSON", "IP", "OSDP", 150, 1000, 60L);
    }

    private static DoorPolicy policy(DoorType doorType, String securityZone, DoorPolicy.FireReview fireReview,
            DoorPolicy.OfflineSettings offlineSettings) {
        return new DoorPolicy("school-a", doorType, securityZone, 1, DoorPolicy.PolicyStatus.DRAFT, fireReview,
                offlineSettings, snapshotTtls(), capacityPlan());
    }

    private static DoorPolicy policy(DoorType doorType, String securityZone, long version,
            DoorPolicy.PolicyStatus status) {
        return new DoorPolicy("school-a", doorType, securityZone, version, status,
                approvedFireReview(DoorPolicy.FireAction.RELEASE, DoorPolicy.PowerLossBehavior.FAIL_OPEN), onlineOnly(),
                snapshotTtls(), capacityPlan());
    }

    private static DoorPolicy.FireReview approvedFireReview(DoorPolicy.FireAction fireAction,
            DoorPolicy.PowerLossBehavior powerLossBehavior) {
        return new DoorPolicy.FireReview(fireAction, powerLossBehavior, true, "signed-approval-evidence");
    }

    private static DoorPolicy.OfflineSettings onlineOnly() {
        return onlineOnly(60);
    }

    private static DoorPolicy.OfflineSettings onlineOnly(long revocationTargetSeconds) {
        return new DoorPolicy.OfflineSettings(DoorPolicy.NetworkMode.ONLINE_ONLY, null, null,
                revocationTargetSeconds, null, 0,
                null, null, List.of(), true, null);
    }

    private static DoorPolicy.OfflineSettings localCache(int cacheCapacity, long cacheTtlSeconds,
            long revocationTargetSeconds, long maximumOfflineWindowSeconds) {
        return new DoorPolicy.OfflineSettings(DoorPolicy.NetworkMode.LOCAL_CACHE, cacheCapacity, cacheTtlSeconds,
                revocationTargetSeconds, maximumOfflineWindowSeconds, 20, null, null,
                List.of(DoorPolicy.RecoveryStep.SYNCHRONIZE_CLOCK, DoorPolicy.RecoveryStep.APPLY_ACCESS_SNAPSHOT,
                        DoorPolicy.RecoveryStep.APPLY_CREDENTIAL_SNAPSHOT,
                        DoorPolicy.RecoveryStep.APPLY_CONSUMPTION_SNAPSHOT, DoorPolicy.RecoveryStep.UPLOAD_EVENTS),
                true, null);
    }

    private static DoorPolicy.SnapshotTtls snapshotTtls() {
        return new DoorPolicy.SnapshotTtls(60L, 60L, 60L);
    }

    private static DoorPolicy.CapacityPlan capacityPlan() {
        return new DoorPolicy.CapacityPlan(100, new BigDecimal("1.2"));
    }

    private static ControllerAccessCapabilityVO verifiedCapability() {
        return capability(true, true, true);
    }

    private static ControllerAccessCapabilityVO capability(boolean verified, boolean secureChannelEnforced,
            boolean enoughCapacity) {
        return capability(verified, secureChannelEnforced, enoughCapacity, 3600L);
    }

    private static ControllerAccessCapabilityVO capability(boolean verified, boolean secureChannelEnforced,
            boolean enoughCapacity, long maxOfflineCacheTtlSeconds) {
        return new ControllerAccessCapabilityVO("school-a", "controller-1", "controller-model",
                "firmware-version", "HTTPS_JSON", "IP", "OSDP", enoughCapacity ? 150 : 100,
                1000, maxOfflineCacheTtlSeconds,
                Set.of(ControllerPowerLossMode.POWER_FAILS_OPEN, ControllerPowerLossMode.POWER_FAILS_SECURE),
                Set.of(ControllerFireInterface.DRY_CONTACT, ControllerFireInterface.FIRE_SIGNAL_INPUT),
                verified ? "master-slave-group" : null,
                verified ? "TLS_AES_256_GCM_SHA384" : null,
                verified ? "AES-128" : null,
                verified ? "capability-evidence-1" : null,
                verified ? "approved-profile-1" : null,
                verified, secureChannelEnforced, verified, verified, verified, verified, verified, verified);
    }
}
