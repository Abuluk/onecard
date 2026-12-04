package com.onecard.device.service;

import com.onecard.common.exception.BizException;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.api.dto.DeviceStateSignalType;
import com.onecard.device.dto.DeviceHeartbeatDTO;
import com.onecard.device.entity.DeviceConnectionRecord;
import com.onecard.device.entity.DeviceHeartbeatRecord;
import com.onecard.device.entity.DeviceRecord;
import com.onecard.device.mapper.DeviceAuditMapper;
import com.onecard.device.mapper.DeviceCertificateMapper;
import com.onecard.device.mapper.DeviceHeartbeatMapper;
import com.onecard.device.mapper.DeviceMessageSequenceMapper;
import com.onecard.device.mapper.DeviceNonceMapper;
import com.onecard.device.mapper.DeviceRegistryMapper;
import com.onecard.device.security.DeviceMessageVerificationService;
import com.onecard.device.security.VerifiedDeviceMessage;
import com.onecard.device.vo.DeviceConnectionStatus;
import com.onecard.device.vo.DeviceConnectionVO;
import com.onecard.device.vo.DeviceHeartbeatReceiptStatus;
import com.onecard.device.vo.DeviceHeartbeatReceiptVO;
import org.slf4j.MDC;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
@Service
public class DeviceHeartbeatService {

    private final DeviceHeartbeatMapper heartbeatMapper;
    private final DeviceMessageSequenceMapper sequenceMapper;
    private final DeviceRegistryMapper registryMapper;
    private final DeviceCertificateMapper certificateMapper;
    private final DeviceNonceMapper nonceMapper;
    private final DeviceAuditMapper auditMapper;
    private final DeviceMessageVerificationService messageVerifier;
    private final Clock clock;
    private final long onlineTimeoutSeconds;
    private final DeviceSignalOutboxWriter signalOutboxWriter;

    public DeviceHeartbeatService(DeviceHeartbeatMapper heartbeatMapper, DeviceMessageSequenceMapper sequenceMapper,
            DeviceRegistryMapper registryMapper, DeviceCertificateMapper certificateMapper,
            DeviceNonceMapper nonceMapper, DeviceAuditMapper auditMapper,
            DeviceMessageVerificationService messageVerifier, Clock clock,
            @Value("${onecard.device.connection.online-timeout-seconds:90}") long onlineTimeoutSeconds,
            DeviceSignalOutboxWriter signalOutboxWriter) {
        if (onlineTimeoutSeconds < 5 || onlineTimeoutSeconds > 600) {
            throw new IllegalArgumentException("Device online timeout must be between 5 and 600 seconds");
        }
        this.heartbeatMapper = heartbeatMapper;
        this.sequenceMapper = sequenceMapper;
        this.registryMapper = registryMapper;
        this.certificateMapper = certificateMapper;
        this.nonceMapper = nonceMapper;
        this.auditMapper = auditMapper;
        this.messageVerifier = messageVerifier;
        this.clock = clock;
        this.onlineTimeoutSeconds = onlineTimeoutSeconds;
        this.signalOutboxWriter = signalOutboxWriter;
    }

    @Transactional
    public DeviceHeartbeatReceiptVO submit(String tenantId, String terminalId, DeviceHeartbeatDTO request,
            byte[] rawBody, String nonce, String signature, X509Certificate certificate) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        DeviceRecord device = registryMapper.findForUpdate(tenantId, terminalId);
        if (device == null || device.status() != DeviceStatus.ACTIVE) throw authenticationFailed();
        String fingerprint = certificateFingerprint(certificate);
        if (!certificateMapper.matchesForProtocol(tenantId, terminalId, fingerprint, now)) {
            throw authenticationFailed();
        }

        String path = "/api/device/v1/tenants/" + tenantId + "/devices/" + terminalId + "/heartbeat";
        VerifiedDeviceMessage verified = messageVerifier.verify("POST", path, tenantId, terminalId, rawBody,
                nonce, signature, ecPublicKey(certificate));
        if (request.schemaVersion() != 1) {
            throw new BizException("DEVICE_SCHEMA_UNSUPPORTED", "Device heartbeat schema version is not supported");
        }
        if (!verified.messageId().equals(request.messageId()) || verified.localSeqNo() != request.localSeqNo()) {
            throw new BizException("DEVICE_HEARTBEAT_CONFLICT", "Signed heartbeat identity differs from the request");
        }
        if (!nonceMapper.record(tenantId, terminalId, nonce, now, now.plus(10, ChronoUnit.MINUTES))) {
            throw new BizException("DEVICE_REPLAY_DETECTED", "Device nonce was already used");
        }

        sequenceMapper.lockNextExpected(tenantId, terminalId, now);
        String digest = verified.bodyDigest();
        DeviceHeartbeatRecord existing = heartbeatMapper.findByMessage(tenantId, terminalId, request.messageId());
        if (existing != null) {
            if (!sameHeartbeat(existing, request, digest)) {
                throw heartbeatConflict("Heartbeat message identity was reused with different content");
            }
            return receipt(existing, DeviceHeartbeatReceiptStatus.DUPLICATE,
                    heartbeatMapper.findConnectionForUpdate(tenantId, terminalId), device.status(), now);
        }
        if (heartbeatMapper.findBySequence(tenantId, terminalId, request.localSeqNo()) != null) {
            throw heartbeatConflict("Heartbeat sequence was already used by another message");
        }

