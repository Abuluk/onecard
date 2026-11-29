package com.onecard.device.vo;

import java.util.UUID;

public record DeviceShadowReportReceiptVO(
        UUID messageId,
        long localSeqNo,
        long reportedVersion,
        String reportedDigest,
        DeviceShadowReportReceiptStatus receiptStatus) {
}
