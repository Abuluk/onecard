package com.onecard.access.service;

import com.onecard.access.entity.DoorAsset;
import com.onecard.access.entity.DoorPolicy;
import com.onecard.access.entity.DoorPolicyAuditEvent;
import com.onecard.access.entity.DoorType;
import com.onecard.access.dto.DoorAssetQuery;
import com.onecard.access.mapper.AccessDoorPolicyMapper;
import com.onecard.access.mapper.AccessPermissionMapper;
import com.onecard.access.mapper.AccessSnapshotRefreshMapper;
import com.onecard.access.vo.DoorAssetVO;
import com.onecard.access.vo.DoorAssetPageVO;
import com.onecard.access.vo.DoorPolicyPageVO;
import com.onecard.access.vo.DoorPolicyAuditPageVO;
import com.onecard.access.vo.DoorPolicyAuditRecordVO;
import com.onecard.access.vo.DoorPolicyVO;
import com.onecard.device.api.dto.ControllerAccessCapabilityVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
public class DoorPolicyService {

    private static final String HASH_DOMAIN = "door-policy-audit-v1\n";

    private final AccessDoorPolicyMapper mapper;
    private final AccessSnapshotRefreshMapper refreshMapper;
    private final AccessPermissionMapper permissionMapper;
    private final AccessPermissionSyncService permissionSyncService;
    private final DoorPolicyPublicationValidator publicationValidator;
    private final ControllerCapabilityProvider capabilityProvider;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public DoorPolicyService(AccessDoorPolicyMapper mapper, AccessSnapshotRefreshMapper refreshMapper,
            DoorPolicyPublicationValidator publicationValidator, ControllerCapabilityProvider capabilityProvider,
            JsonMapper jsonMapper, Clock clock) {
        this(mapper, refreshMapper, publicationValidator, capabilityProvider, jsonMapper, clock, null, null);
    }

    @Autowired
    public DoorPolicyService(AccessDoorPolicyMapper mapper, AccessSnapshotRefreshMapper refreshMapper,
            DoorPolicyPublicationValidator publicationValidator, ControllerCapabilityProvider capabilityProvider,
            JsonMapper jsonMapper, Clock clock, AccessPermissionMapper permissionMapper,
            AccessPermissionSyncService permissionSyncService) {
        this.mapper = Objects.requireNonNull(mapper);
        this.refreshMapper = Objects.requireNonNull(refreshMapper);
        this.publicationValidator = Objects.requireNonNull(publicationValidator);
        this.capabilityProvider = Objects.requireNonNull(capabilityProvider);
        this.jsonMapper = Objects.requireNonNull(jsonMapper);
        this.clock = Objects.requireNonNull(clock);
        this.permissionMapper = permissionMapper;
        this.permissionSyncService = permissionSyncService;
    }

    @Transactional
    public DoorAsset saveDoorAsset(DoorAsset asset, String actorId) {
        return saveDoorAsset(asset, actorId, null);
    }

    public DoorAsset saveDoorAsset(DoorAsset asset, String actorId, String reason) {
        requireActor(actorId);
        validateAssetIdentity(asset);
        if (asset.status() != DoorAsset.AssetStatus.RETIRED && asset.deviceId() != null
                && !capabilityProvider.isRegistered(asset.tenantId(), asset.deviceId())) {
            throw new IllegalArgumentException("Door controller must be registered and active for this tenant");
        }
        DoorAsset current = mapper.findAssetForUpdate(asset.tenantId(), asset.doorId());
        if (asset.equals(current)) return current;
        Instant changedAt = now();
        boolean created = mapper.saveAsset(asset, changedAt);
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("asset", asset);
        if (reason != null && !reason.isBlank()) payload.put("reason", reason);
        appendAudit(asset.tenantId(), asset.doorType(), asset.securityZone(), 0,
                created ? "DOOR_ASSET_REGISTERED" : "DOOR_ASSET_UPDATED", actorId, changedAt, payload);
        if (current != null && current.status() == DoorAsset.AssetStatus.APPROVED
                && (asset.status() != DoorAsset.AssetStatus.APPROVED
                        || !current.securityZone().equals(asset.securityZone()))) {
            revokeDoorPermissions(current, changedAt);
            refreshMapper.requestRefresh(current.tenantId(), current.securityZone(), changedAt);
        }
        if (asset.status() == DoorAsset.AssetStatus.APPROVED && asset.hasCompleteInventory()) {
            refreshMapper.requestRefresh(asset.tenantId(), asset.securityZone(), changedAt);
        }
        return asset;
    }