        DeviceConnectionRecord connection = heartbeatMapper.findConnectionForUpdate(tenantId, terminalId);
        boolean stale = connection != null && request.localSeqNo() < connection.lastLocalSeqNo();
        DeviceHeartbeatReceiptStatus receiptStatus = stale
                ? DeviceHeartbeatReceiptStatus.STALE : DeviceHeartbeatReceiptStatus.ACCEPTED;
        DeviceHeartbeatRecord heartbeat = new DeviceHeartbeatRecord(tenantId, terminalId, request.messageId(),
                request.localSeqNo(), digest, request.schemaVersion(), request.protocolVersion(),
                request.firmwareVersion(), verified.issuedAt(), now, receiptStatus);
        heartbeatMapper.insertHeartbeat(heartbeat);
        try {
            sequenceMapper.reserve(tenantId, terminalId, request.localSeqNo(), request.messageId().toString(), now);
        } catch (DuplicateKeyException duplicate) {
            throw heartbeatConflict("Device message sequence or identity is already used");
        }
        sequenceMapper.advanceNextExpected(tenantId, terminalId, request.localSeqNo(), now);

        if (!stale) {
            boolean reconnected = connection != null && !isOnline(connection, now);
            DeviceConnectionRecord updated = new DeviceConnectionRecord(tenantId, terminalId, request.messageId(),
                    request.localSeqNo(), request.protocolVersion(), request.firmwareVersion(), now);
            if (connection == null) heartbeatMapper.insertConnection(updated, now);
            else heartbeatMapper.updateConnection(updated, now);
            if (reconnected) {
                auditMapper.append(tenantId, terminalId, "device", "DEVICE_RECONNECTED", "ONLINE",
                        MDC.get("traceId"), "{\"messageId\":\"" + request.messageId()
                                + "\",\"localSeqNo\":" + request.localSeqNo() + "}");
            }
            if (connection == null || reconnected) {
                signalOutboxWriter.stateChanged(tenantId, terminalId, DeviceStateSignalType.CONNECTION_ONLINE,
                        request.localSeqNo(), null, now);
            }
            return receipt(heartbeat, receiptStatus, updated, device.status(), now);
        }
        return receipt(heartbeat, receiptStatus, connection, device.status(), now);
    }

    @Transactional(readOnly = true)
    public DeviceConnectionVO getConnection(String tenantId, String terminalId) {
        DeviceRecord device = registryMapper.find(tenantId, terminalId);
        if (device == null) throw new BizException("NOT_FOUND", "Device registry entry was not found");
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        return connectionVO(tenantId, terminalId, device.status(), heartbeatMapper.findConnection(tenantId, terminalId), now);
    }

    private DeviceHeartbeatReceiptVO receipt(DeviceHeartbeatRecord heartbeat, DeviceHeartbeatReceiptStatus status,
            DeviceConnectionRecord connection, DeviceStatus deviceStatus, Instant now) {
        DeviceConnectionVO current = connectionVO(heartbeat.tenantId(), heartbeat.terminalId(), deviceStatus,
                connection, now);
        return new DeviceHeartbeatReceiptVO(heartbeat.messageId(), heartbeat.localSeqNo(), status,
                current.connectionStatus(), current.lastLocalSeqNo(), current.lastHeartbeatAt());
    }

    private DeviceConnectionVO connectionVO(String tenantId, String terminalId, DeviceStatus deviceStatus,
            DeviceConnectionRecord connection, Instant now) {
        DeviceConnectionStatus connectionStatus = connection == null ? DeviceConnectionStatus.UNKNOWN
                : deviceStatus != DeviceStatus.ACTIVE || !isOnline(connection, now)
                        ? DeviceConnectionStatus.OFFLINE : DeviceConnectionStatus.ONLINE;
        return new DeviceConnectionVO(tenantId, terminalId, deviceStatus, connectionStatus,
                connection == null ? null : connection.protocolVersion(),
                connection == null ? null : connection.firmwareVersion(),
                connection == null ? 0 : connection.lastLocalSeqNo(),
                connection == null ? null : connection.lastHeartbeatAt(), now);
    }

    private boolean isOnline(DeviceConnectionRecord connection, Instant now) {
        return !connection.lastHeartbeatAt().plusSeconds(onlineTimeoutSeconds).isBefore(now);
    }

    private static boolean sameHeartbeat(DeviceHeartbeatRecord existing, DeviceHeartbeatDTO request, String digest) {
        return existing.localSeqNo() == request.localSeqNo()
                && existing.schemaVersion() == request.schemaVersion()
                && existing.protocolVersion().equals(request.protocolVersion())
                && existing.firmwareVersion().equals(request.firmwareVersion())
                && existing.payloadDigest().equals(digest);
    }

    private static String certificateFingerprint(X509Certificate certificate) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(certificate.getEncoded()));
        } catch (NoSuchAlgorithmException | java.security.cert.CertificateEncodingException exception) {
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

    private static BizException heartbeatConflict(String message) {
        return new BizException("DEVICE_HEARTBEAT_CONFLICT", message);
    }
}
