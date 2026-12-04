package com.onecard.device.service;

import com.onecard.common.exception.BizException;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.api.dto.DeviceStateSignalType;
import com.onecard.device.dto.SetDeviceShadowDTO;
import com.onecard.device.entity.DeviceRecord;
import com.onecard.device.entity.DeviceShadowOperationRecord;
import com.onecard.device.entity.DeviceShadowRecord;
import com.onecard.device.mapper.DeviceAuditMapper;
import com.onecard.device.mapper.DeviceRegistryMapper;
import com.onecard.device.mapper.DeviceShadowMapper;
import com.onecard.device.vo.DeviceShadowDesiredVO;
import com.onecard.device.vo.DeviceShadowVO;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Service
public class DeviceShadowService {

    private static final int MAX_STATE_BYTES = 256 * 1024;

    private final DeviceShadowMapper shadowMapper;
    private final DeviceRegistryMapper registryMapper;
    private final DeviceAuditMapper auditMapper;
    private final DevicePayloadCodec payloadCodec;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final DeviceSignalOutboxWriter signalOutboxWriter;

    public DeviceShadowService(DeviceShadowMapper shadowMapper, DeviceRegistryMapper registryMapper,
            DeviceAuditMapper auditMapper, DevicePayloadCodec payloadCodec, JsonMapper jsonMapper, Clock clock,
            DeviceSignalOutboxWriter signalOutboxWriter) {
        this.shadowMapper = shadowMapper;
        this.registryMapper = registryMapper;
        this.auditMapper = auditMapper;
        this.payloadCodec = payloadCodec;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
        this.signalOutboxWriter = signalOutboxWriter;
    }

    @Transactional
    public DeviceShadowDesiredVO setDesired(String tenantId, String terminalId, String idempotencyKey,
            SetDeviceShadowDTO request, String actorClientId) {
        DeviceRecord device = registryMapper.findForUpdate(tenantId, terminalId);
        if (device == null) throw new BizException("NOT_FOUND", "Device registry entry was not found");
        if (!request.desiredState().isObject()) {
            throw new BizException("VALIDATION_ERROR", "Desired shadow state must be a JSON object");
        }

        String stateJson = payloadCodec.canonicalJson(request.desiredState());
        if (stateJson.getBytes(StandardCharsets.UTF_8).length > MAX_STATE_BYTES) {
            throw new BizException("PAYLOAD_TOO_LARGE", "Desired shadow state exceeds 256 KiB");
        }
        String stateDigest = payloadCodec.sha256(stateJson);
        String requestDigest = payloadCodec.sha256(request.expectedVersion() + "\0" + stateJson);
        DeviceShadowOperationRecord existing = shadowMapper.findOperation(tenantId, terminalId, idempotencyKey);
        if (existing != null) return replayOrConflict(existing, requestDigest);
        if (device.status() == DeviceStatus.REVOKED) {
            throw new BizException("DEVICE_STATE_CONFLICT", "A revoked device cannot update its shadow");
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        String emptyStateJson = "{}";
        shadowMapper.ensureState(tenantId, terminalId, emptyStateJson, payloadCodec.sha256(emptyStateJson), now);
        DeviceShadowRecord current = shadowMapper.findForUpdate(tenantId, terminalId);
        if (current == null) throw new IllegalStateException("Device shadow row was not initialized");
        if (current.desiredVersion() != request.expectedVersion()) {
            throw new BizException("DEVICE_SHADOW_CONFLICT", "Expected desired shadow version is stale");
        }
        if (current.desiredVersion() == Long.MAX_VALUE) {
            throw new BizException("DEVICE_SHADOW_CONFLICT", "Desired shadow version is exhausted");
        }

        long nextVersion = current.desiredVersion() + 1;
        if (shadowMapper.updateDesired(tenantId, terminalId, current.desiredVersion(), nextVersion,
                stateJson, stateDigest, now) != 1) {
            throw new BizException("DEVICE_SHADOW_CONFLICT", "Desired shadow version changed concurrently");
        }
        DeviceShadowOperationRecord operation = new DeviceShadowOperationRecord(tenantId, terminalId,
                idempotencyKey, requestDigest, nextVersion, stateJson, stateDigest, now);
        shadowMapper.insertOperation(operation);
        auditMapper.append(tenantId, terminalId, actorClientId, "DEVICE_SHADOW_DESIRED_UPDATED",
                Long.toString(nextVersion), MDC.get("traceId"), "{\"desiredVersion\":" + nextVersion
                        + ",\"desiredDigest\":\"" + stateDigest + "\"}");
        signalOutboxWriter.stateChanged(tenantId, terminalId, DeviceStateSignalType.DESIRED_SHADOW_UPDATED,
                nextVersion, stateDigest, now);
        return toDesiredVO(operation);
    }

    @Transactional(readOnly = true)
    public DeviceShadowVO get(String tenantId, String terminalId) {
        DeviceRecord device = registryMapper.find(tenantId, terminalId);
        if (device == null) throw new BizException("NOT_FOUND", "Device registry entry was not found");
        DeviceShadowRecord shadow = shadowMapper.find(tenantId, terminalId);
        if (shadow == null) {
            JsonNode emptyState = jsonMapper.createObjectNode();
            String emptyDigest = payloadCodec.sha256("{}");
            return new DeviceShadowVO(tenantId, terminalId, 0, emptyState, emptyDigest, null,
                    0, emptyState, emptyDigest, null);
        }
        return new DeviceShadowVO(tenantId, terminalId, shadow.desiredVersion(), parseState(shadow.desiredStateJson()),
                shadow.desiredDigest(), shadow.desiredUpdatedAt(), shadow.reportedVersion(),
                parseState(shadow.reportedStateJson()), shadow.reportedDigest(), shadow.reportedUpdatedAt());
    }

    private DeviceShadowDesiredVO replayOrConflict(DeviceShadowOperationRecord existing, String requestDigest) {
        if (!existing.requestDigest().equals(requestDigest)) {
            throw new BizException("IDEMPOTENCY_CONFLICT", "Idempotency key was already used for another shadow state");
        }
        return toDesiredVO(existing);
    }

    private DeviceShadowDesiredVO toDesiredVO(DeviceShadowOperationRecord operation) {
        return new DeviceShadowDesiredVO(operation.tenantId(), operation.terminalId(), operation.resultVersion(),
                parseState(operation.resultStateJson()), operation.resultDigest(), operation.resultUpdatedAt());
    }

    private JsonNode parseState(String stateJson) {
        try {
            return jsonMapper.readTree(stateJson);
        } catch (Exception exception) {
            throw new IllegalStateException("Stored device shadow state is invalid", exception);
        }
    }
}
