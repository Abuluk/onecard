package com.onecard.notification.service;

import com.onecard.notification.api.dto.NotificationChannel;
import java.util.UUID;

public record NotificationProviderRequest(UUID notificationId, String recipientRef, NotificationChannel channel,
        String renderedBody, String requestDigest) {
}
