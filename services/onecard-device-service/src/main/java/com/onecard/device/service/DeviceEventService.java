package com.onecard.device.service;

import com.onecard.common.exception.BizException;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.api.dto.DeviceEventType;
import com.onecard.device.api.dto.DeviceEventDTO;
import com.onecard.device.dto.SubmitDeviceEventDTO;
import com.onecard.device.entity.DeviceRecord;
import com.onecard.device.entity.StoredDeviceEvent;
import com.onecard.device.mapper.DeviceCertificateMapper;
import com.onecard.device.mapper.DeviceEventMapper;
import com.onecard.device.mapper.DeviceMessageSequenceMapper;
import com.onecard.device.mapper.DeviceNonceMapper;
import com.onecard.device.mapper.DeviceOutboxMapper;
import com.onecard.device.mapper.DeviceRegistryMapper;
import com.onecard.device.mapper.DeviceOnlineDebitIntentMapper;
import com.onecard.device.security.DeviceMessageVerificationService;
import com.onecard.device.security.VerifiedDeviceMessage;
import com.onecard.device.vo.DeviceEventReceiptStatus;
import com.onecard.device.vo.DeviceEventReceiptVO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

@Service
public class DeviceEventService {

    private final DeviceEventMapper eventMapper;
    private final DeviceRegistryMapper registryMapper;
    private final DeviceCertificateMapper certificateMapper;
    private final DeviceMessageSequenceMapper sequenceMapper;
    private final DeviceNonceMapper nonceMapper;
    private final DeviceOutboxMapper outboxMapper;
    private final DeviceOnlineDebitIntentMapper onlineIntentMapper;
    private final DevicePayloadCodec payloadCodec;
    private final DeviceMessageVerificationService messageVerifier;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public DeviceEventService(DeviceEventMapper eventMapper, DeviceRegistryMapper registryMapper,
            DeviceCertificateMapper certificateMapper, DeviceMessageSequenceMapper sequenceMapper,
            DeviceNonceMapper nonceMapper, DeviceOutboxMapper outboxMapper,
            DeviceOnlineDebitIntentMapper onlineIntentMapper,
            DevicePayloadCodec payloadCodec, DeviceMessageVerificationService messageVerifier,
            JsonMapper jsonMapper, Clock clock) {
        this.eventMapper = eventMapper;
        this.registryMapper = registryMapper;
        this.certificateMapper = certificateMapper;
        this.sequenceMapper = sequenceMapper;
        this.nonceMapper = nonceMapper;
        this.outboxMapper = outboxMapper;
        this.onlineIntentMapper = onlineIntentMapper;
        this.payloadCodec = payloadCodec;
        this.messageVerifier = messageVerifier;
        this.jsonMapper = jsonMapper;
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
        String payloadDigest = event.eventType() == DeviceEventType.CONSUMPTION
                ? payloadCodec.consumptionDigest(event.payload())
                : payloadCodec.sha256(payloadCodec.canonicalJson(event.payload()));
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
        DeviceOnlineDebitIntentMapper.Intent onlineIntent = onlineIntentMapper.find(tenantId, terminalId,
                event.messageId().toString());
        OfflineAuthorization authorization = event.eventType() == DeviceEventType.CONSUMPTION
                && "OFFLINE".equals(event.payload().path("mode").asText("ONLINE"))
                ? offlineAuthorization(event.payload()) : null;
        if (onlineIntent != null) {
            String conflict = null;
            if (onlineIntent.localSeqNo() != event.localSeqNo()) conflict = "sequence";
            else if (!onlineIntent.payloadDigest().equals(event.payloadDigest())) conflict = "digest";
            else if (!onlineIntent.operationId().equals(tenantId + ":" + terminalId + ":" + event.messageId())) {
                conflict = "operation";
            } else if (authorization == null) {
                conflict = "authorization";
            } else if (onlineIntent.reservationId() == null) {
                throw new BizException("OFFLINE_RESERVATION_UNAVAILABLE",
                        "This online debit has no reservation for offline failover");
            } else if (!Objects.equals(onlineIntent.reservationId(), authorization.reservationId())) {
                conflict = "reservation id";
            } else if (!Objects.equals(onlineIntent.tokenVersion(), authorization.tokenVersion())) {
                conflict = "reservation";
            }
            if (conflict != null) {
                throw new BizException("DEVICE_EVENT_CONFLICT",
                        "Offline retry conflicts with its online debit " + conflict);
            }
        }
        if (eventMapper.findBySequence(tenantId, terminalId, event.localSeqNo()) != null) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Local sequence was already used by another message");
        }
        String reservedMessageId = sequenceMapper.messageIdForSequence(tenantId, terminalId, event.localSeqNo());
        Long reservedSequence = sequenceMapper.sequenceForMessage(tenantId, terminalId, event.messageId().toString());
        boolean onlineSequence = onlineIntent != null && event.messageId().toString().equals(reservedMessageId)
                && reservedSequence != null && reservedSequence == event.localSeqNo();
        if ((reservedMessageId != null || reservedSequence != null) && !onlineSequence) {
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
        if (!onlineSequence) {
            try {
                sequenceMapper.reserve(tenantId, terminalId, event.localSeqNo(), event.messageId().toString(), now);
            } catch (org.springframework.dao.DuplicateKeyException duplicate) {
                throw new BizException("DEVICE_EVENT_CONFLICT", "Device message sequence or identity is already used");
            }
        }
        outboxMapper.insert(new com.onecard.device.entity.DeviceOutboxEvent(UUID.randomUUID(), tenantId, terminalId,
                event.messageId(), event.localSeqNo(), event.eventType(), event.schemaVersion(),
                messageBody(tenantId, terminalId, event), event.occurredAt().truncatedTo(ChronoUnit.MICROS)), now);
        nextExpected = sequenceMapper.advanceNextExpected(tenantId, terminalId, event.localSeqNo(), now);
        return receipt(stored, DeviceEventReceiptStatus.ACCEPTED, nextExpected);
    }

