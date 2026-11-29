package com.onecard.device.entity;

import com.onecard.device.api.dto.DeviceEventType;

import java.time.Instant;
import java.util.UUID;

public record DeviceOutboxEvent(
        UUID eventId,
        String tenantId,
        String terminalId,
        UUID messageId,
        long localSeqNo,
        DeviceEventType eventType,
        int schemaVersion,
        String payloadJson,
        Instant occurredAt) {
}
