package com.onecard.device.service;

import com.onecard.common.exception.BizException;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.api.dto.DeviceStateSignalType;
import com.onecard.device.dto.DeviceShadowReportDTO;
import com.onecard.device.entity.DeviceRecord;
import com.onecard.device.entity.DeviceShadowRecord;
import com.onecard.device.entity.DeviceShadowReportRecord;
import com.onecard.device.mapper.DeviceAuditMapper;
import com.onecard.device.mapper.DeviceCertificateMapper;
import com.onecard.device.mapper.DeviceMessageSequenceMapper;
import com.onecard.device.mapper.DeviceNonceMapper;
import com.onecard.device.mapper.DeviceRegistryMapper;
import com.onecard.device.mapper.DeviceShadowMapper;
import com.onecard.device.mapper.DeviceShadowReportMapper;
import com.onecard.device.security.DeviceMessageVerificationService;
import com.onecard.device.security.VerifiedDeviceMessage;
import com.onecard.device.vo.DeviceShadowReportReceiptStatus;
import com.onecard.device.vo.DeviceShadowReportReceiptVO;
import org.slf4j.MDC;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;

@Service
public class DeviceShadowReportService {

    private static final int MAX_STATE_BYTES = 256 * 1024;

    private final DeviceShadowReportMapper reportMapper;
    private final DeviceMessageSequenceMapper sequenceMapper;
    private final DeviceRegistryMapper registryMapper;
    private final DeviceCertificateMapper certificateMapper;
    private final DeviceNonceMapper nonceMapper;
    private final DeviceShadowMapper shadowMapper;
    private final DeviceAuditMapper auditMapper;
    private final DeviceMessageVerificationService messageVerifier;
    private final DevicePayloadCodec payloadCodec;
    private final Clock clock;
    private final DeviceSignalOutboxWriter signalOutboxWriter;

    public DeviceShadowReportService(DeviceShadowReportMapper reportMapper,
            DeviceMessageSequenceMapper sequenceMapper, DeviceRegistryMapper registryMapper,
            DeviceCertificateMapper certificateMapper, DeviceNonceMapper nonceMapper, DeviceShadowMapper shadowMapper,
            DeviceAuditMapper auditMapper, DeviceMessageVerificationService messageVerifier,
            DevicePayloadCodec payloadCodec, Clock clock, DeviceSignalOutboxWriter signalOutboxWriter) {
        this.reportMapper = reportMapper;
        this.sequenceMapper = sequenceMapper;
        this.registryMapper = registryMapper;
        this.certificateMapper = certificateMapper;
        this.nonceMapper = nonceMapper;
        this.shadowMapper = shadowMapper;
        this.auditMapper = auditMapper;
        this.messageVerifier = messageVerifier;
        this.payloadCodec = payloadCodec;
        this.clock = clock;
        this.signalOutboxWriter = signalOutboxWriter;
    }

    @Transactional
    public DeviceShadowReportReceiptVO submit(String tenantId, String terminalId, DeviceShadowReportDTO request,
            byte[] rawBody, String nonce, String signature, X509Certificate certificate) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        DeviceRecord device = registryMapper.findForUpdate(tenantId, terminalId);
        if (device == null || device.status() != DeviceStatus.ACTIVE) throw authenticationFailed();
        if (!certificateMapper.matchesForProtocol(tenantId, terminalId, certificateFingerprint(certificate), now)) {
            throw authenticationFailed();
        }

        String path = "/api/device/v1/tenants/" + tenantId + "/devices/" + terminalId + "/shadow/reports";
        VerifiedDeviceMessage verified = messageVerifier.verify("POST", path, tenantId, terminalId, rawBody,
                nonce, signature, ecPublicKey(certificate));
        if (request.schemaVersion() != 1) {
            throw new BizException("DEVICE_SCHEMA_UNSUPPORTED", "Device shadow report schema version is not supported");
        }
        if (!verified.messageId().equals(request.messageId()) || verified.localSeqNo() != request.localSeqNo()) {
            throw new BizException("DEVICE_SHADOW_CONFLICT", "Signed shadow report identity differs from the request");
        }
        if (!nonceMapper.record(tenantId, terminalId, nonce, now, now.plus(10, ChronoUnit.MINUTES))) {
            throw new BizException("DEVICE_REPLAY_DETECTED", "Device nonce was already used");
        }
        if (request.reportedState() == null || !request.reportedState().isObject()) {
            throw new BizException("VALIDATION_ERROR", "Reported shadow state must be a JSON object");
        }

        String stateJson = payloadCodec.canonicalJson(request.reportedState());
        if (stateJson.getBytes(StandardCharsets.UTF_8).length > MAX_STATE_BYTES) {
            throw new BizException("PAYLOAD_TOO_LARGE", "Reported shadow state exceeds 256 KiB");
        }
        String stateDigest = payloadCodec.sha256(stateJson);
        sequenceMapper.lockNextExpected(tenantId, terminalId, now);
        DeviceShadowReportRecord existing = reportMapper.findByMessage(tenantId, terminalId, request.messageId());
        if (existing != null) {
            if (!sameReport(existing, request, stateDigest)) {
                throw conflict("Shadow report message identity was reused with different content");
            }
            return receipt(existing, DeviceShadowReportReceiptStatus.DUPLICATE);
        }
        if (reportMapper.findBySequence(tenantId, terminalId, request.localSeqNo()) != null) {
            throw conflict("Shadow report sequence was already used by another message");
        }