    private void revokeDoorPermissions(DoorAsset current, Instant changedAt) {
        if (permissionMapper == null || permissionSyncService == null) return;
        String suffix = ":" + current.doorId();
        permissionMapper.findActiveForScope(current.tenantId(), current.securityZone()).stream()
                .filter(permission -> "standalone".equals(permission.sourceSystem())
                        && permission.permissionRef().endsWith(suffix))
                .forEach(permission -> permissionSyncService.synchronize(new com.onecard.access.api.dto.AccessPermissionDTO(
                        permission.tenantId(), permission.sourceSystem(), permission.sourceSubjectRef(),
                        permission.permissionRef(), permission.scopeRef(), permission.sourceRevision() + 1,
                        permission.validFrom(), permission.validUntil(),
                        com.onecard.access.api.dto.AccessPermissionStatus.REVOKED)));
    }

    public List<DoorAssetVO> listAssets(String tenantId) {
        return mapper.findAssetsForTenant(tenantId).stream().map(DoorAssetVO::from).toList();
    }

    public DoorAssetPageVO listAssets(String tenantId, DoorAssetQuery query) {
        if (query == null || query.page() < 0 || query.size() < 1 || query.size() > 100) {
            throw new IllegalArgumentException("A non-negative page and page size from 1 to 100 are required");
        }
        long offset = (long) query.page() * query.size();
        String status = query.status() == null ? null : query.status().name();
        List<DoorAssetVO> items = mapper.findAssetsForTenant(tenantId, query.search(), status, query.deviceId(),
                query.size(), offset).stream().map(DoorAssetVO::from).toList();
        return new DoorAssetPageVO(items, query.page(), query.size(),
                mapper.countAssetsForTenant(tenantId, query.search(), status, query.deviceId()));
    }

    @Transactional
    public DoorAsset retireDoorAsset(String tenantId, String doorId, String reason, String actorId) {
        DoorAsset current = mapper.findAssetForUpdate(tenantId, doorId);
        if (current == null) throw new IllegalArgumentException("Door asset does not exist");
        if (current.status() == DoorAsset.AssetStatus.RETIRED) return current;
        DoorAsset retired = new DoorAsset(current.tenantId(), current.doorId(), current.deviceId(), current.doorType(),
                current.securityZone(), DoorAsset.AssetStatus.RETIRED, current.lockType(), current.fireInterface(),
                current.antiPassback(), current.interlock(), current.highSecurity(),
                current.nationalCryptoCredentialRequired(), current.upsBackupSeconds(), current.upsBackupTestPassed(),
                current.approvalEvidenceReference(),
                current.controllerModel(), current.firmwareVersion(), current.protocol(), current.commMethod(),
                current.readerProtocol(), current.localCapacity(), current.offlineEventCapacity(),
                current.offlineCacheTtlSeconds());
        return saveDoorAsset(retired, actorId, reason);
    }

    public DoorPolicyPageVO listPolicies(String tenantId, DoorType doorType, String securityZone, int page, int size) {
        long offset = (long) page * size;
        return new DoorPolicyPageVO(mapper.findPoliciesForTenant(tenantId, doorType, securityZone, size, offset)
                .stream().map(DoorPolicyVO::from).toList(), page, size,
                mapper.countPoliciesForTenant(tenantId, doorType, securityZone));
    }

    public DoorPolicyAuditPageVO listPolicyAuditEvents(String tenantId, int page, int size) {
        long offset = (long) page * size;
        List<DoorPolicyAuditRecordVO> items = mapper.findPolicyAuditEvents(tenantId, size, offset)
                .stream().map(DoorPolicyAuditRecordVO::from).toList();
        return new DoorPolicyAuditPageVO(items, page, size, mapper.countPolicyAuditEvents(tenantId));
    }

