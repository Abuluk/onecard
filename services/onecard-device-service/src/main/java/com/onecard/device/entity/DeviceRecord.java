package com.onecard.device.entity;

import com.onecard.device.api.dto.DeviceProtocol;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.api.dto.DeviceType;

import java.time.Instant;

public record DeviceRecord(
        String tenantId,
        String terminalId,
        DeviceType deviceType,
        DeviceProtocol protocol,
        String certificateFingerprint,
        String certificateSerialNumber,
        Instant certificateNotAfter,
        DeviceStatus status,
        Instant registeredAt,
        Instant updatedAt) {
}
