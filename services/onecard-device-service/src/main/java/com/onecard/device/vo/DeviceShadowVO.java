package com.onecard.device.vo;

import tools.jackson.databind.JsonNode;

import java.time.Instant;

public record DeviceShadowVO(
        String tenantId,
        String terminalId,
        long desiredVersion,
        JsonNode desiredState,
        String desiredDigest,
        Instant desiredUpdatedAt,
        long reportedVersion,
        JsonNode reportedState,
        String reportedDigest,
        Instant reportedUpdatedAt) {
}
