package com.onecard.device.service;

import com.onecard.common.exception.BizException;
import com.onecard.device.api.dto.DeviceCommandStatus;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.api.dto.AccessSnapshotCommandVO;
import com.onecard.device.api.dto.AccessSigningKeyRotationCommandVO;
import com.onecard.device.dto.CreateDeviceCommandDTO;
import com.onecard.device.entity.DeviceCommandDeliveryRecord;
import com.onecard.device.entity.DeviceCommandRecord;
import com.onecard.device.entity.DeviceRecord;
import com.onecard.device.entity.DeviceShadowRecord;
import com.onecard.device.mapper.DeviceAuditMapper;
import com.onecard.device.mapper.DeviceCommandMapper;
import com.onecard.device.mapper.DeviceRegistryMapper;
import com.onecard.device.mapper.DeviceShadowMapper;
import com.onecard.device.vo.DeviceCommandManagementVO;
import com.onecard.device.vo.DeviceCommandStatusVO;
import com.onecard.device.vo.DeviceCommandDeliveryVO;
import org.slf4j.MDC;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

@Service
public class DeviceCommandService {

    private final DeviceCommandMapper commandMapper;
    private final DeviceRegistryMapper registryMapper;
    private final DeviceShadowMapper shadowMapper;
    private final DeviceAuditMapper auditMapper;
    private final DevicePayloadCodec payloadCodec;
    private final DeviceSignalOutboxWriter signalOutboxWriter;

    public DeviceCommandService(DeviceCommandMapper commandMapper, DeviceRegistryMapper registryMapper,
            DeviceShadowMapper shadowMapper, DeviceAuditMapper auditMapper, DevicePayloadCodec payloadCodec,
            DeviceSignalOutboxWriter signalOutboxWriter) {
        this.commandMapper = commandMapper;
        this.registryMapper = registryMapper;
        this.shadowMapper = shadowMapper;
        this.auditMapper = auditMapper;
        this.payloadCodec = payloadCodec;
        this.signalOutboxWriter = signalOutboxWriter;
    }

    @Transactional
    public DeviceCommandOutcome create(String tenantId, String terminalId, String idempotencyKey,
            CreateDeviceCommandDTO request, String actorClientId) {
        DeviceRecord device = registryMapper.findForUpdate(tenantId, terminalId);
        if (device == null) throw new BizException("NOT_FOUND", "Device registry entry was not found");
        if (!request.payload().isObject()) {
            throw new BizException("VALIDATION_ERROR", "Command payload must be a JSON object");
        }
        String payloadJson = payloadCodec.canonicalJson(request.payload());
        if (payloadJson.getBytes(StandardCharsets.UTF_8).length > 262144) {
            throw new BizException("PAYLOAD_TOO_LARGE", "Command payload exceeds 256 KiB");
        }
        Instant expiresAt = request.expiresAt().truncatedTo(ChronoUnit.MICROS);
        String payloadDigest = payloadCodec.sha256(payloadJson);
        String expectedShadowVersion = request.expectedShadowVersion() == null ? ""
                : request.expectedShadowVersion().toString();
        String requestDigest = payloadCodec.sha256(request.commandType() + "\0" + expectedShadowVersion + "\0" + expiresAt
                + "\0" + payloadJson);
        DeviceCommandRecord existing = commandMapper.findByIdempotencyKey(tenantId, terminalId, idempotencyKey);
        if (existing != null) return replayOrConflict(existing, requestDigest);
        if (!expiresAt.isAfter(Instant.now())) {
            throw new BizException("VALIDATION_ERROR", "Command expiration must be in the future");
        }
        if (device.status() != DeviceStatus.ACTIVE) {
            throw new BizException("DEVICE_STATE_CONFLICT", "Commands can only be created for ACTIVE devices");
        }

        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        if (request.expectedShadowVersion() != null) {
            String emptyStateJson = "{}";
            shadowMapper.ensureState(tenantId, terminalId, emptyStateJson, payloadCodec.sha256(emptyStateJson), now);
            DeviceShadowRecord shadow = shadowMapper.findForUpdate(tenantId, terminalId);
            if (shadow == null) throw new IllegalStateException("Device shadow row was not initialized");
            if (request.expectedShadowVersion() != shadow.desiredVersion()) {
                throw new BizException("DEVICE_SHADOW_CONFLICT", "Expected desired shadow version is stale");
            }
        }

        long commandVersion = commandMapper.ensureVersionCursor(tenantId, terminalId);
        DeviceCommandRecord command = new DeviceCommandRecord(tenantId, terminalId, UUID.randomUUID(), idempotencyKey,
                request.commandType(), commandVersion, request.expectedShadowVersion(), expiresAt, payloadDigest, payloadJson,
                DeviceCommandStatus.PENDING, actorClientId, requestDigest, null, null, null, null,
                0, now, null, now, now);
        try {
            commandMapper.insert(command);
        } catch (DuplicateKeyException duplicate) {
            DeviceCommandRecord raced = commandMapper.findByIdempotencyKey(tenantId, terminalId, idempotencyKey);
            if (raced != null) return replayOrConflict(raced, requestDigest);
            throw duplicate;
        }
        signalOutboxWriter.commandCreated(command, now);
        auditMapper.append(tenantId, terminalId, actorClientId, "DEVICE_COMMAND_CREATED", "PENDING", MDC.get("traceId"),
                "{\"commandId\":\"" + command.commandId() + "\",\"commandVersion\":" + commandVersion
                        + ",\"payloadDigest\":\"" + payloadDigest + "\"}");
        return new DeviceCommandOutcome(toVO(command), true);
    }

