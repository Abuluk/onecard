package com.onecard.device.entity;

import com.onecard.device.api.dto.DeviceStatus;

import java.time.Instant;

public record DeviceManagementOperation(
        String tenantId,
        String terminalId,
        String idempotencyKey,
        String action,
        String requestDigest,
        DeviceStatus resultStatus,
        String resultCertificateFingerprint,
        Instant resultUpdatedAt) {
}
