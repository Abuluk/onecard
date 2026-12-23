package com.onecard.access.api;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeSet;

public final class AccessDeviceEventRequestSignature {

    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final long CLOCK_SKEW_SECONDS = 120;

    private AccessDeviceEventRequestSignature() {
    }

    public static String bodyDigest(byte[] body) {
        try {
            JsonNode parsed = JSON_MAPPER.readTree(body);
            return sha256(JSON_MAPPER.writeValueAsString(canonicalize(parsed)));
        } catch (Exception exception) {
            throw new IllegalArgumentException("Device event body is not valid JSON", exception);
        }
    }

    public static String bodyDigest(Object body) {
        try {
            return bodyDigest(JSON_MAPPER.writeValueAsBytes(body));
        } catch (Exception exception) {
            throw new IllegalArgumentException("Device event body could not be serialized", exception);
        }
    }

    public static String sign(String secret, String timestamp, String method, String path, String bodyDigest) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            return HexFormat.of().formatHex(mac.doFinal(canonicalRequest(timestamp, method, path, bodyDigest)
                    .getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("Access device event signature could not be calculated", exception);
        }
    }

    public static boolean verify(String secret, String timestamp, String method, String path, String bodyDigest,
            String signature, Instant now) {
        return failureReason(secret, timestamp, method, path, bodyDigest, signature, now) == null;
    }

    public static String failureReason(String secret, String timestamp, String method, String path, String bodyDigest,
            String signature, Instant now) {
        if (secret == null || secret.isBlank()) return "secret-unconfigured";
        if (timestamp == null || method == null || path == null || bodyDigest == null || signature == null) {
            return "missing-header";
        }
        if (!bodyDigest.matches("^[a-f0-9]{64}$") || !signature.matches("^[a-f0-9]{64}$")) {
            return "invalid-hex-header";
        }
        try {
            long epochSecond = Long.parseLong(timestamp);
            if (Math.abs(Duration.between(Instant.ofEpochSecond(epochSecond), now).getSeconds())
                    > CLOCK_SKEW_SECONDS) return "timestamp-out-of-range";
        } catch (RuntimeException exception) {
            return "invalid-timestamp";
        }
        byte[] expected = sign(secret, timestamp, method, path, bodyDigest).getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(expected, signature.getBytes(StandardCharsets.US_ASCII))
                ? null : "signature-mismatch";
    }

    private static String canonicalRequest(String timestamp, String method, String path, String bodyDigest) {
        return timestamp + "\n" + method.toUpperCase() + "\n" + path + "\n" + bodyDigest;
    }

    private static JsonNode canonicalize(JsonNode value) {
        if (value.isObject()) {
            ObjectNode sorted = JSON_MAPPER.createObjectNode();
            TreeSet<String> fieldNames = new TreeSet<>();
            for (Map.Entry<String, JsonNode> field : value.properties()) fieldNames.add(field.getKey());
            for (String fieldName : fieldNames) sorted.set(fieldName, canonicalize(value.get(fieldName)));
            return sorted;
        }
        if (value.isArray()) {
            ArrayNode items = JSON_MAPPER.createArrayNode();
            value.forEach(item -> items.add(canonicalize(item)));
            return items;
        }
        return value;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
