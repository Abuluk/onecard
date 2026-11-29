package com.onecard.device.entity;

import java.time.Instant;

public record DeviceShadowRecord(
        String tenantId,
        String terminalId,
        long desiredVersion,
        String desiredStateJson,
        String desiredDigest,
        Instant desiredUpdatedAt,
        long reportedVersion,
        String reportedStateJson,
        String reportedDigest,
        Instant reportedUpdatedAt) {
}
