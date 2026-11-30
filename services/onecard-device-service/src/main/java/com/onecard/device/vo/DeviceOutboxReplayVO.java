package com.onecard.device.vo;

import java.time.Instant;
import java.util.UUID;

public record DeviceOutboxReplayVO(
        UUID eventId,
        String status,
        int previousAttempts,
        Instant replayedAt) {
}
