package com.onecard.access.service;

import com.onecard.access.api.dto.SignedAccessSnapshotVO;
import com.onecard.access.entity.AccessSnapshotDelivery;
import com.onecard.access.entity.AccessSnapshotDeliveryStatus;
import com.onecard.access.entity.DoorAsset;
import com.onecard.access.entity.DoorPolicy;
import com.onecard.access.mapper.AccessCredentialSnapshotMapper;
import com.onecard.access.mapper.AccessConsumptionSnapshotMapper;
import com.onecard.access.mapper.AccessDoorPolicyMapper;
import com.onecard.access.mapper.AccessSnapshotDeliveryMapper;
import com.onecard.access.mapper.PersonnelCredentialReferenceMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
public class AccessSnapshotDeliveryService {

    private static final String REQUEST_HASH_DOMAIN = "access-snapshot-delivery-v1\n";

    private final AccessDoorPolicyMapper doorPolicyMapper;
    private final AccessCredentialSnapshotMapper credentialSnapshotMapper;
    private final PersonnelCredentialReferenceMapper credentialReferenceMapper;
    private final AccessConsumptionSnapshotMapper consumptionSnapshotMapper;
    private final AccessSnapshotDeliveryMapper deliveryMapper;
    private final AccessSnapshotDeliveryAuditService auditService;
    private final AccessSnapshotService snapshotService;
    private final AccessCredentialSnapshotService credentialSnapshotService;
    private final AccessConsumptionSnapshotService consumptionSnapshotService;
    private final AccessSnapshotSigningKeyProvider signingKeyProvider;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public AccessSnapshotDeliveryService(AccessDoorPolicyMapper doorPolicyMapper,
            AccessCredentialSnapshotMapper credentialSnapshotMapper,
            PersonnelCredentialReferenceMapper credentialReferenceMapper,
            AccessConsumptionSnapshotMapper consumptionSnapshotMapper,
            AccessSnapshotDeliveryMapper deliveryMapper, AccessSnapshotDeliveryAuditService auditService,
            AccessSnapshotService snapshotService, AccessCredentialSnapshotService credentialSnapshotService,
            AccessConsumptionSnapshotService consumptionSnapshotService,
            AccessSnapshotSigningKeyProvider signingKeyProvider, JsonMapper jsonMapper, Clock clock) {
        this.doorPolicyMapper = doorPolicyMapper;
        this.credentialSnapshotMapper = credentialSnapshotMapper;
        this.credentialReferenceMapper = credentialReferenceMapper;
        this.consumptionSnapshotMapper = consumptionSnapshotMapper;
        this.deliveryMapper = deliveryMapper;
        this.auditService = auditService;
        this.snapshotService = snapshotService;
        this.credentialSnapshotService = credentialSnapshotService;
        this.consumptionSnapshotService = consumptionSnapshotService;
        this.signingKeyProvider = signingKeyProvider;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Transactional
    public AccessSnapshotDelivery queueForDoor(String tenantId, String doorId, String idempotencyKey,
            String actorRef) {
        if (actorRef == null || actorRef.isBlank()) throw new IllegalArgumentException("Snapshot actor is required");
        Instant requestedAt = now();
        String requestHash = requestHash(tenantId, doorId);
        AccessSnapshotDeliveryMapper.DeliveryReservation reservation = deliveryMapper.reserveIdempotency(
                tenantId, idempotencyKey, requestHash, requestedAt);
        if (!requestHash.equals(reservation.requestHash())) throw new IdempotencyConflictException();
        if (reservation.deliveryId() != null) {
            AccessSnapshotDelivery existing = deliveryMapper.findById(tenantId, reservation.deliveryId());
            if (existing == null) throw new IllegalStateException("Snapshot delivery idempotency result is missing");
            return existing;
        }

        DoorAsset asset = doorPolicyMapper.findAssetForUpdate(tenantId, doorId);
        if (asset == null || asset.status() != DoorAsset.AssetStatus.APPROVED || !asset.hasCompleteInventory()) {
            throw new IllegalStateException("An approved door asset with complete inventory is required");
        }
        DoorPolicy policy = doorPolicyMapper.findCurrentPublishedPolicy(tenantId, asset.doorType(),
                asset.securityZone());
        if (policy == null || policy.snapshotTtls() == null || policy.snapshotTtls().permissionSeconds() == null
                || policy.snapshotTtls().permissionSeconds() <= 0) {
            throw new IllegalStateException("A published door policy with a permission snapshot TTL is required");
        }

        return signingKeyProvider.withCurrentKey(tenantId, signingKey -> {
            Duration validity = Duration.ofSeconds(policy.snapshotTtls().permissionSeconds());
            SignedAccessSnapshotVO signedSnapshot = snapshotService.createAndStore(tenantId, asset.securityZone(),
                    validity, signingKey.keyId(), signingKey.algorithm(), signingKey.privateKey());
            var signedCredentialSnapshot = latestCredentialSnapshot(tenantId, asset.securityZone(), policy,
                    requestedAt, signingKey);
            var signedConsumptionSnapshot = latestConsumptionSnapshot(tenantId, asset.securityZone(), asset, policy,
                    requestedAt, signingKey);
            Instant expiresAt = signedSnapshot.payload().expiresAt();
            if (signedCredentialSnapshot != null
                    && signedCredentialSnapshot.payload().expiresAt().isBefore(expiresAt)) {
                expiresAt = signedCredentialSnapshot.payload().expiresAt();
            }
            if (signedConsumptionSnapshot != null
                    && signedConsumptionSnapshot.payload().expiresAt().isBefore(expiresAt)) {
                expiresAt = signedConsumptionSnapshot.payload().expiresAt();
            }
            String signedSnapshotJson = serializeBundle(signedSnapshot, signedCredentialSnapshot,
                    signedConsumptionSnapshot);
            Instant changedAt = now();
            AccessSnapshotDelivery delivery = new AccessSnapshotDelivery(UUID.randomUUID(), tenantId, idempotencyKey,
                    requestHash, doorId, asset.deviceId(), asset.securityZone(), signedSnapshot.payload().snapshotId(),
                    signedSnapshot.payload().version(), signedSnapshot.contentDigest(), signedSnapshotJson,
                    expiresAt, AccessSnapshotDeliveryStatus.PENDING, null, null, 0,
                    changedAt, null, changedAt, changedAt);
            if (!deliveryMapper.insertPending(delivery)) {
                throw new IllegalStateException(
                        "Snapshot delivery record already exists without its idempotency result");
            }
            deliveryMapper.completeIdempotency(tenantId, idempotencyKey, delivery.deliveryId(), changedAt);
            auditService.append(tenantId, doorId, delivery.deliveryId(), "ACCESS_MANAGEMENT_API", actorRef,
                    "SNAPSHOT_QUEUED", changedAt, java.util.Map.of("snapshotId", delivery.snapshotId().toString(),
                            "snapshotVersion", delivery.snapshotVersion(), "snapshotDigest", delivery.snapshotDigest(),
                            "expiresAt", delivery.expiresAt().toString(),
                            "credentialSnapshotVersion", signedCredentialSnapshot == null ? 0
                                    : signedCredentialSnapshot.payload().version(),
                            "consumptionSnapshotVersion", signedConsumptionSnapshot == null ? 0
                                    : signedConsumptionSnapshot.payload().version()));
            return delivery;
        });
    }

    @Transactional(readOnly = true)
    public AccessSnapshotDelivery find(String tenantId, UUID deliveryId) {
        return deliveryMapper.findById(tenantId, deliveryId);
    }

    private com.onecard.access.api.dto.SignedAccessCredentialSnapshotVO latestCredentialSnapshot(String tenantId,
            String scopeRef, DoorPolicy policy, Instant now, AccessSnapshotSigningKeyProvider.SigningKey signingKey) {
        Long configuredTtl = policy.snapshotTtls().credentialSeconds();
        if (configuredTtl == null || configuredTtl <= 0) {
            throw new IllegalStateException("A published door policy requires a positive credential snapshot TTL");
        }
        String storedJson = credentialSnapshotMapper.findLatestPayloadJson(tenantId, scopeRef);
        if (storedJson == null) {
            List<com.onecard.access.mapper.PersonnelCredentialReferenceMapper.CredentialReference> references =
                    credentialReferenceMapper.findForScope(tenantId, scopeRef);
            if (references.isEmpty()) return null;
            return createCredentialSnapshot(tenantId, scopeRef, references, Duration.ofSeconds(configuredTtl),
                    signingKey);
        }
        try {
            var signed = jsonMapper.readValue(storedJson,
                    com.onecard.access.api.dto.SignedAccessCredentialSnapshotVO.class);
            var payload = signed.payload();
            if (!payload.tenantId().equals(tenantId) || !payload.scopeRef().equals(scopeRef)) {
                throw new IllegalStateException("Stored credential snapshot has a different tenant or scope");
            }
            if (!payload.expiresAt().isAfter(now)
                    || payload.expiresAt().isAfter(payload.issuedAt().plusSeconds(configuredTtl))) {
                List<com.onecard.access.mapper.PersonnelCredentialReferenceMapper.CredentialReference> references =
                        credentialReferenceMapper.findForScope(tenantId, scopeRef);
                return createCredentialSnapshot(tenantId, scopeRef, references, Duration.ofSeconds(configuredTtl),
                        signingKey);
            }
            return signed;
        } catch (Exception exception) {
            if (exception instanceof IllegalStateException illegalStateException) throw illegalStateException;
            throw new IllegalStateException("Stored credential snapshot could not be read for delivery", exception);
        }
    }

    private com.onecard.access.api.dto.SignedAccessCredentialSnapshotVO createCredentialSnapshot(String tenantId,
            String scopeRef,
            List<com.onecard.access.mapper.PersonnelCredentialReferenceMapper.CredentialReference> references,
            Duration validity, AccessSnapshotSigningKeyProvider.SigningKey signingKey) {
        var credentials = references.stream()
                .map(reference -> new com.onecard.access.api.dto.AccessCredentialSnapshotEntryDTO(
                        reference.credentialRef(), reference.personId(), "CARD_REFERENCE", false, false, true,
                        reference.validFrom(), reference.validUntil(), null, null))
                .toList();
        return credentialSnapshotService.createAndStoreForDelivery(tenantId, scopeRef, credentials, validity,
                signingKey.keyId(), signingKey.algorithm(), signingKey.privateKey());
    }

    private String serializeBundle(SignedAccessSnapshotVO signedSnapshot,
            com.onecard.access.api.dto.SignedAccessCredentialSnapshotVO signedCredentialSnapshot,
            com.onecard.access.api.dto.SignedAccessConsumptionSnapshotVO signedConsumptionSnapshot) {
        try {
            var bundle = jsonMapper.createObjectNode();
            bundle.set("signedSnapshot", jsonMapper.valueToTree(signedSnapshot));
            if (signedCredentialSnapshot != null) {
                bundle.set("signedCredentialSnapshot", jsonMapper.valueToTree(signedCredentialSnapshot));
            }
            if (signedConsumptionSnapshot != null) {
                bundle.set("signedConsumptionSnapshot", jsonMapper.valueToTree(signedConsumptionSnapshot));
            }
            return jsonMapper.writeValueAsString(bundle);
        } catch (Exception exception) {
            throw new IllegalStateException("Signed access snapshot bundle could not be serialized for delivery", exception);
        }
    }

    private com.onecard.access.api.dto.SignedAccessConsumptionSnapshotVO latestConsumptionSnapshot(String tenantId,
            String scopeRef, DoorAsset asset, DoorPolicy policy, Instant now,
            AccessSnapshotSigningKeyProvider.SigningKey signingKey) {
        if (asset.doorType() != com.onecard.access.entity.DoorType.DINING_CONSUMPTION) return null;
        if (policy.snapshotTtls().consumptionSeconds() == null || policy.snapshotTtls().consumptionSeconds() <= 0
                || policy.offlineSettings().offlineConsumptionCap() == null) {
            throw new IllegalStateException("A published dining policy requires a quota and consumption snapshot TTL");
        }
        long offlineLimitMinor;
        try {
            offlineLimitMinor = policy.offlineSettings().offlineConsumptionCap().movePointRight(2).longValueExact();
        } catch (ArithmeticException exception) {
            throw new IllegalStateException("Offline consumption cap must be an exact CNY amount with two decimals",
                    exception);
        }
        String storedJson = consumptionSnapshotMapper.findLatestPayloadJson(tenantId, scopeRef);
        if (storedJson != null) {
            try {
                var signed = jsonMapper.readValue(storedJson,
                        com.onecard.access.api.dto.SignedAccessConsumptionSnapshotVO.class);
                var payload = signed.payload();
                Long configuredTtl = policy.snapshotTtls().consumptionSeconds();
                if (payload.tenantId().equals(tenantId) && payload.scopeRef().equals(scopeRef)
                        && payload.offlineLimitMinor() == offlineLimitMinor && payload.expiresAt().isAfter(now)
                        && !payload.expiresAt().isAfter(payload.issuedAt().plusSeconds(configuredTtl))) {
                    return signed;
                }
            } catch (Exception exception) {
                throw new IllegalStateException("Stored consumption snapshot could not be read for delivery", exception);
            }
        }
        return consumptionSnapshotService.createAndStore(tenantId, scopeRef, offlineLimitMinor,
                Duration.ofSeconds(policy.snapshotTtls().consumptionSeconds()), signingKey.keyId(),
                signingKey.algorithm(), signingKey.privateKey());
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static String requestHash(String tenantId, String doorId) {
        try {
            byte[] input = (REQUEST_HASH_DOMAIN + tenantId + "\n" + doorId).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Snapshot request hash algorithm is unavailable", exception);
        }
    }

    public static final class IdempotencyConflictException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public IdempotencyConflictException() {
            super("Idempotency key was already used for a different snapshot request");
        }
    }
}
