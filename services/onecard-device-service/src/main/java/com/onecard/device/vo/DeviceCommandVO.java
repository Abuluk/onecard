package com.onecard.device.vo;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

public record DeviceCommandVO(
        UUID commandId,
        String commandType,
        long commandVersion,
        Long expectedShadowVersion,
        Instant expiresAt,
        String payloadDigest,
        JsonNode payload) {
}