    @Transactional(readOnly = true)
    public DeviceCommandStatusVO getStatus(String tenantId, String terminalId, UUID commandId) {
        DeviceCommandRecord command = commandMapper.findByCommandId(tenantId, terminalId, commandId);
        if (command == null) throw new BizException("NOT_FOUND", "Device command was not found");
        return new DeviceCommandStatusVO(command.commandId(), command.tenantId(), command.terminalId(),
                command.commandType(), command.commandVersion(), command.status(), command.deliveryAttempts(),
                command.expiresAt(), command.updatedAt());
    }

    @Transactional(readOnly = true)
    public AccessSnapshotCommandVO getAccessSnapshotStatus(String tenantId, String terminalId, UUID commandId) {
        DeviceCommandRecord command = commandMapper.findByCommandId(tenantId, terminalId, commandId);
        if (command == null || !"ACCESS_SNAPSHOT_APPLY".equals(command.commandType())) {
            throw new BizException("NOT_FOUND", "Access snapshot command was not found");
        }
        return new AccessSnapshotCommandVO(command.commandId(), command.tenantId(), command.terminalId(),
                command.commandVersion(), command.status(), command.acknowledgementResult(),
                command.payloadDigest(), command.acknowledgementDigest(), command.acknowledgementPayloadJson() == null
                        ? null : payloadCodec.parseJson(command.acknowledgementPayloadJson()),
                command.deliveryAttempts(),
                command.expiresAt(), command.updatedAt());
    }

    @Transactional(readOnly = true)
    public AccessSigningKeyRotationCommandVO getSigningKeyRotationStatus(String tenantId, String terminalId,
            UUID commandId) {
        DeviceCommandRecord command = commandMapper.findByCommandId(tenantId, terminalId, commandId);
        if (command == null || !"ACCESS_SIGNING_KEY_ROTATION".equals(command.commandType())) {
            throw new BizException("NOT_FOUND", "Signing key rotation command was not found");
        }
        return new AccessSigningKeyRotationCommandVO(command.commandId(), command.tenantId(), command.terminalId(),
                command.commandVersion(), command.status(), command.acknowledgementResult(),
                command.acknowledgementPayloadJson() == null ? null
                        : payloadCodec.parseJson(command.acknowledgementPayloadJson()),
                command.expiresAt(), command.updatedAt());
    }

    @Transactional(readOnly = true)
    public List<DeviceCommandDeliveryVO> getDeliveries(String tenantId, String terminalId, UUID commandId) {
        DeviceCommandRecord command = commandMapper.findByCommandId(tenantId, terminalId, commandId);
        if (command == null) throw new BizException("NOT_FOUND", "Device command was not found");
        return commandMapper.findDeliveryHistory(tenantId, terminalId, commandId, DeviceCommandDeliveryPolicy.MAX_ATTEMPTS)
                .stream()
                .map(DeviceCommandService::toDeliveryVO)
                .toList();
    }

    @Transactional
    public DeviceCommandManagementVO cancel(String tenantId, String terminalId, UUID commandId,
            String actorClientId) {
        registryMapper.findForUpdate(tenantId, terminalId);
        DeviceCommandRecord command = commandMapper.findByCommandIdForUpdate(tenantId, terminalId, commandId);
        if (command == null) throw new BizException("NOT_FOUND", "Device command was not found");
        if (command.status() == DeviceCommandStatus.CANCELLED) return toVO(command);
        if (command.status() == DeviceCommandStatus.ACKNOWLEDGED
                || command.status() == DeviceCommandStatus.EXPIRED
                || command.status() == DeviceCommandStatus.FAILED
                || command.status() == DeviceCommandStatus.DEAD_LETTERED) {
            throw new BizException("DEVICE_COMMAND_CONFLICT", "Command is no longer cancellable");
        }
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        if (command.expiresAt().isAfter(now) == false
                || commandMapper.cancel(commandId, tenantId, terminalId, now) != 1) {
            throw new BizException("DEVICE_COMMAND_CONFLICT", "Command cannot be cancelled after its deadline");
        }
        auditMapper.append(tenantId, terminalId, actorClientId, "DEVICE_COMMAND_CANCELLED", "CANCELLED",
                MDC.get("traceId"), "{\"commandId\":\"" + commandId + "\",\"commandVersion\":"
                        + command.commandVersion() + "}");
        return new DeviceCommandManagementVO(command.commandId(), command.tenantId(), command.terminalId(),
                command.commandType(), command.commandVersion(), command.expectedShadowVersion(), command.expiresAt(),
                command.payloadDigest(), DeviceCommandStatus.CANCELLED, command.createdAt(), now);
    }

    private DeviceCommandOutcome replayOrConflict(DeviceCommandRecord existing, String requestDigest) {
        if (!existing.requestDigest().equals(requestDigest)) {
            throw new BizException("IDEMPOTENCY_CONFLICT", "Idempotency key was already used for another command");
        }
        return new DeviceCommandOutcome(toVO(existing), false);
    }

    private static DeviceCommandManagementVO toVO(DeviceCommandRecord command) {
        return new DeviceCommandManagementVO(command.commandId(), command.tenantId(), command.terminalId(),
                command.commandType(), command.commandVersion(), command.expectedShadowVersion(), command.expiresAt(),
                command.payloadDigest(), command.status(), command.createdAt(), command.updatedAt());
    }

    private static DeviceCommandDeliveryVO toDeliveryVO(DeviceCommandDeliveryRecord delivery) {
        return new DeviceCommandDeliveryVO(delivery.attemptNumber(), delivery.deliveryStatus(), delivery.leaseUntil(),
                delivery.responseDigest(), delivery.failureType(), delivery.createdAt(), delivery.updatedAt());
    }

}
