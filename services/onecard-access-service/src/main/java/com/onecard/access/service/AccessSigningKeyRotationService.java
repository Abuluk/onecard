package com.onecard.access.service;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.access.entity.AccessSigningKeyRotation;
import com.onecard.access.entity.AccessSigningKeyRotationTarget;
import com.onecard.access.entity.DoorAsset;
import com.onecard.access.mapper.AccessDoorPolicyMapper;
import com.onecard.access.mapper.AccessSigningKeyRotationMapper;
import com.onecard.access.vo.AccessSigningKeyRotationVO;
import com.onecard.device.api.DeviceSigningKeyRotationApi;
import com.onecard.device.api.dto.AccessSigningKeyRotationAction;
import com.onecard.device.api.dto.AccessSigningKeyRotationCommandDTO;
import com.onecard.device.api.dto.AccessSigningKeyRotationCommandVO;
import com.onecard.device.api.dto.DeviceCommandAckResult;
import com.onecard.device.api.dto.DeviceCommandStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
public class AccessSigningKeyRotationService {

    private static final Logger LOGGER = LoggerFactory.getLogger(AccessSigningKeyRotationService.class);
    private static final int MAXIMUM_TARGETS = 5000;
    private static final int DISPATCH_BATCH_SIZE = 100;
    private static final Duration ROTATION_PHASE_TIMEOUT = Duration.ofMinutes(10);
    private static final Duration COMMAND_TIMEOUT = Duration.ofMinutes(2);
    private static final Duration KEY_RETIREMENT_SAFETY_WINDOW = Duration.ofSeconds(60);
    private static final Instant NO_RETIREMENT_DEADLINE = Instant.parse("9999-12-31T23:59:59Z");

    private final AccessSigningKeyRotationMapper rotationMapper;
    private final AccessDoorPolicyMapper doorPolicyMapper;
    private final AccessSnapshotSigningKeyProvider keyProvider;
    private final AccessSecurityAuditEventService auditService;
    private final DeviceSigningKeyRotationApi deviceApi;
    private final Clock clock;
    private final TransactionTemplate transactions;

