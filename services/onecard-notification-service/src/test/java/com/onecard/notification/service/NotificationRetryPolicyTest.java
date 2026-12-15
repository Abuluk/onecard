package com.onecard.notification.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class NotificationRetryPolicyTest {
    private final NotificationRetryPolicy policy = new NotificationRetryPolicy(3, Duration.ofMinutes(30));

    @Test
    void appliesBoundedExponentialDelayAndStopsAfterConfiguredAttempts() {
        Instant now = Instant.parse("2026-12-15T00:00:00Z");

        assertThat(policy.nextAttemptAt(now, 1)).isBetween(now.plusSeconds(1), now.plusSeconds(2));
        assertThat(policy.nextAttemptAt(now, 2)).isBetween(now.plusSeconds(2), now.plusSeconds(4));
        assertThat(policy.exhausted(2)).isFalse();
        assertThat(policy.exhausted(3)).isTrue();
    }
}
