package com.onecard.device.vo;

import java.time.Instant;
import java.util.UUID;

public record DeviceHeartbeatReceiptVO(
        UUID messageId,
        long localSeqNo,
        DeviceHeartbeatReceiptStatus receiptStatus,
        DeviceConnectionStatus connectionStatus,
        long lastLocalSeqNo,
        Instant lastHeartbeatAt) {
}
