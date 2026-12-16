package com.onecard.notification.service;

import com.onecard.notification.api.dto.NotificationChannel;
import java.time.Duration;
import java.util.UUID;

public record NotificationProviderRequest(UUID notificationId, String recipientRef, NotificationChannel channel,
        String renderedBody, String requestDigest, Duration connectTimeout, Duration readTimeout) {

    public NotificationProviderRequest(UUID notificationId, String recipientRef, NotificationChannel channel,
            String renderedBody, String requestDigest) {
        this(notificationId, recipientRef, channel, renderedBody, requestDigest,
                Duration.ofSeconds(1), Duration.ofSeconds(5));
    }

    public NotificationProviderRequest withTimeouts(Duration connectTimeout, Duration readTimeout) {
        return new NotificationProviderRequest(notificationId, recipientRef, channel, renderedBody, requestDigest,
                connectTimeout, readTimeout);
    }
}
