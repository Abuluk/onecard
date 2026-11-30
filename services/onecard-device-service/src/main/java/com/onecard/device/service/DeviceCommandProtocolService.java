package com.onecard.device.service;

import com.onecard.common.exception.BizException;
import com.onecard.device.api.dto.DeviceCommandStatus;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.dto.AcknowledgeDeviceCommandDTO;
import com.onecard.device.entity.DeviceCommandRecord;
import com.onecard.device.entity.DeviceRecord;
import com.onecard.device.mapper.DeviceAuditMapper;
import com.onecard.device.mapper.DeviceCertificateMapper;
import com.onecard.device.mapper.DeviceCommandMapper;
import com.onecard.device.mapper.DeviceNonceMapper;
import com.onecard.device.mapper.DeviceRegistryMapper;
import com.onecard.device.security.DeviceMessageVerificationService;
import com.onecard.device.security.VerifiedDeviceMessage;
import com.onecard.device.vo.DeviceCommandAckVO;
import com.onecard.device.vo.DeviceCommandBatchVO;
import com.onecard.device.vo.DeviceCommandVO;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
public class DeviceCommandProtocolService {

    private static final int MAX_PAYLOAD_BYTES = 256 * 1024;

    private final DeviceCommandMapper commandMapper;
    private final DeviceRegistryMapper registryMapper;
    private final DeviceCertificateMapper certificateMapper;
    private final DeviceNonceMapper nonceMapper;
    private final DeviceAuditMapper auditMapper;
    private final DeviceMessageVerificationService messageVerifier;
    private final DevicePayloadCodec payloadCodec;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public DeviceCommandProtocolService(DeviceCommandMapper commandMapper, DeviceRegistryMapper registryMapper,
            DeviceCertificateMapper certificateMapper, DeviceNonceMapper nonceMapper, DeviceAuditMapper auditMapper,
            DeviceMessageVerificationService messageVerifier, DevicePayloadCodec payloadCodec, JsonMapper jsonMapper,
            Clock clock) {
        this.commandMapper = commandMapper;
        this.registryMapper = registryMapper;
        this.certificateMapper = certificateMapper;
        this.nonceMapper = nonceMapper;
        this.auditMapper = auditMapper;
        this.messageVerifier = messageVerifier;
        this.payloadCodec = payloadCodec;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Transactional
    public DeviceCommandBatchVO poll(String tenantId, String terminalId, long afterVersion, int limit, byte[] rawBody,
            String nonce, String signature, X509Certificate certificate, String requestPath) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        authenticate("GET", tenantId, terminalId, rawBody, nonce, signature, certificate, requestPath, now);
        List<DeviceCommandRecord> records = commandMapper.findForPoll(tenantId, terminalId, afterVersion, limit + 1, now);
        boolean hasMore = records.size() > limit;
        List<DeviceCommandRecord> page = hasMore ? records.subList(0, limit) : records;
        long nextVersion = page.isEmpty() ? afterVersion : page.getLast().commandVersion();
        return new DeviceCommandBatchVO(page.stream().map(this::toVO).toList(), nextVersion, hasMore);
    }