        shadowMapper.ensureState(tenantId, terminalId, "{}", payloadCodec.sha256("{}"), now);
        DeviceShadowRecord shadow = shadowMapper.findForUpdate(tenantId, terminalId);
        if (shadow == null) throw new IllegalStateException("Device shadow row was not initialized");
        if (request.reportedVersion() > shadow.desiredVersion()) {
            throw conflict("Reported shadow version is newer than the desired state");
        }
        if (request.reportedVersion() < shadow.reportedVersion()) {
            DeviceShadowReportRecord stale = new DeviceShadowReportRecord(tenantId, terminalId, request.messageId(),
                    request.localSeqNo(), request.reportedVersion(), stateJson, stateDigest,
                    DeviceShadowReportReceiptStatus.STALE, now);
            insertReportOrConflict(stale);
            auditMapper.append(tenantId, terminalId, "device", "DEVICE_SHADOW_REPORT_STALE", "STALE",
                    MDC.get("traceId"), "{\"messageId\":\"" + request.messageId() + "\",\"localSeqNo\":"
                            + request.localSeqNo() + ",\"reportedVersion\":" + request.reportedVersion() + "}");
            return receipt(stale, DeviceShadowReportReceiptStatus.STALE);
        }
        if (request.reportedVersion() == shadow.reportedVersion()) {
            if (shadow.reportedDigest().equals(stateDigest)) {
                DeviceShadowReportRecord stale = new DeviceShadowReportRecord(tenantId, terminalId,
                        request.messageId(), request.localSeqNo(), request.reportedVersion(), stateJson, stateDigest,
                        DeviceShadowReportReceiptStatus.STALE, now);
                insertReportOrConflict(stale);
                return receipt(stale, DeviceShadowReportReceiptStatus.STALE);
            }
            throw conflict("Shadow report version conflicts with the stored reported state");
        }
        if (shadowMapper.updateReported(tenantId, terminalId, shadow.reportedVersion(), request.reportedVersion(),
                stateJson, stateDigest, now) != 1) {
            throw conflict("Reported shadow version changed concurrently");
        }
        DeviceShadowReportRecord accepted = new DeviceShadowReportRecord(tenantId, terminalId, request.messageId(),
                request.localSeqNo(), request.reportedVersion(), stateJson, stateDigest,
                DeviceShadowReportReceiptStatus.ACCEPTED, now);
        insertReportOrConflict(accepted);
        auditMapper.append(tenantId, terminalId, "device", "DEVICE_SHADOW_REPORTED", "ACCEPTED",
                MDC.get("traceId"), "{\"messageId\":\"" + request.messageId() + "\",\"localSeqNo\":"
                        + request.localSeqNo() + ",\"reportedVersion\":" + request.reportedVersion()
                        + ",\"reportedDigest\":\"" + stateDigest + "\"}");
        signalOutboxWriter.stateChanged(tenantId, terminalId, DeviceStateSignalType.REPORTED_SHADOW_UPDATED,
                request.reportedVersion(), stateDigest, now);
        return receipt(accepted, DeviceShadowReportReceiptStatus.ACCEPTED);
    }

    private void insertReportOrConflict(DeviceShadowReportRecord report) {
        if (!reportMapper.tryInsert(report)) {
            DeviceShadowReportRecord raced = reportMapper.findByMessage(report.tenantId(), report.terminalId(),
                    report.messageId());
            if (raced == null || !sameReport(raced, report)) throw conflict("Shadow report was changed concurrently");
            return;
        }
        try {
            sequenceMapper.reserve(report.tenantId(), report.terminalId(), report.localSeqNo(),
                    report.messageId().toString(), report.receivedAt());
        } catch (DuplicateKeyException duplicate) {
            throw conflict("Device message sequence or identity is already used");
        }
        sequenceMapper.advanceNextExpected(report.tenantId(), report.terminalId(), report.localSeqNo(),
                report.receivedAt());
    }

    private DeviceShadowReportReceiptVO receipt(DeviceShadowReportRecord report,
            DeviceShadowReportReceiptStatus status) {
        return new DeviceShadowReportReceiptVO(report.messageId(), report.localSeqNo(), report.reportedVersion(),
                report.reportedDigest(), status);
    }

    private static boolean sameReport(DeviceShadowReportRecord existing, DeviceShadowReportDTO request,
            String stateDigest) {
        return existing.localSeqNo() == request.localSeqNo()
                && existing.reportedVersion() == request.reportedVersion()
                && existing.reportedDigest().equals(stateDigest);
    }

    private static boolean sameReport(DeviceShadowReportRecord first, DeviceShadowReportRecord second) {
        return first.localSeqNo() == second.localSeqNo()
                && first.reportedVersion() == second.reportedVersion()
                && first.reportedDigest().equals(second.reportedDigest());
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

    private static BizException conflict(String message) {
        return new BizException("DEVICE_SHADOW_CONFLICT", message);
    }
}
