package com.onecard.device.entity;

import java.time.Instant;
import java.util.UUID;

public record DeviceActivationProofRecord(
        String tenantId,
        String terminalId,
        UUID messageId,
        long localSeqNo,
        String bodyDigest,
        Instant verifiedAt) {
}
