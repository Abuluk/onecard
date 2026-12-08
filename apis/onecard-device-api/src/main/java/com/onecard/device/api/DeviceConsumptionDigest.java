package com.onecard.device.api;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

public final class DeviceConsumptionDigest {

    private static final Set<String> DELIVERY_FIELDS = Set.of("mode", "reservationId", "tokenVersion");

    private DeviceConsumptionDigest() {
    }

    public static String calculate(JsonNode payload, JsonMapper jsonMapper) {
        if (payload == null || !payload.isObject()) {
            throw new IllegalArgumentException("Consumption payload must be an object");
        }
        ObjectNode intent = jsonMapper.createObjectNode();
        TreeSet<String> fields = new TreeSet<>();
        for (Map.Entry<String, JsonNode> property : payload.properties()) {
            if (!DELIVERY_FIELDS.contains(property.getKey())) fields.add(property.getKey());
        }
        for (String field : fields) intent.set(field, canonicalize(payload.get(field), jsonMapper));
        return sha256(jsonMapper.writeValueAsString(intent));
    }

    private static JsonNode canonicalize(JsonNode value, JsonMapper jsonMapper) {
        if (value.isObject()) {
            ObjectNode result = jsonMapper.createObjectNode();
            TreeSet<String> fields = new TreeSet<>();
            for (Map.Entry<String, JsonNode> property : value.properties()) fields.add(property.getKey());
            for (String field : fields) result.set(field, canonicalize(value.get(field), jsonMapper));
            return result;
        }
        if (value.isArray()) {
            ArrayNode result = jsonMapper.createArrayNode();
            value.forEach(element -> result.add(canonicalize(element, jsonMapper)));
            return result;
        }
        return value;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