    @Transactional
    public DeviceCommandBatchVO claim(String tenantId, String terminalId, long afterVersion, int limit, byte[] rawBody,
            String nonce, String signature, X509Certificate certificate, String requestPath) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        authenticate("POST", tenantId, terminalId, rawBody, nonce, signature, certificate, requestPath, now);
        commandMapper.expireDueForDevice(tenantId, terminalId, now);
        commandMapper.recoverExpiredDeliveries(tenantId, terminalId, now, DeviceCommandDeliveryPolicy.MAX_ATTEMPTS,
                DeviceCommandDeliveryPolicy.retryTimes(now));
        List<DeviceCommandRecord> records = commandMapper.findForDelivery(tenantId, terminalId, afterVersion,
                limit + 1, now);
        boolean hasMore = records.size() > limit;
        List<DeviceCommandRecord> page = hasMore ? records.subList(0, limit) : records;
        commandMapper.claimForDelivery(page, now, DeviceCommandDeliveryPolicy.leaseUntil(now));
        long nextVersion = page.isEmpty() ? afterVersion : Math.max(afterVersion, page.getLast().commandVersion());
        return new DeviceCommandBatchVO(page.stream().map(this::toVO).toList(), nextVersion, hasMore);
    }

    @Transactional
    public DeviceCommandAckOutcome acknowledge(String tenantId, String terminalId, UUID commandId,
            AcknowledgeDeviceCommandDTO request, byte[] rawBody, String nonce, String signature,
            X509Certificate certificate, String requestPath) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        authenticate("POST", tenantId, terminalId, rawBody, nonce, signature, certificate, requestPath, now);
        if (request.resultPayload() == null || !request.resultPayload().isObject()) {
            throw new BizException("VALIDATION_ERROR", "Command result payload must be a JSON object");
        }
        String resultPayloadJson = payloadCodec.canonicalJson(request.resultPayload());
        if (resultPayloadJson.getBytes(StandardCharsets.UTF_8).length > MAX_PAYLOAD_BYTES) {
            throw new BizException("PAYLOAD_TOO_LARGE", "Command result payload exceeds 256 KiB");
        }
        String calculatedDigest = payloadCodec.sha256(resultPayloadJson);
        if (!MessageDigest.isEqual(calculatedDigest.getBytes(StandardCharsets.UTF_8),
                request.resultDigest().getBytes(StandardCharsets.UTF_8))) {
            throw new BizException("DEVICE_COMMAND_CONFLICT", "Command result digest does not match its payload");
        }
        DeviceCommandRecord command = commandMapper.findByCommandIdForUpdate(tenantId, terminalId, commandId);
        if (command == null) throw new BizException("NOT_FOUND", "Device command was not found");
        if (command.commandVersion() != request.commandVersion()) {
            throw new BizException("DEVICE_COMMAND_CONFLICT", "Command version does not match the stored command");
        }
        if (command.status() == DeviceCommandStatus.ACKNOWLEDGED) {
            if (request.result() == command.acknowledgementResult()
                    && request.resultDigest().equals(command.acknowledgementDigest())) {
                return new DeviceCommandAckOutcome(toAckVO(command), false);
            }
            throw new BizException("DEVICE_COMMAND_CONFLICT", "Command acknowledgement conflicts with the stored result");
        }
        if (command.expiresAt().isAfter(now) == false || !isAcknowledgementState(command.status())) {
            throw new BizException("DEVICE_COMMAND_CONFLICT", "Command is no longer awaiting acknowledgement");
        }
        Instant reportedAt = request.deviceReportedAt().truncatedTo(ChronoUnit.MICROS);
        if (commandMapper.acknowledge(commandId, tenantId, terminalId, request.result(), request.resultDigest(),
                resultPayloadJson, reportedAt, now) != 1) {
            throw new BizException("DEVICE_COMMAND_CONFLICT", "Command acknowledgement was changed concurrently");
        }
        if (command.deliveryAttempts() > 0
                && commandMapper.acknowledgeLatestDelivery(command, request.resultDigest(), now) != 1) {
            throw new BizException("DEVICE_COMMAND_CONFLICT", "Command delivery attempt was changed concurrently");
        }
        auditMapper.append(tenantId, terminalId, "device", "DEVICE_COMMAND_ACKNOWLEDGED", "ACKNOWLEDGED",
                MDC.get("traceId"), "{\"commandId\":\"" + commandId + "\",\"commandVersion\":"
                        + request.commandVersion() + ",\"result\":\"" + request.result() + "\"}");
        DeviceCommandRecord acknowledged = new DeviceCommandRecord(command.tenantId(), command.terminalId(),
                command.commandId(), command.idempotencyKey(), command.commandType(), command.commandVersion(),
                command.expectedShadowVersion(), command.expiresAt(), command.payloadDigest(), command.payloadJson(),
                DeviceCommandStatus.ACKNOWLEDGED, command.createdBy(), command.requestDigest(), request.result(),
                request.resultDigest(), resultPayloadJson, reportedAt, command.deliveryAttempts(),
                command.nextDeliveryAt(), null, command.createdAt(), now);
        return new DeviceCommandAckOutcome(toAckVO(acknowledged), true);
    }

    private void authenticate(String method, String tenantId, String terminalId, byte[] rawBody, String nonce, String signature,
            X509Certificate certificate, String requestPath, Instant now) {
        DeviceRecord device = registryMapper.findForUpdate(tenantId, terminalId);
        if (device == null || device.status() != DeviceStatus.ACTIVE) throw authenticationFailed();
        if (!certificateMapper.matchesForProtocol(tenantId, terminalId, certificateFingerprint(certificate), now)) {
            throw authenticationFailed();
        }
        VerifiedDeviceMessage verified = messageVerifier.verify(method, requestPath, tenantId, terminalId, rawBody,
                nonce, signature, ecPublicKey(certificate));
        if (!nonceMapper.record(tenantId, terminalId, nonce, now, now.plus(10, ChronoUnit.MINUTES))) {
            throw new BizException("DEVICE_REPLAY_DETECTED", "Device nonce was already used");
        }
        if (verified.messageId() == null) throw authenticationFailed();
    }

    private static boolean isAcknowledgementState(DeviceCommandStatus status) {
        return status == DeviceCommandStatus.PENDING || status == DeviceCommandStatus.DISPATCHING
                || status == DeviceCommandStatus.DELIVERED || status == DeviceCommandStatus.AWAITING_ACK
                || status == DeviceCommandStatus.RETRY_WAIT;
    }

    private DeviceCommandVO toVO(DeviceCommandRecord command) {
        try {
            JsonNode payload = jsonMapper.readTree(command.payloadJson());
            return new DeviceCommandVO(command.commandId(), command.commandType(), command.commandVersion(),
                    command.expectedShadowVersion(), command.expiresAt(), command.payloadDigest(), payload);
        } catch (Exception exception) {
            throw new IllegalStateException("Stored device command payload is invalid", exception);
        }
    }

    private static DeviceCommandAckVO toAckVO(DeviceCommandRecord command) {
        return new DeviceCommandAckVO(command.commandId(), command.status(), command.updatedAt());
    }

    private static String certificateFingerprint(X509Certificate certificate) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded()));
        } catch (Exception exception) {
            throw authenticationFailed();
        }
    }

    private static java.security.interfaces.ECPublicKey ecPublicKey(X509Certificate certificate) {
        if (certificate.getPublicKey() instanceof java.security.interfaces.ECPublicKey key) return key;
        throw authenticationFailed();
    }

    private static BizException authenticationFailed() {
        return new BizException("DEVICE_AUTHENTICATION_FAILED", "Device authentication failed");
    }
}
