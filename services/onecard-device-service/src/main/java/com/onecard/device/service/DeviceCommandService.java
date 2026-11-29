package com.onecard.device.service;

import com.onecard.common.exception.BizException;
import com.onecard.device.api.dto.DeviceCommandStatus;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.dto.CreateDeviceCommandDTO;
import com.onecard.device.entity.DeviceCommandRecord;
import com.onecard.device.entity.DeviceRecord;
import com.onecard.device.mapper.DeviceAuditMapper;
import com.onecard.device.mapper.DeviceCommandMapper;
import com.onecard.device.mapper.DeviceRegistryMapper;
import com.onecard.device.vo.DeviceCommandManagementVO;
import org.slf4j.MDC;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

@Service
public class DeviceCommandService {

    private final DeviceCommandMapper commandMapper;
    private final DeviceRegistryMapper registryMapper;
    private final DeviceAuditMapper auditMapper;
    private final JsonMapper jsonMapper;

    public DeviceCommandService(DeviceCommandMapper commandMapper, DeviceRegistryMapper registryMapper,
            DeviceAuditMapper auditMapper, JsonMapper jsonMapper) {
        this.commandMapper = commandMapper;
        this.registryMapper = registryMapper;
        this.auditMapper = auditMapper;
        this.jsonMapper = jsonMapper;
    }

    @Transactional
    public DeviceCommandOutcome create(String tenantId, String terminalId, String idempotencyKey,
            CreateDeviceCommandDTO request, String actorClientId) {
        DeviceRecord device = registryMapper.findForUpdate(tenantId, terminalId);
        if (device == null) throw new BizException("NOT_FOUND", "Device registry entry was not found");
        if (!request.payload().isObject()) {
            throw new BizException("VALIDATION_ERROR", "Command payload must be a JSON object");
        }
        String payloadJson = jsonMapper.writeValueAsString(canonicalize(request.payload()));
        if (payloadJson.getBytes(StandardCharsets.UTF_8).length > 262144) {
            throw new BizException("PAYLOAD_TOO_LARGE", "Command payload exceeds 256 KiB");
        }
        Instant expiresAt = request.expiresAt().truncatedTo(ChronoUnit.MICROS);
        String payloadDigest = digest(payloadJson);
        String expectedShadowVersion = request.expectedShadowVersion() == null ? ""
                : request.expectedShadowVersion().toString();
        String requestDigest = digest(request.commandType() + "\0" + expectedShadowVersion + "\0" + expiresAt
                + "\0" + payloadJson);
        DeviceCommandRecord existing = commandMapper.findByIdempotencyKey(tenantId, terminalId, idempotencyKey);
        if (existing != null) return replayOrConflict(existing, requestDigest);
        if (!expiresAt.isAfter(Instant.now())) {
            throw new BizException("VALIDATION_ERROR", "Command expiration must be in the future");
        }
        if (request.expectedShadowVersion() != null) {
            throw new BizException("DEVICE_SHADOW_UNAVAILABLE", "Expected shadow version is not available yet");
        }
        if (device.status() != DeviceStatus.ACTIVE) {
            throw new BizException("DEVICE_STATE_CONFLICT", "Commands can only be created for ACTIVE devices");
        }

        long commandVersion = commandMapper.ensureVersionCursor(tenantId, terminalId);
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        DeviceCommandRecord command = new DeviceCommandRecord(tenantId, terminalId, UUID.randomUUID(), idempotencyKey,
                request.commandType(), commandVersion, null, expiresAt, payloadDigest, payloadJson,
                DeviceCommandStatus.PENDING, actorClientId, requestDigest, null, null, null, null, now, now);
        try {
            commandMapper.insert(command);
        } catch (DuplicateKeyException duplicate) {
            DeviceCommandRecord raced = commandMapper.findByIdempotencyKey(tenantId, terminalId, idempotencyKey);
            if (raced != null) return replayOrConflict(raced, requestDigest);
            throw duplicate;
        }
        auditMapper.append(tenantId, terminalId, actorClientId, "DEVICE_COMMAND_CREATED", "PENDING", MDC.get("traceId"),
                "{\"commandId\":\"" + command.commandId() + "\",\"commandVersion\":" + commandVersion
                        + ",\"payloadDigest\":\"" + payloadDigest + "\"}");
        return new DeviceCommandOutcome(toVO(command), true);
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

    private static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private JsonNode canonicalize(JsonNode value) {
        if (value.isObject()) {
            ObjectNode canonical = jsonMapper.createObjectNode();
            TreeSet<String> propertyNames = new TreeSet<>();
            for (Map.Entry<String, JsonNode> property : value.properties()) {
                propertyNames.add(property.getKey());
            }
            for (String propertyName : propertyNames) {
                canonical.set(propertyName, canonicalize(value.get(propertyName)));
            }
            return canonical;
        }
        if (value.isArray()) {
            ArrayNode canonical = jsonMapper.createArrayNode();
            value.forEach(element -> canonical.add(canonicalize(element)));
            return canonical;
        }
        return value;
    }
}
