package com.onecard.transaction.vo;

import java.time.Instant;
import java.util.UUID;

public record DeviceConsumptionDlqReplayVO(
        UUID messageId,
        String replayStatus,
        int attempt,
        Instant completedAt,
        String failureType) {
}
