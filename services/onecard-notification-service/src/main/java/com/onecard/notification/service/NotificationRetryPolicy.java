package com.onecard.notification.service;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ThreadLocalRandom;

public class NotificationRetryPolicy {
    private final int maxAttempts;
    private final Duration maxDelay;

    public NotificationRetryPolicy(int maxAttempts, Duration maxDelay) {
        if (maxAttempts < 1 || maxAttempts > 20) throw new IllegalArgumentException("Max notification attempts are invalid");
        this.maxAttempts = maxAttempts;
        this.maxDelay = maxDelay;
    }

    public boolean exhausted(int attempt) {
        return attempt >= maxAttempts;
    }

    public Instant nextAttemptAt(Instant now, int attempt) {
        long baseSeconds = 1L << Math.min(Math.max(attempt - 1, 0), 10);
        long jitter = ThreadLocalRandom.current().nextLong(0, Math.max(1, baseSeconds / 2 + 1));
        long seconds = Math.min(maxDelay.toSeconds(), baseSeconds + jitter);
        return now.plusSeconds(seconds);
    }

    public int maxAttempts() {
        return maxAttempts;
    }
}
