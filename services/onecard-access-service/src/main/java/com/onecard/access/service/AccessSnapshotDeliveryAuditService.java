package com.onecard.access.service;

import com.onecard.access.entity.AccessSnapshotDeliveryAuditEvent;
import com.onecard.access.mapper.AccessSnapshotDeliveryAuditMapper;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.TreeMap;

@Service
public class AccessSnapshotDeliveryAuditService {

    private static final String HASH_DOMAIN = "access-snapshot-delivery-audit-v1\n";

    private final AccessSnapshotDeliveryAuditMapper mapper;
    private final JsonMapper jsonMapper;

    public AccessSnapshotDeliveryAuditService(AccessSnapshotDeliveryAuditMapper mapper, JsonMapper jsonMapper) {
        this.mapper = mapper;
        this.jsonMapper = jsonMapper;
    }

    public AccessSnapshotDeliveryAuditEvent append(String tenantId, String doorId, UUID deliveryId,
            String eventSource, String actorRef, String eventType, Instant occurredAt, Map<String, ?> details) {
        requireText(tenantId, "tenantId");
        requireText(doorId, "doorId");
        requireText(eventSource, "eventSource");
        requireText(actorRef, "actorRef");
        requireText(eventType, "eventType");
        Objects.requireNonNull(deliveryId);
        Instant timestamp = occurredAt.truncatedTo(ChronoUnit.MICROS);
        String payloadJson = serialize(new TreeMap<>(details));
        String payloadHash = hash(payloadJson);
        AccessSnapshotDeliveryAuditMapper.AuditHead head = mapper.lockHead(tenantId, doorId, timestamp);
        long sequence = Math.addExact(head.sequence(), 1);
        UUID eventId = UUID.randomUUID();
        String previousHash = head.hash();
        String eventHash = hash(HASH_DOMAIN + tenantId + "\n" + doorId + "\n" + sequence + "\n" + eventId
                + "\n" + deliveryId + "\n" + eventSource + "\n" + actorRef + "\n" + eventType + "\n"
                + timestamp + "\n" + payloadHash + "\n" + Objects.toString(previousHash, ""));
        AccessSnapshotDeliveryAuditEvent event = new AccessSnapshotDeliveryAuditEvent(eventId, tenantId, doorId,
                deliveryId, sequence, eventSource, actorRef, eventType, timestamp, payloadJson, payloadHash,
                previousHash, eventHash);
        mapper.append(event, timestamp);
        return event;
    }

    private String serialize(Object value) {
        try {
            return jsonMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("Snapshot delivery audit payload could not be serialized", exception);
        }
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Snapshot delivery audit hash algorithm is unavailable", exception);
        }
    }

    static String eventHash(AccessSnapshotDeliveryAuditEvent event) {
        return hash(HASH_DOMAIN + event.tenantId() + "\n" + event.doorId() + "\n" + event.sequence() + "\n"
                + event.eventId() + "\n" + event.deliveryId() + "\n" + event.eventSource() + "\n"
                + event.actorRef() + "\n" + event.eventType() + "\n" + event.occurredAt() + "\n"
                + event.payloadHash() + "\n" + Objects.toString(event.previousHash(), ""));
    }

    static String payloadHash(String payloadJson) {
        return hash(payloadJson);
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank() || value.length() > 128) {
            throw new IllegalArgumentException(field + " is required and must be at most 128 characters");
        }
    }
}
