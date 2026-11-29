package com.onecard.device.entity;

import java.time.Instant;

public record DeviceShadowOperationRecord(
        String tenantId,
        String terminalId,
        String idempotencyKey,
        String requestDigest,
        long resultVersion,
        String resultStateJson,
        String resultDigest,
        Instant resultUpdatedAt) {
}
