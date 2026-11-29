package com.onecard.device.entity;

import com.onecard.device.vo.DeviceHeartbeatReceiptStatus;

import java.time.Instant;
import java.util.UUID;

public record DeviceHeartbeatRecord(
        String tenantId,
        String terminalId,
        UUID messageId,
        long localSeqNo,
        String payloadDigest,
        int schemaVersion,
        String protocolVersion,
        String firmwareVersion,
        Instant issuedAt,
        Instant receivedAt,
        DeviceHeartbeatReceiptStatus receiptStatus) {
}
