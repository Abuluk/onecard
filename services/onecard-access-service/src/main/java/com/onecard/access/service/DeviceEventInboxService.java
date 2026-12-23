package com.onecard.access.service;

import com.onecard.access.api.AccessDeviceEventRequestSignature;
import com.onecard.access.mapper.DeviceEventInboxMapper;
import com.onecard.access.mapper.AccessSecurityAuditEventMapper;
import com.onecard.common.exception.BizException;
import com.onecard.device.api.dto.DoorAccessAuditEventDTO;
import com.onecard.device.api.dto.DeviceEventDTO;
import com.onecard.device.api.dto.DeviceEventType;
import jakarta.validation.Validator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

@Service
public class DeviceEventInboxService {

    private static final int MAX_BODY_BYTES = 256 * 1024;
    private static final String AUDIT_HASH_DOMAIN = "onecard-access-audit-event-v1\n";
    private static final Set<String> ACCESS_AUDIT_FIELDS = Set.of("eventSchemaVersion", "eventId", "eventType",
            "outcome", "doorId", "scopeRef", "actorRef", "subjectRef", "snapshotVersion", "reasonCode",
            "credentialRef", "usedAt");

    private final DeviceEventInboxMapper inboxMapper;
    private final AccessSecurityAuditEventService auditService;
    private final JsonMapper jsonMapper;
    private final Validator validator;
    private final Clock clock;

    public DeviceEventInboxService(DeviceEventInboxMapper inboxMapper, AccessSecurityAuditEventService auditService,
            JsonMapper jsonMapper, Validator validator, Clock clock) {
        this.inboxMapper = inboxMapper;
        this.auditService = auditService;
        this.jsonMapper = jsonMapper;
        this.validator = validator;
        this.clock = clock;
    }

    @Transactional
    public Receipt accept(byte[] body, DeviceEventType expectedType) {
        if (body == null || body.length == 0 || body.length > MAX_BODY_BYTES) {
            throw invalidEvent("Device event body is empty or exceeds 256 KiB");
        }

        JsonNode envelope;
        DeviceEventDTO event;
        try {
            envelope = jsonMapper.readTree(body);
            event = jsonMapper.treeToValue(envelope, DeviceEventDTO.class);
        } catch (Exception exception) {
            throw invalidEvent("Device event envelope is invalid");
        }
        return accept(event, envelope, expectedType);
    }

    @Transactional
    public Receipt accept(DeviceEventDTO event, DeviceEventType expectedType) {
        if (event == null) throw invalidEvent("Device event envelope is invalid");
        JsonNode envelope = jsonMapper.valueToTree(event);
        if (canonicalJson(envelope).getBytes(StandardCharsets.UTF_8).length > MAX_BODY_BYTES) {
            throw invalidEvent("Device event body is empty or exceeds 256 KiB");
        }
        return accept(event, envelope, expectedType);
    }

    @Transactional
    public Receipt acceptForTenant(String tenantId, DeviceEventDTO event, DeviceEventType expectedType,
            String signedBodyDigest) {
        if (event == null || !tenantId.equals(event.tenantId())
                || !AccessDeviceEventRequestSignature.bodyDigest(event).equals(signedBodyDigest)) {
            throw invalidEvent("Device event signature does not match the request path or body");
        }
        return accept(event, expectedType);
    }

