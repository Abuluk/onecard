package com.onecard.notification.service;

import java.time.Duration;

public record NotificationProviderProfile(
        String name,
        String provider,
        boolean enabled,
        int maxConcurrentRequests,
        int maxRequestsPerSecond,
        Duration connectTimeout,
        Duration readTimeout) {

    public NotificationProviderProfile {
        if (name == null || name.isBlank() || provider == null || provider.isBlank()
                || maxConcurrentRequests < 1 || maxRequestsPerSecond < 0 || maxRequestsPerSecond > 1_000_000
                || connectTimeout == null || connectTimeout.isZero() || connectTimeout.isNegative()
                || readTimeout == null || readTimeout.isZero() || readTimeout.isNegative()) {
            throw new IllegalArgumentException("Invalid notification provider profile");
        }
    }
}