    @Transactional
    public void authorizeOnlineDebit(String tenantId, String terminalId, SubmitDeviceEventDTO event,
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
        String path = "/api/device/v1/tenants/" + tenantId + "/devices/" + terminalId + "/debits";
        VerifiedDeviceMessage verified = messageVerifier.verify("POST", path, tenantId, terminalId, rawBody,
                nonce, compactJws, certificate.getPublicKey() instanceof java.security.interfaces.ECPublicKey key
                        ? key : throwUnsupportedCertificate());
        if (!nonceMapper.record(tenantId, terminalId, nonce, now, now.plus(10, ChronoUnit.MINUTES))) {
            throw new BizException("DEVICE_REPLAY_DETECTED", "Device nonce was already used");
        }
        if (!verified.messageId().equals(event.messageId()) || verified.localSeqNo() != event.localSeqNo()
                || event.schemaVersion() != 1 || event.eventType() != DeviceEventType.CONSUMPTION) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Signed debit identity is invalid");
        }
        String mode = event.payload().path("mode").asText("ONLINE");
        if (!"ONLINE".equals(mode)) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Online debit request must use ONLINE mode");
        }
        OfflineAuthorization authorization = optionalOfflineAuthorization(event.payload());
        String payloadDigest = payloadCodec.consumptionDigest(event.payload());
        if (!payloadDigest.equals(event.payloadDigest())) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Debit intent digest does not match its payload");
        }
        String operationId = tenantId + ":" + terminalId + ":" + event.messageId();
        if (operationId.length() > 128) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Derived device operation identity is too long");
        }

        sequenceMapper.lockNextExpected(tenantId, terminalId, now);
        StoredDeviceEvent storedEvent = eventMapper.findByMessage(tenantId, terminalId, event.messageId());
        if (storedEvent != null) {
            if (!sameEvent(storedEvent, event)) {
                throw new BizException("DEVICE_EVENT_CONFLICT", "Debit identity conflicts with a stored device event");
            }
            return;
        }
        DeviceOnlineDebitIntentMapper.Intent intent = onlineIntentMapper.find(tenantId, terminalId,
                event.messageId().toString());
        if (intent != null) {
            if (intent.localSeqNo() != event.localSeqNo() || !intent.payloadDigest().equals(event.payloadDigest())
                    || !intent.operationId().equals(operationId)) {
                throw new BizException("DEVICE_EVENT_CONFLICT", "Online debit identity was reused with different content");
            }
            return;
        }
        String reservedMessageId = sequenceMapper.messageIdForSequence(tenantId, terminalId, event.localSeqNo());
        Long reservedSequence = sequenceMapper.sequenceForMessage(tenantId, terminalId, event.messageId().toString());
        if (reservedMessageId != null || reservedSequence != null) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Local sequence was already used by another message");
        }
        try {
            sequenceMapper.reserve(tenantId, terminalId, event.localSeqNo(), event.messageId().toString(), now);
            onlineIntentMapper.reserve(tenantId, terminalId, event.messageId().toString(), event.localSeqNo(),
                    event.payloadDigest(), operationId,
                    authorization == null ? null : authorization.reservationId(),
                    authorization == null ? null : authorization.tokenVersion(), now);
        } catch (org.springframework.dao.DuplicateKeyException duplicate) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Device debit identity or sequence is already used");
        }
        sequenceMapper.advanceNextExpected(tenantId, terminalId, event.localSeqNo(), now);
    }

    @Transactional
    public void verifyDebitStatusIdentity(String tenantId, String terminalId, UUID messageId, long localSeqNo,
            byte[] rawBody, String nonce, String compactJws, X509Certificate certificate, String requestPath) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        DeviceRecord device = registryMapper.findForUpdate(tenantId, terminalId);
        if (device == null || device.status() != DeviceStatus.ACTIVE) {
            throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device authentication failed");
        }
        String fingerprint = certificateFingerprint(certificate);
        if (!certificateMapper.matchesForProtocol(tenantId, terminalId, fingerprint, now)) {
            throw new BizException("DEVICE_AUTHENTICATION_FAILED", "Device certificate is not active for this terminal");
        }
        VerifiedDeviceMessage verified = messageVerifier.verify("GET", requestPath, tenantId, terminalId, rawBody,
                nonce, compactJws, certificate.getPublicKey() instanceof java.security.interfaces.ECPublicKey key
                        ? key : throwUnsupportedCertificate());
        if (!nonceMapper.record(tenantId, terminalId, nonce, now, now.plus(10, ChronoUnit.MINUTES))) {
            throw new BizException("DEVICE_REPLAY_DETECTED", "Device nonce was already used");
        }
        if (!verified.messageId().equals(messageId) || verified.localSeqNo() != localSeqNo) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Signed debit identity differs from the request");
        }
        Long reservedSequence = sequenceMapper.sequenceForMessage(tenantId, terminalId, messageId.toString());
        if (reservedSequence == null) throw new BizException("NOT_FOUND", "Device debit identity was not found");
        if (reservedSequence != localSeqNo) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Device debit sequence differs from the stored identity");
        }
        DeviceOnlineDebitIntentMapper.Intent onlineIntent = onlineIntentMapper.find(tenantId, terminalId,
                messageId.toString());
        StoredDeviceEvent event = eventMapper.findByMessage(tenantId, terminalId, messageId);
        if (onlineIntent == null && (event == null || event.eventType() != DeviceEventType.CONSUMPTION)) {
            throw new BizException("NOT_FOUND", "Device debit identity was not found");
        }
    }

    public boolean hasOfflineConsumptionEvent(String tenantId, String terminalId, UUID messageId) {
        StoredDeviceEvent event = eventMapper.findByMessage(tenantId, terminalId, messageId);
        if (event == null || event.eventType() != DeviceEventType.CONSUMPTION) return false;
        try {
            return "OFFLINE".equals(jsonMapper.readTree(event.payloadJson()).path("payload").path("mode").asText());
        } catch (tools.jackson.core.JacksonException exception) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Stored offline event could not be read");
        }
    }

    private boolean sameEvent(StoredDeviceEvent stored, SubmitDeviceEventDTO event) {
        return stored.localSeqNo() == event.localSeqNo()
                && stored.schemaVersion() == event.schemaVersion()
                && stored.payloadDigest().equals(event.payloadDigest())
                && stored.eventType() == event.eventType()
                && stored.issuedAt().equals(event.issuedAt().truncatedTo(ChronoUnit.MICROS))
                && stored.occurredAt().equals(event.occurredAt().truncatedTo(ChronoUnit.MICROS));
    }

    private String messageBody(String tenantId, String terminalId, SubmitDeviceEventDTO event) {
        DeviceEventDTO message = new DeviceEventDTO(tenantId, terminalId, event.messageId(), event.schemaVersion(),
                event.localSeqNo(), event.payloadDigest(), event.issuedAt(), event.occurredAt(), event.eventType(),
                event.payload());
        return jsonMapper.writeValueAsString(message);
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

    private static OfflineAuthorization offlineAuthorization(JsonNode payload) {
        try {
            UUID reservationId = UUID.fromString(payload.path("reservationId").asText(null));
            JsonNode tokenVersion = payload.get("tokenVersion");
            if (tokenVersion == null || !tokenVersion.isNumber()) throw new IllegalArgumentException();
            String rawVersion = tokenVersion.asString();
            if (!rawVersion.matches("[1-9]\\d*")) throw new IllegalArgumentException();
            long version = Long.parseLong(rawVersion);
            return new OfflineAuthorization(reservationId, version);
        } catch (RuntimeException invalidAuthorization) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Server-issued offline authorization is invalid");
        }
    }

    private static OfflineAuthorization optionalOfflineAuthorization(JsonNode payload) {
        boolean hasReservation = payload.has("reservationId");
        boolean hasTokenVersion = payload.has("tokenVersion");
        if (!hasReservation && !hasTokenVersion) return null;
        if (hasReservation != hasTokenVersion) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Offline authorization fields must be provided together");
        }
        return offlineAuthorization(payload);
    }

    private record OfflineAuthorization(UUID reservationId, long tokenVersion) {
    }
}
