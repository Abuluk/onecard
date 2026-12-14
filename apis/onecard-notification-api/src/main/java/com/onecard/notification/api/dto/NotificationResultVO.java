package com.onecard.notification.api.dto;

import java.time.Instant;
import java.util.UUID;

public record NotificationResultVO(
        UUID notificationId,
        String eventId,
        NotificationEventType eventType,
        NotificationDeliveryStatus status,
        NotificationChannel channel,
        String providerOutcome,
        String failureCode,
        Instant updatedAt) {
}
