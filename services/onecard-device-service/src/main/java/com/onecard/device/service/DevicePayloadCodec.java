package com.onecard.device.service;

import com.onecard.device.api.DeviceConsumptionDigest;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeSet;

@Component
public class DevicePayloadCodec {

    private final JsonMapper jsonMapper;

    public DevicePayloadCodec(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    public String canonicalJson(JsonNode value) {
        return jsonMapper.writeValueAsString(canonicalize(value));
    }

    public JsonNode parseJson(String value) {
        try {
            return jsonMapper.readTree(value);
        } catch (Exception exception) {
            throw new IllegalStateException("Stored device command JSON is invalid", exception);
        }
    }

    public String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    public String consumptionDigest(JsonNode payload) {
        return DeviceConsumptionDigest.calculate(payload, jsonMapper);
    }

    private JsonNode canonicalize(JsonNode value) {
        if (value.isObject()) {
            ObjectNode canonical = jsonMapper.createObjectNode();
            TreeSet<String> propertyNames = new TreeSet<>();
            for (Map.Entry<String, JsonNode> property : value.properties()) {
                propertyNames.add(property.getKey());
            }
            for (String propertyName : propertyNames) {
                canonical.set(propertyName, canonicalize(value.get(propertyName)));
            }
            return canonical;
        }
        if (value.isArray()) {
            ArrayNode canonical = jsonMapper.createArrayNode();
            value.forEach(element -> canonical.add(canonicalize(element)));
            return canonical;
        }
        return value;
    }
}
