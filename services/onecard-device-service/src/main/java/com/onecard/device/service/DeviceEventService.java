package com.onecard.device.service;

import com.onecard.common.exception.BizException;
import com.onecard.device.api.dto.DeviceEventDTO;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.dto.SubmitDeviceEventDTO;
import com.onecard.device.entity.DeviceRecord;
import com.onecard.device.entity.StoredDeviceEvent;
import com.onecard.device.mapper.DeviceCertificateMapper;
import com.onecard.device.mapper.DeviceEventMapper;
import com.onecard.device.mapper.DeviceMessageSequenceMapper;
import com.onecard.device.mapper.DeviceNonceMapper;
import com.onecard.device.mapper.DeviceOutboxMapper;
import com.onecard.device.mapper.DeviceRegistryMapper;
import com.onecard.device.security.DeviceMessageVerificationService;
import com.onecard.device.security.VerifiedDeviceMessage;
import com.onecard.device.vo.DeviceEventReceiptStatus;
import com.onecard.device.vo.DeviceEventReceiptVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Service
public class DeviceEventService {

    private final DeviceEventMapper eventMapper;
    private final DeviceRegistryMapper registryMapper;
    private final DeviceCertificateMapper certificateMapper;
    private final DeviceMessageSequenceMapper sequenceMapper;
    private final DeviceNonceMapper nonceMapper;
    private final DeviceOutboxMapper outboxMapper;
    private final DevicePayloadCodec payloadCodec;
    private final DeviceMessageVerificationService messageVerifier;
    private final Clock clock;

    public DeviceEventService(DeviceEventMapper eventMapper, DeviceRegistryMapper registryMapper,
            DeviceCertificateMapper certificateMapper, DeviceMessageSequenceMapper sequenceMapper,
            DeviceNonceMapper nonceMapper, DeviceOutboxMapper outboxMapper,
            DevicePayloadCodec payloadCodec, DeviceMessageVerificationService messageVerifier,
            Clock clock) {
        this.eventMapper = eventMapper;
        this.registryMapper = registryMapper;
        this.certificateMapper = certificateMapper;
        this.sequenceMapper = sequenceMapper;
        this.nonceMapper = nonceMapper;
        this.outboxMapper = outboxMapper;
        this.payloadCodec = payloadCodec;
        this.messageVerifier = messageVerifier;
        this.clock = clock;
    }

    @Transactional
    public DeviceEventReceiptVO submit(String tenantId, String terminalId, SubmitDeviceEventDTO event,
            byte[] rawBody, String nonce, String compactJws, X509Certificate certificate) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        DeviceRecord device = registryMapper.findForUpdate(tenantId, terminalId);
        if (device == null || device.status() != DeviceStatus.ACTIVE) {
            throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device authentication failed");
        }
        String fingerprint = certificateFingerprint(certificate);
        if (!certificateMapper.matchesForProtocol(tenantId, terminalId, fingerprint, now)) {
            throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device certificate is not active for this terminal");
        }
        VerifiedDeviceMessage verified = messageVerifier.verify("POST",
                "/api/device/v1/tenants/" + tenantId + "/devices/" + terminalId + "/events", tenantId, terminalId,
                rawBody, nonce, compactJws, certificate.getPublicKey() instanceof java.security.interfaces.ECPublicKey key
                        ? key : throwUnsupportedCertificate());
        if (!nonceMapper.record(tenantId, terminalId, nonce, now, now.plus(10, ChronoUnit.MINUTES))) {
            throw new BizException("DEVICE_REPLAY_DETECTED", "Device nonce was already used");
        }
        if (!verified.messageId().equals(event.messageId()) || verified.localSeqNo() != event.localSeqNo()) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Signed event identity differs from the request body");
        }
        String payloadDigest = payloadCodec.sha256(payloadCodec.canonicalJson(event.payload()));
        if (!payloadDigest.equals(event.payloadDigest())) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Event payload digest does not match its payload");
        }

        long nextExpected = sequenceMapper.lockNextExpected(tenantId, terminalId, now);
        StoredDeviceEvent existing = eventMapper.findByMessage(tenantId, terminalId, event.messageId());
        if (existing != null) {
            if (sameEvent(existing, event)) return receipt(existing, DeviceEventReceiptStatus.DUPLICATE,
                    nextExpected);
            throw new BizException("DEVICE_EVENT_CONFLICT", "Message identity was reused with different content");
        }
        if (eventMapper.findBySequence(tenantId, terminalId, event.localSeqNo()) != null) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Local sequence was already used by another message");
        }

        StoredDeviceEvent stored = new StoredDeviceEvent(tenantId, terminalId, event.messageId(), event.localSeqNo(),
                event.schemaVersion(), event.payloadDigest(), event.eventType(), event.issuedAt(), event.occurredAt(),
                new String(rawBody, StandardCharsets.UTF_8), now);
        try {
            eventMapper.insert(stored);
        } catch (org.springframework.dao.DuplicateKeyException duplicate) {
            StoredDeviceEvent raced = eventMapper.findByMessage(tenantId, terminalId, event.messageId());
            if (raced != null && sameEvent(raced, event)) {
                return receipt(raced, DeviceEventReceiptStatus.DUPLICATE,
                        sequenceMapper.lockNextExpected(tenantId, terminalId, now));
            }
            throw new BizException("DEVICE_EVENT_CONFLICT", "Device event identity conflicts with stored data");
        }
        try {
            sequenceMapper.reserve(tenantId, terminalId, event.localSeqNo(), event.messageId().toString(), now);
        } catch (org.springframework.dao.DuplicateKeyException duplicate) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Device message sequence or identity is already used");
        }
        outboxMapper.insert(new com.onecard.device.entity.DeviceOutboxEvent(UUID.randomUUID(), tenantId, terminalId,
                event.messageId(), event.localSeqNo(), event.eventType(), event.schemaVersion(),
                new String(rawBody, StandardCharsets.UTF_8), event.occurredAt().truncatedTo(ChronoUnit.MICROS)), now);
        nextExpected = sequenceMapper.advanceNextExpected(tenantId, terminalId, event.localSeqNo(), now);
        return receipt(stored, DeviceEventReceiptStatus.ACCEPTED, nextExpected);
    }

    private boolean sameEvent(StoredDeviceEvent stored, SubmitDeviceEventDTO event) {
        return stored.localSeqNo() == event.localSeqNo()
                && stored.schemaVersion() == event.schemaVersion()
                && stored.payloadDigest().equals(event.payloadDigest())
                && stored.eventType() == event.eventType()
                && stored.issuedAt().equals(event.issuedAt().truncatedTo(ChronoUnit.MICROS))
                && stored.occurredAt().equals(event.occurredAt().truncatedTo(ChronoUnit.MICROS));
    }

    private static DeviceEventReceiptVO receipt(StoredDeviceEvent event, DeviceEventReceiptStatus status,
            long nextExpected) {
        return new DeviceEventReceiptVO(event.messageId(), event.localSeqNo(), status, nextExpected,
                event.receivedAt());
    }

    private static String certificateFingerprint(X509Certificate certificate) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(certificate.getEncoded()));
        } catch (Exception exception) {
            throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device certificate cannot be fingerprinted");
        }
    }

    private static java.security.interfaces.ECPublicKey throwUnsupportedCertificate() {
        throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device certificate must use an EC public key");
    }
}