    @Transactional
    public DoorPolicy saveDraft(DoorPolicy draft, String idempotencyKey, String actorId) {
        requireActor(actorId);
        validateDraft(draft);
        if (!hasText(idempotencyKey) || idempotencyKey.length() > 128) {
            throw new IllegalArgumentException("An idempotency key of at most 128 characters is required");
        }
        Instant changedAt = now();
        String requestHash = sha256(serialize(draft).getBytes(StandardCharsets.UTF_8));
        AccessDoorPolicyMapper.PolicyDraftOperation operation = mapper.lockPolicyDraftOperation(draft.tenantId(),
                idempotencyKey, requestHash, draft.doorType(), draft.securityZone(), changedAt);
        if (!requestHash.equals(operation.requestHash()) || operation.doorType() != draft.doorType()
                || !draft.securityZone().equals(operation.securityZone())) {
            throw new IdempotencyConflictException();
        }
        if (operation.policyVersion() != null) {
            DoorPolicy existing = mapper.findPolicyForUpdate(draft.tenantId(), draft.doorType(), draft.securityZone(),
                    operation.policyVersion());
            if (existing == null) throw new IllegalStateException("Stored door policy idempotency result is missing");
            return existing;
        }
        long version = mapper.allocateNextPolicyVersion(draft.tenantId(), draft.doorType(), draft.securityZone(),
                changedAt);
        DoorPolicy versionedDraft = copyWithStatusAndVersion(draft, version, DoorPolicy.PolicyStatus.DRAFT);
        String recoveryOrderJson = versionedDraft.offlineSettings() == null
                || versionedDraft.offlineSettings().recoveryOrder() == null
                        ? null : serialize(versionedDraft.offlineSettings().recoveryOrder());
        mapper.insertPolicy(versionedDraft, recoveryOrderJson, changedAt);
        mapper.completePolicyDraftOperation(draft.tenantId(), idempotencyKey, version, changedAt);
        appendAudit(versionedDraft.tenantId(), versionedDraft.doorType(), versionedDraft.securityZone(), version,
                "POLICY_CREATED", actorId, changedAt,
                Map.of("policy", versionedDraft));
        return versionedDraft;
    }

    @Transactional
    public DoorPolicy publish(String tenantId, DoorType doorType, String securityZone, long policyVersion,
            String actorId) {
        requireActor(actorId);
        DoorPolicy draft = mapper.findPolicyForUpdate(tenantId, doorType, securityZone, policyVersion);
        if (draft != null && draft.status() == DoorPolicy.PolicyStatus.PUBLISHED) return draft;
        if (draft == null || draft.status() != DoorPolicy.PolicyStatus.DRAFT) {
            throw new IllegalStateException("Only an existing draft policy can be published");
        }
        List<DoorAsset> assets = mapper.findAssetsForPolicyUpdate(tenantId, doorType, securityZone);
        if (assets.isEmpty()) {
            throw new IllegalStateException("A policy cannot be published without matching door assets");
        }

        for (DoorAsset asset : assets) {
            ControllerAccessCapabilityVO capability = capabilityProvider.find(tenantId, asset.deviceId()).orElse(null);
            List<DoorPolicyPublicationValidator.Violation> violations = publicationValidator
                    .validateForPublication(asset, draft, capability);
            if (!violations.isEmpty()) {
                throw new DoorPolicyPublicationException(asset.doorId(), violations);
            }
        }

        Instant changedAt = now();
        int transitioned = mapper.transitionPolicy(tenantId, doorType, securityZone, policyVersion,
                DoorPolicy.PolicyStatus.DRAFT, DoorPolicy.PolicyStatus.PUBLISHED, changedAt);
        if (transitioned != 1) {
            throw new IllegalStateException("Door policy changed while it was being published");
        }
        DoorPolicy published = copyWithStatusAndVersion(draft, policyVersion, DoorPolicy.PolicyStatus.PUBLISHED);
        appendAudit(tenantId, doorType, securityZone, policyVersion, "POLICY_PUBLISHED", actorId, changedAt,
                Map.of("policy", published, "doorCount", assets.size(),
                        "deviceIds", assets.stream().map(DoorAsset::deviceId).distinct().sorted().toList()));
        refreshMapper.requestRefresh(tenantId, securityZone, changedAt);
        return published;
    }

