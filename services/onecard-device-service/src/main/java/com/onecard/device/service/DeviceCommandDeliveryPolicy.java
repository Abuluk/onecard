package com.onecard.device.service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

final class DeviceCommandDeliveryPolicy {

    static final int MAX_ATTEMPTS = 6;
    private static final Duration LEASE_DURATION = Duration.ofSeconds(60);
    private static final List<Duration> RETRY_BACKOFF = List.of(
            Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(4),
            Duration.ofSeconds(8), Duration.ofSeconds(16));

    private DeviceCommandDeliveryPolicy() {
    }

    static Instant leaseUntil(Instant now) {
        return now.plus(LEASE_DURATION);
    }

    static List<Instant> retryTimes(Instant now) {
        return RETRY_BACKOFF.stream().map(now::plus).toList();
    }
}
