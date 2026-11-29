package com.onecard.device.entity;

import com.onecard.device.vo.DeviceShadowReportReceiptStatus;

import java.time.Instant;
import java.util.UUID;

public record DeviceShadowReportRecord(
        String tenantId,
        String terminalId,
        UUID messageId,
        long localSeqNo,
        long reportedVersion,
        String reportedStateJson,
        String reportedDigest,
        DeviceShadowReportReceiptStatus receiptStatus,
        Instant receivedAt) {
}
