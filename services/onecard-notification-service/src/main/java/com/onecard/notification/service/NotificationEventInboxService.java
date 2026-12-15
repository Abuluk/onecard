package com.onecard.notification.service;

import com.onecard.notification.api.dto.NotificationEventDTO;
import com.onecard.notification.api.dto.NotificationEventDigest;
import com.onecard.notification.entity.NotificationAggregateCheckpoint;
import com.onecard.notification.entity.NotificationInboxRecord;
import com.onecard.notification.mapper.NotificationEventInboxMapper;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
public class NotificationEventInboxService {
    private final NotificationEventInboxMapper mapper;
    private final JsonMapper json;
    private final Clock clock;

    @Autowired
    public NotificationEventInboxService(NotificationEventInboxMapper mapper, JsonMapper json) {
        this(mapper, json, Clock.systemUTC());
    }

    NotificationEventInboxService(NotificationEventInboxMapper mapper, JsonMapper json, Clock clock) {
        this.mapper = mapper;
        this.json = json;
        this.clock = clock;
    }

    @Transactional
    public ProcessingResult accept(NotificationEventDTO event) {
        validateEnvelope(event);
        String calculatedDigest = NotificationEventDigest.calculate(event, json);
        String channels = event.channels().stream().map(Enum::name).reduce((left, right) -> left + "," + right)
                .orElseThrow(() -> new IllegalArgumentException("Notification channels are required"));
        NotificationInboxRecord existing = mapper.find(event.eventId());
        if (existing != null) return resolveExisting(existing, event, channels, calculatedDigest);
        validatePayload(event);
        if (!calculatedDigest.equals(event.payloadDigest())) {
            throw new IllegalArgumentException("Notification payload digest does not match the event");
        }
        Instant now = Instant.now(clock);
        NotificationAggregateCheckpoint checkpoint = mapper.lockAggregate(event.tenantId(), event.aggregateType(),
                event.aggregateId(), now);
        existing = mapper.find(event.eventId());
        if (existing != null) return resolveExisting(existing, event, channels, calculatedDigest);
        if (event.aggregateVersion() < checkpoint.latestVersion()) {
            mapper.insertEvent(event, channels, json.writeValueAsString(event.payload()), "SUPPRESSED", null, now);
            return ProcessingResult.SUPPRESSED;
        }
        if (event.aggregateVersion() == checkpoint.latestVersion()) {
            mapper.insertEvent(event, channels, json.writeValueAsString(event.payload()), "MANUAL_REVIEW",
                    "AGGREGATE_VERSION_CONFLICT", now);
            return ProcessingResult.MANUAL_REVIEW;
        }
        try {
            mapper.insertEvent(event, channels, json.writeValueAsString(event.payload()), "RECEIVED", null, now);
        } catch (DuplicateKeyException exception) {
            NotificationInboxRecord raced = mapper.find(event.eventId());
            if (raced == null) throw exception;
            return resolveExisting(raced, event, channels, calculatedDigest);
        }
        mapper.updateAggregateCheckpoint(event, now);
        mapper.supersedeOlderEvents(event, now);
        mapper.insertDeliveries(event, event.channels().stream().map(Enum::name).toList(), now);
        return ProcessingResult.ACCEPTED;
    }

    @Transactional
    public void recordRejectedMessage(String messageId, byte[] messageBody, String reasonCode) {
        requireText(messageId, "messageId", 128);
        requireText(reasonCode, "reasonCode", 64);
        byte[] body = messageBody == null ? new byte[0] : messageBody;
        mapper.recordRejection(messageId, digest(body), reasonCode, Instant.now(clock));
    }

    private static void validateEnvelope(NotificationEventDTO event) {
        if (event == null) throw new IllegalArgumentException("Notification event is required");
        requireText(event.eventId(), "eventId", 128);
        if (event.schemaVersion() != 1) throw new IllegalArgumentException("Unsupported notification event version");
        if (event.eventType() == null) throw new IllegalArgumentException("Notification event type is required");
        requireText(event.tenantId(), "tenantId", 64);
        requireText(event.aggregateType(), "aggregateType", 64);
        requireText(event.aggregateId(), "aggregateId", 128);
        if (event.aggregateVersion() < 1) throw new IllegalArgumentException("Notification aggregate version is invalid");
        if (event.occurredAt() == null) throw new IllegalArgumentException("Notification event time is required");
        if (event.traceId() != null && event.traceId().length() > 128) {
            throw new IllegalArgumentException("Notification trace ID is too long");
        }
        requireText(event.recipientRef(), "recipientRef", 128);
        requireText(event.templateCode(), "templateCode", 128);
        if (event.channels() == null || event.channels().isEmpty() || event.channels().size() > 3
                || event.channels().stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Notification channels are invalid");
        }
        if (event.payload() == null) throw new IllegalArgumentException("Notification payload is required");
        requireText(event.payloadDigest(), "payloadDigest", 64);
        if (!event.payloadDigest().matches("^[a-f0-9]{64}$")) {
            throw new IllegalArgumentException("Notification payload digest is invalid");
        }
        if (new LinkedHashSet<>(event.channels()).size() != event.channels().size()) {
            throw new IllegalArgumentException("Notification channels must be unique");
        }
    }

    private static void validatePayload(NotificationEventDTO event) {
        if (event.payload() == null || !event.payload().isObject()) {
            throw new IllegalArgumentException("Notification payload must be an object");
        }
        Set<String> allowed = switch (event.eventType()) {
            case CONSUMPTION_RECEIPT -> Set.of("status", "reasonCode", "amount", "currency", "occurredAt");
            case RISK_REVIEW_RESULT -> Set.of("status", "reasonCode", "resolvedAt");
            case PAYMENT_STATUS -> Set.of("paymentStatus", "accountStatus", "refundStatus", "amount", "currency", "occurredAt");
        };
        for (Map.Entry<String, JsonNode> field : event.payload().properties()) {
            if (!allowed.contains(field.getKey()) || !field.getValue().isValueNode()
                    || (field.getValue().isTextual() && field.getValue().asString().length() > 256)) {
                throw new IllegalArgumentException("Notification payload contains an unsupported field");
            }
        }
    }

    private static void requireText(String value, String field, int maxLength) {
        if (value == null || value.isBlank() || value.length() > maxLength) {
            throw new IllegalArgumentException("Notification " + field + " is invalid");
        }
    }

    private static String digest(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static boolean same(NotificationInboxRecord existing, NotificationEventDTO event, String channels) {
        return Objects.equals(existing.payloadDigest(), event.payloadDigest())
                && Objects.equals(existing.eventType(), event.eventType().name())
                && Objects.equals(existing.tenantId(), event.tenantId())
                && Objects.equals(existing.aggregateType(), event.aggregateType())
                && Objects.equals(existing.aggregateId(), event.aggregateId())
                && existing.aggregateVersion() == event.aggregateVersion()
                && Objects.equals(existing.templateCode(), event.templateCode())
                && Objects.equals(existing.channels(), channels);
    }

    private ProcessingResult resolveExisting(NotificationInboxRecord existing, NotificationEventDTO event,
            String channels, String calculatedDigest) {
        if (calculatedDigest.equals(event.payloadDigest()) && same(existing, event, channels)) {
            return ProcessingResult.DUPLICATE;
        }
        mapper.markConflict(event.eventId(), "EVENT_ID_CONTENT_CONFLICT", Instant.now(clock));
        return ProcessingResult.CONFLICT;
    }

    public enum ProcessingResult {
        ACCEPTED,
        DUPLICATE,
        CONFLICT,
        SUPPRESSED,
        MANUAL_REVIEW
    }
}