    public AccessSigningKeyRotationService(AccessSigningKeyRotationMapper rotationMapper,
            AccessDoorPolicyMapper doorPolicyMapper, AccessSnapshotSigningKeyProvider keyProvider,
            AccessSecurityAuditEventService auditService, DeviceSigningKeyRotationApi deviceApi, Clock clock,
            PlatformTransactionManager transactionManager) {
        this.rotationMapper = rotationMapper;
        this.doorPolicyMapper = doorPolicyMapper;
        this.keyProvider = keyProvider;
        this.auditService = auditService;
        this.deviceApi = deviceApi;
        this.clock = clock;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Transactional
    public AccessSigningKeyRotationVO start(String tenantId, String idempotencyKey, String actorId) {
        if (tenantId == null || tenantId.isBlank() || idempotencyKey == null || idempotencyKey.isBlank()
                || actorId == null || actorId.isBlank()) {
            throw new BizException("VALIDATION_ERROR", "Tenant, idempotency key, and actor are required");
        }
        Instant now = now();
        rotationMapper.lockTenant(tenantId, now);
        AccessSigningKeyRotation existing = rotationMapper.findByIdempotencyKey(tenantId, idempotencyKey);
        if (existing != null) return view(existing);
        UUID activeRotationId = rotationMapper.findActiveRotationId(tenantId);
        if (activeRotationId != null) {
            AccessSigningKeyRotation active = rotationMapper.find(tenantId, activeRotationId);
            if (active != null && isActive(active.status())) {
                throw new AccessSigningKeyRotationException("SIGNING_KEY_ROTATION_CONFLICT", HttpStatus.CONFLICT,
                        "A signing key rotation is already active for this tenant");
            }
        }

        List<DoorAsset> assets = doorPolicyMapper.findApprovedAssetsForTenant(tenantId);
        if (assets.isEmpty() || assets.stream().anyMatch(asset -> !asset.hasCompleteInventory())) {
            throw new AccessSigningKeyRotationException("SIGNING_KEY_ROTATION_ASSET_REQUIRED", HttpStatus.CONFLICT,
                    "Every approved controller requires complete door inventory before key rotation");
        }
        List<String> deviceIds = assets.stream().map(DoorAsset::deviceId).distinct().sorted().toList();
        if (deviceIds.size() > MAXIMUM_TARGETS) {
            throw new AccessSigningKeyRotationException("SIGNING_KEY_ROTATION_TARGET_LIMIT",
                    HttpStatus.PAYLOAD_TOO_LARGE,
                    "The tenant has more approved controllers than one rotation can target");
        }

        AccessSnapshotSigningKeyProvider.SigningKey activeKey = keyProvider.currentKey(tenantId);
        String replacementKeyId = "access-signing-key-" + UUID.randomUUID().toString().replace("-", "");
        AccessSnapshotSigningKeyProvider.PublicSigningKey replacementKey = keyProvider.prepareNextKey(replacementKeyId);
        UUID rotationId = UUID.randomUUID();
        AccessSigningKeyRotation rotation = new AccessSigningKeyRotation(rotationId, tenantId, idempotencyKey,
                activeKey.keyId(), replacementKey.keyId(), replacementKey.publicKeyX509Base64(),
                AccessSigningKeyRotation.Status.PREPARING, actorId, now.plus(ROTATION_PHASE_TIMEOUT), null, null,
                now, now);
        try {
            rotationMapper.insert(rotation, deviceIds);
            auditService.appendSigningKeyRotationEvent(tenantId, rotationId, null, replacementKeyId,
                    "ROTATION_STARTED", "APPLIED", actorId, now);
        } catch (RuntimeException exception) {
            try {
                keyProvider.retireKey(replacementKeyId);
            } catch (RuntimeException cleanupFailure) {
                exception.addSuppressed(cleanupFailure);
            }
            throw exception;
        }
        return view(rotation);
    }

    @Transactional(readOnly = true)
    public AccessSigningKeyRotationVO find(String tenantId, UUID rotationId) {
        AccessSigningKeyRotation rotation = rotationMapper.find(tenantId, rotationId);
        if (rotation == null) return null;
        return view(rotation);
    }

    public int processBatch(int limit) {
        if (limit < 1 || limit > 100) {
            throw new IllegalArgumentException("Signing key rotation batch size must be between 1 and 100");
        }
        List<AccessSigningKeyRotation> rotations = rotationMapper.findActive(limit);
        for (AccessSigningKeyRotation rotation : rotations) {
            try {
                process(rotation.tenantId(), rotation.rotationId());
            } catch (RuntimeException exception) {
                LOGGER.warn("Signing key rotation {} processing failed ({})", rotation.rotationId(),
                        exception.getClass().getSimpleName());
            }
        }
        return rotations.size();
    }

    private void process(String tenantId, UUID rotationId) {
        AccessSigningKeyRotation rotation = rotationMapper.find(tenantId, rotationId);
        if (rotation == null || !isActive(rotation.status())) return;
        advance(rotation);
        rotation = rotationMapper.find(tenantId, rotationId);
        if (rotation == null || !isActive(rotation.status())) return;
        Instant now = now();
        if ((rotation.status() == AccessSigningKeyRotation.Status.PREPARING
                || rotation.status() == AccessSigningKeyRotation.Status.PROMOTING)
                && !rotation.timeoutAt().isAfter(now)) {
            abort(rotation, "ROTATION_PHASE_TIMEOUT", now);
            return;
        }
        if (rotation.status() == AccessSigningKeyRotation.Status.RETIRING
                && rotation.retireAt() != null && !rotation.retireAt().isAfter(now)) {
            processTargets(rotation, AccessSigningKeyRotationAction.RETIRE, now);
        } else if (rotation.status() == AccessSigningKeyRotation.Status.PREPARING) {
            processTargets(rotation, AccessSigningKeyRotationAction.PREPARE, now);
        } else if (rotation.status() == AccessSigningKeyRotation.Status.PROMOTING) {
            processTargets(rotation, AccessSigningKeyRotationAction.PROMOTE, now);
        } else if (rotation.status() == AccessSigningKeyRotation.Status.ABORTING) {
            processTargets(rotation, AccessSigningKeyRotationAction.CANCEL, now);
        }
        rotation = rotationMapper.find(tenantId, rotationId);
        if (rotation != null) advance(rotation);
    }

    private void processTargets(AccessSigningKeyRotation rotation, AccessSigningKeyRotationAction action,
            Instant now) {
        AccessSigningKeyRotationTarget.Status pendingStatus = pendingStatus(action);
        AccessSigningKeyRotationTarget.Status submittedStatus = submittedStatus(action);
        for (AccessSigningKeyRotationTarget target : rotationMapper.findTargetsForStatus(rotation.tenantId(),
                rotation.rotationId(), submittedStatus).stream().limit(DISPATCH_BATCH_SIZE).toList()) {
            AccessSigningKeyRotation current = rotationMapper.find(rotation.tenantId(), rotation.rotationId());
            if (current == null || current.status() != rotation.status()) return;
            pollCommand(rotation, target, action, now);
        }
        for (AccessSigningKeyRotationTarget target : rotationMapper.findTargetsForStatus(rotation.tenantId(),
                rotation.rotationId(), pendingStatus).stream().limit(DISPATCH_BATCH_SIZE).toList()) {
            dispatchCommand(rotation, target, action, now);
        }
    }

    private void dispatchCommand(AccessSigningKeyRotation rotation, AccessSigningKeyRotationTarget target,
            AccessSigningKeyRotationAction action, Instant now) {
        Instant expiresAt = now.plus(COMMAND_TIMEOUT);
        if (rotation.status() != AccessSigningKeyRotation.Status.RETIRING
                && rotation.timeoutAt().isBefore(expiresAt)) {
            expiresAt = rotation.timeoutAt();
        }
        if (!expiresAt.isAfter(now)) return;
        AccessSigningKeyRotationCommandDTO request = new AccessSigningKeyRotationCommandDTO(rotation.rotationId(),
                action, rotation.previousKeyId(), rotation.replacementKeyId(), "Ed25519",
                rotation.replacementPublicKeyX509Base64(), expiresAt,
                action == AccessSigningKeyRotationAction.RETIRE ? rotation.retireAt() : NO_RETIREMENT_DEADLINE);
        String idempotencyKey = commandIdempotencyKey(rotation, target, action);
        try {
            Result<AccessSigningKeyRotationCommandVO> result = deviceApi.createSigningKeyRotationCommand(
                    rotation.tenantId(), target.deviceId(), idempotencyKey, request);
            AccessSigningKeyRotationCommandVO command = result == null ? null : result.data();
            if (result == null || !"SUCCESS".equals(result.code()) || command == null
                    || command.commandId() == null || !rotation.tenantId().equals(command.tenantId())
                    || !target.deviceId().equals(command.terminalId())) {
                scheduleRetry(rotation, target, action, "DEVICE_UNAVAILABLE", now);
                return;
            }
            transactions.executeWithoutResult(status -> {
                rotationMapper.recordCommand(target, command.commandId(), submittedStatus(action), now);
                auditService.appendSigningKeyRotationEvent(rotation.tenantId(), rotation.rotationId(),
                        target.deviceId(), rotation.replacementKeyId(), action.name() + "_COMMAND_QUEUED_ATTEMPT_"
                                + (target.deliveryAttempts() + 1),
                        "APPLIED", rotation.createdBy(), command.updatedAt());
            });
        } catch (RuntimeException exception) {
            scheduleRetry(rotation, target, action, "DEVICE_UNAVAILABLE", now);
            LOGGER.warn("Signing key rotation command dispatch failed for {} ({})", target.deviceId(),
                    exception.getClass().getSimpleName());
        }
    }

    private void pollCommand(AccessSigningKeyRotation rotation, AccessSigningKeyRotationTarget target,
            AccessSigningKeyRotationAction action, Instant now) {
        if (target.commandId() == null) {
            scheduleRetry(rotation, target, action, "COMMAND_REFERENCE_MISSING", now);
            return;
        }
        try {
            Result<AccessSigningKeyRotationCommandVO> result = deviceApi.getSigningKeyRotationCommand(
                    rotation.tenantId(), target.deviceId(), target.commandId());
            AccessSigningKeyRotationCommandVO command = result == null ? null : result.data();
            if (result == null || !"SUCCESS".equals(result.code()) || command == null
                    || !target.commandId().equals(command.commandId())) return;
            if (command.status() == DeviceCommandStatus.ACKNOWLEDGED) {
                if (command.acknowledgementResult() == DeviceCommandAckResult.APPLIED
                        && acknowledgementMatches(rotation, action, command.acknowledgementPayload())) {
                    AccessSigningKeyRotationTarget.Status nextStatus = acknowledgedStatus(action);
                    transactions.executeWithoutResult(status -> {
                        rotationMapper.setTargetStatus(target, nextStatus, command.updatedAt());
                        auditService.appendSigningKeyRotationEvent(rotation.tenantId(), rotation.rotationId(),
                                target.deviceId(), rotation.replacementKeyId(), action.name() + "_ACKNOWLEDGED",
                                "APPLIED", rotation.createdBy(), command.updatedAt());
                    });
                } else if (command.acknowledgementResult() == DeviceCommandAckResult.REJECTED
                        || command.acknowledgementResult() == DeviceCommandAckResult.UNSUPPORTED
                        || command.acknowledgementResult() == DeviceCommandAckResult.APPLIED) {
                    if (action == AccessSigningKeyRotationAction.RETIRE) {
                        scheduleRetry(rotation, target, action, "DEVICE_REJECTED_RETIRE", now);
                    } else if (action == AccessSigningKeyRotationAction.CANCEL) {
                        scheduleRetry(rotation, target, action, "DEVICE_REJECTED_CANCEL", now);
                    } else {
                        abort(rotation, "DEVICE_REJECTED_" + action.name(), now);
                    }
                } else {
                    scheduleRetry(rotation, target, action, "DEVICE_COMMAND_REJECTED", now);
                }
            } else if (isTerminal(command.status())) {
                scheduleRetry(rotation, target, action, "DEVICE_COMMAND_" + command.status().name(), now);
            }
        } catch (RuntimeException exception) {
            LOGGER.warn("Signing key rotation status query failed for {} ({})", target.deviceId(),
                    exception.getClass().getSimpleName());
        }
    }

    private void advance(AccessSigningKeyRotation rotation) {
        Instant now = now();
        if (rotation.status() == AccessSigningKeyRotation.Status.PREPARING
                && rotationMapper.countTargets(rotation.tenantId(), rotation.rotationId(),
                        AccessSigningKeyRotationTarget.Status.PREPARED) == rotationMapper.countTargets(
                                rotation.tenantId(), rotation.rotationId())) {
            transactions.executeWithoutResult(status -> {
                rotationMapper.transitionTargets(rotation.tenantId(), rotation.rotationId(),
                        AccessSigningKeyRotationTarget.Status.PREPARED,
                        AccessSigningKeyRotationTarget.Status.PROMOTE_PENDING, now);
                rotationMapper.updateRotation(rotation, AccessSigningKeyRotation.Status.PROMOTING,
                        now.plus(ROTATION_PHASE_TIMEOUT), null, null, now);
                auditService.appendSigningKeyRotationEvent(rotation.tenantId(), rotation.rotationId(), null,
                        rotation.replacementKeyId(), "PROMOTION_STARTED", "APPLIED", rotation.createdBy(), now);
            });
        } else if (rotation.status() == AccessSigningKeyRotation.Status.PROMOTING
                && rotationMapper.countTargets(rotation.tenantId(), rotation.rotationId(),
                        AccessSigningKeyRotationTarget.Status.PROMOTED) == rotationMapper.countTargets(
                                rotation.tenantId(), rotation.rotationId())) {
            keyProvider.activateKey(rotation.tenantId(), rotation.replacementKeyId());
            Instant latestSnapshotExpiry = rotationMapper.findLatestSnapshotExpiryForKey(rotation.tenantId(),
                    rotation.previousKeyId());
            Instant retireAt = (latestSnapshotExpiry == null || latestSnapshotExpiry.isBefore(now)
                    ? now : latestSnapshotExpiry).plus(KEY_RETIREMENT_SAFETY_WINDOW);
            transactions.executeWithoutResult(status -> {
                rotationMapper.transitionTargets(rotation.tenantId(), rotation.rotationId(),
                        AccessSigningKeyRotationTarget.Status.PROMOTED,
                        AccessSigningKeyRotationTarget.Status.RETIRE_PENDING, now);
                rotationMapper.updateRotation(rotation, AccessSigningKeyRotation.Status.RETIRING,
                        now.plus(ROTATION_PHASE_TIMEOUT), retireAt, null, now);
                auditService.appendSigningKeyRotationEvent(rotation.tenantId(), rotation.rotationId(), null,
                        rotation.replacementKeyId(), "SERVER_KEY_ACTIVATED", "APPLIED", rotation.createdBy(), now);
            });
        } else if (rotation.status() == AccessSigningKeyRotation.Status.RETIRING
                && rotationMapper.countTargets(rotation.tenantId(), rotation.rotationId(),
                        AccessSigningKeyRotationTarget.Status.PROMOTED) > 0) {
            transactions.executeWithoutResult(status -> rotationMapper.transitionTargets(rotation.tenantId(),
                    rotation.rotationId(), AccessSigningKeyRotationTarget.Status.PROMOTED,
                    AccessSigningKeyRotationTarget.Status.RETIRE_PENDING, now));
        } else if (rotation.status() == AccessSigningKeyRotation.Status.RETIRING
                && rotation.retireAt() != null && !rotation.retireAt().isAfter(now)
                && rotationMapper.countTargets(rotation.tenantId(), rotation.rotationId(),
                        AccessSigningKeyRotationTarget.Status.RETIRED) == rotationMapper.countTargets(
                                rotation.tenantId(), rotation.rotationId())) {
            keyProvider.retireKey(rotation.tenantId(), rotation.previousKeyId());
            transactions.executeWithoutResult(status -> {
                rotationMapper.updateRotation(rotation, AccessSigningKeyRotation.Status.COMPLETED,
                        rotation.timeoutAt(), rotation.retireAt(), null, now);
                rotationMapper.clearActiveRotation(rotation.tenantId(), rotation.rotationId(), now);
                auditService.appendSigningKeyRotationEvent(rotation.tenantId(), rotation.rotationId(), null,
                        rotation.previousKeyId(), "ROTATION_COMPLETED", "APPLIED", rotation.createdBy(), now);
            });
        } else if (rotation.status() == AccessSigningKeyRotation.Status.ABORTING
                && rotationMapper.countTargets(rotation.tenantId(), rotation.rotationId(),
                        AccessSigningKeyRotationTarget.Status.CANCELLED) == rotationMapper.countTargets(
                                rotation.tenantId(), rotation.rotationId())) {
            keyProvider.retireKey(rotation.tenantId(), rotation.replacementKeyId());
            transactions.executeWithoutResult(status -> {
                rotationMapper.updateRotation(rotation, AccessSigningKeyRotation.Status.ABORTED,
                        rotation.timeoutAt(), null, rotation.failureCode(), now);
                rotationMapper.clearActiveRotation(rotation.tenantId(), rotation.rotationId(), now);
                auditService.appendSigningKeyRotationEvent(rotation.tenantId(), rotation.rotationId(), null,
                        rotation.replacementKeyId(), "ROTATION_ABORTED", "FAILED", rotation.createdBy(), now);
            });
        }
    }

    private void abort(AccessSigningKeyRotation rotation, String failureCode, Instant now) {
        transactions.executeWithoutResult(status -> {
            rotationMapper.cancelTargets(rotation.tenantId(), rotation.rotationId(), now);
            rotationMapper.updateRotation(rotation, AccessSigningKeyRotation.Status.ABORTING,
                    now.plus(ROTATION_PHASE_TIMEOUT), null, failureCode, now);
            auditService.appendSigningKeyRotationEvent(rotation.tenantId(), rotation.rotationId(), null,
                    rotation.replacementKeyId(), "ROTATION_ROLLBACK_STARTED", "FAILED", rotation.createdBy(), now);
        });
    }

    private void scheduleRetry(AccessSigningKeyRotation rotation, AccessSigningKeyRotationTarget target,
            AccessSigningKeyRotationAction action, String errorCode, Instant now) {
        transactions.executeWithoutResult(status -> {
            if (rotationMapper.retryTarget(target, errorCode, now) != 1) return;
            int attempt = target.deliveryAttempts() + 1;
            auditService.appendSigningKeyRotationEvent(rotation.tenantId(), rotation.rotationId(),
                    target.deviceId(), rotation.replacementKeyId(), action.name() + "_RETRY_ATTEMPT_" + attempt
                            + "_" + errorCode,
                    "RETRYING", rotation.createdBy(), now);
        });
    }

    private boolean acknowledgementMatches(AccessSigningKeyRotation rotation,
            AccessSigningKeyRotationAction action, JsonNode payload) {
        return payload != null && payload.isObject()
                && rotation.rotationId().toString().equals(payload.path("rotationId").asText())
                && action.name().equals(payload.path("action").asText())
                && rotation.previousKeyId().equals(payload.path("previousKeyId").asText())
                && rotation.replacementKeyId().equals(payload.path("replacementKeyId").asText())
                && payload.path("applied").asBoolean(false);
    }

    private AccessSigningKeyRotationVO view(AccessSigningKeyRotation rotation) {
        int total = rotationMapper.countTargets(rotation.tenantId(), rotation.rotationId());
        int acknowledged = switch (rotation.status()) {
            case PREPARING -> rotationMapper.countTargets(rotation.tenantId(), rotation.rotationId(),
                    AccessSigningKeyRotationTarget.Status.PREPARED);
            case PROMOTING -> rotationMapper.countTargets(rotation.tenantId(), rotation.rotationId(),
                    AccessSigningKeyRotationTarget.Status.PROMOTED);
            case RETIRING -> rotationMapper.countTargets(rotation.tenantId(), rotation.rotationId(),
                    AccessSigningKeyRotationTarget.Status.RETIRED);
            case ABORTING -> rotationMapper.countTargets(rotation.tenantId(), rotation.rotationId(),
                    AccessSigningKeyRotationTarget.Status.CANCELLED);
            case COMPLETED -> total;
            case ABORTED -> 0;
        };
        return new AccessSigningKeyRotationVO(rotation.rotationId(), rotation.previousKeyId(),
                rotation.replacementKeyId(), rotation.status(), total, acknowledged, rotation.timeoutAt(),
                rotation.retireAt(), rotation.failureCode(), rotation.createdAt(), rotation.updatedAt());
    }

    private String commandIdempotencyKey(AccessSigningKeyRotation rotation, AccessSigningKeyRotationTarget target,
            AccessSigningKeyRotationAction action) {
        return "key-rotation:" + rotation.rotationId() + ":" + action.name().toLowerCase() + ":"
                + sha256(target.deviceId()).substring(0, 16) + ":" + target.deliveryAttempts();
    }

    private static AccessSigningKeyRotationTarget.Status pendingStatus(AccessSigningKeyRotationAction action) {
        return switch (action) {
            case PREPARE -> AccessSigningKeyRotationTarget.Status.PREPARE_PENDING;
            case PROMOTE -> AccessSigningKeyRotationTarget.Status.PROMOTE_PENDING;
            case RETIRE -> AccessSigningKeyRotationTarget.Status.RETIRE_PENDING;
            case CANCEL -> AccessSigningKeyRotationTarget.Status.CANCEL_PENDING;
        };
    }

    private static AccessSigningKeyRotationTarget.Status submittedStatus(AccessSigningKeyRotationAction action) {
        return switch (action) {
            case PREPARE -> AccessSigningKeyRotationTarget.Status.PREPARE_SUBMITTED;
            case PROMOTE -> AccessSigningKeyRotationTarget.Status.PROMOTE_SUBMITTED;
            case RETIRE -> AccessSigningKeyRotationTarget.Status.RETIRE_SUBMITTED;
            case CANCEL -> AccessSigningKeyRotationTarget.Status.CANCEL_SUBMITTED;
        };
    }

    private static AccessSigningKeyRotationTarget.Status acknowledgedStatus(AccessSigningKeyRotationAction action) {
        return switch (action) {
            case PREPARE -> AccessSigningKeyRotationTarget.Status.PREPARED;
            case PROMOTE -> AccessSigningKeyRotationTarget.Status.PROMOTED;
            case RETIRE -> AccessSigningKeyRotationTarget.Status.RETIRED;
            case CANCEL -> AccessSigningKeyRotationTarget.Status.CANCELLED;
        };
    }

    private static boolean isTerminal(DeviceCommandStatus status) {
        return status == DeviceCommandStatus.EXPIRED || status == DeviceCommandStatus.FAILED
                || status == DeviceCommandStatus.DEAD_LETTERED || status == DeviceCommandStatus.CANCELLED;
    }

    private static boolean isActive(AccessSigningKeyRotation.Status status) {
        return status == AccessSigningKeyRotation.Status.PREPARING
                || status == AccessSigningKeyRotation.Status.PROMOTING
                || status == AccessSigningKeyRotation.Status.RETIRING
                || status == AccessSigningKeyRotation.Status.ABORTING;
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
