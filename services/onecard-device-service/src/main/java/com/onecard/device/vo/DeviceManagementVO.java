package com.onecard.device.vo;

import com.onecard.device.api.dto.DeviceProtocol;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.api.dto.DeviceType;

import java.time.Instant;

public record DeviceManagementVO(
        String tenantId,
        String terminalId,
        DeviceType deviceType,
        DeviceProtocol protocol,
        String certificateFingerprint,
        DeviceStatus status,
        Instant registeredAt,
        Instant updatedAt) {
}
