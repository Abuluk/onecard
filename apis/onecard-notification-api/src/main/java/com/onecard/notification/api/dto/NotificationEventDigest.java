package com.onecard.notification.api.dto;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;

public final class NotificationEventDigest {
    private NotificationEventDigest() {
    }

    public static String calculate(NotificationEventDTO event, JsonMapper json) {
        ObjectNode canonical = json.createObjectNode();
        canonical.put("eventId", event.eventId());
        canonical.put("schemaVersion", event.schemaVersion());
        canonical.put("eventType", event.eventType().name());
        canonical.put("tenantId", event.tenantId());
        canonical.put("aggregateType", event.aggregateType());
        canonical.put("aggregateId", event.aggregateId());
        canonical.put("aggregateVersion", event.aggregateVersion());
        canonical.put("occurredAt", event.occurredAt().toString());
        putNullable(canonical, "traceId", event.traceId());
        canonical.put("recipientRef", event.recipientRef());
        canonical.put("templateCode", event.templateCode());
        ArrayNode channels = json.createArrayNode();
        event.channels().forEach(channel -> channels.add(channel.name()));
        canonical.set("channels", channels);
        canonical.set("payload", canonicalize(event.payload(), json));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(json.writeValueAsString(canonical).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static JsonNode canonicalize(JsonNode value, JsonMapper json) {
        if (value == null || value.isNull() || value.isValueNode()) return value;
        if (value.isArray()) {
            ArrayNode array = json.createArrayNode();
            value.forEach(element -> array.add(canonicalize(element, json)));
            return array;
        }
        ObjectNode object = json.createObjectNode();
        TreeMap<String, JsonNode> fields = new TreeMap<>();
        for (Map.Entry<String, JsonNode> field : value.properties()) fields.put(field.getKey(), field.getValue());
        fields.forEach((name, child) -> object.set(name, canonicalize(child, json)));
        return object;
    }

    private static void putNullable(ObjectNode target, String field, String value) {
        if (value == null) target.putNull(field);
        else target.put(field, value);
    }
}
