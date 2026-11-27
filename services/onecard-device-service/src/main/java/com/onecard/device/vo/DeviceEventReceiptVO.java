package com.onecard.device.vo;

import java.time.Instant;
import java.util.UUID;

public record DeviceEventReceiptVO(
        UUID messageId,
        long localSeqNo,
        DeviceEventReceiptStatus receiptStatus,
        long nextExpectedLocalSeqNo,
        Instant receivedAt) {
}
