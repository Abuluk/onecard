package com.onecard.device.security;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class DeviceProtocolRateLimiterTest {

    @Test
    void allowsConfiguredBurstThenRefillsAtTheConfiguredRate() {
        DeviceProtocolRateLimiter limiter = new DeviceProtocolRateLimiter(2, 1);
        Instant start = Instant.parse("2026-11-30T00:00:00Z");

        assertThat(limiter.tryAcquire("school-a", "terminal-a", start)).isTrue();
        assertThat(limiter.tryAcquire("school-a", "terminal-a", start)).isTrue();
        assertThat(limiter.tryAcquire("school-a", "terminal-a", start)).isFalse();
        assertThat(limiter.tryAcquire("school-a", "terminal-a", start.plusSeconds(1))).isTrue();
        assertThat(limiter.tryAcquire("school-b", "terminal-a", start)).isTrue();
    }
}
