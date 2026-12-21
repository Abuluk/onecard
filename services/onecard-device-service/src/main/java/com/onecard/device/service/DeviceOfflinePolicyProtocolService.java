package com.onecard.device.service;

import com.onecard.common.exception.BizException;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.dto.DeviceReservationReconciliationDTO;
import com.onecard.device.mapper.DeviceCertificateMapper;
import com.onecard.device.mapper.DeviceNonceMapper;
import com.onecard.device.mapper.DeviceRegistryMapper;
import com.onecard.device.security.DeviceMessageVerificationService;
import com.onecard.device.vo.DeviceOfflinePolicyVO;
import com.onecard.device.vo.DeviceReservationReconciliationVO;
import org.springframework.stereotype.Service;

import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class DeviceOfflinePolicyProtocolService {

    private final DeviceOfflinePolicyService policies;
    private final DeviceRegistryMapper registryMapper;
    private final DeviceCertificateMapper certificateMapper;
    private final DeviceNonceMapper nonceMapper;
    private final DeviceMessageVerificationService messageVerifier;
    private final Clock clock;

    public DeviceOfflinePolicyProtocolService(DeviceOfflinePolicyService policies,
            DeviceRegistryMapper registryMapper, DeviceCertificateMapper certificateMapper,
            DeviceNonceMapper nonceMapper, DeviceMessageVerificationService messageVerifier, Clock deviceClock) {
        this.policies = policies;
        this.registryMapper = registryMapper;
        this.certificateMapper = certificateMapper;
        this.nonceMapper = nonceMapper;
        this.messageVerifier = messageVerifier;
        this.clock = deviceClock;
    }

    public DeviceOfflinePolicyVO get(String tenantId, String terminalId, UUID cardId, byte[] rawBody,
            String nonce, String signature, X509Certificate certificate, String requestPath) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        var device = registryMapper.find(tenantId, terminalId);
        if (device == null || device.status() != DeviceStatus.ACTIVE
                || !certificateMapper.matchesForProtocol(tenantId, terminalId,
                        certificateFingerprint(certificate), now)) {
            throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device authentication failed");
        }
        var verified = messageVerifier.verify("GET", requestPath, tenantId, terminalId, rawBody, nonce, signature,
                certificate.getPublicKey() instanceof java.security.interfaces.ECPublicKey key
                        ? key : throwUnsupportedCertificate());
        if (!nonceMapper.record(tenantId, terminalId, nonce, now, now.plus(10, ChronoUnit.MINUTES))) {
            throw new BizException("DEVICE_REPLAY_DETECTED", "Device nonce was already used");
        }
        if (verified.messageId() == null) {
            throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device request identity is missing");
        }
        return policies.get(tenantId, terminalId, cardId);
    }

    public DeviceReservationReconciliationVO completeReconciliation(String tenantId, String terminalId,
            DeviceReservationReconciliationDTO request, byte[] rawBody, String nonce, String signature,
            X509Certificate certificate, String requestPath) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        var device = registryMapper.find(tenantId, terminalId);
        if (device == null || device.status() != DeviceStatus.ACTIVE
                || !certificateMapper.matchesForProtocol(tenantId, terminalId,
                        certificateFingerprint(certificate), now)) {
            throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device authentication failed");
        }
        var verified = messageVerifier.verify("POST", requestPath, tenantId, terminalId, rawBody, nonce, signature,
                certificate.getPublicKey() instanceof java.security.interfaces.ECPublicKey key
                        ? key : throwUnsupportedCertificate());
        if (!verified.messageId().equals(request.messageId()) || verified.localSeqNo() != request.localSeqNo()) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Signed reconciliation identity is invalid");
        }
        if (!nonceMapper.record(tenantId, terminalId, nonce, now, now.plus(10, ChronoUnit.MINUTES))) {
            throw new BizException("DEVICE_REPLAY_DETECTED", "Device nonce was already used");
        }
        return policies.releaseExpiredAfterReconciliation(tenantId, terminalId, request.cardId(),
                request.reservationId());
    }

    private static String certificateFingerprint(X509Certificate certificate) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded()));
        } catch (Exception exception) {
            throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device certificate cannot be fingerprinted");
        }
    }

    private static java.security.interfaces.ECPublicKey throwUnsupportedCertificate() {
        throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device certificate must use an EC public key");
    }
}
