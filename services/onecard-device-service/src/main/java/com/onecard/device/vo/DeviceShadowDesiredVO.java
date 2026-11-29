package com.onecard.device.vo;

import tools.jackson.databind.JsonNode;

import java.time.Instant;

public record DeviceShadowDesiredVO(
        String tenantId,
        String terminalId,
        long desiredVersion,
        JsonNode desiredState,
        String desiredDigest,
        Instant updatedAt) {
}
