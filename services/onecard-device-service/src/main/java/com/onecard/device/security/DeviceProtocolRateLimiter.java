package com.onecard.device.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class DeviceProtocolRateLimiter {

    private final int capacity;
    private final double refillPerSecond;
    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();

    public DeviceProtocolRateLimiter(
            @Value("${onecard.device.protocol.rate-limit.capacity:20}") int capacity,
            @Value("${onecard.device.protocol.rate-limit.requests-per-second:5}") double refillPerSecond) {
        if (capacity < 1 || refillPerSecond <= 0 || refillPerSecond > capacity) {
            throw new IllegalArgumentException("Device protocol rate limit is invalid");
        }
        this.capacity = capacity;
        this.refillPerSecond = refillPerSecond;
    }

    public boolean tryAcquire(String tenantId, String terminalId, Instant now) {
        Bucket bucket = buckets.computeIfAbsent(tenantId + "\0" + terminalId,
                ignored -> new Bucket(capacity, now));
        synchronized (bucket) {
            long elapsedNanos = Duration.between(bucket.updatedAt, now).toNanos();
            if (elapsedNanos > 0) {
                bucket.tokens = Math.min(capacity, bucket.tokens + elapsedNanos / 1_000_000_000d * refillPerSecond);
                bucket.updatedAt = now;
            }
            if (bucket.tokens < 1) return false;
            bucket.tokens -= 1;
            return true;
        }
    }

    private static final class Bucket {
        private double tokens;
        private Instant updatedAt;

        private Bucket(double tokens, Instant updatedAt) {
            this.tokens = tokens;
            this.updatedAt = updatedAt;
        }
    }
}
