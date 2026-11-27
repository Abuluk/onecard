package com.onecard.device.entity;

import com.onecard.device.api.dto.DeviceEventType;

import java.time.Instant;
import java.util.UUID;

public record StoredDeviceEvent(
        String tenantId,
        String terminalId,
        UUID messageId,
        long localSeqNo,
        int schemaVersion,
        String payloadDigest,
        DeviceEventType eventType,
        Instant issuedAt,
        Instant occurredAt,
        String payloadJson,
        Instant receivedAt) {
}
