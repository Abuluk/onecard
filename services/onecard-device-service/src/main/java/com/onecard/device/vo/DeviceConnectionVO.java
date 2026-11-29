package com.onecard.device.vo;

import com.onecard.device.api.dto.DeviceStatus;

import java.time.Instant;

public record DeviceConnectionVO(
        String tenantId,
        String terminalId,
        DeviceStatus deviceStatus,
        DeviceConnectionStatus connectionStatus,
        String protocolVersion,
        String firmwareVersion,
        long lastLocalSeqNo,
        Instant lastHeartbeatAt,
        Instant checkedAt) {
}
