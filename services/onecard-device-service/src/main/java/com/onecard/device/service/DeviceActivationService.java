package com.onecard.device.service;

import com.onecard.common.exception.BizException;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.dto.DeviceActivationDTO;
import com.onecard.device.entity.DeviceActivationProofRecord;
import com.onecard.device.entity.DeviceRecord;
import com.onecard.device.mapper.DeviceActivationMapper;
import com.onecard.device.mapper.DeviceAuditMapper;
import com.onecard.device.mapper.DeviceCertificateMapper;
import com.onecard.device.mapper.DeviceMessageSequenceMapper;
import com.onecard.device.mapper.DeviceNonceMapper;
import com.onecard.device.mapper.DeviceRegistryMapper;
import com.onecard.device.security.DeviceMessageVerificationService;
import com.onecard.device.security.VerifiedDeviceMessage;
import com.onecard.device.vo.DeviceActivationVO;
import org.slf4j.MDC;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateEncodingException;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;

@Service
public class DeviceActivationService {

    private final DeviceRegistryMapper registryMapper;
    private final DeviceCertificateMapper certificateMapper;
    private final DeviceNonceMapper nonceMapper;
    private final DeviceAuditMapper auditMapper;
    private final DeviceMessageVerificationService messageVerifier;
    private final DeviceMessageSequenceMapper sequenceMapper;
    private final DeviceActivationMapper activationMapper;
    private final Clock clock;

    public DeviceActivationService(DeviceRegistryMapper registryMapper, DeviceCertificateMapper certificateMapper,
            DeviceNonceMapper nonceMapper, DeviceAuditMapper auditMapper,
            DeviceMessageVerificationService messageVerifier, DeviceMessageSequenceMapper sequenceMapper,
            DeviceActivationMapper activationMapper, Clock clock) {
        this.registryMapper = registryMapper;
        this.certificateMapper = certificateMapper;
        this.nonceMapper = nonceMapper;
        this.auditMapper = auditMapper;
        this.messageVerifier = messageVerifier;
        this.sequenceMapper = sequenceMapper;
        this.activationMapper = activationMapper;
        this.clock = clock;
    }

    @Transactional
    public DeviceActivationVO activate(String tenantId, String terminalId, DeviceActivationDTO request,
            byte[] rawBody, String nonce, String compactJws, X509Certificate certificate) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        DeviceRecord device = registryMapper.findForUpdate(tenantId, terminalId);
        if (device == null || (device.status() != DeviceStatus.REGISTERED && device.status() != DeviceStatus.ACTIVE)) {
            throw authenticationFailed();
        }
        String fingerprint = certificateFingerprint(certificate);
        if (!certificateMapper.matchesForActivation(tenantId, terminalId, fingerprint, now)) {
            throw authenticationFailed();
        }

        String path = "/api/device/v1/tenants/" + tenantId + "/devices/" + terminalId + "/activation";
        VerifiedDeviceMessage verified = messageVerifier.verify("POST", path, tenantId, terminalId, rawBody,
                nonce, compactJws, ecPublicKey(certificate));
        if (!verified.messageId().equals(request.messageId()) || verified.localSeqNo() != request.localSeqNo()) {
            throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Signed activation identity does not match the request");
        }
        if (!nonceMapper.record(tenantId, terminalId, nonce, now, now.plus(10, ChronoUnit.MINUTES))) {
            throw new BizException("DEVICE_REPLAY_DETECTED", "Device nonce was already used");
        }

        long nextExpected = sequenceMapper.lockNextExpected(tenantId, terminalId, now);
        DeviceActivationProofRecord existing = activationMapper.findByMessage(tenantId, terminalId,
                request.messageId());
        if (existing != null) {
            if (existing.localSeqNo() != request.localSeqNo() || !existing.bodyDigest().equals(verified.bodyDigest())) {
                throw activationConflict();
            }
            return activationResult(existing);
        }
        if (device.status() != DeviceStatus.REGISTERED) {
            throw new BizException("DEVICE_STATE_CONFLICT", "Device is already active with another activation proof");
        }
        if (request.localSeqNo() != nextExpected) {
            throw new BizException("DEVICE_ACTIVATION_CONFLICT",
                    "Activation proof sequence must equal the next expected device message sequence");
        }

        DeviceActivationProofRecord proof = new DeviceActivationProofRecord(tenantId, terminalId,
                request.messageId(), request.localSeqNo(), verified.bodyDigest(), now);
        try {
            sequenceMapper.reserve(tenantId, terminalId, request.localSeqNo(), request.messageId().toString(), now);
            activationMapper.insert(proof);
        } catch (DuplicateKeyException duplicate) {
            throw activationConflict();
        }
        registryMapper.updateStatus(tenantId, terminalId, DeviceStatus.ACTIVE, now);
        auditMapper.append(tenantId, terminalId, "device", "DEVICE_ACTIVATED", "ACTIVE", MDC.get("traceId"),
                "{\"messageId\":\"" + request.messageId() + "\",\"localSeqNo\":"
                        + request.localSeqNo() + "}");
        sequenceMapper.advanceNextExpected(tenantId, terminalId, request.localSeqNo(), now);
        return activationResult(proof);
    }

    private static DeviceActivationVO activationResult(DeviceActivationProofRecord proof) {
        return new DeviceActivationVO(proof.tenantId(), proof.terminalId(), DeviceStatus.ACTIVE,
                proof.messageId(), proof.localSeqNo(), proof.verifiedAt());
    }

    private static BizException activationConflict() {
        return new BizException("DEVICE_ACTIVATION_CONFLICT",
                "Activation proof identity or device message sequence conflicts with stored data");
    }

    private static String certificateFingerprint(X509Certificate certificate) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded()));
        } catch (NoSuchAlgorithmException | CertificateEncodingException exception) {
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
