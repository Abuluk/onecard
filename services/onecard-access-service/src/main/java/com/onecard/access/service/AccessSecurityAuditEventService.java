package com.onecard.access.service;

import com.onecard.access.dto.AccessAuditEventQuery;
import com.onecard.access.entity.AccessAuditEventType;
import com.onecard.access.entity.AccessSecurityAuditEvent;
import com.onecard.access.mapper.AccessSecurityAuditEventMapper;
import com.onecard.access.vo.AccessSecurityAuditEventVO;
import com.onecard.access.vo.AccessSecurityAuditPageVO;
import com.onecard.device.api.dto.DoorAccessAuditEventDTO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class AccessSecurityAuditEventService {

    private final AccessSecurityAuditEventMapper mapper;

    public AccessSecurityAuditEventService(AccessSecurityAuditEventMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional
    public AccessSecurityAuditEventMapper.Acceptance appendDeviceEvent(String tenantId, String sourceId,
            DoorAccessAuditEventDTO event, Instant occurredAt, String payloadHash, String eventHash,
            Instant receivedAt) {
        AccessSecurityAuditEvent auditEvent = new AccessSecurityAuditEvent(tenantId, event.eventId().toString(),
                sourceId, event.actorRef() == null || event.actorRef().isBlank() ? sourceId : event.actorRef(),
                AccessAuditEventType.valueOf(event.eventType().name()), event.outcome().name(), event.doorId(),
                event.scopeRef(), event.subjectRef(), event.snapshotVersion(), event.reasonCode(), event.credentialRef(),
                event.usedAt() == null ? null : event.usedAt().truncatedTo(ChronoUnit.MICROS),
                occurredAt.truncatedTo(ChronoUnit.MICROS), receivedAt.truncatedTo(ChronoUnit.MICROS), payloadHash,
                eventHash);
        return mapper.append(auditEvent);
    }

    @Transactional
    public void appendPermissionRevocation(String tenantId, String sourceSystem, String subjectRef,
            String permissionRef, String scopeRef, long sourceRevision, Instant occurredAt) {
        String identity = "permission-revocation-v1\n" + tenantId + "\n" + sourceSystem + "\n" + subjectRef
                + "\n" + permissionRef + "\n" + sourceRevision;
        String eventId = UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8)).toString();
        String payloadHash = sha256(identity);
        String eventHash = sha256("access-revocation-audit-v1\n" + eventId + "\n" + scopeRef + "\n"
                + occurredAt.truncatedTo(ChronoUnit.MICROS) + "\n" + payloadHash);
        AccessSecurityAuditEvent event = new AccessSecurityAuditEvent(tenantId, eventId, sourceSystem, sourceSystem,
                AccessAuditEventType.REVOCATION, "APPLIED", null, scopeRef, subjectRef, null, "SOURCE_REVOCATION",
                null, null,
                occurredAt.truncatedTo(ChronoUnit.MICROS), occurredAt.truncatedTo(ChronoUnit.MICROS), payloadHash,
                eventHash);
        AccessSecurityAuditEventMapper.Acceptance acceptance = mapper.append(event);
        if (acceptance == AccessSecurityAuditEventMapper.Acceptance.CONFLICT) {
            throw new IllegalStateException("Permission revocation audit identity conflicts with stored data");
        }
    }

    @Transactional
    public void appendCredentialRevocation(String tenantId, String sourceSystem, String subjectRef,
            String scopeRef, String credentialRef, long sourceRevision, Instant occurredAt) {
        String identity = "credential-revocation-v1\n" + tenantId + "\n" + sourceSystem + "\n" + subjectRef
                + "\n" + scopeRef + "\n" + credentialRef + "\n" + sourceRevision;
        String eventId = UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8)).toString();
        String payloadHash = sha256(identity);
        Instant eventAt = occurredAt.truncatedTo(ChronoUnit.MICROS);
        String eventHash = sha256("access-credential-revocation-audit-v1\n" + eventId + "\n" + scopeRef + "\n"
                + eventAt + "\n" + payloadHash);
        AccessSecurityAuditEvent event = new AccessSecurityAuditEvent(tenantId, eventId, sourceSystem, sourceSystem,
                AccessAuditEventType.REVOCATION, "APPLIED", null, scopeRef, subjectRef, null,
                "HR_CREDENTIAL_REVOKED", credentialRef, null, eventAt, eventAt, payloadHash, eventHash);
        AccessSecurityAuditEventMapper.Acceptance acceptance = mapper.append(event);
        if (acceptance == AccessSecurityAuditEventMapper.Acceptance.CONFLICT) {
            throw new IllegalStateException("Credential revocation audit identity conflicts with stored data");
        }
    }

    @Transactional
    public void appendSigningKeyRotationEvent(String tenantId, UUID rotationId, String deviceId, String keyId,
            String action, String outcome, String actorId, Instant occurredAt) {
        Instant eventAt = occurredAt.truncatedTo(ChronoUnit.MICROS);
        String identity = "access-signing-key-rotation-v1\n" + tenantId + "\n" + rotationId + "\n"
                + (deviceId == null ? "" : deviceId) + "\n" + keyId + "\n" + action + "\n" + outcome;
        String eventId = UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8)).toString();
        String payloadHash = sha256(identity);
        String eventHash = sha256("access-signing-key-rotation-audit-v1\n" + eventId + "\n" + rotationId + "\n"
                + eventAt + "\n" + payloadHash);
        AccessSecurityAuditEvent event = new AccessSecurityAuditEvent(tenantId, eventId,
                "ACCESS_SIGNING_KEY_ROTATION", actorId, AccessAuditEventType.KEY_ROTATION, outcome, null,
                rotationId.toString(), keyId, null, action, null, null, eventAt, eventAt, payloadHash, eventHash);
        AccessSecurityAuditEventMapper.Acceptance acceptance = mapper.append(event);
        if (acceptance == AccessSecurityAuditEventMapper.Acceptance.CONFLICT) {
            throw new IllegalStateException("Signing key rotation audit identity conflicts with stored data");
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    @Transactional(readOnly = true)
    public AccessSecurityAuditPageVO search(String tenantId, AccessAuditEventQuery query) {
        if (tenantId == null || tenantId.isBlank() || query == null || query.eventType() == null
                || query.occurredFrom() == null || query.occurredTo() == null
                || !query.occurredTo().isAfter(query.occurredFrom()) || query.page() < 0
                || query.size() < 1 || query.size() > 100) {
            throw new IllegalArgumentException("A bounded event type, time range, and page size are required");
        }
        int offset;
        try {
            offset = Math.multiplyExact(query.page(), query.size());
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException("Audit page offset is too large", exception);
        }
        long total = mapper.count(tenantId, query);
        var events = mapper.search(tenantId, query, offset).stream().map(AccessSecurityAuditEventVO::from).toList();
        return new AccessSecurityAuditPageVO(total, query.page(), query.size(), events);
    }
}