    private Receipt accept(DeviceEventDTO event, JsonNode envelope, DeviceEventType expectedType) {
        if (!validator.validate(event).isEmpty()) {
            throw invalidEvent("Device event envelope failed validation");
        }
        if (event.schemaVersion() != 1 || event.eventType() != expectedType
                || !isSupportedConsumerType(expectedType)) {
            throw invalidEvent("Device event type or schema does not match its consumer");
        }
        if (!event.payload().isObject()) {
            throw invalidEvent("Device event payload must be a JSON object");
        }
        DoorAccessAuditEventDTO accessAuditEvent = readAccessAuditEvent(event);

        String payloadJson = canonicalJson(event.payload());
        String payloadDigest = sha256(payloadJson);
        if (!MessageDigest.isEqual(payloadDigest.getBytes(StandardCharsets.US_ASCII),
                event.payloadDigest().getBytes(StandardCharsets.US_ASCII))) {
            throw invalidEvent("Device event payload digest is invalid");
        }
        String eventDigest = sha256(canonicalJson(envelope));
        Instant receivedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        DeviceEventInboxMapper.Acceptance inboxAcceptance = inboxMapper.accept(event, eventDigest, payloadJson,
                receivedAt);
        if (inboxAcceptance == DeviceEventInboxMapper.Acceptance.CONFLICT) {
            throw new BizException("DEVICE_EVENT_CONFLICT", "Device event identity conflicts with stored data");
        }
        boolean duplicate = inboxAcceptance == DeviceEventInboxMapper.Acceptance.DUPLICATE;
        if (accessAuditEvent != null) {
            var auditAcceptance = auditService.appendDeviceEvent(event.tenantId(), event.terminalId(),
                    accessAuditEvent, event.occurredAt(), payloadDigest,
                    auditEventDigest(event, accessAuditEvent, payloadDigest), receivedAt);
            if (auditAcceptance == AccessSecurityAuditEventMapper.Acceptance.CONFLICT) {
                throw new BizException("DEVICE_EVENT_CONFLICT", "Door audit event identity conflicts with stored data");
            }
            duplicate |= auditAcceptance == AccessSecurityAuditEventMapper.Acceptance.DUPLICATE;
        }
        return duplicate ? Receipt.DUPLICATE : Receipt.ACCEPTED;
    }

    private static String auditEventDigest(DeviceEventDTO envelope, DoorAccessAuditEventDTO event,
            String payloadDigest) {
        String canonicalIdentity = AUDIT_HASH_DOMAIN + envelope.tenantId() + "\n" + envelope.terminalId() + "\n"
                + event.eventId() + "\n" + envelope.occurredAt().truncatedTo(ChronoUnit.MICROS) + "\n"
                + payloadDigest;
        return sha256(canonicalIdentity);
    }

    private DoorAccessAuditEventDTO readAccessAuditEvent(DeviceEventDTO event) {
        if (event.eventType() != DeviceEventType.ACCESS || !event.payload().has("eventSchemaVersion")) {
            return null;
        }
        for (Map.Entry<String, JsonNode> field : event.payload().properties()) {
            if (!ACCESS_AUDIT_FIELDS.contains(field.getKey())) {
                throw invalidEvent("Door audit payload contains an unsupported field");
            }
        }
        try {
            DoorAccessAuditEventDTO auditEvent = jsonMapper.treeToValue(event.payload(), DoorAccessAuditEventDTO.class);
            if (!validator.validate(auditEvent).isEmpty()) {
                throw invalidEvent("Door audit payload failed validation");
            }
            return auditEvent;
        } catch (BizException exception) {
            throw exception;
        } catch (Exception exception) {
            throw invalidEvent("Door audit payload is invalid");
        }
    }

    private String canonicalJson(JsonNode value) {
        try {
            return jsonMapper.writeValueAsString(canonicalize(value));
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to canonicalize device event JSON", exception);
        }
    }

    private JsonNode canonicalize(JsonNode value) {
        if (value.isObject()) {
            ObjectNode sorted = jsonMapper.createObjectNode();
            TreeSet<String> fieldNames = new TreeSet<>();
            for (Map.Entry<String, JsonNode> field : value.properties()) fieldNames.add(field.getKey());
            for (String fieldName : fieldNames) sorted.set(fieldName, canonicalize(value.get(fieldName)));
            return sorted;
        }
        if (value.isArray()) {
            ArrayNode items = jsonMapper.createArrayNode();
            value.forEach(item -> items.add(canonicalize(item)));
            return items;
        }
        return value;
    }

    private static boolean isSupportedConsumerType(DeviceEventType eventType) {
        return eventType == DeviceEventType.ACCESS || eventType == DeviceEventType.VERIFICATION;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static BizException invalidEvent(String message) {
        return new BizException("DEVICE_EVENT_CONFLICT", message);
    }

    public enum Receipt {
        ACCEPTED,
        DUPLICATE
    }
}
