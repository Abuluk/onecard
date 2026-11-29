package com.onecard.device.entity;

import java.time.Instant;
import java.util.UUID;

public record DeviceConnectionRecord(
        String tenantId,
        String terminalId,
        UUID lastMessageId,
        long lastLocalSeqNo,
        String protocolVersion,
        String firmwareVersion,
        Instant lastHeartbeatAt) {
}