    @Transactional
    public void revoke(String tenantId, DoorType doorType, String securityZone, long policyVersion, String actorId) {
        requireActor(actorId);
        DoorPolicy policy = mapper.findPolicyForUpdate(tenantId, doorType, securityZone, policyVersion);
        if (policy != null && policy.status() == DoorPolicy.PolicyStatus.REVOKED) return;
        if (policy == null || policy.status() != DoorPolicy.PolicyStatus.PUBLISHED) {
            throw new IllegalStateException("Only a published door policy can be revoked");
        }
        Instant changedAt = now();
        int transitioned = mapper.transitionPolicy(tenantId, doorType, securityZone, policyVersion,
                DoorPolicy.PolicyStatus.PUBLISHED, DoorPolicy.PolicyStatus.REVOKED, changedAt);
        if (transitioned != 1) {
            throw new IllegalStateException("Door policy changed while it was being revoked");
        }
        appendAudit(tenantId, doorType, securityZone, policyVersion, "POLICY_REVOKED", actorId, changedAt,
                Map.of("policyVersion", policyVersion));
    }

    private void appendAudit(String tenantId, DoorType doorType, String securityZone, long policyVersion,
            String eventType, String actorId, Instant occurredAt, Map<String, Object> eventData) {
        String payload = serialize(eventData);
        String payloadHash = sha256(payload.getBytes(StandardCharsets.UTF_8));
        AccessDoorPolicyMapper.AuditHead previous = mapper.lockAuditHead(tenantId, doorType, securityZone, occurredAt);
        long nextSequence = Math.addExact(previous.sequence(), 1);
        String eventHash = sha256((HASH_DOMAIN + tenantId + "\n" + doorType.name() + "\n" + securityZone + "\n"
                + nextSequence + "\n" + policyVersion + "\n" + eventType + "\n" + actorId + "\n"
                + occurredAt + "\n" + payloadHash + "\n" + Objects.toString(previous.hash(), ""))
                        .getBytes(StandardCharsets.UTF_8));
        mapper.appendAuditEvent(new DoorPolicyAuditEvent(UUID.randomUUID(), tenantId, doorType, securityZone,
                nextSequence, policyVersion, eventType, actorId, occurredAt, payloadHash, previous.hash(), eventHash,
                payload));
    }

    private String serialize(Object value) {
        try {
            return jsonMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("Door policy data could not be serialized", exception);
        }
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static void validateAssetIdentity(DoorAsset asset) {
        if (asset == null || !hasText(asset.tenantId()) || !hasText(asset.doorId()) || asset.doorType() == null
                || !hasText(asset.securityZone()) || asset.status() == null) {
            throw new IllegalArgumentException("Door asset identity and status are required");
        }
        if (asset.status() == DoorAsset.AssetStatus.APPROVED && !asset.hasCompleteInventory()) {
            throw new IllegalArgumentException("Approved door assets require complete controller inventory");
        }
    }

    private static void validateDraft(DoorPolicy policy) {
        if (policy == null || !hasText(policy.tenantId()) || policy.doorType() == null
                || !hasText(policy.securityZone()) || policy.status() != DoorPolicy.PolicyStatus.DRAFT) {
            throw new IllegalArgumentException("Door policy draft scope and status are required");
        }
    }

    private static DoorPolicy copyWithStatusAndVersion(DoorPolicy policy, long version,
            DoorPolicy.PolicyStatus status) {
        return new DoorPolicy(policy.tenantId(), policy.doorType(), policy.securityZone(), version, status,
                policy.fireReview(), policy.offlineSettings(), policy.snapshotTtls(), policy.capacityPlan());
    }

    private static void requireActor(String actorId) {
        if (!hasText(actorId)) {
            throw new IllegalArgumentException("An authenticated actor reference is required");
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public static final class DoorPolicyPublicationException extends RuntimeException {

        private final String doorId;
        private final List<DoorPolicyPublicationValidator.Violation> violations;

        public DoorPolicyPublicationException(String doorId,
                List<DoorPolicyPublicationValidator.Violation> violations) {
            super("Door policy cannot be published for door " + doorId + " because validation failed: "
                    + violations);
            this.doorId = doorId;
            this.violations = List.copyOf(violations);
        }

        public String doorId() {
            return doorId;
        }

        public List<DoorPolicyPublicationValidator.Violation> violations() {
            return violations;
        }
    }

    public static final class IdempotencyConflictException extends RuntimeException {

        public IdempotencyConflictException() {
            super("Idempotency key was already used with different door policy content");
        }
    }
}
